import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios'
import type { CommonResult } from '@/types/api'

export interface UnauthorizedContext {
  accessToken?: string
}

export type ApiErrorKind =
  | 'business'
  | 'unauthorized'
  | 'forbidden'
  | 'rate_limited'
  | 'service_unavailable'
  | 'network'
  | 'timeout'
  | 'canceled'
  | 'invalid_response'
  | 'http'

const AUTH_UNAUTHORIZED_CODES = new Set([401, 100001, 100002, 100003, 100004, 100005])

export interface ApiErrorOptions {
  kind: ApiErrorKind
  code: number | null
  message: string
  httpStatus?: number
  businessCode?: number
}

declare module 'axios' {
  interface AxiosRequestConfig {
    skipAuthRefresh?: boolean
    idempotentRetry?: boolean
    /** 受保护二进制文件响应（如课程资料原件）：仅在非 JSON 成功响应时原样返回字节 */
    binaryResponse?: boolean
    _retried?: boolean
    _requestUserId?: string
    _requestLoginEpoch?: number
  }
}

export type RefreshResult =
  | { status: 'ok'; accessToken: string }
  | { status: 'invalid' }
  | { status: 'transient'; error: unknown }

type AccessTokenProvider = () => string
type SessionIdentityProvider = () => string | undefined
type SessionEpochProvider = () => number | undefined
type UnauthorizedHandler = (context: UnauthorizedContext) => void
type RefreshHandler = () => Promise<RefreshResult>

let accessTokenProvider: AccessTokenProvider | null = null
let sessionIdentityProvider: SessionIdentityProvider | null = null
let sessionEpochProvider: SessionEpochProvider | null = null
let unauthorizedHandler: UnauthorizedHandler | null = null
let refreshHandler: RefreshHandler | null = null
let inFlightRefresh: Promise<RefreshResult> | null = null

export function setAccessTokenProvider(provider: AccessTokenProvider | null) {
  accessTokenProvider = provider
}

export function setSessionIdentityProvider(provider: SessionIdentityProvider | null) {
  sessionIdentityProvider = provider
}

export function setSessionEpochProvider(provider: SessionEpochProvider | null) {
  sessionEpochProvider = provider
}

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null) {
  unauthorizedHandler = handler
}

export function setRefreshHandler(handler: RefreshHandler | null) {
  refreshHandler = handler
  inFlightRefresh = null
}

function isSafeToRetry(config?: InternalAxiosRequestConfig): boolean {
  if (!config) return false
  const method = (config.method || 'get').toLowerCase()
  if (method === 'get' || method === 'head' || method === 'options') {
    return true
  }
  if (config.idempotentRetry === true) {
    return true
  }
  return Boolean(config.headers?.['Idempotency-Key'] ?? config.headers?.['idempotency-key'])
}

async function runSingleFlightRefresh(): Promise<RefreshResult> {
  if (!refreshHandler) {
    return { status: 'invalid' }
  }
  if (!inFlightRefresh) {
    inFlightRefresh = refreshHandler().finally(() => {
      inFlightRefresh = null
    })
  }
  return inFlightRefresh
}

export class ApiError extends Error {
  readonly kind: ApiErrorKind
  readonly code: number | null
  readonly httpStatus?: number
  readonly businessCode?: number

  constructor(options: ApiErrorOptions) {
    super(options.message)
    this.name = 'ApiError'
    this.kind = options.kind
    this.code = options.code
    this.httpStatus = options.httpStatus
    this.businessCode = options.businessCode
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function parseCommonResult(raw: unknown): CommonResult<unknown> | null {
  if (!isPlainObject(raw)) {
    return null
  }
  if (!Object.prototype.hasOwnProperty.call(raw, 'data')) {
    return null
  }
  const { code, data, msg, success } = raw
  if (typeof code !== 'number' || !Number.isInteger(code)) {
    return null
  }
  if (typeof msg !== 'string') {
    return null
  }
  if (typeof success !== 'boolean') {
    return null
  }
  if (success !== (code === 0)) {
    return null
  }
  return {
    code,
    data,
    msg,
    success,
  }
}

const rawClient: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '',
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json',
  },
})

function resolveAccessToken(): string {
  return accessTokenProvider ? accessTokenProvider().trim() : ''
}

function extractBearerToken(config?: InternalAxiosRequestConfig): string | undefined {
  const header = config?.headers?.Authorization
  if (typeof header !== 'string') {
    return undefined
  }
  const match = /^Bearer\s+(.+)$/i.exec(header.trim())
  return match?.[1]?.trim() || undefined
}

rawClient.interceptors.request.use((config) => {
  if (config._requestUserId === undefined && sessionIdentityProvider) {
    config._requestUserId = sessionIdentityProvider()
  }
  if (config._requestLoginEpoch === undefined && sessionEpochProvider) {
    config._requestLoginEpoch = sessionEpochProvider()
  }
  // 调用方显式指定 Authorization 时（如绑定旧会话的 logout）保持不覆盖
  if (config.headers.Authorization) {
    return config
  }
  const token = resolveAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  } else {
    delete config.headers.Authorization
  }
  return config
})

function notifyUnauthorized(config?: InternalAxiosRequestConfig) {
  if (!unauthorizedHandler) {
    return
  }
  unauthorizedHandler({ accessToken: extractBearerToken(config) })
}

async function handleUnauthorizedResponse(
  reqConfig: InternalAxiosRequestConfig | undefined,
  httpStatus: number,
  parsedBody: CommonResult<unknown> | null,
) {
  const isAccessTokenExpired = parsedBody?.code === 100001
  if (isAccessTokenExpired && reqConfig) {
    const requestToken = extractBearerToken(reqConfig)
    const activeToken = resolveAccessToken()

    // 过期响应来自旧会话令牌时，不触发刷新，也不清理当前新会话
    if (requestToken && requestToken !== activeToken) {
      throw new ApiError({
        kind: 'unauthorized',
        code: parsedBody.code,
        httpStatus,
        businessCode: parsedBody.code,
        message: parsedBody.msg || '登录状态已变更，请重试',
      })
    }

    if (refreshHandler && !reqConfig.skipAuthRefresh && !reqConfig._retried) {
      const refreshResult = await runSingleFlightRefresh()
      if (refreshResult.status === 'transient') {
        if (isApiError(refreshResult.error)) {
          throw refreshResult.error
        }
        throw new ApiError({
          kind: 'service_unavailable',
          code: null,
          message:
            refreshResult.error instanceof Error
              ? refreshResult.error.message
              : '会话续期暂不可用，请稍后重试',
        })
      }

      if (refreshResult.status === 'ok') {
        const currentUserId = sessionIdentityProvider?.()
        const currentLoginEpoch = sessionEpochProvider?.()
        const currentAccessToken = accessTokenProvider?.()
        const switchedAccount = Boolean(
          (reqConfig._requestUserId &&
            (!currentUserId || reqConfig._requestUserId !== currentUserId)) ||
          (reqConfig._requestLoginEpoch !== undefined &&
            currentLoginEpoch !== reqConfig._requestLoginEpoch) ||
          (accessTokenProvider && currentAccessToken !== refreshResult.accessToken),
        )
        if (switchedAccount) {
          throw new ApiError({
            kind: 'unauthorized',
            code: parsedBody.code,
            httpStatus,
            businessCode: parsedBody.code,
            message: '登录账号已切换，请重新操作',
          })
        }
        if (isSafeToRetry(reqConfig)) {
          reqConfig._retried = true
          reqConfig.headers.Authorization = `Bearer ${refreshResult.accessToken}`
          return rawClient.request(reqConfig)
        }
        throw new ApiError({
          kind: 'unauthorized',
          code: parsedBody.code,
          httpStatus,
          businessCode: parsedBody.code,
          message: '登录已续期，请手动重新提交操作',
        })
      }

      notifyUnauthorized(reqConfig)
      throw new ApiError({
        kind: 'unauthorized',
        code: parsedBody.code,
        httpStatus,
        businessCode: parsedBody.code,
        message: parsedBody.msg || '登录已过期',
      })
    }
  }

  notifyUnauthorized(reqConfig)
  throw new ApiError({
    kind: 'unauthorized',
    code: parsedBody?.code ?? 401,
    httpStatus,
    businessCode: parsedBody?.code,
    message: parsedBody?.msg || '账号未登录或登录已过期',
  })
}

const xlsxMime = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'

function responsePayload(data: unknown) {
  if (data instanceof ArrayBuffer) {
    try {
      return parseCommonResult(JSON.parse(new TextDecoder().decode(data)))
    } catch {
      return null
    }
  }
  return parseCommonResult(data)
}

export async function downloadXlsx(url: string): Promise<Blob> {
  const response = await rawClient.get<ArrayBuffer>(url, { responseType: 'arraybuffer' })
  if (!(response.data instanceof ArrayBuffer))
    throw new ApiError({ kind: 'invalid_response', code: null, message: '模板下载失败' })
  return new Blob([response.data], { type: xlsxMime })
}

export interface XlsxDownloadResult {
  blob: Blob
  fileName: string | null
}

/**
 * 发起 POST 并下载 XLSX；业务错误或服务不可用时按统一 JSON 错误抛出，绝不返回伪造文件。
 */
export async function downloadXlsxPost(
  url: string,
  body: unknown,
  signal?: AbortSignal,
): Promise<XlsxDownloadResult> {
  const response = await rawClient.post<ArrayBuffer>(url, body, {
    responseType: 'arraybuffer',
    signal,
  })
  if (!(response.data instanceof ArrayBuffer)) {
    throw new ApiError({ kind: 'invalid_response', code: null, message: '导出文件下载失败' })
  }
  let fileName: string | null = null
  const disposition = response.headers['content-disposition']
  if (typeof disposition === 'string') {
    const match = /filename="?([^";]+)"?/i.exec(disposition)
    if (match?.[1]) {
      fileName = match[1].trim()
    }
  }
  return {
    blob: new Blob([response.data], { type: xlsxMime }),
    fileName,
  }
}

export async function downloadAvatar(url: string): Promise<Blob> {
  if (!/^\/api\/web\/(profile|system\/users\/\d+)\/avatar\?v=[a-f0-9-]{36}$/.test(url))
    throw new Error('头像地址无效')
  const response = await rawClient.get<ArrayBuffer>(url, { responseType: 'arraybuffer' })
  if (!(response.data instanceof ArrayBuffer) || response.headers['content-type'] !== 'image/png')
    throw new Error('头像加载失败')
  return new Blob([response.data], { type: 'image/png' })
}

rawClient.interceptors.response.use(
  async (response) => {
    const httpStatus = response.status
    if (response.config?.binaryResponse === true && response.data instanceof ArrayBuffer) {
      const binaryContentType = String(response.headers['content-type'] ?? '').toLowerCase()
      // 仅将 200/206 且非 JSON/HTML 的响应视为有效二进制原件；其他响应继续按统一契约解析或报错
      if (
        (httpStatus === 200 || httpStatus === 206) &&
        binaryContentType.length > 0 &&
        !binaryContentType.includes('json') &&
        !binaryContentType.includes('text/html')
      ) {
        return response
      }
    }
    if (
      response.config?.responseType === 'arraybuffer' &&
      response.data instanceof ArrayBuffer &&
      [xlsxMime, 'image/png'].includes(String(response.headers['content-type']).split(';')[0] ?? '')
    )
      return response
    const payload = responsePayload(response.data)
    if (!payload) {
      throw new ApiError({
        kind: 'invalid_response',
        code: null,
        httpStatus,
        message: '服务返回格式不符合统一契约',
      })
    }

    if (payload.code === 0) {
      return {
        ...response,
        data: payload,
      }
    }

    if (AUTH_UNAUTHORIZED_CODES.has(payload.code)) {
      return handleUnauthorizedResponse(response.config, httpStatus, payload)
    }

    if (payload.code === 403) {
      throw new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus,
        businessCode: payload.code,
        message: payload.msg || '没有该操作权限',
      })
    }

    if (payload.code === 429) {
      throw new ApiError({
        kind: 'rate_limited',
        code: 429,
        httpStatus,
        businessCode: payload.code,
        message: payload.msg || '请求过于频繁，请稍后重试',
      })
    }

    if (payload.code === 503) {
      throw new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus,
        businessCode: payload.code,
        message: payload.msg || '服务暂不可用，请稍后重试',
      })
    }

    throw new ApiError({
      kind: 'business',
      code: payload.code,
      httpStatus,
      businessCode: payload.code,
      message: payload.msg || '请求失败，请稍后重试',
    })
  },
  async (error: unknown) => {
    if (axios.isCancel(error)) {
      throw new ApiError({
        kind: 'canceled',
        code: null,
        message: '请求已取消',
      })
    }

    const axiosError = axios.isAxiosError(error) ? (error as AxiosError<unknown>) : null
    if (axiosError?.code === 'ERR_CANCELED') {
      throw new ApiError({
        kind: 'canceled',
        code: null,
        message: '请求已取消',
      })
    }

    const response = axiosError?.response
    if (response) {
      const status = response.status
      const parsedBody = responsePayload(response.data)

      if (status === 401 || (parsedBody && AUTH_UNAUTHORIZED_CODES.has(parsedBody.code))) {
        return handleUnauthorizedResponse(axiosError.config, status, parsedBody)
      }

      if (status === 403 || parsedBody?.code === 403) {
        throw new ApiError({
          kind: 'forbidden',
          code: 403,
          httpStatus: status,
          businessCode: parsedBody?.code,
          message: parsedBody?.msg || '没有该操作权限',
        })
      }

      if (status === 429 || parsedBody?.code === 429) {
        throw new ApiError({
          kind: 'rate_limited',
          code: 429,
          httpStatus: status,
          businessCode: parsedBody?.code,
          message: parsedBody?.msg || '请求过于频繁，请稍后重试',
        })
      }

      if (status === 503 || parsedBody?.code === 503) {
        throw new ApiError({
          kind: 'service_unavailable',
          code: 503,
          httpStatus: status,
          businessCode: parsedBody?.code,
          message: parsedBody?.msg || '服务暂不可用，请稍后重试',
        })
      }

      if (parsedBody && parsedBody.code !== 0) {
        throw new ApiError({
          kind: 'business',
          code: parsedBody.code,
          httpStatus: status,
          businessCode: parsedBody.code,
          message: parsedBody.msg || '请求失败，请稍后重试',
        })
      }

      throw new ApiError({
        kind: 'http',
        code: status,
        httpStatus: status,
        message: `请求失败（HTTP ${status}）`,
      })
    }

    if (axiosError?.code === 'ECONNABORTED' || axiosError?.code === 'ETIMEDOUT') {
      throw new ApiError({
        kind: 'timeout',
        code: null,
        message: '请求超时，请检查后端服务状态',
      })
    }

    throw new ApiError({
      kind: 'network',
      code: null,
      message: '无法连接后端服务，请确认服务已启动（默认端口 8080）',
    })
  },
)

/**
 * 发起请求并直接解包必需的业务数据 CommonResult.data。
 * 当响应 data 为 null 或 undefined 时抛出 invalid_response，确保调用方不会拿到未声明的空值。
 */
export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  const response = await rawClient.request<CommonResult<T>>(config)
  const payload = response.data
  if (payload.data === null || payload.data === undefined) {
    throw new ApiError({
      kind: 'invalid_response',
      code: null,
      httpStatus: response.status,
      message: '服务未返回预期的业务数据',
    })
  }
  return payload.data
}

/**
 * 发起请求并保留完整 CommonResult（适用于健康检查及合法 data: null 成功响应场景）。
 */
export async function requestRaw<T>(config: AxiosRequestConfig): Promise<CommonResult<T>> {
  const response = await rawClient.request<CommonResult<T>>(config)
  return response.data
}

export interface ProtectedBinaryResponse {
  status: number
  data: ArrayBuffer
  contentType: string
  contentDisposition: string | null
  contentRange: string | null
}

function headerString(value: unknown): string | null {
  return typeof value === 'string' ? value : null
}

/**
 * 以当前登录令牌请求受保护二进制原件（支持 HTTP Range 分段）。
 * 不把令牌放入 URL，不缓存响应；401 复用统一刷新/失权流程，业务错误按 JSON 统一契约抛出。
 */
export async function fetchProtectedBinary(
  url: string,
  options: {
    range?: string
    signal?: AbortSignal
    timeout?: number
  } = {},
): Promise<ProtectedBinaryResponse> {
  const headers: Record<string, string> = {}
  if (options.range) {
    headers.Range = options.range
  }
  const response = await rawClient.request<ArrayBuffer>({
    url,
    method: 'GET',
    responseType: 'arraybuffer',
    headers,
    signal: options.signal,
    timeout: options.timeout ?? 120000,
    binaryResponse: true,
  })
  if (!(response.data instanceof ArrayBuffer)) {
    throw new ApiError({
      kind: 'invalid_response',
      code: null,
      httpStatus: response.status,
      message: '文件响应格式无效',
    })
  }
  return {
    status: response.status,
    data: response.data,
    contentType: String(response.headers['content-type'] ?? ''),
    contentDisposition: headerString(response.headers['content-disposition']),
    contentRange: headerString(response.headers['content-range']),
  }
}

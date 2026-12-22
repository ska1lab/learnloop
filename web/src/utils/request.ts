import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios'
import type { CommonResult } from '@/types/api'
import { readStoredSession } from '@/utils/session'

export interface UnauthorizedContext {
  accessToken?: string
}

export type ApiErrorKind =
  | 'business'
  | 'unauthorized'
  | 'forbidden'
  | 'network'
  | 'timeout'
  | 'canceled'
  | 'invalid_response'
  | 'http'

export interface ApiErrorOptions {
  kind: ApiErrorKind
  code: number | null
  message: string
  httpStatus?: number
  businessCode?: number
}

type AccessTokenProvider = () => string
type UnauthorizedHandler = (context: UnauthorizedContext) => void

let accessTokenProvider: AccessTokenProvider | null = null
let unauthorizedHandler: UnauthorizedHandler | null = null

export function setAccessTokenProvider(provider: AccessTokenProvider | null) {
  accessTokenProvider = provider
}

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null) {
  unauthorizedHandler = handler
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
  if (accessTokenProvider) {
    return accessTokenProvider().trim()
  }
  return readStoredSession()?.accessToken ?? ''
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

rawClient.interceptors.response.use(
  (response) => {
    const httpStatus = response.status
    const payload = parseCommonResult(response.data)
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

    if (payload.code === 401) {
      notifyUnauthorized(response.config)
      throw new ApiError({
        kind: 'unauthorized',
        code: 401,
        httpStatus,
        businessCode: payload.code,
        message: payload.msg || '账号未登录或登录已过期',
      })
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

    throw new ApiError({
      kind: 'business',
      code: payload.code,
      httpStatus,
      businessCode: payload.code,
      message: payload.msg || '请求失败，请稍后重试',
    })
  },
  (error: unknown) => {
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
      const parsedBody = parseCommonResult(response.data)

      if (status === 401 || parsedBody?.code === 401) {
        notifyUnauthorized(axiosError.config)
        throw new ApiError({
          kind: 'unauthorized',
          code: 401,
          httpStatus: status,
          businessCode: parsedBody?.code,
          message: parsedBody?.msg || '账号未登录或登录已过期',
        })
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

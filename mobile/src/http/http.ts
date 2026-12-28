import type { CommonResult, CustomRequestOptions, HttpBinaryResponse, HttpErrorTypeName, MobileRefreshResult } from '@/http/types'
import { useAuthStore } from '@/store/auth'
import { toLoginPage } from '@/utils/toLoginPage'
import {
  createHttpError,
  getResponseMessage,
  HttpErrorType,
  isMobileApiError,
  isSuccessResultCode,
  ResultEnum,
  showHttpStatusMessage,
} from './tools/enum'

export type { MobileRefreshResult }

const AUTH_UNAUTHORIZED_CODES = new Set([401, 100001, 100002, 100003, 100004, 100005])
const REFRESH_ENDPOINT_PATH = '/api/mobile/auth/refresh'

type MobileRefreshHandler = () => Promise<MobileRefreshResult>
let mobileRefreshHandler: MobileRefreshHandler | null = null
let inFlightMobileRefresh: Promise<MobileRefreshResult> | null = null

export function setMobileRefreshHandler(handler: MobileRefreshHandler | null) {
  mobileRefreshHandler = handler
  inFlightMobileRefresh = null
}

function isRefreshEndpoint(url: string): boolean {
  return url.split('?')[0].endsWith(REFRESH_ENDPOINT_PATH)
}

function extractBearerToken(header?: Record<string, any>): string {
  if (!header) {
    return ''
  }
  const rawAuth = header.Authorization ?? header.authorization
  return typeof rawAuth === 'string'
    ? rawAuth.replace(/^Bearer\s+/i, '').trim()
    : ''
}

function isSafeToRetry(options: CustomRequestOptions): boolean {
  const method = (options.method || 'GET').toUpperCase()
  if (method === 'GET' || method === 'HEAD' || method === 'OPTIONS') {
    return true
  }
  if (options.idempotentRetry === true) {
    return true
  }
  const header = options.header as Record<string, string> | undefined
  return Boolean(header?.['Idempotency-Key'] || header?.['idempotency-key'])
}

async function runSingleFlightRefresh(): Promise<MobileRefreshResult> {
  if (!mobileRefreshHandler) {
    return { status: 'invalid' }
  }
  if (!inFlightMobileRefresh) {
    inFlightMobileRefresh = mobileRefreshHandler()
      .catch((error): MobileRefreshResult => ({ status: 'transient', error }))
      .finally(() => {
        inFlightMobileRefresh = null
      })
  }
  return inFlightMobileRefresh
}

function handleUnauthorized(requestToken: string | undefined, options: CustomRequestOptions) {
  const authStore = useAuthStore()
  if (!authStore.invalidateSession(requestToken)) {
    return
  }
  if (!options.skipAuthRedirect) {
    toLoginPage({ mode: 'reLaunch' })
  }
}

function isValidCommonResultEnvelope<T>(raw: unknown): raw is CommonResult<T> {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return false
  }
  const obj = raw as Record<string, unknown>
  // 区分合法 data: null 与缺少 data 字段的异常响应
  if (!Object.prototype.hasOwnProperty.call(obj, 'data')) {
    return false
  }
  return (
    typeof obj.code === 'number'
    && Number.isInteger(obj.code)
    && typeof obj.msg === 'string'
    && typeof obj.success === 'boolean'
    && obj.success === (obj.code === 0)
  )
}

function classifyNetworkFailure(err: unknown): { type: HttpErrorTypeName, message: string } {
  const rawMsg = typeof (err as { errMsg?: unknown })?.errMsg === 'string'
    ? (err as { errMsg: string }).errMsg.toLowerCase()
    : ''
  if (rawMsg.includes('timeout')) {
    return { type: HttpErrorType.Timeout, message: '请求超时，请稍后重试' }
  }
  if (rawMsg.includes('abort') || rawMsg.includes('cancel')) {
    return { type: HttpErrorType.Canceled, message: '请求已取消' }
  }
  return {
    type: HttpErrorType.Network,
    message: '无法连接后端服务，请确认服务已启动（默认端口 8080）',
  }
}

function createTransientRefreshError(error: unknown) {
  if (isMobileApiError(error)) {
    return error
  }
  return createHttpError({
    type: HttpErrorType.Network,
    message: error instanceof Error && error.message
      ? error.message
      : '网络异常，会话续期暂不可用，请稍后重试',
    raw: error,
  })
}

function normalizeResponseHeader(header?: Record<string, any>): Record<string, string> {
  const normalized: Record<string, string> = {}
  if (header) {
    for (const [key, value] of Object.entries(header)) {
      normalized[key.toLowerCase()] = String(value)
    }
  }
  return normalized
}

function isBinaryResponse<T>(value: CommonResult<T> | HttpBinaryResponse): value is HttpBinaryResponse {
  return 'statusCode' in value && 'header' in value
}

function sendRequest<T>(options: CustomRequestOptions): Promise<CommonResult<T> | HttpBinaryResponse> {
  return new Promise<CommonResult<T> | HttpBinaryResponse>((resolve, reject) => {
    const initialToken = options._dispatchedToken ?? extractBearerToken(options.header as Record<string, any> | undefined)
    let dispatchedToken: string | undefined = initialToken || undefined
    const cancelError = () => createHttpError({
      type: HttpErrorType.Canceled,
      message: '请求已取消',
    })
    if (options.cancelSignal?.aborted) {
      reject(cancelError())
      return
    }
    let settled = false
    const settleResolve = (value: any) => {
      if (settled)
        return
      settled = true
      cleanupAbort()
      resolve(value)
    }
    const settleReject = (reason: unknown) => {
      if (settled)
        return
      settled = true
      cleanupAbort()
      reject(reason)
    }

    let requestTask: { abort?: () => void } | null = null
    let abortListener: (() => void) | null = null
    function cleanupAbort() {
      if (options.cancelSignal && abortListener) {
        options.cancelSignal.removeEventListener('abort', abortListener)
        abortListener = null
      }
    }

    const requestOptions: CustomRequestOptions = {
      ...options,
      header: options.header ? { ...(options.header as Record<string, any>) } : undefined,
      _onDispatchedToken: (token: string) => {
        dispatchedToken = token || undefined
      },
    }

    if (options.cancelSignal) {
      abortListener = () => {
        if (settled)
          return
        cleanupAbort()
        requestTask?.abort?.()
        settleReject(cancelError())
      }
      options.cancelSignal.addEventListener('abort', abortListener, { once: true })
    }

    const callbacks = {
      async success(res: { statusCode: number, data: unknown, header?: Record<string, string> }) {
        if (settled)
          return
        cleanupAbort()
        let payload = res.data
        const normalizedHeader = normalizeResponseHeader(res.header)
        if (
          options.binaryResponse === true
          && (res.statusCode === 200 || res.statusCode === 206)
          && payload instanceof ArrayBuffer
          && !(normalizedHeader['content-type'] ?? '').toLowerCase().includes('json')
        ) {
          return settleResolve({ statusCode: res.statusCode, data: payload, header: normalizedHeader })
        }
        if (options.responseType === 'arraybuffer' && payload instanceof ArrayBuffer) {
          const mime = res.header?.['content-type'] ?? res.header?.['Content-Type']
          if (res.statusCode === 200 && mime === 'image/png') {
            return settleResolve({ code: 0, data: payload as T, msg: '', success: true })
          }
          payload = new TextDecoder().decode(payload)
        }
        if ((options.uploadFile || options.responseType === 'arraybuffer') && typeof payload === 'string') {
          try {
            payload = JSON.parse(payload)
          }
          catch {
            payload = undefined
          }
        }
        const responseData = payload as Partial<CommonResult<T>> | undefined
        const code = responseData?.code
        const requestToken = dispatchedToken
          ?? requestOptions._dispatchedToken
          ?? extractBearerToken(requestOptions.header as Record<string, any> | undefined)
          ?? undefined

        // HTTP 401 或认证类业务码（401 / 100001-100005）
        if (
          res.statusCode === ResultEnum.Unauthorized
          || (typeof code === 'number' && AUTH_UNAUTHORIZED_CODES.has(code))
        ) {
          const isAccessTokenExpired = code === 100001
          const authStore = useAuthStore()
          const isCurrentSessionToken = Boolean(
            requestToken && authStore.accessToken && requestToken === authStore.accessToken,
          )

          if (
            isAccessTokenExpired
            && isCurrentSessionToken
            && mobileRefreshHandler
            && !options.skipAuthRefresh
            && !isRefreshEndpoint(options.url)
            && !options._retried
          ) {
            const userIdBefore = authStore.user?.id
            const usernameBefore = authStore.user?.username
            const loginEpochBefore = authStore.loginEpoch
            const refreshResult = await runSingleFlightRefresh()
            if (settled || options.cancelSignal?.aborted) {
              return settleReject(cancelError())
            }

            if (refreshResult.status === 'ok') {
              const newToken = refreshResult.accessToken
              const sameLoginSession = loginEpochBefore === authStore.loginEpoch
              const sameUserId = userIdBefore === undefined
                ? true
                : authStore.user?.id === userIdBefore
              const sameUsername = usernameBefore === undefined
                ? true
                : authStore.user?.username === usernameBefore
              const sameActiveSession = authStore.accessToken === newToken
                && sameLoginSession
                && sameUserId
                && sameUsername

              if (sameActiveSession && isSafeToRetry(options)) {
                const retryOptions: CustomRequestOptions = {
                  ...options,
                  _retried: true,
                  _dispatchedToken: newToken,
                  header: {
                    ...(options.header as Record<string, any> | undefined),
                    Authorization: `Bearer ${newToken}`,
                  },
                }
                return sendRequest<T>(retryOptions).then(settleResolve, settleReject)
              }

              const httpError = createHttpError({
                type: HttpErrorType.Auth,
                code: code ?? ResultEnum.Unauthorized,
                statusCode: res.statusCode,
                message: sameActiveSession ? '登录已续期，请手动重新提交操作' : '会话已切换，请重新操作',
                data: responseData?.data,
                raw: res,
              })
              if (!options.hideErrorToast) {
                uni.showToast({ icon: 'none', title: httpError.message })
              }
              return settleReject(httpError)
            }

            if (refreshResult.status === 'transient') {
              // 暂时性续期失败保留当前会话，不触发登出或重定向
              const transientError = createTransientRefreshError(refreshResult.error)
              if (!options.hideErrorToast) {
                uni.showToast({ icon: 'none', title: transientError.message })
              }
              return settleReject(transientError)
            }

            // refreshResult.status === 'invalid'
            handleUnauthorized(requestToken, options)
            const httpError = createHttpError({
              type: HttpErrorType.Auth,
              code: code ?? ResultEnum.Unauthorized,
              statusCode: res.statusCode,
              message: getResponseMessage(responseData, '登录已过期'),
              data: responseData?.data,
              raw: res,
            })
            if (!options.hideErrorToast) {
              uni.showToast({ icon: 'none', title: httpError.message })
            }
            return settleReject(httpError)
          }

          handleUnauthorized(requestToken, options)
          const httpError = createHttpError({
            type: HttpErrorType.Auth,
            code: code ?? ResultEnum.Unauthorized,
            statusCode: res.statusCode,
            message: getResponseMessage(responseData, '账号未登录或登录已过期'),
            data: responseData?.data,
            raw: res,
          })
          if (!options.hideErrorToast) {
            uni.showToast({ icon: 'none', title: httpError.message })
          }
          return settleReject(httpError)
        }

        // 429 限流与 503 服务暂不可用均保留当前会话
        if (res.statusCode === 429 || code === 429) {
          const httpError = createHttpError({
            type: HttpErrorType.RateLimited,
            code: 429,
            statusCode: res.statusCode,
            message: getResponseMessage(responseData, '请求过于频繁，请稍后重试'),
            data: responseData?.data,
            raw: res,
          })
          if (!options.hideErrorToast) {
            uni.showToast({ icon: 'none', title: httpError.message })
          }
          return settleReject(httpError)
        }

        if (res.statusCode === 503 || code === 503) {
          const httpError = createHttpError({
            type: HttpErrorType.ServiceUnavailable,
            code: 503,
            statusCode: res.statusCode,
            message: getResponseMessage(responseData, '服务暂不可用，请稍后重试'),
            data: responseData?.data,
            raw: res,
          })
          if (!options.hideErrorToast) {
            uni.showToast({ icon: 'none', title: httpError.message })
          }
          return settleReject(httpError)
        }

        if (res.statusCode >= 200 && res.statusCode < 300) {
          if (!isValidCommonResultEnvelope<T>(responseData)) {
            const httpError = createHttpError({
              type: HttpErrorType.InvalidResponse,
              statusCode: res.statusCode,
              message: '服务返回格式不符合统一契约',
              raw: res.data,
            })
            if (!options.hideErrorToast) {
              uni.showToast({ icon: 'none', title: httpError.message })
            }
            return settleReject(httpError)
          }

          if (!isSuccessResultCode(responseData.code)) {
            const httpError = createHttpError({
              type: HttpErrorType.Business,
              code: responseData.code,
              statusCode: res.statusCode,
              message: getResponseMessage(responseData),
              data: responseData.data,
              raw: responseData,
            })
            if (!options.hideErrorToast) {
              uni.showToast({ icon: 'none', title: httpError.message })
            }
            return settleReject(httpError)
          }

          return settleResolve({
            code: responseData.code,
            data: responseData.data,
            msg: responseData.msg,
            success: responseData.success,
          })
        }

        const httpError = createHttpError({
          type: HttpErrorType.Http,
          code,
          statusCode: res.statusCode,
          message: getResponseMessage(responseData, showHttpStatusMessage(res.statusCode)),
          data: responseData?.data,
          raw: res,
        })
        if (!options.hideErrorToast) {
          uni.showToast({ icon: 'none', title: httpError.message })
        }
        return settleReject(httpError)
      },
      fail(err: unknown) {
        if (settled)
          return
        cleanupAbort()
        const failure = classifyNetworkFailure(err)
        const httpError = createHttpError({
          type: failure.type,
          message: failure.message,
          raw: err,
        })
        if (!options.hideErrorToast) {
          uni.showToast({ icon: 'none', title: httpError.message })
        }
        return settleReject(httpError)
      },
    }
    if (options.uploadFile) {
      const uploadTask = uni.uploadFile({
        ...requestOptions,
        files: [{ name: 'file', file: options.uploadFile }],
        ...callbacks,
        complete: undefined,
      })
      requestTask = uploadTask as unknown as { abort?: () => void } | null
      return
    }
    const requestResult = uni.request({
      ...(requestOptions as UniApp.RequestOptions),
      dataType: options.responseType === 'arraybuffer' ? 'other' : 'json',
      // #ifndef MP-WEIXIN
      responseType: options.responseType ?? 'json',
      // #endif
      ...callbacks,
    })
    requestTask = requestResult as unknown as { abort?: () => void } | null
  })
}

/**
 * 发起请求并解包返回 CommonResult.data（仅 code === 0 且 data 非空时成功）
 */
export async function http<T>(options: CustomRequestOptions): Promise<T> {
  const result = await sendRequest<T>(options)
  if (isBinaryResponse(result)) {
    throw createHttpError({
      type: HttpErrorType.InvalidResponse,
      statusCode: result.statusCode,
      message: '服务返回格式不符合统一契约',
    })
  }
  if (result.data === null || result.data === undefined) {
    throw createHttpError({
      type: HttpErrorType.InvalidResponse,
      statusCode: 200,
      message: '服务未返回预期的业务数据',
    })
  }
  return result.data
}

/**
 * 发起请求并保留完整 CommonResult<T>（允许合法 data: null 成功响应）
 */
export async function httpRaw<T>(options: CustomRequestOptions): Promise<CommonResult<T>> {
  const result = await sendRequest<T>(options)
  if (isBinaryResponse(result)) {
    throw createHttpError({
      type: HttpErrorType.InvalidResponse,
      statusCode: result.statusCode,
      message: '服务返回格式不符合统一契约',
    })
  }
  return result
}

/**
 * 发起受保护的二进制请求（如课程资料原件、PDF 分段 Range 读取）。
 * 仅在 HTTP 200/206 且响应非 JSON 时返回原始字节；401 复用刷新/失权流程，
 * 4xx/5xx 或 JSON 业务错误按统一错误模型抛出，绝不把令牌放入 URL。
 */
export async function httpBinary(options: CustomRequestOptions): Promise<HttpBinaryResponse> {
  const result = await sendRequest<never>({
    ...options,
    method: options.method ?? 'GET',
    responseType: 'arraybuffer',
    binaryResponse: true,
    hideErrorToast: options.hideErrorToast ?? true,
  })
  if (!isBinaryResponse(result)) {
    throw createHttpError({
      type: HttpErrorType.InvalidResponse,
      statusCode: 200,
      message: '文件响应格式无效',
    })
  }
  return result
}

export function httpGet<T>(
  url: string,
  query?: Record<string, any>,
  header?: Record<string, any>,
  options?: Partial<CustomRequestOptions>,
) {
  return http<T>({ url, query, method: 'GET', header, ...options })
}

export function httpPost<T>(
  url: string,
  data?: Record<string, any>,
  query?: Record<string, any>,
  header?: Record<string, any>,
  options?: Partial<CustomRequestOptions>,
) {
  return http<T>({ url, data, query, method: 'POST', header, ...options })
}

export function httpPut<T>(
  url: string,
  data?: Record<string, any>,
  query?: Record<string, any>,
  header?: Record<string, any>,
  options?: Partial<CustomRequestOptions>,
) {
  return http<T>({ url, data, query, method: 'PUT', header, ...options })
}

export function httpDelete<T>(
  url: string,
  query?: Record<string, any>,
  header?: Record<string, any>,
  options?: Partial<CustomRequestOptions>,
) {
  return http<T>({ url, query, method: 'DELETE', header, ...options })
}

http.get = httpGet
http.post = httpPost
http.put = httpPut
http.delete = httpDelete

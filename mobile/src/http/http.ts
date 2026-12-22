import type { CommonResult, CustomRequestOptions, HttpError } from '@/http/types'
import { useAuthStore } from '@/store/auth'
import { toLoginPage } from '@/utils/toLoginPage'
import {
  createHttpError,
  getResponseMessage,
  HttpErrorType,
  isSuccessResultCode,
  ResultEnum,
  showHttpStatusMessage,
} from './tools/enum'

const AUTH_UNAUTHORIZED_CODES = new Set([401, 100001, 100002, 100003, 100004, 100005])

type MobileRefreshHandler = () => Promise<string | null>
let mobileRefreshHandler: MobileRefreshHandler | null = null
let inFlightMobileRefresh: Promise<string | null> | null = null

export function setMobileRefreshHandler(handler: MobileRefreshHandler | null) {
  mobileRefreshHandler = handler
  inFlightMobileRefresh = null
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

async function runSingleFlightRefresh(): Promise<string | null> {
  if (!mobileRefreshHandler) {
    return null
  }
  if (!inFlightMobileRefresh) {
    inFlightMobileRefresh = mobileRefreshHandler().finally(() => {
      inFlightMobileRefresh = null
    })
  }
  return inFlightMobileRefresh
}

function handleUnauthorized(options: CustomRequestOptions) {
  const authStore = useAuthStore()
  const requestHeader = options.header as Record<string, string> | undefined
  const rawAuth = requestHeader?.Authorization ?? requestHeader?.authorization
  const requestToken = typeof rawAuth === 'string'
    ? rawAuth.replace(/^Bearer\s+/i, '').trim()
    : undefined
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

function sendRequest<T>(options: CustomRequestOptions): Promise<CommonResult<T>> {
  return new Promise<CommonResult<T>>((resolve, reject) => {
    uni.request({
      ...options,
      dataType: 'json',
      // #ifndef MP-WEIXIN
      responseType: 'json',
      // #endif
      async success(res) {
        const responseData = res.data as Partial<CommonResult<T>> | undefined
        const code = responseData?.code

        // HTTP 401 或认证类业务码（401 / 100001-100005）
        if (
          res.statusCode === ResultEnum.Unauthorized
          || (typeof code === 'number' && AUTH_UNAUTHORIZED_CODES.has(code))
        ) {
          const isAccessTokenExpired = code === 100001
          if (
            isAccessTokenExpired
            && mobileRefreshHandler
            && !options.skipAuthRefresh
            && !options._retried
          ) {
            const newToken = await runSingleFlightRefresh()
            if (newToken && isSafeToRetry(options)) {
              const retryOptions: CustomRequestOptions = {
                ...options,
                _retried: true,
                header: {
                  ...(options.header as Record<string, any> | undefined),
                  Authorization: `Bearer ${newToken}`,
                },
              }
              return sendRequest<T>(retryOptions).then(resolve, reject)
            }
            if (!newToken) {
              handleUnauthorized(options)
            }
            return reject(createHttpError({
              type: HttpErrorType.Auth,
              code: code ?? ResultEnum.Unauthorized,
              statusCode: res.statusCode,
              message: newToken ? '登录已续期，请手动重新提交操作' : getResponseMessage(responseData, '登录已过期'),
              data: responseData?.data,
              raw: res,
            }))
          }

          handleUnauthorized(options)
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
          return reject(httpError)
        }

        // 429 限流与 503 服务暂不可用均保留当前会话
        if (res.statusCode === 429 || code === 429) {
          const httpError = createHttpError({
            type: 'rate_limited',
            code: 429,
            statusCode: res.statusCode,
            message: getResponseMessage(responseData, '请求过于频繁，请稍后重试'),
            data: responseData?.data,
            raw: res,
          })
          if (!options.hideErrorToast) {
            uni.showToast({ icon: 'none', title: httpError.message })
          }
          return reject(httpError)
        }

        if (res.statusCode === 503 || code === 503) {
          const httpError = createHttpError({
            type: 'service_unavailable',
            code: 503,
            statusCode: res.statusCode,
            message: getResponseMessage(responseData, '服务暂不可用，请稍后重试'),
            data: responseData?.data,
            raw: res,
          })
          if (!options.hideErrorToast) {
            uni.showToast({ icon: 'none', title: httpError.message })
          }
          return reject(httpError)
        }

        if (res.statusCode >= 200 && res.statusCode < 300) {
          if (!isValidCommonResultEnvelope<T>(responseData)) {
            const httpError = createHttpError({
              type: HttpErrorType.Business,
              statusCode: res.statusCode,
              message: '服务返回格式不符合统一契约',
              raw: res.data,
            })
            if (!options.hideErrorToast) {
              uni.showToast({ icon: 'none', title: httpError.message })
            }
            return reject(httpError)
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
            return reject(httpError)
          }

          return resolve({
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
        return reject(httpError)
      },
      fail(err) {
        const httpError = createHttpError({
          type: HttpErrorType.Network,
          message: '无法连接后端服务，请确认服务已启动（默认端口 8080）',
          raw: err,
        } satisfies HttpError)
        if (!options.hideErrorToast) {
          uni.showToast({ icon: 'none', title: httpError.message })
        }
        return reject(httpError)
      },
    })
  })
}

/**
 * 发起请求并解包返回 CommonResult.data（仅 code === 0 且 data 非空时成功）
 */
export async function http<T>(options: CustomRequestOptions): Promise<T> {
  const result = await sendRequest<T>(options)
  if (result.data === null || result.data === undefined) {
    throw createHttpError({
      type: HttpErrorType.Business,
      statusCode: 200,
      message: '服务未返回预期的业务数据',
    })
  }
  return result.data
}

/**
 * 发起请求并保留完整 CommonResult<T>（允许合法 data: null 成功响应）
 */
export function httpRaw<T>(options: CustomRequestOptions): Promise<CommonResult<T>> {
  return sendRequest<T>(options)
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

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

function handleUnauthorized(options: CustomRequestOptions) {
  const authStore = useAuthStore()
  authStore.clearSession()
  if (!options.skipAuthRedirect) {
    toLoginPage({ mode: 'reLaunch' })
  }
}

function sendRequest<T>(options: CustomRequestOptions): Promise<CommonResult<T>> {
  return new Promise<CommonResult<T>>((resolve, reject) => {
    uni.request({
      ...options,
      dataType: 'json',
      // #ifndef MP-WEIXIN
      responseType: 'json',
      // #endif
      success(res) {
        const responseData = res.data as Partial<CommonResult<T>> | undefined
        const code = responseData?.code

        // HTTP 401 或业务 code === 401 统一清理登录态并跳转登录页
        if (res.statusCode === ResultEnum.Unauthorized || code === ResultEnum.Unauthorized) {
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

        if (res.statusCode >= 200 && res.statusCode < 300) {
          if (!responseData || typeof code !== 'number') {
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

          if (!isSuccessResultCode(code)) {
            const httpError = createHttpError({
              type: HttpErrorType.Business,
              code,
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
            code: responseData.code as number,
            data: responseData.data as T,
            msg: responseData.msg ?? '',
            success: responseData.success ?? true,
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
 * 发起请求并解包返回 CommonResult.data（仅 code === 0 成功）
 */
export async function http<T>(options: CustomRequestOptions): Promise<T> {
  const result = await sendRequest<T>(options)
  return result.data
}

/**
 * 发起请求并保留完整 CommonResult<T>（适用于健康检查等需要查看 code/msg/success 的场景）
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

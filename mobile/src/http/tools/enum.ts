import type { CommonResult, HttpError, HttpErrorTypeName } from '@/http/types'

export enum ResultEnum {
  Success = 0,
  BadRequest = 400,
  Unauthorized = 401,
  Forbidden = 403,
  NotFound = 404,
  InternalServerError = 500,
}

export enum HttpErrorType {
  Business = 'business',
  Auth = 'auth',
  Http = 'http',
  Network = 'network',
  Timeout = 'timeout',
  Canceled = 'canceled',
  InvalidResponse = 'invalid_response',
  RateLimited = 'rate_limited',
  ServiceUnavailable = 'service_unavailable',
}

export class MobileApiError<T = any> extends Error {
  readonly type: HttpErrorTypeName
  readonly code: number | null
  readonly statusCode?: number
  readonly data?: T
  readonly raw?: unknown

  constructor(params: HttpError<T>) {
    super(params.message)
    this.name = 'MobileApiError'
    Object.setPrototypeOf(this, MobileApiError.prototype)
    this.type = params.type
    this.code = params.code ?? null
    this.statusCode = params.statusCode
    this.data = params.data
    this.raw = params.raw
  }
}

export function isMobileApiError(err: unknown): err is MobileApiError {
  return err instanceof MobileApiError
}

/**
 * 严格遵循 docs/subsystems/api-contract.md：仅 code === 0 视为成功
 */
export function isSuccessResultCode(code: unknown): code is number {
  return code === ResultEnum.Success
}

export function getResponseMessage(
  responseData: Partial<CommonResult<any>> | undefined,
  fallback = '请求失败，请稍后重试',
): string {
  return typeof responseData?.msg === 'string' && responseData.msg.trim()
    ? responseData.msg
    : fallback
}

export function createHttpError<T = any>(params: HttpError<T>): MobileApiError<T> {
  return new MobileApiError<T>(params)
}

export function showHttpStatusMessage(status: number | string): string {
  switch (status) {
    case 400:
      return '请求参数错误（400）'
    case 401:
      return '账号未登录或登录已过期（401）'
    case 403:
      return '无权限访问该资源（403）'
    case 404:
      return '请求接口不存在（404）'
    case 408:
      return '请求超时，请检查后端服务状态（408）'
    case 500:
      return '服务内部异常（500）'
    case 502:
      return '网关错误（502）'
    case 503:
      return '服务暂不可用（503）'
    case 504:
      return '网关超时（504）'
    default:
      return `请求失败（HTTP ${status}）`
  }
}

/**
 * 在 uni-app RequestOptions 基础上扩展自定义参数
 */
export type CustomRequestOptions = UniApp.RequestOptions & {
  query?: Record<string, any>
  /** 出错时是否隐藏默认 Toast 提示 */
  hideErrorToast?: boolean
  /** 跳过 401 自动清理登录态并跳转登录页（仅极少数特殊场景使用） */
  skipAuthRedirect?: boolean
  /** H5 跨域/Cookie 会话请求携带凭据 */
  withCredentials?: boolean
}

export interface HttpError<T = any> {
  type: 'business' | 'auth' | 'http' | 'network' | 'rate_limited' | 'service_unavailable'
  code?: number
  statusCode?: number
  message: string
  data?: T
  raw?: unknown
}

/**
 * 对齐 docs/subsystems/api-contract.md 的统一响应结构
 * 对应后端 cn.learnloop.common.pojo.CommonResult<T>
 */
export interface CommonResult<T = unknown> {
  code: number
  data: T | null
  msg: string
  success: boolean
}

/**
 * 统一分页查询参数
 */
export interface PageParam {
  pageNo: number
  pageSize: number
  [key: string]: any
}

/**
 * 统一分页响应结构
 */
export interface PageResult<T> {
  list: T[]
  total: number
}

/**
 * 在 uni-app RequestOptions 基础上扩展自定义参数（补充 uni-h5 运行时已支持的 PATCH 方法类型）
 */
export type CustomRequestOptions = Omit<UniApp.RequestOptions, 'method'> & {
  method?: UniApp.RequestOptions['method'] | 'PATCH'
  uploadFile?: File
  query?: Record<string, any>
  /** 可选取消信号：中止在途请求并以 canceled 错误结束 */
  cancelSignal?: AbortSignal
  /** 出错时是否隐藏默认 Toast 提示 */
  hideErrorToast?: boolean
  /** 跳过 401 自动清理登录态并跳转登录页（仅极少数特殊场景使用） */
  skipAuthRedirect?: boolean
  /** H5 跨域/Cookie 会话请求携带凭据 */
  withCredentials?: boolean
  /** 跳过 100001 自动续期（用于登录/刷新/退出等认证接口自身） */
  skipAuthRefresh?: boolean
  /** 受保护二进制文件响应（如课程资料原件）：200/206 且非 JSON 时原样返回字节 */
  binaryResponse?: boolean
  /** 写请求明确具备幂等保障时才允许续期后自动重试一次 */
  idempotentRetry?: boolean
  /** 内部重试标记，保证最多重试一次 */
  _retried?: boolean
  /** 内部记录请求实际发出的 AccessToken（由请求拦截器写入） */
  _dispatchedToken?: string
  /** 内部回传请求实际发出的 AccessToken，兼容拦截器克隆 options 的场景 */
  _onDispatchedToken?: (token: string) => void
}

export type HttpErrorTypeName
  = | 'business'
    | 'auth'
    | 'http'
    | 'network'
    | 'timeout'
    | 'canceled'
    | 'invalid_response'
    | 'rate_limited'
    | 'service_unavailable'

export interface HttpError<T = any> {
  type: HttpErrorTypeName
  code?: number | null
  statusCode?: number
  message: string
  data?: T
  raw?: unknown
}

export type MobileRefreshResult
  = | { status: 'ok', accessToken: string }
    | { status: 'invalid' }
    | { status: 'transient', error: unknown }

/** 受保护二进制响应（HTTP 200/206），保留状态码与小写归一化响应头 */
export interface HttpBinaryResponse {
  statusCode: number
  data: ArrayBuffer
  header: Record<string, string>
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

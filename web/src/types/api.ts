/**
 * 统一响应契约（严格对齐 backend CommonResult 与 docs/subsystems/api-contract.md）。
 *
 * 契约约束：
 * - code 为 0 表示成功，非 0 表示业务或系统错误；
 * - success 由后端 CommonResult.isSuccess() 序列化生成，与 code === 0 严格等价；
 * - data 允许为 null（失败响应及无数据成功响应 CommonResult.success() 均为 null）。
 */
export interface CommonResult<T = unknown> {
  code: number
  data: T | null
  msg: string
  success: boolean
}

export interface PageParam {
  pageNo?: number
  pageSize?: number
}

export interface PageResult<T = unknown> {
  list: T[]
  total: number
}

/**
 * 健康检查响应载荷（严格对齐 HealthController GET /api/health）。
 */
export interface HealthPayload {
  status: 'UP'
  service: 'learnloop-admin'
  timestamp: string
}

/**
 * 统一响应契约（严格对齐 docs/subsystems/api-contract.md）
 */
export interface CommonResult<T = unknown> {
  code: number
  data: T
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

export interface HealthPayload {
  status?: string
  service?: string
  [key: string]: unknown
}

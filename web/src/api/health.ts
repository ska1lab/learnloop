import type { CommonResult, HealthPayload } from '@/types/api'
import { ApiError, requestRaw } from '@/utils/request'

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/**
 * 运行时校验健康检查响应载荷（对齐 HealthController GET /api/health）。
 */
export function isValidHealthPayload(value: unknown): value is HealthPayload {
  if (!isPlainObject(value)) {
    return false
  }
  if (value.status !== 'UP' || value.service !== 'learnloop-admin') {
    return false
  }
  if (typeof value.timestamp !== 'string' || value.timestamp.trim().length === 0) {
    return false
  }
  return !Number.isNaN(Date.parse(value.timestamp))
}

/**
 * 调用后端健康检查接口（GET /api/health），并在接口边界校验业务载荷结构。
 */
export async function fetchHealth(): Promise<CommonResult<HealthPayload>> {
  const res = await requestRaw<HealthPayload>({
    url: '/api/health',
    method: 'GET',
  })
  if (!isValidHealthPayload(res.data)) {
    throw new ApiError({
      kind: 'invalid_response',
      code: null,
      message: '健康检查响应数据格式异常',
    })
  }
  return res
}

import type { CommonResult, HealthPayload } from '@/types/api'
import { requestRaw } from '@/utils/request'

/**
 * 调用后端健康检查接口（GET /api/health）
 */
export function fetchHealth(): Promise<CommonResult<HealthPayload | string>> {
  return requestRaw<HealthPayload | string>({
    url: '/api/health',
    method: 'GET',
  })
}

import type { CommonResult } from '@/http/types'
import { httpRaw } from '@/http/http'

export interface HealthPayload {
  status?: string
  service?: string
  timestamp?: string
  [key: string]: unknown
}

/**
 * 调用后端健康检查接口（GET /api/health）
 */
export function fetchHealth(): Promise<CommonResult<HealthPayload | string>> {
  return httpRaw<HealthPayload | string>({
    url: '/api/health',
    method: 'GET',
    hideErrorToast: true,
    skipAuthRedirect: true,
  })
}

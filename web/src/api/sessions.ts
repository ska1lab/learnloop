import type { PageResult } from '@/types/api'
import type { SystemSessionItem, SystemSessionPageQuery } from '@/types/session'
import { request, requestRaw } from '@/utils/request'

function cleanParams(params: SystemSessionPageQuery): Record<string, string | number> {
  const cleaned: Record<string, string | number> = {
    pageNo: params.pageNo,
    pageSize: params.pageSize,
  }
  const userId = params.userId?.trim()
  if (userId) {
    cleaned.userId = userId
  }
  const keyword = params.keyword?.trim()
  if (keyword) {
    cleaned.keyword = keyword
  }
  if (params.clientType) {
    cleaned.clientType = params.clientType
  }
  if (params.loginFrom) {
    cleaned.loginFrom = params.loginFrom
  }
  if (params.loginTo) {
    cleaned.loginTo = params.loginTo
  }
  return cleaned
}

export function fetchSystemSessionsApi(
  params: SystemSessionPageQuery,
): Promise<PageResult<SystemSessionItem>> {
  return request<PageResult<SystemSessionItem>>({
    url: '/api/web/system/sessions',
    method: 'GET',
    params: cleanParams(params),
  })
}

export async function revokeSystemSessionApi(sessionId: string): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/system/sessions/${encodeURIComponent(sessionId)}`,
    method: 'DELETE',
  })
}

export async function revokeSystemUserSessionsApi(userId: string): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/system/users/${encodeURIComponent(userId)}/sessions`,
    method: 'DELETE',
  })
}

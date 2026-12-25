import type { PageResult } from '@/types/api'
import type { AuditLogDetail, AuditLogPageQuery, AuditLogSummary } from '@/types/audit'
import { request } from '@/utils/request'

function cleanParams(params: AuditLogPageQuery): Record<string, string | number> {
  const cleaned: Record<string, string | number> = {
    pageNo: params.pageNo,
    pageSize: params.pageSize,
  }
  const actorUserId = params.actorUserId?.trim()
  if (actorUserId) {
    cleaned.actorUserId = actorUserId
  }
  const actorKeyword = params.actorKeyword?.trim()
  if (actorKeyword) {
    cleaned.actorKeyword = actorKeyword
  }
  const targetUserId = params.targetUserId?.trim()
  if (targetUserId) {
    cleaned.targetUserId = targetUserId
  }
  const targetKeyword = params.targetKeyword?.trim()
  if (targetKeyword) {
    cleaned.targetKeyword = targetKeyword
  }
  if (params.eventType) {
    cleaned.eventType = params.eventType
  }
  if (params.result) {
    cleaned.result = params.result
  }
  if (params.occurredFrom) {
    cleaned.occurredFrom = params.occurredFrom
  }
  if (params.occurredTo) {
    cleaned.occurredTo = params.occurredTo
  }
  return cleaned
}

export function fetchSystemAuditLogsApi(
  params: AuditLogPageQuery,
): Promise<PageResult<AuditLogSummary>> {
  return request<PageResult<AuditLogSummary>>({
    url: '/api/web/system/audit-logs',
    method: 'GET',
    params: cleanParams(params),
  })
}

export function fetchSystemAuditLogDetailApi(id: string): Promise<AuditLogDetail> {
  return request<AuditLogDetail>({
    url: `/api/web/system/audit-logs/${encodeURIComponent(id)}`,
    method: 'GET',
  })
}

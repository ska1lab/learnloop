import type {
  RagIndexExcludeResult,
  RagIndexJobAction,
  RagIndexOverview,
  RagIndexPreview,
  RagIndexRestoreResult,
  RagRebuildIndexPayload,
  RagRebuildResult,
} from '@/types/ragIndex'
import { request } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/rag-index`
}

export function fetchRagIndexOverviewApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<RagIndexOverview> {
  return request<RagIndexOverview>({
    url: basePath(courseId),
    method: 'GET',
    signal,
  })
}

export function fetchRagIndexPreviewApi(
  courseId: string,
  materialId: string,
  versionId: string,
  signal?: AbortSignal,
): Promise<RagIndexPreview> {
  return request<RagIndexPreview>({
    url: `${basePath(courseId)}/materials/${encodeURIComponent(materialId)}/versions/${encodeURIComponent(versionId)}/preview`,
    method: 'GET',
    signal,
  })
}

export function rebuildRagIndexApi(
  courseId: string,
  payload: RagRebuildIndexPayload,
  idempotencyKey: string,
): Promise<RagRebuildResult> {
  return request<RagRebuildResult>({
    url: `${basePath(courseId)}/rebuild`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    data: payload,
  })
}

export function retryRagIndexJobApi(courseId: string, jobId: string): Promise<RagIndexJobAction> {
  return request<RagIndexJobAction>({
    url: `${basePath(courseId)}/jobs/${encodeURIComponent(jobId)}/retry`,
    method: 'POST',
  })
}

export function cancelRagIndexJobApi(courseId: string, jobId: string): Promise<RagIndexJobAction> {
  return request<RagIndexJobAction>({
    url: `${basePath(courseId)}/jobs/${encodeURIComponent(jobId)}/cancel`,
    method: 'POST',
  })
}

export function excludeRagIndexTargetApi(
  courseId: string,
  targetId: string,
): Promise<RagIndexExcludeResult> {
  return request<RagIndexExcludeResult>({
    url: `${basePath(courseId)}/rebuild/targets/${encodeURIComponent(targetId)}/exclude`,
    method: 'POST',
  })
}

export function restoreRagIndexVersionApi(
  courseId: string,
  materialId: string,
  versionId: string,
  idempotencyKey: string,
): Promise<RagIndexRestoreResult> {
  return request<RagIndexRestoreResult>({
    url: `${basePath(courseId)}/materials/${encodeURIComponent(materialId)}/versions/${encodeURIComponent(versionId)}/restore`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

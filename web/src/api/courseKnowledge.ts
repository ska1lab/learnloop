import type { CommonResult } from '@/types/api'
import type {
  CreateKnowledgePointPayload,
  KnowledgePointDetail,
  KnowledgePointImportPreview,
  KnowledgePointImportResult,
  KnowledgeTree,
  MoveKnowledgePointPayload,
  UpdateKnowledgePointPayload,
  UpdateKnowledgePointStatusPayload,
  UpdatePrerequisitesPayload,
} from '@/types/courseKnowledge'
import { downloadXlsx, request, requestRaw } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/knowledge-points`
}

export function fetchKnowledgeTreeApi(
  courseId: string,
  params?: { keyword?: string; includeArchived?: boolean },
  signal?: AbortSignal,
): Promise<KnowledgeTree> {
  const query: Record<string, string | boolean> = {}
  if (params?.keyword?.trim()) {
    query.keyword = params.keyword.trim()
  }
  if (params?.includeArchived) {
    query.includeArchived = true
  }
  return request<KnowledgeTree>({
    url: basePath(courseId),
    method: 'GET',
    params: query,
    signal,
  })
}

export function fetchKnowledgePointDetailApi(
  courseId: string,
  pointId: string,
  signal?: AbortSignal,
): Promise<KnowledgePointDetail> {
  return request<KnowledgePointDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}`,
    method: 'GET',
    signal,
  })
}

export function createKnowledgePointApi(
  courseId: string,
  payload: CreateKnowledgePointPayload,
  idempotencyKey?: string,
): Promise<KnowledgePointDetail> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  return request<KnowledgePointDetail>({
    url: basePath(courseId),
    method: 'POST',
    headers,
    data: payload,
  })
}

export function updateKnowledgePointApi(
  courseId: string,
  pointId: string,
  payload: UpdateKnowledgePointPayload,
): Promise<KnowledgePointDetail> {
  return request<KnowledgePointDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}`,
    method: 'PATCH',
    data: payload,
  })
}

export function moveKnowledgePointApi(
  courseId: string,
  pointId: string,
  payload: MoveKnowledgePointPayload,
): Promise<KnowledgePointDetail> {
  return request<KnowledgePointDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}/position`,
    method: 'PUT',
    data: payload,
  })
}

export function updateKnowledgePointPrerequisitesApi(
  courseId: string,
  pointId: string,
  payload: UpdatePrerequisitesPayload,
): Promise<KnowledgePointDetail> {
  return request<KnowledgePointDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}/prerequisites`,
    method: 'PUT',
    data: payload,
  })
}

export function updateKnowledgePointStatusApi(
  courseId: string,
  pointId: string,
  payload: UpdateKnowledgePointStatusPayload,
): Promise<KnowledgePointDetail> {
  return request<KnowledgePointDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}/status`,
    method: 'PUT',
    data: payload,
  })
}

export function deleteKnowledgePointApi(
  courseId: string,
  pointId: string,
  version: number,
): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `${basePath(courseId)}/${encodeURIComponent(pointId)}`,
    method: 'DELETE',
    params: { version },
  })
}

export function downloadKnowledgeImportTemplateApi(courseId: string): Promise<Blob> {
  return downloadXlsx(`${basePath(courseId)}/import-template`)
}

export function previewKnowledgeImportApi(
  courseId: string,
  file: File,
): Promise<KnowledgePointImportPreview> {
  const form = new FormData()
  form.append('file', file)
  return request<KnowledgePointImportPreview>({
    url: `${basePath(courseId)}/import-preview`,
    method: 'POST',
    data: form,
    headers: { 'Content-Type': undefined },
    timeout: 60000,
  })
}

export function confirmKnowledgeImportApi(
  courseId: string,
  file: File,
  previewVersion: string,
): Promise<KnowledgePointImportResult> {
  const form = new FormData()
  form.append('file', file)
  form.append('previewVersion', previewVersion)
  return request<KnowledgePointImportResult>({
    url: `${basePath(courseId)}/import`,
    method: 'POST',
    data: form,
    headers: { 'Content-Type': undefined },
    timeout: 60000,
  })
}

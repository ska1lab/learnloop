import type { PageResult } from '@/types/api'
import type {
  MaterialCategory,
  MaterialDetail,
  MaterialListItem,
  MaterialPageQuery,
  MaterialQuota,
  MaterialUpdatePayload,
  MaterialUploadResult,
} from '@/types/material'
import { parseContentDispositionFileName } from '@/utils/materialFiles'
import { fetchProtectedBinary, request } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/materials`
}

export function materialOriginalUrl(
  courseId: string,
  materialId: string,
  versionId: string,
): string {
  return `${basePath(courseId)}/${encodeURIComponent(materialId)}/versions/${encodeURIComponent(
    versionId,
  )}/original`
}

function sanitizeListQuery(query: MaterialPageQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {}
  if (query.view) params.view = query.view
  const keyword = query.keyword?.trim()
  if (keyword) params.keyword = keyword
  if (query.category) params.category = query.category
  if (query.knowledgePointId) params.knowledgePointId = query.knowledgePointId
  if (query.visibility) params.visibility = query.visibility
  if (query.indexStatus) params.indexStatus = query.indexStatus
  if (query.pageNo != null) params.pageNo = query.pageNo
  if (query.pageSize != null) params.pageSize = query.pageSize
  return params
}

export function fetchMaterialsApi(
  courseId: string,
  query: MaterialPageQuery,
  signal?: AbortSignal,
): Promise<PageResult<MaterialListItem>> {
  return request<PageResult<MaterialListItem>>({
    url: basePath(courseId),
    method: 'GET',
    params: sanitizeListQuery(query),
    signal,
  })
}

export function fetchMaterialQuotaApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<MaterialQuota> {
  return request<MaterialQuota>({
    url: `${basePath(courseId)}/quota`,
    method: 'GET',
    signal,
  })
}

export function fetchMaterialDetailApi(
  courseId: string,
  materialId: string,
  signal?: AbortSignal,
): Promise<MaterialDetail> {
  return request<MaterialDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}`,
    method: 'GET',
    signal,
  })
}

export interface UploadMaterialInput {
  file: File
  name: string
  description?: string
  category: MaterialCategory
  knowledgePointIds?: string[]
}

export function uploadMaterialApi(
  courseId: string,
  input: UploadMaterialInput,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<MaterialUploadResult> {
  const form = new FormData()
  form.append('name', input.name)
  if (input.description?.trim()) {
    form.append('description', input.description.trim())
  }
  form.append('category', input.category)
  for (const kpId of input.knowledgePointIds ?? []) {
    form.append('knowledgePointIds', kpId)
  }
  form.append('file', input.file)
  return request<MaterialUploadResult>({
    url: basePath(courseId),
    method: 'POST',
    data: form,
    headers: {
      'Content-Type': undefined,
      'Idempotency-Key': idempotencyKey,
    },
    timeout: 120000,
    signal,
  })
}

export interface ReplaceMaterialInput {
  file: File
  expectedVersion: number
}

export function replaceMaterialApi(
  courseId: string,
  materialId: string,
  input: ReplaceMaterialInput,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<MaterialUploadResult> {
  const form = new FormData()
  form.append('file', input.file)
  return request<MaterialUploadResult>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}/replace`,
    method: 'POST',
    params: { expectedVersion: input.expectedVersion },
    data: form,
    headers: {
      'Content-Type': undefined,
      'Idempotency-Key': idempotencyKey,
    },
    timeout: 120000,
    signal,
  })
}

export function updateMaterialApi(
  courseId: string,
  materialId: string,
  payload: MaterialUpdatePayload,
): Promise<MaterialDetail> {
  return request<MaterialDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}`,
    method: 'PATCH',
    data: payload,
  })
}

export function confirmHiddenContentApi(
  courseId: string,
  materialId: string,
  versionId: string,
): Promise<MaterialDetail> {
  return request<MaterialDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}/versions/${encodeURIComponent(
      versionId,
    )}/confirm-hidden-content`,
    method: 'POST',
    data: {},
  })
}

export function deleteMaterialApi(
  courseId: string,
  materialId: string,
  expectedVersion: number,
): Promise<MaterialDetail> {
  return request<MaterialDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}`,
    method: 'DELETE',
    params: { expectedVersion },
  })
}

export function restoreMaterialApi(courseId: string, materialId: string): Promise<MaterialDetail> {
  return request<MaterialDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(materialId)}/restore`,
    method: 'POST',
    data: {},
  })
}

export function fetchMaterialOriginalApi(
  courseId: string,
  materialId: string,
  versionId: string,
  options: { range?: string; signal?: AbortSignal; timeout?: number } = {},
) {
  return fetchProtectedBinary(materialOriginalUrl(courseId, materialId, versionId), options)
}

export interface MaterialOriginalFile {
  blob: Blob
  fileName: string
}

/**
 * 取回完整原件字节并解析下载文件名（优先 RFC 5987 filename*）。
 * 每次下载都重新调用受保护接口，不复用任何公开地址或缓存。
 */
export async function fetchMaterialOriginalBlobApi(
  courseId: string,
  materialId: string,
  versionId: string,
  fallbackFileName: string,
  signal?: AbortSignal,
): Promise<MaterialOriginalFile> {
  const response = await fetchProtectedBinary(
    materialOriginalUrl(courseId, materialId, versionId),
    {
      signal,
      timeout: 120000,
    },
  )
  const fileName = parseContentDispositionFileName(response.contentDisposition) || fallbackFileName
  return {
    blob: new Blob([response.data], { type: response.contentType || 'application/octet-stream' }),
    fileName,
  }
}

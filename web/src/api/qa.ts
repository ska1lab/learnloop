import type {
  CourseQaQualityQuery,
  CourseQaQualityVO,
  QaCitationDetail,
  QaConversationDetail,
  QaConversationListQuery,
  QaConversationStart,
  QaConversationSummary,
  QaCreateConversationPayload,
  QaExpandDirection,
  QaFeedbackSubmitPayload,
  QaFeedbackVO,
  QaPageResult,
  QaRetrievalTestPayload,
  QaRetrievalTestResult,
  QaTurnVO,
} from '@/types/qa'
import { request, requestRaw } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}`
}

export function listQaConversationsApi(
  courseId: string,
  query: QaConversationListQuery = {},
  signal?: AbortSignal,
): Promise<QaPageResult<QaConversationSummary>> {
  const params: Record<string, string | number> = {}
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  if (query.pageNo) params.pageNo = query.pageNo
  if (query.pageSize) params.pageSize = query.pageSize
  return request<QaPageResult<QaConversationSummary>>({
    url: `${basePath(courseId)}/conversations`,
    method: 'GET',
    params,
    signal,
  })
}

export function createQaConversationApi(
  courseId: string,
  payload: QaCreateConversationPayload,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<QaConversationStart> {
  return request<QaConversationStart>({
    url: `${basePath(courseId)}/conversations`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    data: payload,
    signal,
  })
}

export function fetchQaConversationApi(
  courseId: string,
  conversationId: string,
  signal?: AbortSignal,
): Promise<QaConversationDetail> {
  return request<QaConversationDetail>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'GET',
    signal,
  })
}

export function renameQaConversationApi(
  courseId: string,
  conversationId: string,
  title: string,
): Promise<QaConversationSummary> {
  return request<QaConversationSummary>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'PATCH',
    data: { title },
  })
}

export async function deleteQaConversationApi(
  courseId: string,
  conversationId: string,
): Promise<void> {
  await requestRaw<null>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'DELETE',
  })
}

export function submitQaTurnApi(
  courseId: string,
  conversationId: string,
  question: string,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<QaTurnVO> {
  return request<QaTurnVO>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    data: { question },
    signal,
  })
}

export function fetchQaTurnApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  signal?: AbortSignal,
): Promise<QaTurnVO> {
  return request<QaTurnVO>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}`,
    method: 'GET',
    signal,
  })
}

export function cancelQaTurnApi(
  courseId: string,
  conversationId: string,
  turnId: string,
): Promise<QaTurnVO> {
  return request<QaTurnVO>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/cancel`,
    method: 'POST',
  })
}

export function fetchQaCitationApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  citationId: string,
  expand?: QaExpandDirection,
  signal?: AbortSignal,
): Promise<QaCitationDetail> {
  return request<QaCitationDetail>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/citations/${encodeURIComponent(citationId)}`,
    method: 'GET',
    params: expand ? { expand } : undefined,
    signal,
  })
}

export function runQaRetrievalTestApi(
  courseId: string,
  payload: QaRetrievalTestPayload,
  signal?: AbortSignal,
): Promise<QaRetrievalTestResult> {
  return request<QaRetrievalTestResult>({
    url: `${basePath(courseId)}/retrieval-tests`,
    method: 'POST',
    data: payload,
    signal,
  })
}

export function submitQaFeedbackApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  payload: QaFeedbackSubmitPayload,
): Promise<QaFeedbackVO> {
  return request<QaFeedbackVO>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/feedback`,
    method: 'PUT',
    data: payload,
  })
}

export async function withdrawQaFeedbackApi(
  courseId: string,
  conversationId: string,
  turnId: string,
): Promise<void> {
  await requestRaw<null>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/feedback`,
    method: 'DELETE',
  })
}

export function fetchCourseQaQualityApi(
  courseId: string,
  query: CourseQaQualityQuery = {},
  signal?: AbortSignal,
): Promise<CourseQaQualityVO> {
  const params: Record<string, string> = {}
  if (query.preset) params.preset = query.preset
  if (query.fromDate) params.fromDate = query.fromDate
  if (query.toDate) params.toDate = query.toDate
  return request<CourseQaQualityVO>({
    url: `${basePath(courseId)}/qa-quality`,
    method: 'GET',
    params,
    signal,
  })
}

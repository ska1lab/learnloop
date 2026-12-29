import type { PageResult } from '@/http/types'
import type { MobileMaterialCategory, MobileMaterialFileFormat } from '@/api/materials'
import { http, httpRaw } from '@/http/http'

export type MobileQaScopeType = 'ALL_COURSE' | 'MATERIALS' | 'KNOWLEDGE_POINT'

export type MobileQaExecutionStatus
  = | 'PENDING'
    | 'RETRIEVING'
    | 'GENERATING'
    | 'VALIDATING'
    | 'COMPLETED'
    | 'FAILED'
    | 'CANCELLED'
    | 'TIMED_OUT'

export type MobileQaBusinessResult
  = | 'ANSWERED'
    | 'PARTIALLY_ANSWERED'
    | 'INSUFFICIENT_EVIDENCE'
    | 'NO_AVAILABLE_MATERIAL'
    | 'INDEX_NOT_READY'
    | 'INDEX_REBUILD_REQUIRED'
    | 'EVIDENCE_CHANGED'
    | 'MODEL_UNAVAILABLE'

export type MobileQaProtectionReason = 'RESTRICTED' | 'PURGED'

export type MobileQaExpandDirection = 'PREV' | 'NEXT'

export type MobileQaFeedbackRating = 'HELPFUL' | 'UNHELPFUL'

export type MobileQaFeedbackReason
  = | 'INACCURATE'
    | 'INCOMPLETE'
    | 'CITATION_MISMATCH'
    | 'LOCATION_INACCURATE'
    | 'MISUNDERSTOOD'
    | 'FALSE_REFUSAL'
    | 'OTHER'

export interface MobileQaFeedback {
  rating: MobileQaFeedbackRating
  reasonCode: MobileQaFeedbackReason | null
  comment: string | null
  updatedAt: string | null
  version: number
}

export interface MobileQaFeedbackPayload {
  rating: MobileQaFeedbackRating
  reasonCode?: MobileQaFeedbackReason | null
  comment?: string | null
}

export const MOBILE_QA_FEEDBACK_REASONS: Array<{ value: MobileQaFeedbackReason, label: string }> = [
  { value: 'INACCURATE', label: '回答不准确' },
  { value: 'INCOMPLETE', label: '回答不完整' },
  { value: 'CITATION_MISMATCH', label: '引用与答案不符' },
  { value: 'LOCATION_INACCURATE', label: '引用位置不准确' },
  { value: 'MISUNDERSTOOD', label: '没有理解问题' },
  { value: 'FALSE_REFUSAL', label: '本应可以回答却拒答' },
  { value: 'OTHER', label: '其他' },
]

export interface MobileQaScope {
  type: MobileQaScopeType
  materialIds?: string[]
  knowledgePointId?: string
}

export interface MobileQaCitation {
  id?: string | null
  number: number
  masked?: boolean
  materialId?: string | null
  materialName?: string | null
  versionId?: string | null
  versionNo?: number | null
  displayLocation?: string | null
  location?: unknown
  snippet?: string | null
}

export interface MobileQaChunkExcerpt {
  chunkIndex: number
  unitIndex: number
  displayLocation: string
  location?: unknown
  snippet: string
}

export interface MobileQaCitationDetail {
  id: string
  number: number
  materialId: string
  materialName: string
  versionId: string
  versionNo: number
  displayLocation: string
  location?: unknown
  snippet: string
  currentVersion: boolean
  oldVersion: boolean
  expand: MobileQaExpandDirection | null
  previous: MobileQaChunkExcerpt | null
  next: MobileQaChunkExcerpt | null
}

export interface MobileQaTurn {
  id: string
  conversationId: string
  courseId: string
  question: string
  executionStatus: MobileQaExecutionStatus
  businessResult: MobileQaBusinessResult | null
  answerText: string | null
  protectedContent: boolean
  protectionReason: MobileQaProtectionReason | null
  protectionMessage: string | null
  failureCode: string | null
  acceptedAt: string | null
  startedAt: string | null
  completedAt: string | null
  citations: MobileQaCitation[]
  feedback?: MobileQaFeedback | null
}

export interface MobileQaConversationSummary {
  id: string
  title: string
  scopeType: MobileQaScopeType
  scopeKnowledgePointId: string | null
  materialIds: string[]
  turnCount: number
  lastTurnAt: string | null
  createTime: string | null
  updateTime: string | null
}

export interface MobileQaConversationDetail {
  conversation: MobileQaConversationSummary
  turns: MobileQaTurn[]
}

export interface MobileQaConversationStart {
  conversation: MobileQaConversationSummary
  turn: MobileQaTurn
}

export interface MobileQaConversationListQuery {
  keyword?: string
  pageNo?: number
  pageSize?: number
}

export interface MobileQaMaterialOption {
  id: string
  name: string
  description: string | null
  category: MobileMaterialCategory | string
  currentVersionId: string
  versionNo: number
  originalFileName: string
  fileFormat: MobileMaterialFileFormat | string
  sizeBytes: number
  updateTime: string | null
}

function basePath(courseId: string): string {
  return `/api/mobile/courses/${encodeURIComponent(courseId)}`
}

export function listMobileQaConversationsApi(
  courseId: string,
  query: MobileQaConversationListQuery = {},
): Promise<PageResult<MobileQaConversationSummary>> {
  const params: Record<string, string | number> = {}
  if (query.keyword?.trim())
    params.keyword = query.keyword.trim()
  if (query.pageNo)
    params.pageNo = query.pageNo
  if (query.pageSize)
    params.pageSize = query.pageSize
  return http<PageResult<MobileQaConversationSummary>>({
    url: `${basePath(courseId)}/conversations`,
    method: 'GET',
    query: params,
    hideErrorToast: true,
  })
}

export function createMobileQaConversationApi(
  courseId: string,
  payload: { question: string, scope?: MobileQaScope },
  idempotencyKey: string,
): Promise<MobileQaConversationStart> {
  return http<MobileQaConversationStart>({
    url: `${basePath(courseId)}/conversations`,
    method: 'POST',
    header: { 'Idempotency-Key': idempotencyKey },
    data: payload,
    hideErrorToast: true,
  })
}

export function fetchMobileQaConversationApi(
  courseId: string,
  conversationId: string,
): Promise<MobileQaConversationDetail> {
  return http<MobileQaConversationDetail>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export function renameMobileQaConversationApi(
  courseId: string,
  conversationId: string,
  title: string,
): Promise<MobileQaConversationSummary> {
  return http<MobileQaConversationSummary>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'PATCH',
    data: { title },
    hideErrorToast: true,
  })
}

export async function deleteMobileQaConversationApi(
  courseId: string,
  conversationId: string,
): Promise<void> {
  await httpRaw<null>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}`,
    method: 'DELETE',
    hideErrorToast: true,
  })
}

export function submitMobileQaTurnApi(
  courseId: string,
  conversationId: string,
  question: string,
  idempotencyKey: string,
): Promise<MobileQaTurn> {
  return http<MobileQaTurn>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns`,
    method: 'POST',
    header: { 'Idempotency-Key': idempotencyKey },
    data: { question },
    hideErrorToast: true,
  })
}

export function fetchMobileQaTurnApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  cancelSignal?: AbortSignal,
): Promise<MobileQaTurn> {
  return http<MobileQaTurn>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}`,
    method: 'GET',
    cancelSignal,
    hideErrorToast: true,
  })
}

export function cancelMobileQaTurnApi(
  courseId: string,
  conversationId: string,
  turnId: string,
): Promise<MobileQaTurn> {
  return http<MobileQaTurn>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/cancel`,
    method: 'POST',
    hideErrorToast: true,
  })
}

export function fetchMobileQaCitationApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  citationId: string,
  expand?: MobileQaExpandDirection,
): Promise<MobileQaCitationDetail> {
  return http<MobileQaCitationDetail>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/citations/${encodeURIComponent(citationId)}`,
    method: 'GET',
    query: expand ? { expand } : undefined,
    hideErrorToast: true,
  })
}

export function submitMobileQaFeedbackApi(
  courseId: string,
  conversationId: string,
  turnId: string,
  payload: MobileQaFeedbackPayload,
): Promise<MobileQaFeedback> {
  return http<MobileQaFeedback>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/feedback`,
    method: 'PUT',
    data: payload,
    hideErrorToast: true,
  })
}

export async function withdrawMobileQaFeedbackApi(
  courseId: string,
  conversationId: string,
  turnId: string,
): Promise<void> {
  await httpRaw<null>({
    url: `${basePath(courseId)}/conversations/${encodeURIComponent(conversationId)}/turns/${encodeURIComponent(turnId)}/feedback`,
    method: 'DELETE',
    hideErrorToast: true,
  })
}

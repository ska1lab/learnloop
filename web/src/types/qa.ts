/** 课程问答契约（对齐 M3-E07 /api/web/courses/{courseId}/conversations 等接口）。 */
export type QaScopeType = 'ALL_COURSE' | 'MATERIALS' | 'KNOWLEDGE_POINT'

export type QaExecutionStatus =
  | 'PENDING'
  | 'RETRIEVING'
  | 'GENERATING'
  | 'VALIDATING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'
  | 'TIMED_OUT'

export type QaBusinessResult =
  | 'ANSWERED'
  | 'PARTIALLY_ANSWERED'
  | 'INSUFFICIENT_EVIDENCE'
  | 'NO_AVAILABLE_MATERIAL'
  | 'INDEX_NOT_READY'
  | 'INDEX_REBUILD_REQUIRED'
  | 'EVIDENCE_CHANGED'
  | 'MODEL_UNAVAILABLE'

export type QaProtectionReason = 'RESTRICTED' | 'PURGED'

export type QaExpandDirection = 'PREV' | 'NEXT'

export type QaFeedbackRating = 'HELPFUL' | 'UNHELPFUL'

export type QaFeedbackReason =
  | 'INACCURATE'
  | 'INCOMPLETE'
  | 'CITATION_MISMATCH'
  | 'LOCATION_INACCURATE'
  | 'MISUNDERSTOOD'
  | 'FALSE_REFUSAL'
  | 'OTHER'

export interface QaFeedbackVO {
  rating: QaFeedbackRating
  reasonCode: QaFeedbackReason | null
  comment: string | null
  updatedAt: string | null
  version: number
}

export interface QaFeedbackSubmitPayload {
  rating: QaFeedbackRating
  reasonCode?: QaFeedbackReason | null
  comment?: string | null
}

export const QA_FEEDBACK_REASONS: Array<{ value: QaFeedbackReason; label: string }> = [
  { value: 'INACCURATE', label: '回答不准确' },
  { value: 'INCOMPLETE', label: '回答不完整' },
  { value: 'CITATION_MISMATCH', label: '引用与答案不符' },
  { value: 'LOCATION_INACCURATE', label: '引用位置不准确' },
  { value: 'MISUNDERSTOOD', label: '没有理解问题' },
  { value: 'FALSE_REFUSAL', label: '本应可以回答却拒答' },
  { value: 'OTHER', label: '其他' },
]

export type CourseQaQualityPreset = 'LAST_7_DAYS' | 'LAST_30_DAYS' | 'SEMESTER' | 'CUSTOM'

export interface CourseQaQualityQuery {
  preset?: CourseQaQualityPreset
  fromDate?: string
  toDate?: string
}

export interface QaUnhelpfulReasonCount {
  reasonCode: QaFeedbackReason
  label: string
  count: number
}

export interface CourseQaQualityVO {
  preset: CourseQaQualityPreset
  fromDate: string
  toDate: string
  privacyThreshold: number
  participatingStudentCount: number
  effectiveTurnCount: number
  qaBreakdownVisible: boolean
  qaPrivacySuppressed: boolean
  answeredCount: number | null
  partiallyAnsweredCount: number | null
  refusalCount: number | null
  answeredRate: number | null
  partiallyAnsweredRate: number | null
  refusalRate: number | null
  feedbackStudentCount: number
  feedbackCount: number
  feedbackBreakdownVisible: boolean
  feedbackPrivacySuppressed: boolean
  helpfulCount: number | null
  unhelpfulCount: number | null
  helpfulRate: number | null
  feedbackParticipationRate: number | null
  unhelpfulReasons: QaUnhelpfulReasonCount[] | null
}

export interface QaScope {
  type: QaScopeType
  materialIds?: string[]
  knowledgePointId?: string
}

export interface QaCitationVO {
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

export interface QaChunkExcerpt {
  chunkIndex: number
  unitIndex: number
  displayLocation: string
  location?: unknown
  snippet: string
}

export interface QaCitationDetail {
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
  expand: QaExpandDirection | null
  previous: QaChunkExcerpt | null
  next: QaChunkExcerpt | null
}

export interface QaTurnVO {
  id: string
  conversationId: string
  courseId: string
  question: string
  executionStatus: QaExecutionStatus
  businessResult: QaBusinessResult | null
  answerText: string | null
  protectedContent: boolean
  protectionReason: QaProtectionReason | null
  protectionMessage: string | null
  failureCode: string | null
  acceptedAt: string | null
  startedAt: string | null
  completedAt: string | null
  citations: QaCitationVO[]
  feedback?: QaFeedbackVO | null
}

export interface QaConversationSummary {
  id: string
  title: string
  scopeType: QaScopeType
  scopeKnowledgePointId: string | null
  materialIds: string[]
  turnCount: number
  lastTurnAt: string | null
  createTime: string | null
  updateTime: string | null
}

export interface QaConversationDetail {
  conversation: QaConversationSummary
  turns: QaTurnVO[]
}

export interface QaConversationStart {
  conversation: QaConversationSummary
  turn: QaTurnVO
}

export interface QaConversationListQuery {
  keyword?: string
  pageNo?: number
  pageSize?: number
}

export interface QaCreateConversationPayload {
  question: string
  scope?: QaScope
}

export interface QaPageResult<T> {
  list: T[]
  total: number
}

export interface QaRetrievalTestPayload {
  question: string
  scope?: QaScope
}

export interface QaRetrievalCandidate {
  rank: number
  materialId: string
  materialName: string
  versionId: string
  versionNo: number
  chunkIndex: number
  unitIndex: number
  displayLocation: string
  location?: unknown
  content: string
  score: number
  threshold: number
  aboveThreshold: boolean
  selected: boolean
  selectionReason: string
}

export interface QaRetrievalTestResult {
  question: string
  retrievalText: string
  scopeType: QaScopeType
  materialIds: string[]
  knowledgePointId: string | null
  threshold: number
  topSimilarity: number | null
  durationMs: number | null
  status: string
  refusalReason: string | null
  generationSkipped: boolean
  candidates: QaRetrievalCandidate[]
}

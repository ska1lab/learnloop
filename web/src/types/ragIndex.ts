/**
 * 课程索引管理契约（对齐后端 /api/web/courses/{courseId}/rag-index，M3-E06）。
 * 所有 ID 以字符串传输，时间字段为 UTC ISO-8601 或空。
 */
export type RagIndexCourseState = 'READY' | 'REBUILD_REQUIRED'

export type RagRebuildTargetState = 'PENDING' | 'READY' | 'FAILED' | 'EXCLUDED'

export interface RagRebuildTarget {
  id: string
  materialId: string
  versionId: string
  state: RagRebuildTargetState
  failureCode: string | null
  failureReason: string | null
  excludedAt: string | null
  createTime: string | null
  updateTime: string | null
}

export interface RagIndexVersionProgress {
  materialId: string
  materialName: string
  visibility: string
  versionId: string
  versionNo: number
  versionState: string
  indexStatus: string
  hiddenContentStatus: string
  hiddenConfirmed: boolean
  jobId: string | null
  jobKind: string | null
  jobStatus: string | null
  stage: string | null
  totalChunks: number
  completedChunks: number
  retryCount: number
  maxRetries: number
  failureCode: string | null
  failureReason: string | null
  activeJob: boolean
  nextAttemptAt: string | null
  jobCreatedAt: string | null
  jobStartedAt: string | null
  jobUpdatedAt: string | null
  jobFinishedAt: string | null
}

export interface RagIndexTargetCounts {
  total: number
  pending: number
  ready: number
  failed: number
  excluded: number
}

export interface RagIndexOverview {
  state: RagIndexCourseState
  requiredSpaceId: string | null
  requiredAt: string | null
  resumedAt: string | null
  targetCounts: RagIndexTargetCounts
  targets: RagRebuildTarget[]
  versions: RagIndexVersionProgress[]
}

export interface RagIndexPreviewLocation {
  pageNumber: number | null
  slideNumber: number | null
  slideTitle: string | null
  headingPath: string[]
  paragraphStart: number | null
  paragraphEnd: number | null
  tableNumber: number | null
  rowStart: number | null
  rowEnd: number | null
  lineStart: number | null
  lineEnd: number | null
}

export interface RagIndexPreviewBlock {
  type: string
  text: string | null
  rows: string[][] | null
  language: string | null
  lineStart: number | null
  lineEnd: number | null
}

export interface RagIndexPreviewUnit {
  unitIndex: number
  kind: string
  displayLocation: string
  location: RagIndexPreviewLocation
  blocks: RagIndexPreviewBlock[]
}

export interface RagIndexPreviewCoverage {
  totalPages: number | null
  pagesWithText: number | null
  emptyPages: number[]
}

export interface RagIndexPreviewWarning {
  code: string
  message: string | null
}

export interface RagIndexPreview {
  versionId: string
  format: string
  units: RagIndexPreviewUnit[]
  coverage: RagIndexPreviewCoverage
  warnings: RagIndexPreviewWarning[]
}

export type RagRebuildScope = 'COURSE' | 'MATERIAL'

export interface RagRebuildIndexPayload {
  scope: RagRebuildScope
  materialId?: string
}

export interface RagRebuildResult {
  scope: RagRebuildScope
  state: RagIndexCourseState
  jobIds: string[]
}

export interface RagIndexJobAction {
  jobId: string
  status: string
  versionId: string
}

export interface RagIndexExcludeResult {
  targetId: string
  targetState: RagRebuildTargetState
  courseState: RagIndexCourseState
}

export interface RagIndexRestoreResult {
  materialId: string
  versionId: string
}

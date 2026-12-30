import type { CourseTaskDetail } from '@/types/courseTask'

export const AGENT_DRAFT_INVALIDATED_CODE = 400402
export const AGENT_DRAFT_STATE_CONFLICT_CODE = 400403
export const AGENT_DRAFT_EXPIRED_CODE = 400404
export const AGENT_DRAFT_ALREADY_DECIDED_CODE = 400405
export const AGENT_DISABLED_CODE = 400407

export interface AgentEvidence {
  rank: number
  materialId: string
  materialName: string
  versionId: string
  versionNo: number
  chunkId: string
  displayLocation: string
  location: Record<string, unknown> | null
  snippet: string
  cited: boolean
}

export interface AgentDraft {
  id: string
  courseId: string
  scene: string
  status: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'INVALIDATED'
  pointId?: string | null
  pointName?: string | null
  pointFullPath?: string | null
  requirement?: string | null
  originalTitle?: string | null
  originalInstructions?: string | null
  finalTitle?: string | null
  finalInstructions?: string | null
  modified: boolean
  evidence: AgentEvidence[]
  expiresAt: string
  createTime: string
  decidedAt: string | null
  invalidatedReason: string | null
  taskId?: string | null
  targetTaskId?: string | null
  targetTaskVersion?: number | null
  studentId?: string | null
  submissionId?: string | null
  originalFeedback?: string | null
  finalFeedback?: string | null
  evaluationId?: string | null
  audience: string
  impact: string
}

export interface AgentDraftDecision {
  draftId: string
  status: 'ACCEPTED' | 'REJECTED'
  modified: boolean
  taskId: string | null
  decidedAt: string | null
  task: CourseTaskDetail | null
}

export interface AgentFeedbackDecision {
  draftId: string
  status: 'ACCEPTED' | 'REJECTED'
  modified: boolean
  decidedAt: string | null
  evaluationId: string | null
  submissionId?: string | null
  evaluation: import('@/types/courseTask').CourseTaskEvaluation | null
}

export const COURSE_AGENT_SETTING_PERMISSION = 'course:agent:setting:manage'
export const CLASS_SUMMARY_GENERATE_PERMISSION = 'course:agent:summary:generate'

export interface CourseAgentSetting {
  enabled: boolean
  platformAllowed: boolean
  canManage: boolean
  version: number
  updatedAt: string | null
}

export interface ClassSummaryDraft {
  id: string
  courseId: string
  scene: string
  status: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'INVALIDATED'
  originalSummary: string
  finalSummary: string | null
  modified: boolean
  asOf: string | null
  metricVersion: string | null
  source: string | null
  basis: Record<string, unknown> | null
  expiresAt: string
  createTime: string
  decidedAt: string | null
  invalidatedReason: string | null
  audience: string
  impact: string
}

export interface ClassSummaryLatest {
  draftId: string
  summary: string
  modified: boolean
  decidedAt: string | null
  asOf: string | null
  metricVersion: string | null
  source: string | null
}

export interface ClassSummaryState {
  latest: ClassSummaryLatest | null
  pendingDraft: ClassSummaryDraft | null
}

export interface ClassSummaryDecision {
  draftId: string
  status: 'ACCEPTED' | 'REJECTED'
  modified: boolean
  decidedAt: string | null
  summary: string | null
}

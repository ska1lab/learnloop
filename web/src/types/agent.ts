import type { CourseTaskDetail } from '@/types/courseTask'

export const AGENT_DRAFT_INVALIDATED_CODE = 400402
export const AGENT_DRAFT_STATE_CONFLICT_CODE = 400403
export const AGENT_DRAFT_EXPIRED_CODE = 400404
export const AGENT_DRAFT_ALREADY_DECIDED_CODE = 400405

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

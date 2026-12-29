import type { CourseTaskDetail } from '@/types/courseTask'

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
  pointId: string
  pointName: string | null
  pointFullPath: string | null
  requirement: string
  originalTitle: string
  originalInstructions: string
  finalTitle: string | null
  finalInstructions: string | null
  modified: boolean
  evidence: AgentEvidence[]
  expiresAt: string
  createTime: string
  decidedAt: string | null
  invalidatedReason: string | null
  taskId: string | null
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

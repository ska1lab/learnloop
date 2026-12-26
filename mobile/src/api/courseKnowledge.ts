import type { MobileTaskSummary } from './courseTasks'
import { http } from '@/http/http'

export type MobileKnowledgeNodeType = 'CHAPTER' | 'POINT'

export type MobileKnowledgeDifficulty = 'BASIC' | 'INTERMEDIATE' | 'CHALLENGE'

export interface MobileKnowledgeTreeNode {
  id: string
  parentId: string | null
  nodeType: MobileKnowledgeNodeType
  name: string
  fullPath: string
  depth: number
  sortOrder: number
  difficulty: MobileKnowledgeDifficulty | null
  estimatedMinutes: number | null
  isKeyPoint: boolean
  prerequisiteCount: number
  matched: boolean
  children: MobileKnowledgeTreeNode[]
}

export interface MobileKnowledgeTree {
  courseId: string
  courseStatus: 'ONGOING' | 'ARCHIVED'
  readOnly: boolean
  chapterCount: number
  pointCount: number
  matchedCount: number
  nodes: MobileKnowledgeTreeNode[]
}

export interface MobileKnowledgePointRef {
  id: string
  name: string
  fullPath: string
}

export interface MobileKnowledgePointDetail {
  id: string
  courseId: string
  parentId: string | null
  nodeType: MobileKnowledgeNodeType
  name: string
  fullPath: string
  depth: number
  description: string | null
  learningObjective: string | null
  difficulty: MobileKnowledgeDifficulty | null
  estimatedMinutes: number | null
  isKeyPoint: boolean
  courseStatus: 'ONGOING' | 'ARCHIVED'
  readOnly: boolean
  prerequisites: MobileKnowledgePointRef[]
  dependents: MobileKnowledgePointRef[]
  linkedTasks: MobileTaskSummary[]
}

const DIFFICULTY_LABELS: Record<MobileKnowledgeDifficulty, string> = {
  BASIC: '基础',
  INTERMEDIATE: '进阶',
  CHALLENGE: '挑战',
}

export function formatMobileKnowledgeDifficulty(difficulty?: MobileKnowledgeDifficulty | null): string {
  if (!difficulty)
    return ''
  return DIFFICULTY_LABELS[difficulty] ?? difficulty
}

export function fetchMobileKnowledgeTreeApi(
  courseId: string,
  keyword?: string,
): Promise<MobileKnowledgeTree> {
  const query: Record<string, string> = {}
  const trimmed = keyword?.trim()
  if (trimmed) {
    query.keyword = trimmed
  }
  return http<MobileKnowledgeTree>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/knowledge-points`,
    method: 'GET',
    query,
    hideErrorToast: true,
  })
}

export function fetchMobileKnowledgeDetailApi(
  courseId: string,
  pointId: string,
): Promise<MobileKnowledgePointDetail> {
  return http<MobileKnowledgePointDetail>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/knowledge-points/${encodeURIComponent(pointId)}`,
    method: 'GET',
    hideErrorToast: true,
  })
}

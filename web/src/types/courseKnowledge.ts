export type KnowledgeNodeType = 'CHAPTER' | 'POINT'

export type KnowledgeDifficulty = 'BASIC' | 'INTERMEDIATE' | 'CHALLENGE'

export type KnowledgePointStatus = 'ACTIVE' | 'ARCHIVED'

export interface KnowledgePointRef {
  id: string
  name: string
  fullPath: string
  status: KnowledgePointStatus
}

export interface KnowledgeTreeNode {
  id: string
  parentId: string | null
  nodeType: KnowledgeNodeType
  name: string
  fullPath: string
  depth: number
  sortOrder: number
  status: KnowledgePointStatus
  difficulty: KnowledgeDifficulty | null
  estimatedMinutes: number | null
  isKeyPoint: boolean
  prerequisiteCount: number
  version: number
  matched: boolean
  children: KnowledgeTreeNode[]
}

export interface KnowledgeTree {
  courseId: string
  courseStatus: string
  writable: boolean
  totalCount: number
  chapterCount: number
  pointCount: number
  archivedCount: number
  matchedCount: number
  nodes: KnowledgeTreeNode[]
}

export interface KnowledgePointAllowedActions {
  edit: boolean
  move: boolean
  editPrerequisites: boolean
  archive: boolean
  restore: boolean
  delete: boolean
}

export interface KnowledgeLinkedTaskSummary {
  id: string
  title: string
  status: 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN'
  requirement: 'REQUIRED' | 'OPTIONAL'
}

export interface KnowledgePointDetail {
  id: string
  courseId: string
  parentId: string | null
  nodeType: KnowledgeNodeType
  name: string
  fullPath: string
  depth: number
  description: string | null
  learningObjective: string | null
  difficulty: KnowledgeDifficulty | null
  estimatedMinutes: number | null
  isKeyPoint: boolean
  sortOrder: number
  status: KnowledgePointStatus
  version: number
  createTime: string
  updateTime: string
  prerequisites: KnowledgePointRef[]
  dependents: KnowledgePointRef[]
  linkedTasks: KnowledgeLinkedTaskSummary[]
  capabilities: {
    tasksReady: boolean
  }
  allowedActions: KnowledgePointAllowedActions
  deleteBlockedReason: string | null
}

export interface CreateKnowledgePointPayload {
  nodeType: KnowledgeNodeType
  parentId?: string | null
  name: string
  description?: string | null
  learningObjective?: string | null
  difficulty?: KnowledgeDifficulty | null
  estimatedMinutes?: number | null
  isKeyPoint?: boolean
}

export interface UpdateKnowledgePointPayload {
  version: number
  name?: string
  description?: string | null
  learningObjective?: string | null
  difficulty?: KnowledgeDifficulty | null
  estimatedMinutes?: number | null
  isKeyPoint?: boolean
}

export interface MoveKnowledgePointPayload {
  version: number
  targetParentId: string | null
  targetIndex: number
}

export interface UpdatePrerequisitesPayload {
  version: number
  pointIds: string[]
}

export interface UpdateKnowledgePointStatusPayload {
  version: number
  status: KnowledgePointStatus
}

export const KNOWLEDGE_POINT_DUPLICATE_NAME_CODE = 200301
export const KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE = 200302
export const KNOWLEDGE_POINT_REFERENCED_CODE = 200303
export const COURSE_IMPORT_LIMIT_EXCEEDED_CODE = 200801
export const COURSE_IMPORT_TEMPLATE_INVALID_CODE = 200802
export const COURSE_IMPORT_PREVIEW_CHANGED_CODE = 200803

export const KNOWLEDGE_IMPORT_MAX_BYTES = 5 * 1024 * 1024
export const KNOWLEDGE_IMPORT_MAX_ROWS = 500

export type KnowledgeImportPreviewAction = 'EXISTING' | 'CREATE' | 'SKIP'

export interface KnowledgeImportRowIssue {
  rowNumber: number
  field: string
  reasonCode: string
  message: string
}

export interface KnowledgeImportSkippedRow {
  rowNumber: number
  fullPath: string
  reasonCode: string
  message: string
}

export interface KnowledgeImportPreviewNode {
  nodeType: KnowledgeNodeType
  name: string
  fullPath: string
  depth: number
  action: KnowledgeImportPreviewAction
  existingId: string | null
  existingStatus: KnowledgePointStatus | null
  difficulty: KnowledgeDifficulty | null
  estimatedMinutes: number | null
  isKeyPoint: boolean
  children: KnowledgeImportPreviewNode[]
}

export interface KnowledgePointImportPreview {
  courseId: string
  totalRows: number
  newChapterCount: number
  newPointCount: number
  skipCount: number
  errorCount: number
  canCommit: boolean
  previewVersion: string
  catalogVersion: string
  errors: KnowledgeImportRowIssue[]
  skippedRows: KnowledgeImportSkippedRow[]
  previewTree: KnowledgeImportPreviewNode[]
}

export interface KnowledgePointImportResult {
  operationId: string
  totalRows: number
  createdChapterCount: number
  createdPointCount: number
  skippedCount: number
  failedCount: number
}

export const KNOWLEDGE_DIFFICULTY_OPTIONS: Array<{
  value: KnowledgeDifficulty
  label: string
}> = [
  { value: 'BASIC', label: '基础' },
  { value: 'INTERMEDIATE', label: '进阶' },
  { value: 'CHALLENGE', label: '挑战' },
]

const DIFFICULTY_LABELS: Record<KnowledgeDifficulty, string> = {
  BASIC: '基础',
  INTERMEDIATE: '进阶',
  CHALLENGE: '挑战',
}

export function formatKnowledgeDifficulty(
  difficulty: KnowledgeDifficulty | null | undefined,
): string {
  if (!difficulty) return '未填写'
  return DIFFICULTY_LABELS[difficulty] ?? difficulty
}

export function formatKnowledgeNodeType(nodeType: KnowledgeNodeType): string {
  return nodeType === 'CHAPTER' ? '章节' : '知识点'
}

export function formatKnowledgeStatus(status: KnowledgePointStatus): string {
  return status === 'ARCHIVED' ? '已停用' : '正常使用'
}

export function flattenKnowledgeTree(nodes: KnowledgeTreeNode[]): KnowledgeTreeNode[] {
  const result: KnowledgeTreeNode[] = []
  function walk(list: KnowledgeTreeNode[]) {
    for (const node of list) {
      result.push(node)
      if (node.children?.length) {
        walk(node.children)
      }
    }
  }
  walk(nodes)
  return result
}

export function collectDescendantIds(node: KnowledgeTreeNode): Set<string> {
  const ids = new Set<string>()
  function walk(cur: KnowledgeTreeNode) {
    for (const child of cur.children ?? []) {
      ids.add(child.id)
      walk(child)
    }
  }
  walk(node)
  return ids
}

export function computeSubtreeDepthStats(node: KnowledgeTreeNode): {
  maxRelativeNodeDepth: number
  maxRelativeChapterDepth: number
} {
  let maxRelativeNodeDepth = 0
  let maxRelativeChapterDepth = -1

  function walk(cur: KnowledgeTreeNode, relDepth: number) {
    if (relDepth > maxRelativeNodeDepth) {
      maxRelativeNodeDepth = relDepth
    }
    if (cur.nodeType === 'CHAPTER' && relDepth > maxRelativeChapterDepth) {
      maxRelativeChapterDepth = relDepth
    }
    for (const child of cur.children ?? []) {
      walk(child, relDepth + 1)
    }
  }

  walk(node, 0)
  return { maxRelativeNodeDepth, maxRelativeChapterDepth }
}

/**
 * 判断 movingNode 能否合法移动到 targetParentId 下（与后端 KnowledgePointTreeRules 一致）。
 */
export function canMoveNodeToParent(
  movingNode: KnowledgeTreeNode,
  targetParent: KnowledgeTreeNode | null,
): boolean {
  if (targetParent) {
    if (targetParent.id === movingNode.id) return false
    if (targetParent.nodeType !== 'CHAPTER') return false
    const descendants = collectDescendantIds(movingNode)
    if (descendants.has(targetParent.id)) return false
  }
  const targetDepth = targetParent ? targetParent.depth + 1 : 1
  const { maxRelativeNodeDepth, maxRelativeChapterDepth } = computeSubtreeDepthStats(movingNode)
  if (targetDepth + maxRelativeNodeDepth > 3) return false
  if (maxRelativeChapterDepth >= 0 && targetDepth + maxRelativeChapterDepth > 2) return false
  return true
}

export function collectValidMoveParentChapters(
  movingNode: KnowledgeTreeNode,
  allNodesFlat: KnowledgeTreeNode[],
): KnowledgeTreeNode[] {
  return allNodesFlat.filter(
    (candidate) => candidate.nodeType === 'CHAPTER' && canMoveNodeToParent(movingNode, candidate),
  )
}

import type { CourseTerm } from '@/types/course'

export type CourseTaskType = 'PREVIEW' | 'STUDY' | 'REVIEW' | 'PRACTICE' | 'OTHER'

export type CourseTaskPriority = 'NORMAL' | 'IMPORTANT' | 'URGENT'

export type CourseTaskRequirement = 'REQUIRED' | 'OPTIONAL'

export type CourseTaskStatus = 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN'

export interface CourseTaskKnowledgeRef {
  id: string
  name: string
  fullPath: string
  status: 'ACTIVE' | 'ARCHIVED'
}

export interface CourseTaskActor {
  userId: string
  username: string
  realName: string
}

export interface CourseTaskAllowedActions {
  edit: boolean
  publish: boolean
  delete: boolean
}

export interface CourseTaskEvent {
  id: string
  eventType: 'PUBLISHED' | 'UPDATED' | 'DUE_EXTENDED' | 'WITHDRAWN'
  taskVersion: number
  actor: CourseTaskActor | null
  reason: string | null
  occurredAt: string
}

export interface CourseTaskListItem {
  id: string
  courseId: string
  title: string | null
  taskType: CourseTaskType | null
  priority: CourseTaskPriority
  requirement: CourseTaskRequirement
  dueAt: string | null
  status: CourseTaskStatus
  source: string
  version: number
  knowledgePointCount: number
  assignedCount: number
  hasArchivedKnowledgePoint: boolean
  createdBy: CourseTaskActor | null
  updatedBy: CourseTaskActor | null
  publishedBy: CourseTaskActor | null
  publishedAt: string | null
  createTime: string
  updateTime: string
  knowledgePoints: CourseTaskKnowledgeRef[]
  allowedActions: CourseTaskAllowedActions
}

export interface CourseTaskDetail extends CourseTaskListItem {
  instructions: string | null
  learningObjective: string | null
  estimatedMinutes: number | null
  withdrawnAt: string | null
  events: CourseTaskEvent[]
}

export interface CourseTaskPublishPreviewBlocker {
  code: string
  message: string
}

export interface CourseTaskPublishPreview {
  taskId: string
  courseId: string
  courseName: string
  className: string
  academicYear: number
  term: CourseTerm
  courseStatus: string
  taskStatus: CourseTaskStatus
  version: number
  title: string | null
  taskType: CourseTaskType | null
  instructions: string | null
  learningObjective: string | null
  estimatedMinutes: number | null
  priority: CourseTaskPriority
  requirement: CourseTaskRequirement
  dueAt: string | null
  eligibleStudentCount: number
  knowledgePoints: CourseTaskKnowledgeRef[]
  archivedKnowledgePoints: CourseTaskKnowledgeRef[]
  canPublish: boolean
  blockingReasons: CourseTaskPublishPreviewBlocker[]
}

export interface CourseTaskListQuery {
  pageNo?: number
  pageSize?: number
  status?: CourseTaskStatus | ''
  taskType?: CourseTaskType | ''
  requirement?: CourseTaskRequirement | ''
  keyword?: string
  pointId?: string
  dueFrom?: string
  dueTo?: string
}

export interface CreateCourseTaskPayload {
  title?: string | null
  taskType?: CourseTaskType | null
  instructions?: string | null
  learningObjective?: string | null
  estimatedMinutes?: number | null
  priority?: CourseTaskPriority
  requirement?: CourseTaskRequirement
  dueAt?: string | null
  pointIds?: string[]
}

export interface UpdateCourseTaskPayload {
  version: number
  title?: string | null
  taskType?: CourseTaskType | null
  instructions?: string | null
  learningObjective?: string | null
  estimatedMinutes?: number | null
  priority?: CourseTaskPriority
  requirement?: CourseTaskRequirement
  dueAt?: string | null
  pointIds?: string[]
}

export const COURSE_TASK_PUBLISH_NOT_READY_CODE = 200401
export const COURSE_TASK_WITHDRAWN_CODE = 200402
export const COURSE_TASK_UPDATE_NOT_ALLOWED_CODE = 200403

export const COURSE_TASK_TYPE_OPTIONS: Array<{ value: CourseTaskType; label: string }> = [
  { value: 'PREVIEW', label: '预习' },
  { value: 'STUDY', label: '学习' },
  { value: 'REVIEW', label: '复习' },
  { value: 'PRACTICE', label: '练习' },
  { value: 'OTHER', label: '其他' },
]

export const COURSE_TASK_PRIORITY_OPTIONS: Array<{ value: CourseTaskPriority; label: string }> = [
  { value: 'NORMAL', label: '普通' },
  { value: 'IMPORTANT', label: '重要' },
  { value: 'URGENT', label: '紧急' },
]

export const COURSE_TASK_REQUIREMENT_OPTIONS: Array<{
  value: CourseTaskRequirement
  label: string
}> = [
  { value: 'REQUIRED', label: '必做' },
  { value: 'OPTIONAL', label: '选做' },
]

const TASK_TYPE_LABELS: Record<CourseTaskType, string> = {
  PREVIEW: '预习',
  STUDY: '学习',
  REVIEW: '复习',
  PRACTICE: '练习',
  OTHER: '其他',
}

const PRIORITY_LABELS: Record<CourseTaskPriority, string> = {
  NORMAL: '普通',
  IMPORTANT: '重要',
  URGENT: '紧急',
}

const STATUS_LABELS: Record<CourseTaskStatus, string> = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  WITHDRAWN: '已撤回',
}

export function formatTaskType(taskType: CourseTaskType | null | undefined): string {
  if (!taskType) return '未选择'
  return TASK_TYPE_LABELS[taskType] ?? taskType
}

export function formatTaskPriority(priority: CourseTaskPriority | null | undefined): string {
  if (!priority) return '普通'
  return PRIORITY_LABELS[priority] ?? priority
}

export function formatTaskRequirement(req: CourseTaskRequirement | null | undefined): string {
  return req === 'OPTIONAL' ? '选做' : '必做'
}

export function formatTaskStatus(status: CourseTaskStatus): string {
  return STATUS_LABELS[status] ?? status
}

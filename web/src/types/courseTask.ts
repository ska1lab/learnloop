import type { CourseTerm } from '@/types/course'

export type CourseTaskType = 'PREVIEW' | 'STUDY' | 'REVIEW' | 'PRACTICE' | 'OTHER'

export type CourseTaskPriority = 'NORMAL' | 'IMPORTANT' | 'URGENT'

export type CourseTaskRequirement = 'REQUIRED' | 'OPTIONAL'

export type CourseTaskCompletionMode = 'SELF_MARK' | 'SUBMISSION'

export type CourseTaskStatus = 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN'

export type CourseTaskSubmissionStatus = 'UNSUBMITTED' | 'SUBMITTED' | 'EVALUATED'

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
  withdraw: boolean
  copy: boolean
  progress: boolean
}

export interface CourseTaskEvent {
  id: string
  eventType: 'PUBLISHED' | 'UPDATED' | 'DUE_EXTENDED' | 'WITHDRAWN'
  taskVersion: number
  actor: CourseTaskActor | null
  reason: string | null
  occurredAt: string
  beforeData: Record<string, unknown> | null
  afterData: Record<string, unknown> | null
}

export interface CourseTaskListItem {
  id: string
  courseId: string
  title: string | null
  taskType: CourseTaskType | null
  priority: CourseTaskPriority
  requirement: CourseTaskRequirement
  completionMode?: CourseTaskCompletionMode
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
  completionMode?: CourseTaskCompletionMode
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
  completionMode?: CourseTaskCompletionMode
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
  completionMode?: CourseTaskCompletionMode
  dueAt?: string | null
  pointIds?: string[]
}

export interface WithdrawCourseTaskPayload {
  version: number
  reason: string
}

export type CourseTaskProgressState =
  'NOT_STARTED' | 'PENDING' | 'OVERDUE' | 'COMPLETED' | 'OVERDUE_COMPLETED' | 'INCOMPLETE'

export type CourseTaskProgressCompletionFilter = '' | 'COMPLETED' | 'INCOMPLETE'
export type CourseTaskProgressScopeFilter = '' | 'REQUIRED' | 'OPTIONAL' | 'HISTORICAL'

export interface CourseTaskProgressQuery {
  pageNo?: number
  pageSize?: number
  completion?: CourseTaskProgressCompletionFilter
  scope?: CourseTaskProgressScopeFilter
}

export interface CourseTaskProgressItem {
  studentId: string
  username: string | null
  realName: string | null
  memberStatus: string | null
  assignmentSource: string | null
  assignedAt: string | null
  requiredForStudent: boolean
  dueAtAssignment: string | null
  assignmentScope: 'REQUIRED' | 'OPTIONAL' | 'HISTORICAL'
  completed: boolean
  completedAt: string | null
  firstViewedAt: string | null
  lastViewedAt: string | null
  progressVersion: number
  progressState: CourseTaskProgressState | null
  overdue: boolean
}

export interface CourseTaskProgress {
  taskId: string
  courseId: string
  courseName: string
  className: string
  courseStatus: string
  title: string | null
  taskType: CourseTaskType | null
  priority: CourseTaskPriority
  requirement: CourseTaskRequirement
  completionMode?: CourseTaskCompletionMode
  status: CourseTaskStatus
  dueAt: string | null
  withdrawnAt: string | null
  taskVersion: number
  readOnly: boolean
  assignedCount: number
  completedCount: number
  incompleteCount: number
  viewedCount: number
  total: number
  pageNo: number
  pageSize: number
  items: CourseTaskProgressItem[]
}

export interface CourseTaskSubmissionListItem {
  studentId: string
  username: string | null
  realName: string | null
  memberStatus: string | null
  assignedAt: string | null
  assignmentScope: 'REQUIRED' | 'OPTIONAL' | 'HISTORICAL'
  status: CourseTaskSubmissionStatus
  submissionId: string | null
  submittedAt: string | null
  completedAt: string | null
  evaluationId: string | null
  score: number | null
  evaluationVersion: number | null
  evaluationUpdatedAt: string | null
  overdue: boolean
}

export interface CourseTaskSubmissionPage {
  courseId: string
  taskId: string
  title: string | null
  completionMode: CourseTaskCompletionMode
  taskStatus: CourseTaskStatus
  readOnly: boolean
  assignedCount: number
  unsubmittedCount: number
  submittedCount: number
  evaluatedCount: number
  total: number
  pageNo: number
  pageSize: number
  items: CourseTaskSubmissionListItem[]
}

export interface CourseTaskEvaluation {
  id: string
  taskId: string
  studentId: string
  score: number
  feedback: string
  version: number
  publishedAt: string
  updatedAt: string
}

export interface CourseTaskSubmissionDetail {
  courseId: string
  taskId: string
  taskTitle: string | null
  taskInstructions: string | null
  taskLearningObjective: string | null
  taskDueAt: string | null
  completionMode: CourseTaskCompletionMode
  taskStatus: CourseTaskStatus
  readOnly: boolean
  submissionId: string
  studentId: string
  username: string | null
  realName: string | null
  content: string
  submittedAt: string | null
  completedAt: string | null
  evaluation: CourseTaskEvaluation | null
}

export interface CourseTaskSubmissionQuery {
  pageNo?: number
  pageSize?: number
  status?: '' | CourseTaskSubmissionStatus
}

export interface CourseTaskEvaluationPublishPayload {
  score: number
  feedback: string
}

export interface CourseTaskEvaluationCorrectPayload {
  version: number
  score: number
  feedback: string
}

export const COURSE_TASK_PUBLISH_NOT_READY_CODE = 200401
export const COURSE_TASK_WITHDRAWN_CODE = 200402
export const COURSE_TASK_UPDATE_NOT_ALLOWED_CODE = 200403
export const COURSE_TASK_SUBMISSION_ALREADY_EXISTS_CODE = 201001
export const COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED_CODE = 201002
export const COURSE_TASK_SUBMISSION_PAST_DUE_CODE = 201003
export const COURSE_TASK_EVALUATION_ALREADY_EXISTS_CODE = 201004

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

export const COURSE_TASK_COMPLETION_MODE_OPTIONS: Array<{
  value: CourseTaskCompletionMode
  label: string
}> = [
  { value: 'SELF_MARK', label: '自主完成（学生自行标记完成/撤销）' },
  { value: 'SUBMISSION', label: '提交作业（学生仅一次文本提交，教师人工评价）' },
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

export function formatTaskCompletionMode(
  mode: CourseTaskCompletionMode | null | undefined,
): string {
  return mode === 'SUBMISSION' ? '提交作业' : '自主完成'
}

export function formatTaskStatus(status: CourseTaskStatus): string {
  return STATUS_LABELS[status] ?? status
}

const EVENT_TYPE_LABELS: Record<string, string> = {
  PUBLISHED: '发布任务',
  UPDATED: '修改已发布任务',
  DUE_EXTENDED: '延期截止时间',
  WITHDRAWN: '撤回任务',
}

const PROGRESS_STATE_LABELS: Record<string, string> = {
  NOT_STARTED: '未开始',
  PENDING: '已查看待完成',
  OVERDUE: '已逾期',
  COMPLETED: '已完成',
  OVERDUE_COMPLETED: '逾期完成',
  INCOMPLETE: '未完成',
}

const PROGRESS_SCOPE_LABELS: Record<string, string> = {
  REQUIRED: '必做',
  OPTIONAL: '选做',
  HISTORICAL: '历史补学',
}

export function formatTaskEventType(eventType: string): string {
  return EVENT_TYPE_LABELS[eventType] ?? eventType
}

export function formatTaskProgressState(state: string | null | undefined): string {
  if (!state) return '—'
  return PROGRESS_STATE_LABELS[state] ?? state
}

export function formatTaskProgressScope(scope: string | null | undefined): string {
  if (!scope) return '—'
  return PROGRESS_SCOPE_LABELS[scope] ?? scope
}

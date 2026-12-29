import { http } from '@/http/http'

export type MobileTaskScope = 'REQUIRED' | 'OPTIONAL' | 'HISTORICAL'

export type MobileTaskRequirement = 'REQUIRED' | 'OPTIONAL'

export type MobileTaskCompletionMode = 'SELF_MARK' | 'SUBMISSION'

export type MobileTaskPriority = 'URGENT' | 'IMPORTANT' | 'NORMAL'

export type MobileTaskType = 'PREVIEW' | 'STUDY' | 'REVIEW' | 'PRACTICE' | 'OTHER'

export type MobileTaskProgressState
  = | 'NOT_STARTED'
    | 'PENDING'
    | 'OVERDUE'
    | 'COMPLETED'
    | 'OVERDUE_COMPLETED'
    | 'INCOMPLETE'

export type MobileTaskCompletionFilter = 'INCOMPLETE' | 'COMPLETED'

export type MobileTaskDueFilter = 'OVERDUE' | 'WITH_DUE' | 'NO_DUE'

export interface MobileTaskSummary {
  id: string
  courseId: string
  courseName: string
  className: string
  title: string
  taskType: MobileTaskType | string
  priority: MobileTaskPriority | string
  requirement: MobileTaskRequirement | string
  completionMode?: MobileTaskCompletionMode | string
  assignmentScope: MobileTaskScope
  dueAt: string | null
  completed: boolean
  completedAt: string | null
  firstViewedAt: string | null
  lastViewedAt: string | null
  progressVersion: number
  taskVersion: number
  updatedAfterPublish: boolean
  latestUpdateAt: string | null
  progressState: MobileTaskProgressState
  viewed: boolean
  overdue: boolean
  canComplete: boolean
  canSubmit?: boolean
  readOnly: boolean
}

export interface MobileTaskSubmission {
  id: string
  content: string
  submittedAt: string | null
}

export interface MobileTaskEvaluation {
  id: string
  score: number
  feedback: string
  publishedAt: string | null
  updatedAt: string | null
}

export interface MobileTaskKnowledgeRef {
  id: string
  name: string
  fullPath: string
}

export interface MobileTaskDetail extends MobileTaskSummary {
  instructions: string | null
  learningObjective: string | null
  estimatedMinutes: number | null
  knowledgePoints: MobileTaskKnowledgeRef[]
  submission?: MobileTaskSubmission | null
  evaluation?: MobileTaskEvaluation | null
}

export interface MobileTaskListCounts {
  requiredTotal: number
  requiredIncomplete: number
  optionalTotal: number
  optionalIncomplete: number
  historicalTotal: number
  historicalIncomplete: number
}

export interface MobileTaskList {
  courseId: string
  courseStatus: 'ONGOING' | 'ARCHIVED' | string
  readOnly: boolean
  counts: MobileTaskListCounts
  items: MobileTaskSummary[]
}

export interface MobileTaskTodo {
  ongoingCourseCount: number
  pendingCount: number
  overdueRequiredCount: number
  requiredTasks: MobileTaskSummary[]
  optionalTasks: MobileTaskSummary[]
}

export interface MobileTaskViewResult {
  firstViewedAt: string | null
  lastViewedAt: string | null
  progressVersion: number
}

export interface MobileTaskProgress {
  completed: boolean
  completedAt: string | null
  progressState: MobileTaskProgressState
  overdue: boolean
  progressVersion: number
  viewed: boolean
  completionMode?: MobileTaskCompletionMode | string
  canComplete: boolean
  canSubmit?: boolean
  readOnly: boolean
}

export interface MobileTaskCompletionPayload {
  completed: boolean
  progressVersion: number
}

export type MobileTaskProgressEventType = 'COMPLETED' | 'REVOKED'

export interface MobileTaskProgressEvent {
  id: string
  eventType: MobileTaskProgressEventType
  progressVersion: number
  occurredAt: string
}

export interface MobileTaskProgressEventList {
  taskId: string
  completionMode?: MobileTaskCompletionMode | string
  events: MobileTaskProgressEvent[]
}

export interface MobileTaskSubmissionResult {
  submission: MobileTaskSubmission
  completed: boolean
  completedAt: string | null
  progressState: MobileTaskProgressState
  overdue: boolean
  progressVersion: number
  viewed: boolean
  canComplete: boolean
  canSubmit: boolean
  readOnly: boolean
}

export interface MobileTaskListFilters {
  scope?: MobileTaskScope
  completion?: MobileTaskCompletionFilter
  due?: MobileTaskDueFilter
}

const TASK_TYPE_LABELS: Record<string, string> = {
  PREVIEW: '预习',
  STUDY: '学习',
  REVIEW: '复习',
  PRACTICE: '练习',
  OTHER: '其他',
}

const TASK_PRIORITY_LABELS: Record<string, string> = {
  URGENT: '紧急',
  IMPORTANT: '重要',
  NORMAL: '普通',
}

const TASK_SCOPE_LABELS: Record<MobileTaskScope, string> = {
  REQUIRED: '必做',
  OPTIONAL: '选做',
  HISTORICAL: '历史补学',
}

const PROGRESS_STATE_LABELS: Record<MobileTaskProgressState, string> = {
  NOT_STARTED: '未开始',
  PENDING: '已查看待完成',
  OVERDUE: '已逾期',
  COMPLETED: '已完成',
  OVERDUE_COMPLETED: '逾期完成',
  INCOMPLETE: '未完成',
}

const EVENT_TYPE_LABELS: Record<string, string> = {
  COMPLETED: '标记完成',
  REVOKED: '撤销完成',
}

export function formatTaskType(taskType?: string | null): string {
  if (!taskType)
    return '任务'
  return TASK_TYPE_LABELS[taskType] ?? taskType
}

export function formatTaskPriority(priority?: string | null): string {
  if (!priority)
    return ''
  return TASK_PRIORITY_LABELS[priority] ?? priority
}

export function formatTaskScope(scope?: string | null): string {
  if (!scope)
    return ''
  return TASK_SCOPE_LABELS[scope as MobileTaskScope] ?? scope
}

export function formatTaskProgressState(state?: string | null): string {
  if (!state)
    return ''
  return PROGRESS_STATE_LABELS[state as MobileTaskProgressState] ?? state
}

export function formatTaskEventType(
  eventType?: string | null,
  completionMode?: string | null,
): string {
  if (!eventType)
    return ''
  if (completionMode === 'SUBMISSION' && eventType === 'COMPLETED')
    return '提交作业'
  return EVENT_TYPE_LABELS[eventType] ?? eventType
}

export function formatTaskCompletionMode(completionMode?: string | null): string {
  return completionMode === 'SUBMISSION' ? '提交作业' : '自主完成'
}

export function isOverdueTaskState(state?: string | null): boolean {
  return state === 'OVERDUE' || state === 'OVERDUE_COMPLETED'
}

export function isCompletedTaskState(state?: string | null): boolean {
  return state === 'COMPLETED' || state === 'OVERDUE_COMPLETED'
}

const TASK_PROGRESS_BADGE_CLASSES: Record<string, string> = {
  OVERDUE: 'bg-[#fdf2f0] text-[#b43e32]',
  OVERDUE_COMPLETED: 'bg-[#fdf2f0] text-[#9a5b13]',
  COMPLETED: 'bg-[#e4eeeb] text-[#1f5e5b]',
  PENDING: 'bg-[#fef3e2] text-[#9a5b13]',
}

const TASK_PROGRESS_BADGE_WITH_PREFIX_CLASSES: Record<string, string> = {
  OVERDUE: 'll-badge !bg-[#fdf2f0] !text-[#b43e32]',
  OVERDUE_COMPLETED: 'll-badge !bg-[#fdf2f0] !text-[#9a5b13]',
  COMPLETED: 'll-badge !bg-[#e4eeeb] !text-[#1f5e5b]',
  PENDING: 'll-badge !bg-[#fef3e2] !text-[#9a5b13]',
}

export function taskProgressBadgeClass(state?: string | null): string {
  return TASK_PROGRESS_BADGE_CLASSES[state ?? ''] ?? 'bg-[#eef2f0] text-[#5a6663]'
}

export function taskProgressBadgeWithPrefixClass(state?: string | null): string {
  return TASK_PROGRESS_BADGE_WITH_PREFIX_CLASSES[state ?? ''] ?? 'll-badge ll-badge-muted'
}

export function fetchMobileTaskTodoApi(): Promise<MobileTaskTodo> {
  return http<MobileTaskTodo>({
    url: '/api/mobile/tasks/todo',
    method: 'GET',
    hideErrorToast: true,
  })
}

export function fetchMobileCourseTasksApi(
  courseId: string,
  filters?: MobileTaskListFilters,
): Promise<MobileTaskList> {
  const query: Record<string, string> = {}
  if (filters?.scope) {
    query.scope = filters.scope
  }
  if (filters?.completion) {
    query.completion = filters.completion
  }
  if (filters?.due) {
    query.due = filters.due
  }
  return http<MobileTaskList>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks`,
    method: 'GET',
    query,
    hideErrorToast: true,
  })
}

export function fetchMobileTaskDetailApi(courseId: string, taskId: string): Promise<MobileTaskDetail> {
  return http<MobileTaskDetail>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks/${encodeURIComponent(taskId)}`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export function reportMobileTaskViewApi(courseId: string, taskId: string): Promise<MobileTaskViewResult> {
  return http<MobileTaskViewResult>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks/${encodeURIComponent(taskId)}/views`,
    method: 'POST',
    hideErrorToast: true,
    idempotentRetry: true,
  })
}

export function updateMobileTaskCompletionApi(
  courseId: string,
  taskId: string,
  payload: MobileTaskCompletionPayload,
): Promise<MobileTaskProgress> {
  return http<MobileTaskProgress>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks/${encodeURIComponent(taskId)}/completion`,
    method: 'PUT',
    data: {
      completed: payload.completed,
      progressVersion: payload.progressVersion,
    },
    hideErrorToast: true,
    idempotentRetry: true,
  })
}

export function fetchMobileTaskProgressEventsApi(
  courseId: string,
  taskId: string,
): Promise<MobileTaskProgressEventList> {
  return http<MobileTaskProgressEventList>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks/${encodeURIComponent(taskId)}/progress-events`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export function submitMobileTaskSubmissionApi(
  courseId: string,
  taskId: string,
  content: string,
): Promise<MobileTaskSubmissionResult> {
  return http<MobileTaskSubmissionResult>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/tasks/${encodeURIComponent(taskId)}/submissions`,
    method: 'POST',
    data: { content },
    hideErrorToast: true,
    idempotentRetry: false,
  })
}

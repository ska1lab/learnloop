import type { CourseTaskPriority, CourseTaskRequirement, CourseTaskType } from '@/types/courseTask'

export const COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE = 200601
export const COURSE_ANALYTICS_METRIC_VERSION = 'M2.4-v1'

export const COURSE_ANALYTICS_SOURCE_LIVE = 'LIVE'
export const COURSE_ANALYTICS_SOURCE_ARCHIVE = 'ARCHIVE'
export const COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE = 'UPGRADE_BASELINE'

export const COURSE_ANALYTICS_TREND_RANGE_OPTIONS = [7, 14, 30] as const
export type CourseAnalyticsTrendPreset = (typeof COURSE_ANALYTICS_TREND_RANGE_OPTIONS)[number]
export type CourseAnalyticsTrendRange = CourseAnalyticsTrendPreset | 'custom'

export const COURSE_ANALYTICS_EXPORT_PERMISSION = 'course:analytics:export'
export const COURSE_ANALYTICS_EXPORT_SHEETS = [
  '课程概览',
  '学生学习进度',
  '教学任务分析',
  '知识点分析',
] as const
export const COURSE_ANALYTICS_EXPORT_WARNING =
  '含学生学号姓名和任务执行统计，不含笔记、错题、问答或完整行为日志'

export const ATTENTION_RULE_OVERDUE_REQUIRED = 'OVERDUE_REQUIRED'
export const ATTENTION_RULE_MULTIPLE_OVERDUE_REQUIRED = 'MULTIPLE_OVERDUE_REQUIRED'
export const ATTENTION_RULE_LOW_DUE_COMPLETION = 'LOW_DUE_COMPLETION'
export const ATTENTION_RULE_LONG_UNVIEWED_REQUIRED = 'LONG_UNVIEWED_REQUIRED'

export interface AnalyticsMeta {
  source: string
  asOf: string
  metricVersion: string
  snapshotId: string | null
  archivedAt?: string | null
  capturedAt?: string | null
  sequenceNo?: number | null
}

export interface CourseAnalyticsSnapshotItem {
  id: string
  sequenceNo: number
  source: string
  archivedAt: string | null
  capturedAt: string | null
  actorUserId: string | null
  metricVersion: string
  defaultSnapshot: boolean
}

export interface CourseAnalyticsSnapshotList {
  courseId: string
  defaultSnapshotId: string | null
  items: CourseAnalyticsSnapshotItem[]
}

export function analyticsSourceLabel(source: string | null | undefined): string {
  if (!source) return '—'
  if (source === COURSE_ANALYTICS_SOURCE_LIVE) return '实时统计 LIVE'
  if (source === COURSE_ANALYTICS_SOURCE_ARCHIVE) return '归档快照 ARCHIVE'
  if (source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE) return '升级时补建'
  return source
}

export interface AnalyticsRatio {
  numerator: number
  denominator: number
  percent: number | null
}

export interface AnalyticsDeadline {
  denominator: number
  onTime: AnalyticsRatio
  overdueCompleted: AnalyticsRatio
  overdueIncomplete: AnalyticsRatio
  dueCompleted: AnalyticsRatio
  overdueStudentCount: number
}

export interface AnalyticsStatusDistribution {
  pendingIncomplete: number
  onTimeCompleted: number
  overdueCompleted: number
  overdueIncomplete: number
  noDueCompleted: number
}

export interface CourseAnalyticsLowCompletionTask {
  taskId: string
  title: string | null
  requiredCompletion: AnalyticsRatio | null
}

export interface CourseAnalyticsOverview {
  meta: AnalyticsMeta
  courseId: string
  courseName: string
  className: string
  courseStatus: string
  activeStudentCount: number
  publishedTaskCount: number
  requiredTaskCount: number
  optionalTaskCount: number
  requiredCompletion: AnalyticsRatio
  deadlines: AnalyticsDeadline
  statusDistribution: AnalyticsStatusDistribution
  lowCompletionTasks: CourseAnalyticsLowCompletionTask[]
}

export interface CourseAnalyticsTaskQuery {
  pageNo?: number
  pageSize?: number
  requirement?: CourseTaskRequirement | ''
  keyword?: string
}

export interface CourseAnalyticsTaskItem {
  taskId: string
  title: string | null
  taskType: CourseTaskType | null
  requirement: CourseTaskRequirement
  dueAt: string | null
  publishedAt: string | null
  requiredCompletion: AnalyticsRatio | null
  deadlines: AnalyticsDeadline | null
  optionalParticipation: AnalyticsRatio | null
}

export interface CourseAnalyticsTaskPage {
  meta: AnalyticsMeta
  total: number
  pageNo: number
  pageSize: number
  activeStudentCount: number
  requiredTaskCount: number
  optionalTaskCount: number
  items: CourseAnalyticsTaskItem[]
}

export type CourseAnalyticsStudentScope = 'CURRENT' | 'HISTORICAL'

export interface CourseAnalyticsStudentQuery {
  pageNo?: number
  pageSize?: number
  scope?: CourseAnalyticsStudentScope
  keyword?: string
}

export interface CourseAnalyticsPlanProgress {
  completedCount: number
  totalCount: number
  percent: number | null
}

export interface CourseAnalyticsStudentItem {
  userId: string
  username: string | null
  realName: string | null
  className: string | null
  memberStatus: string | null
  accountStatus: string | null
  includedInCurrentStats: boolean
  requiredCompletion: AnalyticsRatio | null
  overdueIncompleteCount: number | null
  optionalAssignedCount: number | null
  optionalCompletedCount: number | null
  historicalAssignedCount: number | null
  recordedTaskCount: number | null
  recordedCompletedCount: number | null
  /** 仅实时学情的当前有效学生返回；null 表示未共享当前计划，无计划项时 percent 为 null */
  planProgress?: CourseAnalyticsPlanProgress | null
}

export interface CourseAnalyticsStudentPage {
  meta: AnalyticsMeta
  scope: CourseAnalyticsStudentScope
  total: number
  pageNo: number
  pageSize: number
  activeStudentCount: number
  items: CourseAnalyticsStudentItem[]
}

export interface AnalyticsPendingRequiredTask {
  taskId: string
  title: string | null
  taskType: CourseTaskType | null
  priority: CourseTaskPriority | null
  dueAt: string | null
  overdue: boolean
}

export interface AnalyticsRecordedTask {
  taskId: string
  title: string | null
  taskType: CourseTaskType | null
  requirement: CourseTaskRequirement | null
  assignmentScope: string | null
  dueAt: string | null
  completed: boolean
  completedAt: string | null
}

export interface CourseAnalyticsStudentDetail {
  meta: AnalyticsMeta
  userId: string
  username: string | null
  realName: string | null
  className: string | null
  memberStatus: string | null
  accountStatus: string | null
  includedInCurrentStats: boolean
  requiredCompletion: AnalyticsRatio | null
  deadlines: AnalyticsDeadline | null
  optionalAssignedCount: number | null
  optionalCompletedCount: number | null
  historicalAssignedCount: number | null
  pendingRequiredTasks: AnalyticsPendingRequiredTask[]
  recordedTasks: AnalyticsRecordedTask[]
}

export interface CourseAnalyticsKnowledgeItem {
  pointId: string
  parentId: string | null
  nodeType: string
  name: string
  fullPath: string
  depth: number
  status: string
  requiredTaskCount: number
  optionalTaskCount: number
  involvedStudentCount: number
  requiredCompletion: AnalyticsRatio
}

export interface CourseAnalyticsKnowledgeList {
  meta: AnalyticsMeta
  courseId: string
  activeStudentCount: number
  items: CourseAnalyticsKnowledgeItem[]
}

export const ANALYTICS_STATUS_DISTRIBUTION_ITEMS: Array<{
  key: keyof AnalyticsStatusDistribution
  label: string
  hint: string
}> = [
  { key: 'pendingIncomplete', label: '未逾期未完成', hint: '含尚未到期或未设置截止的未完成必做' },
  { key: 'onTimeCompleted', label: '按时完成', hint: '截止前完成，含未到期的提前完成' },
  { key: 'overdueCompleted', label: '逾期完成', hint: '超过截止时间后完成' },
  { key: 'overdueIncomplete', label: '逾期未完成', hint: '已过截止时间且仍未完成' },
  { key: 'noDueCompleted', label: '无截止已完成', hint: '未设置截止时间但已完成' },
]

const MEMBER_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '在课',
  LEFT: '已退出',
  REMOVED: '已移除',
}

const ACCOUNT_STATUS_LABELS: Record<string, string> = {
  ENABLED: '启用',
  DISABLED: '已禁用',
  DELETED: '已删除',
}

export function formatAnalyticsMemberStatus(status: string | null | undefined): string {
  if (!status) return '—'
  return MEMBER_STATUS_LABELS[status] ?? status
}

export function formatAnalyticsAccountStatus(status: string | null | undefined): string {
  if (!status) return '—'
  return ACCOUNT_STATUS_LABELS[status] ?? status
}

export function formatAnalyticsNodeType(nodeType: string | null | undefined): string {
  if (nodeType === 'CHAPTER') return '章节'
  if (nodeType === 'POINT') return '知识点'
  return nodeType ?? '—'
}

export function formatAnalyticsRatioPercent(ratio: AnalyticsRatio | null | undefined): string {
  if (!ratio || ratio.percent === null || ratio.percent === undefined) {
    return '暂无数据'
  }
  const value = Number(ratio.percent)
  if (!Number.isFinite(value)) {
    return '暂无数据'
  }
  return `${value.toFixed(1)}%`
}

/**
 * 后端比例条仅展示任务完成/参与进度，禁止使用“掌握度”等能力评价措辞。
 */
export function formatAnalyticsCount(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—'
  return String(value)
}

export interface AnalyticsTrendDay {
  date: string
  completedCount: number
}

export interface CourseAnalyticsTrend {
  meta: AnalyticsMeta
  courseId: string
  mode: 'RANGE' | 'CUSTOM'
  presetDays: number | null
  from: string
  to: string
  totalCompletedCount: number
  items: AnalyticsTrendDay[]
}

export interface AnalyticsAttentionRelatedTask {
  taskId: string
  title: string | null
  taskType: CourseTaskType | null
  priority: CourseTaskPriority | null
  dueAt: string | null
  overdue: boolean
  assignedAt: string | null
  lastViewedAt: string | null
}

export interface AnalyticsAttentionRule {
  code: string
  label: string
  overdueRequiredCount?: number | null
  dueRequiredDenominator?: number | null
  dueCompletedCount?: number | null
  dueCompletion?: AnalyticsRatio | null
  joinedAt?: string | null
  sevenDaysBeforeAsOf?: string | null
  relatedTasks: AnalyticsAttentionRelatedTask[]
}

export interface AnalyticsAttentionItem {
  userId: string
  username: string | null
  realName: string | null
  className: string | null
  rules: AnalyticsAttentionRule[]
}

export interface CourseAnalyticsAttention {
  meta: AnalyticsMeta
  courseId: string
  ruleVersion: string
  activeStudentCount: number
  items: AnalyticsAttentionItem[]
}

export interface CourseAnalyticsExportFile {
  blob: Blob
  fileName: string | null
}

export type CourseTerm = 'FIRST' | 'SECOND' | 'SHORT'

export type CourseStatus = 'PREPARING' | 'ONGOING' | 'ARCHIVED'

export type CourseRole = 'OWNER' | 'COLLABORATOR'

export type CourseCoverKey =
  | 'preset-emerald'
  | 'preset-ocean'
  | 'preset-amber'
  | 'preset-indigo'
  | 'preset-rose'
  | 'preset-slate'

export type CourseDateReminder = 'READY_TO_OPEN' | 'PAST_END_DATE'

export interface CourseOwner {
  userId: string
  realName: string
  username: string
}

export interface CourseAllowedActions {
  edit: boolean
  open: boolean
  archive: boolean
  restore: boolean
  delete: boolean
}

export interface CourseCard {
  id: string
  courseNo: string
  name: string
  className: string
  academicYear: number
  term: CourseTerm
  coverKey: string
  startDate: string | null
  endDate: string | null
  owner: CourseOwner
  status: CourseStatus
  version: number
  myCourseRole: CourseRole
  studentCount: number
  teacherCount: number
  dateReminder: CourseDateReminder | null
  allowedActions: CourseAllowedActions
  updateTime: string
}

export interface CourseLifecycleRecord {
  action: string
  fromStatus: string | null
  toStatus: string
  actorUserId: string
  operationId: string
  occurredAt: string
}

export interface CourseDetail extends CourseCard {
  description: string | null
  objective: string | null
  openedAt: string | null
  archivedAt: string | null
  createTime: string
  lifecycleHistory: CourseLifecycleRecord[]
}

export type UpcomingArrangementType = 'TASK_DUE' | 'COURSE_START' | 'COURSE_END'

export interface UpcomingArrangement {
  type: UpcomingArrangementType | string
  courseId: string
  courseName: string
  className: string
  courseStatus: CourseStatus | string
  taskId: string | null
  title: string | null
  taskType: string | null
  priority: string | null
  requirement: string | null
  dueAt: string | null
  date: string | null
}

export interface PendingGradingTask {
  courseId: string
  courseName: string
  className: string
  taskId: string
  title: string
  taskType: string | null
  priority: string | null
  dueAt: string | null
  pendingCount: number
}

export interface TeachingOverview {
  ongoingCourseCount: number
  preparingCourseCount: number
  archivedCourseCount: number
  pendingDraftTaskCount: number | null
  upcomingDueTaskCount: number | null
  pendingGradingCount: number | null
  pendingGradingTasks: PendingGradingTask[]
  recentCourses: CourseCard[]
  upcomingArrangements: UpcomingArrangement[]
  capabilities: {
    tasksReady: boolean
    analyticsReady: boolean
    gradingReady: boolean
  }
}

export interface CoursePageQuery {
  pageNo: number
  pageSize: number
  keyword?: string
  academicYear?: number
  term?: CourseTerm | ''
  courseRole?: CourseRole | ''
  status?: CourseStatus | ''
}

export interface CreateCoursePayload {
  name: string
  className: string
  academicYear: number
  term: CourseTerm
  description?: string | null
  objective?: string | null
  coverKey?: CourseCoverKey
  startDate?: string | null
  endDate?: string | null
}

export interface UpdateCoursePayload {
  version: number
  name?: string
  className?: string
  academicYear?: number
  term?: CourseTerm
  description?: string | null
  objective?: string | null
  coverKey?: CourseCoverKey | null
  startDate?: string | null
  endDate?: string | null
}

export const COURSE_DUPLICATE_OFFERING_CODE = 200001
export const COURSE_STATUS_NOT_ALLOWED_CODE = 200002
export const COURSE_NON_EMPTY_CODE = 200003
export const COURSE_DUPLICATE_ARCHIVED_CODE = 200004
export const COURSE_VERSION_CONFLICT_CODE = 200901
export const COURSE_IDEMPOTENCY_CONFLICT_CODE = 200902

export interface CourseCoverPreset {
  key: CourseCoverKey
  label: string
  gradientClass: string
  swatchClass: string
  patternColor: string
}

export const COURSE_COVER_PRESETS: CourseCoverPreset[] = [
  {
    key: 'preset-emerald',
    label: '翠绿',
    gradientClass: 'from-emerald-700 via-teal-600 to-cyan-700',
    swatchClass: 'bg-gradient-to-br from-emerald-600 to-teal-700',
    patternColor: 'rgba(255, 255, 255, 0.14)',
  },
  {
    key: 'preset-ocean',
    label: '海蓝',
    gradientClass: 'from-sky-700 via-blue-600 to-indigo-700',
    swatchClass: 'bg-gradient-to-br from-sky-600 to-blue-700',
    patternColor: 'rgba(255, 255, 255, 0.14)',
  },
  {
    key: 'preset-amber',
    label: '琥珀',
    gradientClass: 'from-amber-600 via-orange-600 to-rose-600',
    swatchClass: 'bg-gradient-to-br from-amber-500 to-orange-600',
    patternColor: 'rgba(255, 255, 255, 0.16)',
  },
  {
    key: 'preset-indigo',
    label: '靛青',
    gradientClass: 'from-indigo-700 via-violet-600 to-purple-700',
    swatchClass: 'bg-gradient-to-br from-indigo-600 to-violet-700',
    patternColor: 'rgba(255, 255, 255, 0.14)',
  },
  {
    key: 'preset-rose',
    label: '玫瑰',
    gradientClass: 'from-rose-700 via-pink-600 to-fuchsia-700',
    swatchClass: 'bg-gradient-to-br from-rose-600 to-pink-700',
    patternColor: 'rgba(255, 255, 255, 0.14)',
  },
  {
    key: 'preset-slate',
    label: '岩灰',
    gradientClass: 'from-slate-700 via-slate-600 to-zinc-700',
    swatchClass: 'bg-gradient-to-br from-slate-600 to-zinc-700',
    patternColor: 'rgba(255, 255, 255, 0.12)',
  },
]

const COVER_PRESET_MAP: Record<string, CourseCoverPreset> = Object.fromEntries(
  COURSE_COVER_PRESETS.map((preset) => [preset.key, preset]),
)

export function resolveCourseCoverPreset(key?: string | null): CourseCoverPreset {
  if (key && COVER_PRESET_MAP[key]) {
    return COVER_PRESET_MAP[key]
  }
  return COURSE_COVER_PRESETS[0]!
}

export const COURSE_TERM_OPTIONS: Array<{ value: CourseTerm; label: string }> = [
  { value: 'FIRST', label: '第一学期' },
  { value: 'SECOND', label: '第二学期' },
  { value: 'SHORT', label: '短学期' },
]

export const COURSE_STATUS_OPTIONS: Array<{ value: CourseStatus; label: string }> = [
  { value: 'ONGOING', label: '进行中' },
  { value: 'PREPARING', label: '筹备中' },
  { value: 'ARCHIVED', label: '已归档' },
]

export const COURSE_ROLE_OPTIONS: Array<{ value: CourseRole; label: string }> = [
  { value: 'OWNER', label: '负责人' },
  { value: 'COLLABORATOR', label: '协作教师' },
]

const TERM_LABELS: Record<CourseTerm, string> = {
  FIRST: '第一学期',
  SECOND: '第二学期',
  SHORT: '短学期',
}

const STATUS_LABELS: Record<CourseStatus, string> = {
  PREPARING: '筹备中',
  ONGOING: '进行中',
  ARCHIVED: '已归档',
}

const ROLE_LABELS: Record<CourseRole, string> = {
  OWNER: '负责人',
  COLLABORATOR: '协作教师',
}

const REMINDER_LABELS: Record<CourseDateReminder, string> = {
  READY_TO_OPEN: '已到达开课日期，可开启课程',
  PAST_END_DATE: '已超过结课日期，可归档课程',
}

const LIFECYCLE_ACTION_LABELS: Record<string, string> = {
  CREATE: '创建课程',
  OPEN: '开启课程',
  ARCHIVE: '归档课程',
  RESTORE: '恢复课程',
  DELETE: '删除课程',
  UPDATE: '编辑信息',
  TRANSFER: '转让负责人',
  HANDOVER: '异常交接',
}

export function formatCourseTerm(term: CourseTerm): string {
  return TERM_LABELS[term] ?? term
}

export function formatCourseSemester(academicYear: number, term: CourseTerm): string {
  return `${academicYear}–${academicYear + 1}学年 ${formatCourseTerm(term)}`
}

export function formatCourseStatus(status: CourseStatus | string | null | undefined): string {
  if (!status) return '—'
  return STATUS_LABELS[status as CourseStatus] ?? status
}

export function formatCourseRole(role: CourseRole): string {
  return ROLE_LABELS[role] ?? role
}

export function formatCourseDateReminder(reminder: CourseDateReminder | null | undefined): string {
  if (!reminder) return ''
  return REMINDER_LABELS[reminder] ?? ''
}

export function formatLifecycleAction(action: string): string {
  return LIFECYCLE_ACTION_LABELS[action] ?? action
}

/**
 * 基于北京时间（UTC+8）推算当前学年与学期，避免依赖设备本地时区。
 * - 9–12 月：当年 第一学期
 * - 1 月：上一年 第一学期
 * - 2–6 月：上一年 第二学期
 * - 7–8 月：上一年 短学期
 */
export function inferCurrentSemester(now: Date = new Date()): {
  academicYear: number
  term: CourseTerm
} {
  const beijingMs = now.getTime() + 8 * 60 * 60 * 1000
  const beijing = new Date(beijingMs)
  const year = beijing.getUTCFullYear()
  const month = beijing.getUTCMonth() + 1

  if (month >= 9) {
    return { academicYear: year, term: 'FIRST' }
  }
  if (month === 1) {
    return { academicYear: year - 1, term: 'FIRST' }
  }
  if (month >= 2 && month <= 6) {
    return { academicYear: year - 1, term: 'SECOND' }
  }
  return { academicYear: year - 1, term: 'SHORT' }
}

export function buildAcademicYearOptions(referenceYear?: number): number[] {
  const base = referenceYear ?? inferCurrentSemester().academicYear
  const years: number[] = []
  for (let y = base + 2; y >= base - 4; y -= 1) {
    years.push(y)
  }
  return years
}

export function generateIdempotencyKey(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID()
  }
  if (typeof globalThis.crypto?.getRandomValues === 'function') {
    const bytes = new Uint8Array(16)
    globalThis.crypto.getRandomValues(bytes)
    return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  }
  return `course-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

export type CourseMemberRole = 'TEACHER' | 'STUDENT'

export type CourseMemberStatus = 'ACTIVE' | 'LEFT' | 'REMOVED'

export type CourseUserStatus = 'ENABLED' | 'DISABLED'

export interface CourseMemberItem {
  userId: string
  username: string
  realName: string
  college: string | null
  userStatus: CourseUserStatus
  memberRole: CourseMemberRole
  memberStatus: CourseMemberStatus
  isOwner: boolean
  joinedAt: string
  endedAt: string | null
  joinSource: string
  professionalTitle: string | null
  major: string | null
  grade: string | null
  className: string | null
}

export interface CourseMemberLookupResult {
  userId: string
  username: string
  realName: string
  college: string | null
  major: string | null
  grade: string | null
  className: string | null
  professionalTitle: string | null
  memberRole: CourseMemberRole
  currentMemberStatus: CourseMemberStatus | null
  requiresRestoreConfirm: boolean
}

export interface CourseMemberEventItem {
  id: string
  courseId: string
  userId: string
  username: string
  realName: string
  memberRole: CourseMemberRole
  actorUserId: string
  actorUsername: string
  actorRealName: string
  operationId: string
  eventType: string
  beforeStatus: CourseMemberStatus | null
  afterStatus: CourseMemberStatus
  source: string
  reason: string | null
  occurredAt: string
}

export interface CourseStudentImportRowResult {
  rowNumber: number
  username: string | null
  status: 'SKIPPED' | 'FAILED'
  reasonCode: string
  message: string
}

export interface CourseStudentImportResult {
  total: number
  successCount: number
  skippedCount: number
  failedCount: number
  rows: CourseStudentImportRowResult[]
}

export interface CourseStudentPageQuery {
  pageNo: number
  pageSize: number
  memberStatus?: CourseMemberStatus | ''
  className?: string
  keyword?: string
}

export interface CourseMemberEventPageQuery {
  pageNo: number
  pageSize: number
  memberRole?: CourseMemberRole | ''
  eventType?: string
}

export const COURSE_STUDENT_IMPORT_MAX_BYTES = 5 * 1024 * 1024
export const COURSE_STUDENT_IMPORT_MAX_ROWS = 1000

export const COURSE_MEMBER_ALREADY_JOINED_CODE = 200101
export const COURSE_MEMBER_CONDITION_NOT_MET_CODE = 200102
export const COURSE_IMPORT_LIMIT_EXCEEDED_CODE = 200801
export const COURSE_IMPORT_TEMPLATE_INVALID_CODE = 200802

export const MEMBER_STATUS_OPTIONS: Array<{ value: CourseMemberStatus; label: string }> = [
  { value: 'ACTIVE', label: '正常在课' },
  { value: 'LEFT', label: '主动退出' },
  { value: 'REMOVED', label: '教师移除' },
]

export const MEMBER_ROLE_OPTIONS: Array<{ value: CourseMemberRole; label: string }> = [
  { value: 'STUDENT', label: '学生' },
  { value: 'TEACHER', label: '教师' },
]

const MEMBER_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '正常在课',
  LEFT: '主动退出',
  REMOVED: '教师移除',
}

const JOIN_SOURCE_LABELS: Record<string, string> = {
  COURSE_CREATE: '创建课程',
  TEACHER_ADD: '教师添加',
  STUDENT_SINGLE_ADD: '单个添加',
  STUDENT_IMPORT: '批量导入',
  INVITATION_CODE: '邀请码加入',
  ADMIN_HANDOVER: '管理员交接',
}

const EVENT_TYPE_LABELS: Record<string, string> = {
  COURSE_OWNER_INIT: '初始化负责人',
  TEACHER_ADDED: '添加协作教师',
  TEACHER_REMOVED: '移除协作教师',
  TEACHER_LEFT: '协作教师退出',
  OWNER_TRANSFERRED_OUT: '转让负责人（原）',
  OWNER_TRANSFERRED_IN: '转让负责人（新）',
  OWNER_HANDOVER_OUT: '异常交接（原）',
  OWNER_HANDOVER_IN: '异常交接（新）',
  STUDENT_ADDED: '添加学生',
  STUDENT_IMPORTED: '批量导入学生',
  STUDENT_JOINED_BY_CODE: '邀请码入课',
  STUDENT_RESTORED: '恢复学生资格',
  STUDENT_LEFT: '学生主动退课',
  STUDENT_REMOVED: '教师移除学生',
}

const EVENT_SOURCE_LABELS: Record<string, string> = {
  COURSE_CREATE: '创建课程',
  TEACHER_MANAGE: '教师管理',
  TEACHER_TRANSFER: '负责人转让',
  ADMIN_HANDOVER: '管理员交接',
  STUDENT_SINGLE_ADD: '单个添加',
  STUDENT_IMPORT: '批量导入',
  INVITATION_CODE: '邀请码',
  SELF_LEAVE: '本人退出',
  SYSTEM: '系统',
}

export const MEMBER_EVENT_TYPE_OPTIONS: Array<{ value: string; label: string }> = Object.entries(
  EVENT_TYPE_LABELS,
).map(([value, label]) => ({ value, label }))

export function formatMemberStatus(status: string | null | undefined): string {
  if (!status) return '—'
  return MEMBER_STATUS_LABELS[status] ?? status
}

export function formatJoinSource(source: string | null | undefined): string {
  if (!source) return '—'
  return JOIN_SOURCE_LABELS[source] ?? source
}

export function formatMemberEventType(eventType: string | null | undefined): string {
  if (!eventType) return '—'
  return EVENT_TYPE_LABELS[eventType] ?? eventType
}

export function formatMemberEventSource(source: string | null | undefined): string {
  if (!source) return '—'
  return EVENT_SOURCE_LABELS[source] ?? source
}

/**
 * 防止导出的 Excel 文本在电子表格软件中被解释为公式（保留学号前导零与原始文本）。
 */
export function sanitizeSpreadsheetFormulaText(raw: string | null | undefined): string {
  if (!raw) return ''
  if (/^[=+\-@\t\r]/.test(raw)) {
    return `'${raw}`
  }
  return raw
}

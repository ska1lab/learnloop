import type { CourseTerm } from '@/types/course'

export type MemberStatus = 'ACTIVE' | 'LEFT' | 'REMOVED'

export interface TeacherMemberItem {
  userId: string
  username: string
  realName: string
  college: string | null
  professionalTitle: string | null
  userStatus: 'ENABLED' | 'DISABLED'
  memberRole: 'TEACHER'
  memberStatus: MemberStatus
  isOwner: boolean
  joinedAt: string
  endedAt: string | null
  joinSource: string
}

export interface TeacherMemberPageQuery {
  pageNo: number
  pageSize: number
  memberStatus?: MemberStatus | ''
  keyword?: string
}

export interface TeacherLookupResult {
  userId: string
  username: string
  realName: string
  college: string | null
  professionalTitle: string | null
  memberRole: 'TEACHER'
  currentMemberStatus: MemberStatus | null
  requiresRestoreConfirm: boolean
}

export interface CourseTransferResult {
  courseId: string
  courseNo: string
  status: string
  previousOwnerUserId: string
  newOwnerUserId: string
  newOwnerUsername: string
  newOwnerRealName: string
  version: number
  operationId: string
  occurredAt: string
}

export interface PendingHandoverCourse {
  courseId: string
  courseNo: string
  name: string
  className: string
  academicYear: number
  term: CourseTerm
  status: 'PREPARING' | 'ONGOING' | 'ARCHIVED'
  version: number
  ownerUserId: string
  ownerUsername: string
  ownerRealName: string
  ownerStatus: 'DISABLED'
  archivedAt: string | null
}

export interface HandoverPageQuery {
  pageNo: number
  pageSize: number
  keyword?: string
}

export interface HandoverTargetLookupResult {
  userId: string
  username: string
  realName: string
  college: string | null
  professionalTitle: string | null
  alreadyCollaborator: boolean
  duplicateOfferingConflict: boolean
}

export interface CourseHandoverResult {
  courseId: string
  courseNo: string
  status: 'PREPARING' | 'ONGOING' | 'ARCHIVED'
  previousOwnerUserId: string
  newOwnerUserId: string
  newOwnerUsername: string
  newOwnerRealName: string
  version: number
  operationId: string
  occurredAt: string
}

export const COURSE_MEMBER_ALREADY_JOINED_CODE = 200101
export const COURSE_MEMBER_CONDITION_NOT_MET_CODE = 200102
export const COURSE_TRANSFER_CONFLICT_CODE = 200103
export const COURSE_HANDOVER_CONDITION_CHANGED_CODE = 200701
export const COURSE_HANDOVER_DUPLICATE_OFFERING_CODE = 200702

const MEMBER_STATUS_LABELS: Record<MemberStatus, string> = {
  ACTIVE: '在任',
  LEFT: '已退出',
  REMOVED: '已移除',
}

const JOIN_SOURCE_LABELS: Record<string, string> = {
  COURSE_CREATE: '创建课程',
  TEACHER_ADD: '负责人添加',
  ADMIN_HANDOVER: '管理员异常交接',
}

export function formatTeacherMemberStatus(status: MemberStatus | string): string {
  return MEMBER_STATUS_LABELS[status as MemberStatus] ?? status
}

export function formatTeacherJoinSource(source: string): string {
  return JOIN_SOURCE_LABELS[source] ?? source
}

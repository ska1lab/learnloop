export type CourseInvitationState = 'OPEN' | 'CLOSED' | 'EXPIRED'

export interface CourseInvitationInfo {
  courseId: string
  state: CourseInvitationState
  codeHint: string | null
  expiresAt: string | null
  issuedAt: string | null
  version: number | null
  canManage: boolean
}

export interface CourseInvitationIssuedInfo extends CourseInvitationInfo {
  code: string
}

export const COURSE_INVITATION_DEFAULT_VALID_SECONDS = 604800

export const COURSE_INVITATION_TTL_OPTIONS: Array<{ value: number; label: string }> = [
  { value: 86400, label: '24 小时' },
  { value: 604800, label: '7 天（默认）' },
  { value: 2592000, label: '30 天' },
]

export const COURSE_INVITATION_UNAVAILABLE_CODE = 200201
export const COURSE_VERSION_CONFLICT_CODE = 200901
export const COURSE_STATUS_NOT_ALLOWED_CODE = 200002

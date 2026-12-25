export type UserType = 'student' | 'teacher' | 'admin'
export type UserStatus = 'ENABLED' | 'DISABLED'
export type RoleCode = 'student' | 'teacher' | 'admin'

export interface StudentProfile {
  major: string | null
  grade: string | null
  className: string | null
}

export interface TeacherProfile {
  professionalTitle: string | null
}

export interface UserSummary {
  id: string
  username: string
  realName: string
  userType: UserType
  avatarUrl: string | null
  college: string | null
  status: UserStatus
  roles: RoleCode[]
  studentProfile: StudentProfile | null
  teacherProfile: TeacherProfile | null
  lastLoginAt: string | null
  createTime: string
}

export interface UserDetail extends UserSummary {
  mobile: string | null
  email: string | null
  mustChangePassword: boolean
  passwordChangedAt: string | null
  updateTime: string | null
  remark: string | null
}

/**
 * 个人中心资料（不含管理员备注 remark 与敏感凭据，对齐 GET /api/web/profile）。
 */
export interface UserProfile {
  id: string
  username: string
  realName: string
  userType: UserType
  avatarUrl: string | null
  mobile: string | null
  email: string | null
  college: string | null
  roles: RoleCode[]
  studentProfile: StudentProfile | null
  teacherProfile: TeacherProfile | null
  lastLoginAt: string | null
  passwordChangedAt: string | null
  createTime: string
}

export interface UpdateProfilePayload {
  mobile?: string | null
  email?: string | null
}

export interface ChangePasswordPayload {
  oldPassword: string
  newPassword: string
}

export interface CreateUserPayload {
  username: string
  realName: string
  userType: UserType
  college?: string | null
  mobile?: string | null
  email?: string | null
  remark?: string | null
  studentProfile?: StudentProfile | null
  teacherProfile?: TeacherProfile | null
}

export const USER_NOT_FOUND_CODE = 101003

export interface TemporaryPasswordResult {
  id: string
  username: string
  temporaryPassword: string
}

export interface UpdateUserStudentProfilePayload {
  major?: string | null
  grade?: string | null
  className?: string | null
}

export interface UpdateUserTeacherProfilePayload {
  professionalTitle?: string | null
}

export interface UpdateUserPayload {
  username?: string
  realName?: string
  college?: string | null
  mobile?: string | null
  email?: string | null
  remark?: string | null
  studentProfile?: UpdateUserStudentProfilePayload | null
  teacherProfile?: UpdateUserTeacherProfilePayload | null
}

export interface UpdateUserStatusPayload {
  status: UserStatus
}

export interface SystemRoleItem {
  id: string
  roleCode: RoleCode
  roleName: string
  description: string | null
}

export interface UpdateUserRolesPayload {
  roles: RoleCode[]
}

export interface UserPageQuery {
  pageNo?: number
  pageSize?: number
  keyword?: string
  userType?: UserType | ''
  status?: UserStatus | ''
  roleCode?: RoleCode | ''
  college?: string
  major?: string
  grade?: string
  className?: string
  professionalTitle?: string
}

const USER_TYPE_LABELS: Record<string, string> = {
  student: '学生',
  teacher: '教师',
  admin: '管理人员',
}

const ROLE_LABELS: Record<string, string> = {
  student: '学生',
  teacher: '教师',
  admin: '管理员',
}

const USER_STATUS_LABELS: Record<string, string> = {
  ENABLED: '启用',
  DISABLED: '禁用',
}

export function formatUserTypeLabel(userType: UserType | string): string {
  return USER_TYPE_LABELS[userType] ?? userType
}

export function formatRoleLabel(role: RoleCode | string): string {
  return ROLE_LABELS[role] ?? role
}

export function formatUserStatusLabel(status: UserStatus | string): string {
  return USER_STATUS_LABELS[status] ?? status
}

export interface ImportCredential {
  row: number
  username: string
  realName: string
  userType: 'student' | 'teacher'
  temporaryPassword: string
}

export interface ImportRowError {
  row: number
  field: string
  message: string
}
export type UserImportResult = { total: number; successCount: number; errors: ImportRowError[] } & (
  { imported: false } | { imported: true; credentials: ImportCredential[] }
)

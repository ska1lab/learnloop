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
  mobile: string | null
  email: string | null
  college: string | null
  status: UserStatus
  roles: RoleCode[]
  studentProfile: StudentProfile | null
  teacherProfile: TeacherProfile | null
  lastLoginAt: string | null
  createTime: string
}

export interface UserDetail extends UserSummary {
  mustChangePassword: boolean
  passwordChangedAt: string | null
  updateTime: string | null
  remark: string | null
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

export function formatUserTypeLabel(userType: UserType | string): string {
  if (userType === 'student') return '学生'
  if (userType === 'teacher') return '教师'
  if (userType === 'admin') return '管理人员'
  return userType
}

export function formatRoleLabel(role: RoleCode | string): string {
  if (role === 'student') return '学生'
  if (role === 'teacher') return '教师'
  if (role === 'admin') return '管理员'
  return role
}

export function formatUserStatusLabel(status: UserStatus | string): string {
  if (status === 'ENABLED') return '启用'
  if (status === 'DISABLED') return '禁用'
  return status
}

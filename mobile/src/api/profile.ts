import { http, httpRaw } from '@/http/http'

export interface MobileStudentProfile {
  major: string | null
  grade: string | null
  className: string | null
}

/**
 * 学生个人中心资料（不含管理员备注与敏感凭据，对齐 GET /api/mobile/profile）
 */
export interface MobileUserProfile {
  id: string
  username: string
  realName: string
  userType: 'student'
  avatarUrl: string | null
  mobile: string | null
  email: string | null
  college: string | null
  roles: string[]
  studentProfile: MobileStudentProfile | null
  teacherProfile: null
  lastLoginAt: string | null
  passwordChangedAt: string | null
  createTime: string
}

export interface UpdateMobileProfilePayload {
  mobile?: string | null
  email?: string | null
}

export interface ChangeMobilePasswordPayload {
  oldPassword: string
  newPassword: string
}

export interface MobileMySession {
  id: string
  clientType: 'Web' | 'Mobile'
  deviceInfo: string
  maskedIp: string | null
  loginAt: string
  lastActiveAt: string
  expiresAt: string
  current: boolean
}

export function fetchMobileProfileApi(): Promise<MobileUserProfile> {
  return http<MobileUserProfile>({
    url: '/api/mobile/profile',
    method: 'GET',
    hideErrorToast: true,
  })
}

export async function updateMobileProfileApi(payload: UpdateMobileProfilePayload): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/profile',
    method: 'PATCH',
    data: payload,
    hideErrorToast: true,
  })
}

export async function changeMobilePasswordApi(payload: ChangeMobilePasswordPayload): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/profile/change-password',
    method: 'POST',
    data: payload,
    hideErrorToast: true,
  })
}

export function fetchMobileMySessionsApi(): Promise<MobileMySession[]> {
  return http<MobileMySession[]>({
    url: '/api/mobile/profile/sessions',
    method: 'GET',
    hideErrorToast: true,
  })
}

export async function revokeMobileMySessionApi(id: string): Promise<void> {
  await httpRaw<null>({
    url: `/api/mobile/profile/sessions/${encodeURIComponent(id)}`,
    method: 'DELETE',
    withCredentials: true,
    hideErrorToast: true,
  })
}

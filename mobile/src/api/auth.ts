import { http, httpRaw } from '@/http/http'

export interface MobileLoginRequest {
  username: string
  password: string
}

export interface MobileLoginResponse {
  loginState: 'AUTHENTICATED' | 'PASSWORD_CHANGE_REQUIRED'
  accessToken?: string
  changePasswordToken?: string
  expiresIn: number
  sessionExpiresAt?: string
  sessionId?: string
}

export interface MobileAuthMeResponse {
  id: string
  username: string
  realName: string
  userType: 'student' | 'teacher' | 'admin'
  avatarUrl: string | null
  roles: string[]
  permissions: string[]
}

const COOKIE_HEADERS = {
  'X-LearnLoop-Request': '1',
}

export function loginMobileApi(payload: MobileLoginRequest): Promise<MobileLoginResponse> {
  return http<MobileLoginResponse>({
    url: '/api/mobile/auth/login',
    method: 'POST',
    data: {
      username: payload.username,
      password: payload.password,
    },
    withCredentials: true,
    skipAuthRedirect: true,
    skipAuthRefresh: true,
    hideErrorToast: true,
    header: COOKIE_HEADERS,
  })
}

export function refreshMobileApi(): Promise<MobileLoginResponse> {
  return http<MobileLoginResponse>({
    url: '/api/mobile/auth/refresh',
    method: 'POST',
    withCredentials: true,
    skipAuthRedirect: true,
    skipAuthRefresh: true,
    hideErrorToast: true,
    header: COOKIE_HEADERS,
  })
}

export async function logoutMobileApi(accessToken?: string): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/auth/logout',
    method: 'POST',
    withCredentials: true,
    skipAuthRedirect: true,
    skipAuthRefresh: true,
    hideErrorToast: true,
    header: {
      ...COOKIE_HEADERS,
      ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
    },
  })
}

export async function logoutAllMobileApi(): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/auth/logout-all',
    method: 'POST',
    withCredentials: true,
    skipAuthRedirect: true,
    skipAuthRefresh: true,
    hideErrorToast: true,
  })
}

export function fetchMobileMeApi(accessToken?: string): Promise<MobileAuthMeResponse> {
  return http<MobileAuthMeResponse>({
    url: '/api/mobile/auth/me',
    method: 'GET',
    skipAuthRedirect: true,
    hideErrorToast: true,
    header: accessToken ? { Authorization: `Bearer ${accessToken}` } : undefined,
  })
}

export async function changeRequiredPasswordMobileApi(
  changePasswordToken: string,
  newPassword: string,
): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/auth/change-required-password',
    method: 'POST',
    data: { newPassword },
    skipAuthRedirect: true,
    hideErrorToast: true,
    header: {
      ...COOKIE_HEADERS,
      'X-Password-Change-Token': changePasswordToken,
    },
  })
}

export async function cancelPasswordChangeMobileApi(changePasswordToken: string): Promise<void> {
  await httpRaw<null>({
    url: '/api/mobile/auth/cancel-password-change',
    method: 'POST',
    skipAuthRedirect: true,
    hideErrorToast: true,
    header: {
      ...COOKIE_HEADERS,
      'X-Password-Change-Token': changePasswordToken,
    },
  })
}

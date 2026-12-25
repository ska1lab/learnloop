import { request, requestRaw } from '@/utils/request'

export interface LoginRequestPayload {
  username: string
  password: string
}

export interface LoginResponsePayload {
  loginState: 'AUTHENTICATED' | 'PASSWORD_CHANGE_REQUIRED'
  accessToken?: string
  changePasswordToken?: string
  expiresIn: number
  sessionExpiresAt?: string
  sessionId?: string
}

export interface AuthMePayload {
  id: string
  username: string
  realName: string
  userType: 'teacher' | 'admin' | 'student'
  avatarUrl: string | null
  roles: string[]
  permissions: string[]
}

const COOKIE_REQUEST_HEADERS = {
  'X-LearnLoop-Request': '1',
}

export function loginWebApi(payload: LoginRequestPayload): Promise<LoginResponsePayload> {
  return request<LoginResponsePayload>({
    url: '/api/web/auth/login',
    method: 'POST',
    data: {
      username: payload.username,
      password: payload.password,
    },
    withCredentials: true,
    skipAuthRefresh: true,
    headers: COOKIE_REQUEST_HEADERS,
  })
}

export function refreshWebApi(): Promise<LoginResponsePayload> {
  return request<LoginResponsePayload>({
    url: '/api/web/auth/refresh',
    method: 'POST',
    withCredentials: true,
    skipAuthRefresh: true,
    headers: COOKIE_REQUEST_HEADERS,
  })
}

export async function logoutWebApi(accessToken?: string): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/auth/logout',
    method: 'POST',
    withCredentials: true,
    skipAuthRefresh: true,
    headers: {
      ...COOKIE_REQUEST_HEADERS,
      ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
    },
  })
}

export async function logoutAllWebApi(): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/auth/logout-all',
    method: 'POST',
    withCredentials: true,
    skipAuthRefresh: true,
  })
}

export function fetchMeApi(accessToken?: string): Promise<AuthMePayload> {
  return request<AuthMePayload>({
    url: '/api/web/auth/me',
    method: 'GET',
    headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : undefined,
  })
}

export async function changeRequiredPasswordWebApi(
  changePasswordToken: string,
  newPassword: string,
): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/auth/change-required-password',
    method: 'POST',
    data: { newPassword },
    headers: {
      ...COOKIE_REQUEST_HEADERS,
      'X-Password-Change-Token': changePasswordToken,
    },
  })
}

export async function cancelPasswordChangeWebApi(changePasswordToken: string): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/auth/cancel-password-change',
    method: 'POST',
    headers: {
      ...COOKIE_REQUEST_HEADERS,
      'X-Password-Change-Token': changePasswordToken,
    },
  })
}

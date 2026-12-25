export const LEGACY_ACCESS_TOKEN_STORAGE_KEY = 'learnloop_web_access_token'
export const LEGACY_USER_STORAGE_KEY = 'learnloop_web_user'

export type UserRole = 'teacher' | 'admin'

export interface UserInfo {
  id?: string
  username: string
  displayName: string
  realName?: string
  role: UserRole
  userType?: 'teacher' | 'admin' | 'student'
  avatarUrl?: string | null
  roles?: string[]
  permissions?: string[]
}

export function isValidUserInfo(value: unknown): value is UserInfo {
  if (!value || typeof value !== 'object') {
    return false
  }
  const candidate = value as Record<string, unknown>
  return (
    typeof candidate.username === 'string' &&
    candidate.username.trim().length > 0 &&
    typeof candidate.displayName === 'string' &&
    candidate.displayName.trim().length > 0 &&
    (candidate.role === 'teacher' || candidate.role === 'admin')
  )
}

/**
 * 无条件清除历史版本遗留的本地会话存储键，确保任何旧占位数据或伪造条目都无法恢复身份。
 */
export function purgeLegacyStoredSession(): void {
  try {
    localStorage.removeItem(LEGACY_ACCESS_TOKEN_STORAGE_KEY)
    localStorage.removeItem(LEGACY_USER_STORAGE_KEY)
  } catch {
    // 存储不可用时忽略
  }
}

export function sanitizeRedirectPath(raw: unknown, fallback = '/dashboard'): string {
  if (typeof raw !== 'string') {
    return fallback
  }
  const trimmed = raw.trim()
  if (!trimmed.startsWith('/') || trimmed.startsWith('//') || trimmed.includes('\\')) {
    return fallback
  }
  const pathname = trimmed.split(/[?#]/, 1)[0]
  if (pathname === '/login') {
    return fallback
  }
  return trimmed
}

export const ACCESS_TOKEN_STORAGE_KEY = 'learnloop_web_access_token'
export const USER_STORAGE_KEY = 'learnloop_web_user'
export const DEV_PLACEHOLDER_TOKEN_PREFIX = 'dev-local-'

export type UserRole = 'teacher' | 'admin'
export type AuthSessionKind = 'dev-preview' | 'standard'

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

export interface StoredSession {
  accessToken: string
  user: UserInfo
  kind: AuthSessionKind
}

export function resolveDevAuthEnabled(isDev: boolean, rawFlag: string | undefined): boolean {
  return isDev === true && rawFlag === 'true'
}

export function isDevAuthEnabled(): boolean {
  return import.meta.env.DEV && resolveDevAuthEnabled(true, import.meta.env.VITE_ENABLE_DEV_AUTH)
}

export function isDevPlaceholderToken(token: string): boolean {
  return token.startsWith(DEV_PLACEHOLDER_TOKEN_PREFIX)
}

export function createDevPlaceholderToken(role: UserRole): string {
  return `${DEV_PLACEHOLDER_TOKEN_PREFIX}${role}-${Date.now()}`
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

export function clearStoredSession(expectedAccessToken?: string): boolean {
  if (expectedAccessToken !== undefined) {
    const storedToken = localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)?.trim()
    if (storedToken !== expectedAccessToken.trim()) {
      return false
    }
  }
  localStorage.removeItem(ACCESS_TOKEN_STORAGE_KEY)
  localStorage.removeItem(USER_STORAGE_KEY)
  return true
}

export function writeStoredSession(accessToken: string, user: UserInfo): void {
  localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, accessToken)
  localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user))
}

export function readStoredSession(options?: { allowDevPreview?: boolean }): StoredSession | null {
  const allowDevPreview = options?.allowDevPreview ?? isDevAuthEnabled()
  const rawToken = localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)
  const rawUser = localStorage.getItem(USER_STORAGE_KEY)

  const token = typeof rawToken === 'string' ? rawToken.trim() : ''
  if (!token || !rawUser) {
    if (rawToken !== null || rawUser !== null) {
      clearStoredSession()
    }
    return null
  }

  let parsedUser: unknown
  try {
    parsedUser = JSON.parse(rawUser)
  } catch {
    clearStoredSession()
    return null
  }

  if (!isValidUserInfo(parsedUser)) {
    clearStoredSession()
    return null
  }

  const kind: AuthSessionKind = isDevPlaceholderToken(token) ? 'dev-preview' : 'standard'
  if (kind === 'dev-preview' && !allowDevPreview) {
    clearStoredSession()
    return null
  }

  return {
    accessToken: token,
    user: {
      username: parsedUser.username.trim(),
      displayName: parsedUser.displayName.trim(),
      role: parsedUser.role,
    },
    kind,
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

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import {
  ACCESS_TOKEN_STORAGE_KEY,
  USER_STORAGE_KEY,
  isDevAuthEnabled,
  readStoredSession,
  resolveDevAuthEnabled,
  sanitizeRedirectPath,
} from '@/utils/session'

function seedSession(token: string, user: unknown) {
  localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, token)
  localStorage.setItem(USER_STORAGE_KEY, typeof user === 'string' ? user : JSON.stringify(user))
}

describe('dev auth switch matrix', () => {
  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it.each([
    ['true', true],
    ['false', false],
    ['', false],
    [undefined, false],
    ['TRUE', false],
    ['1', false],
  ])('isDevAuthEnabled() evaluates VITE_ENABLE_DEV_AUTH=%s as %s in dev', (flag, expected) => {
    if (flag === undefined) {
      vi.stubEnv('VITE_ENABLE_DEV_AUTH', '')
    } else {
      vi.stubEnv('VITE_ENABLE_DEV_AUTH', flag)
    }
    expect(isDevAuthEnabled()).toBe(expected)
  })

  it('always disables preview login when isDev is false even if flag is "true"', () => {
    expect(resolveDevAuthEnabled(false, 'true')).toBe(false)
    expect(resolveDevAuthEnabled(false, 'false')).toBe(false)
    expect(resolveDevAuthEnabled(false, undefined)).toBe(false)
    expect(resolveDevAuthEnabled(false, 'invalid')).toBe(false)
  })
})

describe('session persistence and recovery', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.unstubAllEnvs()
  })

  it('clears and refuses to restore historical dev-local placeholder session when preview is disabled', () => {
    seedSession('dev-local-teacher-1700000000000', {
      username: 'teacher_demo',
      displayName: 'teacher_demo（教师预览）',
      role: 'teacher',
    })

    const session = readStoredSession({ allowDevPreview: false })

    expect(session).toBeNull()
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull()
  })

  it('allows restoring historical dev-local placeholder session when preview is enabled', () => {
    seedSession('dev-local-admin-1700000000000', {
      username: 'admin_demo',
      displayName: 'admin_demo（管理员预览）',
      role: 'admin',
    })

    const session = readStoredSession({ allowDevPreview: true })

    expect(session).not.toBeNull()
    expect(session?.kind).toBe('dev-preview')
    expect(session?.user.role).toBe('admin')
  })

  it('keeps standard session distinct from dev-preview session', () => {
    seedSession('std-jwt-token-abc', {
      username: 'real_teacher',
      displayName: '张老师',
      role: 'teacher',
    })

    const session = readStoredSession({ allowDevPreview: false })

    expect(session).not.toBeNull()
    expect(session?.kind).toBe('standard')
    expect(session?.accessToken).toBe('std-jwt-token-abc')
  })

  it.each([
    ['missing token', '', { username: 't', displayName: 'T', role: 'teacher' }],
    ['whitespace token', '   ', { username: 't', displayName: 'T', role: 'teacher' }],
    ['corrupted user JSON', 'std-token-1', '{not-json'],
    ['incomplete user object', 'std-token-1', { username: 't' }],
    ['invalid role', 'std-token-1', { username: 't', displayName: 'T', role: 'student' }],
    ['non-string displayName', 'std-token-1', { username: 't', displayName: 123, role: 'teacher' }],
    ['empty username', 'std-token-1', { username: '  ', displayName: 'T', role: 'teacher' }],
    ['null user payload', 'std-token-1', null],
  ])('safely invalidates cached session when %s', (_label, token, user) => {
    localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, token)
    if (user !== null) {
      localStorage.setItem(USER_STORAGE_KEY, typeof user === 'string' ? user : JSON.stringify(user))
    }

    const session = readStoredSession({ allowDevPreview: true })

    expect(session).toBeNull()
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull()
  })

  it('clears session if store initializes with disabled preview and dev-local token', () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    seedSession('dev-local-teacher-1700000000000', {
      username: 'teacher_demo',
      displayName: 'teacher_demo（教师预览）',
      role: 'teacher',
    })

    const authStore = useAuthStore()

    expect(authStore.isDevAuthEnabled).toBe(false)
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(authStore.user).toBeNull()
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull()
  })

  it('supports dev preview login, recovery, and manual logout', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'true')
    const authStore = useAuthStore()

    expect(authStore.isDevAuthEnabled).toBe(true)
    const user = await authStore.login({
      username: 'teacher_demo',
      password: 'password123',
      role: 'teacher',
    })

    expect(user.role).toBe('teacher')
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.isDevPreviewSession).toBe(true)
    expect(authStore.accessToken.startsWith('dev-local-')).toBe(true)

    // Simulate reload with a fresh Pinia instance
    setActivePinia(createPinia())
    const reloaded = useAuthStore()
    expect(reloaded.isAuthenticated).toBe(true)
    expect(reloaded.user?.username).toBe('teacher_demo')

    // Manual logout cannot be restored on reload
    await reloaded.logout()
    expect(reloaded.isAuthenticated).toBe(false)
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull()

    setActivePinia(createPinia())
    const afterLogout = useAuthStore()
    expect(afterLogout.isAuthenticated).toBe(false)
    expect(afterLogout.accessToken).toBe('')
  })

  it('performs real login into memory only, fetches /auth/me, and logs out bound session', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    const loginSpy = vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'real-opaque-token-xyz',
      expiresIn: 1800,
      sessionExpiresAt: '2026-12-29T08:00:00Z',
    })
    const meSpy = vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: '10001',
      username: '00admin',
      realName: '平台管理员',
      userType: 'admin',
      avatarUrl: null,
      roles: ['admin'],
      permissions: ['system:user:list', 'system:audit:list'],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const authStore = useAuthStore()
    const info = await authStore.login({
      username: ' 00admin ',
      password: 'ValidPassphrase-2026!',
    })

    expect(loginSpy).toHaveBeenCalledWith({
      username: '00admin',
      password: 'ValidPassphrase-2026!',
    })
    expect(meSpy).toHaveBeenCalledWith('real-opaque-token-xyz')
    expect(info.role).toBe('admin')
    expect(info.permissions).toEqual(['system:user:list', 'system:audit:list'])
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.isDevPreviewSession).toBe(false)
    // 真实访问令牌与用户信息仅存内存，绝不写入 localStorage
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull()

    await authStore.logout()
    expect(logoutSpy).toHaveBeenCalledWith('real-opaque-token-xyz')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(authStore.user).toBeNull()

    loginSpy.mockRestore()
    meSpy.mockRestore()
    logoutSpy.mockRestore()
  })

  it('keeps unauthenticated state when real login fails with unified credential error', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    const loginSpy = vi.spyOn(authApi, 'loginWebApi').mockRejectedValue(new Error('账号或密码错误'))

    const authStore = useAuthStore()
    await expect(
      authStore.login({
        username: 'unknown',
        password: 'wrong',
      }),
    ).rejects.toThrow('账号或密码错误')
    expect(authStore.isAuthenticated).toBe(false)
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()

    loginSpy.mockRestore()
  })

  it('refuses normal session when backend reports PASSWORD_CHANGE_REQUIRED and supports complete/cancel', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    const loginSpy = vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'PASSWORD_CHANGE_REQUIRED',
      changePasswordToken: 'restricted-token',
      expiresIn: 600,
    })
    const changeSpy = vi.spyOn(authApi, 'changeRequiredPasswordWebApi').mockResolvedValue()
    const cancelSpy = vi.spyOn(authApi, 'cancelPasswordChangeWebApi').mockResolvedValue()

    const authStore = useAuthStore()
    await expect(
      authStore.login({
        username: 'new_admin',
        password: 'temp-password',
      }),
    ).rejects.toThrow('修改密码')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(authStore.requiresPasswordChange).toBe(true)
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()

    await authStore.completeRequiredPasswordChange('safe new chinese passphrase 2026')
    expect(changeSpy).toHaveBeenCalledWith('restricted-token', 'safe new chinese passphrase 2026')
    expect(authStore.requiresPasswordChange).toBe(false)

    await expect(
      authStore.login({ username: 'new_admin', password: 'temp-password' }),
    ).rejects.toThrow('修改密码')
    await authStore.cancelRequiredPasswordChange()
    expect(cancelSpy).toHaveBeenCalledWith('restricted-token')
    expect(authStore.requiresPasswordChange).toBe(false)

    loginSpy.mockRestore()
    changeSpy.mockRestore()
    cancelSpy.mockRestore()
  })

  it('does not delete a newer session saved by another tab on delayed 401 invalidation', () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'true')

    // Tab A restores token-tab-a
    seedSession('token-tab-a', {
      username: 'teacher_a',
      displayName: '教师A',
      role: 'teacher',
    })
    const piniaTabA = createPinia()
    const authTabA = useAuthStore(piniaTabA)
    expect(authTabA.accessToken).toBe('token-tab-a')

    // Tab B replaces shared localStorage with token-tab-b
    seedSession('token-tab-b', {
      username: 'teacher_b',
      displayName: '教师B',
      role: 'admin',
    })
    const piniaTabB = createPinia()
    const authTabB = useAuthStore(piniaTabB)
    expect(authTabB.accessToken).toBe('token-tab-b')

    // Tab A receives a 401 for its own token-tab-a
    const didInvalidate = authTabA.invalidateSession('token-tab-a')
    expect(didInvalidate).toBe(true)
    expect(authTabA.isAuthenticated).toBe(false)

    // Shared localStorage must still hold Tab B's session
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBe('token-tab-b')
    expect(localStorage.getItem(USER_STORAGE_KEY)).toContain('teacher_b')
  })

  it('does not delete a newer session saved by another tab on manual logout', async () => {
    seedSession('token-tab-a', {
      username: 'teacher_a',
      displayName: '教师A',
      role: 'teacher',
    })
    const piniaTabA = createPinia()
    const authTabA = useAuthStore(piniaTabA)

    // Tab B overwrites shared localStorage with token-tab-b
    seedSession('token-tab-b', {
      username: 'teacher_b',
      displayName: '教师B',
      role: 'admin',
    })

    // Tab A clicks manual logout
    await authTabA.logout()
    expect(authTabA.isAuthenticated).toBe(false)

    // Shared localStorage must still hold Tab B's session
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBe('token-tab-b')
    expect(localStorage.getItem(USER_STORAGE_KEY)).toContain('teacher_b')
  })
})

describe('sanitizeRedirectPath', () => {
  it('allows safe internal paths and falls back on unsafe or login paths', () => {
    expect(sanitizeRedirectPath('/courses?tab=members')).toBe('/courses?tab=members')
    expect(sanitizeRedirectPath('/dashboard#health')).toBe('/dashboard#health')

    expect(sanitizeRedirectPath('//evil.com')).toBe('/dashboard')
    expect(sanitizeRedirectPath('https://evil.com')).toBe('/dashboard')
    expect(sanitizeRedirectPath('/\\evil.com')).toBe('/dashboard')
    expect(sanitizeRedirectPath('/login')).toBe('/dashboard')
    expect(sanitizeRedirectPath('/login?redirect=/courses')).toBe('/dashboard')
    expect(sanitizeRedirectPath('')).toBe('/dashboard')
    expect(sanitizeRedirectPath(undefined)).toBe('/dashboard')
  })
})

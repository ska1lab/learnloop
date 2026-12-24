import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { ApiError } from '@/utils/request'
import type { AuthSyncMessage } from '@/utils/sessionSync'
import {
  ACCESS_TOKEN_STORAGE_KEY,
  USER_STORAGE_KEY,
  isDevAuthEnabled,
  readStoredSession,
  resolveDevAuthEnabled,
  sanitizeRedirectPath,
} from '@/utils/session'

class FakeBroadcastChannel {
  static channels = new Map<string, Set<FakeBroadcastChannel>>()
  static posted: AuthSyncMessage[] = []

  readonly name: string
  private listeners = new Set<(event: MessageEvent<AuthSyncMessage>) => void>()

  constructor(name: string) {
    this.name = name
    const group = FakeBroadcastChannel.channels.get(name) ?? new Set<FakeBroadcastChannel>()
    group.add(this)
    FakeBroadcastChannel.channels.set(name, group)
  }

  addEventListener(type: string, listener: (event: MessageEvent<AuthSyncMessage>) => void) {
    if (type === 'message') {
      this.listeners.add(listener)
    }
  }

  removeEventListener(type: string, listener: (event: MessageEvent<AuthSyncMessage>) => void) {
    if (type === 'message') {
      this.listeners.delete(listener)
    }
  }

  postMessage(data: AuthSyncMessage) {
    FakeBroadcastChannel.posted.push(data)
    const group = FakeBroadcastChannel.channels.get(this.name)
    if (!group) return
    for (const target of group) {
      if (target === this) continue
      const event = { data } as MessageEvent<AuthSyncMessage>
      for (const listener of target.listeners) {
        listener(event)
      }
    }
  }

  close() {
    FakeBroadcastChannel.channels.get(this.name)?.delete(this)
    this.listeners.clear()
  }

  static reset() {
    FakeBroadcastChannel.channels.clear()
    FakeBroadcastChannel.posted = []
  }
}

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

describe('multi-tab sync, refresh lock, logout errors, and password change 100005', () => {
  const originalBroadcastChannel = globalThis.BroadcastChannel
  const originalLocks = navigator.locks

  beforeEach(() => {
    localStorage.clear()
    FakeBroadcastChannel.reset()
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: FakeBroadcastChannel,
    })
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
    FakeBroadcastChannel.reset()
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: originalBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: originalLocks,
    })
  })

  it('broadcasts SESSION_LOGGED_IN with full user and sessionExpiresAt on login', async () => {
    vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'token-login-1',
      expiresIn: 1800,
      sessionExpiresAt: '2026-12-29T08:00:00Z',
    })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: '1001',
      username: 'teacher1',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    const piniaB = createPinia()
    const authB = useAuthStore(piniaB)

    await authA.login({ username: 'teacher1', password: 'ValidPassword2026!' })

    expect(authA.sessionExpiresAt).toBe('2026-12-29T08:00:00Z')
    expect(FakeBroadcastChannel.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_IN',
        accessToken: 'token-login-1',
        expiresIn: 1800,
        sessionExpiresAt: '2026-12-29T08:00:00Z',
        user: expect.objectContaining({
          id: '1001',
          username: 'teacher1',
          permissions: ['course:view'],
        }),
      }),
    )
    expect(authB.isAuthenticated).toBe(true)
    expect(authB.accessToken).toBe('token-login-1')
    expect(authB.user?.id).toBe('1001')
    expect(authB.user?.permissions).toEqual(['course:view'])
    expect(authB.sessionExpiresAt).toBe('2026-12-29T08:00:00Z')
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
  })

  it('atomically updates accessToken, user, and permissions on SESSION_REFRESHED broadcast', () => {
    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-old-a',
      {
        id: 'u1',
        username: 'teacher_a',
        displayName: '教师A',
        role: 'teacher',
        permissions: ['course:read'],
      },
      'standard',
    )

    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    sender.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'token-new-b',
      expiresIn: 1800,
      sessionExpiresAt: '2026-12-30T00:00:00Z',
      user: {
        id: 'u2',
        username: 'admin_b',
        displayName: '管理员B',
        role: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list'],
      },
    })

    expect(authA.accessToken).toBe('token-new-b')
    expect(authA.user?.id).toBe('u2')
    expect(authA.user?.username).toBe('admin_b')
    expect(authA.user?.role).toBe('admin')
    expect(authA.user?.permissions).toEqual(['system:user:list'])
    expect(authA.sessionExpiresAt).toBe('2026-12-30T00:00:00Z')
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    sender.close()
  })

  it('ignores SESSION_REFRESHED and SESSION_LOGGED_IN broadcasts in dev-preview mode', () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'true')
    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'dev-local-teacher-1',
      { username: 'dev_t', displayName: '预览教师', role: 'teacher' },
      'dev-preview',
    )

    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    sender.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'real-token',
      expiresIn: 1800,
      user: { username: 'real', displayName: '真实用户', role: 'admin' },
    })

    expect(authA.accessToken).toBe('dev-local-teacher-1')
    expect(authA.user?.username).toBe('dev_t')
    sender.close()
  })

  it('clears session on SESSION_LOGGED_OUT only when token matches or is omitted', () => {
    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-active',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    sender.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'token-other',
    })
    expect(authA.isAuthenticated).toBe(true)

    sender.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'token-active',
    })
    expect(authA.isAuthenticated).toBe(false)
    sender.close()
  })

  it('skips second refreshWebApi call when another tab updates token before lock is acquired', async () => {
    const refreshApiSpy = vi.spyOn(authApi, 'refreshWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'should-not-be-called',
      expiresIn: 1800,
    })

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-expired-1',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        request: async <T>(_name: string, task: () => Promise<T>): Promise<T> => {
          // Simulate Tab B broadcasting its fresh token before Tab A enters the lock body
          const tabB = new FakeBroadcastChannel('learnloop_web_auth')
          tabB.postMessage({
            type: 'SESSION_REFRESHED',
            accessToken: 'token-refreshed-by-tab-b',
            expiresIn: 1800,
            sessionExpiresAt: '2026-12-30T10:00:00Z',
            user: {
              id: 'u1',
              username: 'teacher_1',
              displayName: '教师1',
              role: 'teacher',
              permissions: ['course:view'],
            },
          })
          tabB.close()
          return task()
        },
      },
    })

    const result = await authA.refreshSession()
    expect(result).toEqual({ status: 'ok', accessToken: 'token-refreshed-by-tab-b' })
    expect(refreshApiSpy).not.toHaveBeenCalled()
    expect(authA.accessToken).toBe('token-refreshed-by-tab-b')
  })

  it('aborts refreshSession with invalid when logged out while waiting for lock', async () => {
    const refreshApiSpy = vi.spyOn(authApi, 'refreshWebApi')

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-expired-1',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        request: async <T>(_name: string, task: () => Promise<T>): Promise<T> => {
          const tabB = new FakeBroadcastChannel('learnloop_web_auth')
          tabB.postMessage({
            type: 'SESSION_LOGGED_OUT',
            accessToken: 'token-expired-1',
          })
          tabB.close()
          return task()
        },
      },
    })

    const result = await authA.refreshSession()
    expect(result).toEqual({ status: 'invalid' })
    expect(refreshApiSpy).not.toHaveBeenCalled()
    expect(authA.isAuthenticated).toBe(false)
  })

  it.each([
    [
      '503',
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
    ],
    [
      '429',
      new ApiError({ kind: 'rate_limited', code: 429, httpStatus: 429, message: '请求过于频繁' }),
    ],
    ['network', new ApiError({ kind: 'network', code: null, message: '无法连接后端服务' })],
    ['timeout', new ApiError({ kind: 'timeout', code: null, message: '请求超时' })],
  ])('refreshSession returns transient and preserves session on %s', async (_label, err) => {
    vi.spyOn(authApi, 'refreshWebApi').mockRejectedValue(err)

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-current',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    const result = await authA.refreshSession()
    expect(result.status).toBe('transient')
    expect(authA.isAuthenticated).toBe(true)
    expect(authA.accessToken).toBe('token-current')
  })

  it('refreshSession returns invalid on 401/100004 from refreshWebApi', async () => {
    vi.spyOn(authApi, 'refreshWebApi').mockRejectedValue(
      new ApiError({
        kind: 'unauthorized',
        code: 100004,
        httpStatus: 401,
        message: '刷新令牌失效',
      }),
    )

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-current',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    const result = await authA.refreshSession()
    expect(result).toEqual({ status: 'invalid' })
  })

  it('refreshSession returns transient when post-refresh fetchMeApi fails transiently', async () => {
    vi.spyOn(authApi, 'refreshWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'token-new',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'fetchMeApi').mockRejectedValue(
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
    )

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-current',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    const result = await authA.refreshSession()
    expect(result.status).toBe('transient')
    expect(authA.isAuthenticated).toBe(true)
    expect(authA.accessToken).toBe('token-current')
  })

  it('keeps local session and rejects when logout fails with network or 503 error', async () => {
    const netErr = new ApiError({
      kind: 'service_unavailable',
      code: 503,
      httpStatus: 503,
      message: '服务暂不可用',
    })
    vi.spyOn(authApi, 'logoutWebApi').mockRejectedValue(netErr)

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-active',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    await expect(authA.logout()).rejects.toBe(netErr)
    expect(authA.isAuthenticated).toBe(true)
    expect(authA.accessToken).toBe('token-active')
    expect(FakeBroadcastChannel.posted.filter((m) => m.type === 'SESSION_LOGGED_OUT')).toHaveLength(
      0,
    )
  })

  it('clears local session idempotently when logout receives 401 or 100003', async () => {
    vi.spyOn(authApi, 'logoutWebApi').mockRejectedValue(
      new ApiError({ kind: 'unauthorized', code: 100003, httpStatus: 401, message: '会话已撤销' }),
    )

    const piniaA = createPinia()
    const authA = useAuthStore(piniaA)
    authA.setSession(
      'token-revoked',
      { id: 'u1', username: 'teacher_1', displayName: '教师1', role: 'teacher' },
      'standard',
    )

    await authA.logout()
    expect(authA.isAuthenticated).toBe(false)
    expect(authA.accessToken).toBe('')
    expect(FakeBroadcastChannel.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_OUT',
        accessToken: 'token-revoked',
        userId: 'u1',
        syncOrder: expect.any(Number),
        senderId: expect.stringMatching(/^web-/),
      }),
    )
  })

  it('clears pending password change token on 100005 and preserves it on 100012 or 503', async () => {
    vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'PASSWORD_CHANGE_REQUIRED',
      changePasswordToken: 'restricted-tok-1',
      expiresIn: 600,
    })

    const authStore = useAuthStore()
    await expect(authStore.login({ username: 'admin', password: 'tmp' })).rejects.toThrow(
      '修改密码',
    )
    expect(authStore.requiresPasswordChange).toBe(true)

    const changeSpy = vi.spyOn(authApi, 'changeRequiredPasswordWebApi')

    // 100012 policy violation preserves pending state
    changeSpy.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 100012,
        businessCode: 100012,
        httpStatus: 400,
        message: '密码不符合复杂度要求',
      }),
    )
    await expect(authStore.completeRequiredPasswordChange('short')).rejects.toThrow(
      '密码不符合复杂度要求',
    )
    expect(authStore.requiresPasswordChange).toBe(true)
    expect(authStore.pendingPasswordChangeToken).toBe('restricted-tok-1')

    // 503 service unavailable preserves pending state
    changeSpy.mockRejectedValueOnce(
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
    )
    await expect(
      authStore.completeRequiredPasswordChange('valid passphrase 2026!'),
    ).rejects.toThrow('服务暂不可用')
    expect(authStore.requiresPasswordChange).toBe(true)
    expect(authStore.pendingPasswordChangeToken).toBe('restricted-tok-1')

    // 100005 clears pending state and gives clear re-login message
    changeSpy.mockRejectedValueOnce(
      new ApiError({
        kind: 'unauthorized',
        code: 100005,
        businessCode: 100005,
        httpStatus: 401,
        message: '受限改密凭据无效',
      }),
    )
    await expect(
      authStore.completeRequiredPasswordChange('valid passphrase 2026!'),
    ).rejects.toThrow('受限凭据已过期或失效，请重新登录')
    expect(authStore.requiresPasswordChange).toBe(false)
    expect(authStore.pendingPasswordChangeToken).toBe('')
    expect(authStore.pendingPasswordChangeExpiresIn).toBe(0)
  })

  it('does not broadcast wildcard SESSION_LOGGED_OUT when logged out or accept empty token logout broadcast', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    const authStore = useAuthStore(createPinia())
    await authStore.logout()
    expect(
      FakeBroadcastChannel.posted.some(
        (m) => (m as { type?: string }).type === 'SESSION_LOGGED_OUT',
      ),
    ).toBe(false)

    authStore.setSession(
      'active-web-tok',
      {
        id: '10',
        username: 'T10001',
        displayName: '张老师',
        role: 'teacher',
      },
      'standard',
    )
    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    sender.postMessage({ type: 'SESSION_LOGGED_OUT', accessToken: '' })
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('active-web-tok')
    sender.close()
  })

  it('does not resurrect session when cold-start refresh finishes after login and logout', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    let resolveRefresh!: (val: authApi.LoginResponsePayload) => void
    vi.spyOn(authApi, 'refreshWebApi').mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveRefresh = resolve
        }),
    )
    const meSpy = vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: '10',
      username: 'T10001',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

    const authStore = useAuthStore(createPinia())
    expect(authStore.accessToken).toBe('')
    const pendingRefresh = authStore.refreshSession()

    // 模拟冷启动刷新飞行期间用户完成一次登录再登出（accessToken 回到 ''，但 sessionVersion 已递增）
    authStore.setSession(
      'temp-login-tok',
      {
        id: '10',
        username: 'T10001',
        displayName: '张老师',
        role: 'teacher',
      },
      'standard',
    )
    authStore.invalidateSession('temp-login-tok')
    expect(authStore.accessToken).toBe('')

    resolveRefresh({
      loginState: 'AUTHENTICATED',
      accessToken: 'stale-cold-start-tok',
      expiresIn: 1800,
    })

    const result = await pendingRefresh
    expect(result).toEqual({ status: 'invalid' })
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(meSpy).not.toHaveBeenCalled()
  })
})

describe('R02 cross-tab session lifecycle consistency', () => {
  const originalBroadcastChannel = globalThis.BroadcastChannel
  const originalLocks = navigator.locks

  function createDeferred<T>() {
    let resolve!: (value: T) => void
    let reject!: (reason?: unknown) => void
    const promise = new Promise<T>((res, rej) => {
      resolve = res
      reject = rej
    })
    return { promise, resolve, reject }
  }

  function createSerializingLock() {
    let tail: Promise<unknown> = Promise.resolve()
    const acquiredNames: string[] = []
    const lockApi = {
      request: async <T>(name: string, task: () => Promise<T>): Promise<T> => {
        acquiredNames.push(name)
        const prev = tail
        let release!: () => void
        tail = new Promise<void>((res) => {
          release = res
        })
        await prev
        try {
          return await task()
        } finally {
          release()
        }
      },
    }
    return { lockApi, acquiredNames }
  }

  beforeEach(() => {
    localStorage.clear()
    FakeBroadcastChannel.reset()
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: FakeBroadcastChannel,
    })
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
    FakeBroadcastChannel.reset()
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: originalBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: originalLocks,
    })
  })

  it('uses isolated web channel and session lock names for login, refresh, and logout', async () => {
    const { lockApi, acquiredNames } = createSerializingLock()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: lockApi,
    })
    vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'web-tok-1',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u1',
      username: 'teacher1',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })
    vi.spyOn(authApi, 'refreshWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'web-tok-2',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    await store.login({ username: 'teacher1', password: 'Password-2026!' })
    await store.refreshSession()
    await store.logout()

    expect(acquiredNames).toEqual([
      'learnloop_web_auth_session',
      'learnloop_web_auth_session',
      'learnloop_web_auth_session',
    ])
    expect(FakeBroadcastChannel.channels.has('learnloop_web_auth')).toBe(true)
    expect(FakeBroadcastChannel.channels.has('learnloop_mobile_auth')).toBe(false)
  })

  it('switches cleanly from account A to account B and updates all identity and permission fields', async () => {
    const loginSpy = vi
      .spyOn(authApi, 'loginWebApi')
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-a',
        expiresIn: 1800,
      })
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-b',
        expiresIn: 1800,
      })
    vi.spyOn(authApi, 'fetchMeApi')
      .mockResolvedValueOnce({
        id: 'u-a',
        username: 'teacher_a',
        realName: '甲老师',
        userType: 'teacher',
        avatarUrl: null,
        roles: ['teacher'],
        permissions: ['course:read'],
      })
      .mockResolvedValueOnce({
        id: 'u-b',
        username: 'admin_b',
        realName: '乙管理员',
        userType: 'admin',
        avatarUrl: null,
        roles: ['admin'],
        permissions: ['system:user:list', 'system:audit:list'],
      })

    const store = useAuthStore(createPinia())
    await store.login({ username: 'teacher_a', password: 'PasswordA-2026!' })
    const epochAfterA = store.loginEpoch
    expect(store.user?.id).toBe('u-a')
    expect(store.user?.permissions).toEqual(['course:read'])

    await store.login({ username: 'admin_b', password: 'PasswordB-2026!' })
    expect(loginSpy).toHaveBeenCalledTimes(2)
    expect(store.accessToken).toBe('tok-b')
    expect(store.user?.id).toBe('u-b')
    expect(store.user?.role).toBe('admin')
    expect(store.user?.permissions).toEqual(['system:user:list', 'system:audit:list'])
    expect(store.loginEpoch).toBeGreaterThan(epochAfterA)
  })

  it('creates a new distinct session when the same user logs in twice sequentially', async () => {
    vi.spyOn(authApi, 'loginWebApi')
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-same-user-1',
        expiresIn: 1800,
      })
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-same-user-2',
        expiresIn: 1800,
      })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u-same',
      username: 'teacher_same',
      realName: '同账号教师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })

    const store = useAuthStore(createPinia())
    await store.login({ username: 'teacher_same', password: 'Password-2026!' })
    const epoch1 = store.loginEpoch
    await store.login({ username: 'teacher_same', password: 'Password-2026!' })

    expect(store.loginEpoch).toBe(epoch1 + 1)
    expect(store.accessToken).toBe('tok-same-user-2')
    expect(store.invalidateSession('tok-same-user-1')).toBe(false)

    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    sender.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'tok-same-user-1',
      userId: 'u-same',
      syncOrder: Date.now() * 1000 + 999999,
      senderId: 'web-peer-1',
    })
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-same-user-2')
    sender.close()
  })

  it('prevents delayed /me from Login A from overwriting completed Login B', async () => {
    const meADeferred = createDeferred<authApi.AuthMePayload>()
    vi.spyOn(authApi, 'loginWebApi')
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-login-a',
        expiresIn: 1800,
      })
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-login-b',
        expiresIn: 1800,
      })
    vi.spyOn(authApi, 'fetchMeApi')
      .mockImplementationOnce(() => meADeferred.promise)
      .mockResolvedValueOnce({
        id: 'u-b',
        username: 'teacher_b',
        realName: '教师B',
        userType: 'teacher',
        avatarUrl: null,
        roles: ['teacher'],
        permissions: ['course:b'],
      })

    // 使用直通锁模拟跨标签页并发交错时，旧登录 /me 不得覆盖新登录
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        request: (_name: string, task: () => Promise<unknown>) => task(),
      },
    })

    const store = useAuthStore(createPinia())
    const loginAPromise = store.login({ username: 'teacher_a', password: 'PasswordA-2026!' })
    await Promise.resolve()
    const loginBUser = await store.login({ username: 'teacher_b', password: 'PasswordB-2026!' })
    expect(loginBUser.id).toBe('u-b')
    expect(store.accessToken).toBe('tok-login-b')

    const postedBefore = FakeBroadcastChannel.posted.length
    meADeferred.resolve({
      id: 'u-a',
      username: 'teacher_a',
      realName: '教师A',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:a'],
    })

    await expect(loginAPromise).rejects.toThrow('登录状态已变更')
    expect(store.accessToken).toBe('tok-login-b')
    expect(store.user?.id).toBe('u-b')
    expect(FakeBroadcastChannel.posted).toHaveLength(postedBefore)
  })

  it('prevents delayed old refresh success and delayed 401 from affecting a newer login', async () => {
    const refreshDeferred1 = createDeferred<authApi.LoginResponsePayload>()
    const refreshDeferred2 = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi')
      .mockImplementationOnce(() => refreshDeferred1.promise)
      .mockImplementationOnce(() => refreshDeferred2.promise)
    const meSpy = vi.spyOn(authApi, 'fetchMeApi')

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-old',
      { id: 'u-same', username: 'teacher_same', displayName: '同账号教师', role: 'teacher' },
      'standard',
    )

    const sender = new FakeBroadcastChannel('learnloop_web_auth')

    // Case 1: 旧 refresh 成功后才返回，但期间另一标签已重新登录（同账号新会话）
    const p1 = store.refreshSession()
    sender.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'tok-new-login-1',
      expiresIn: 1800,
      user: { id: 'u-same', username: 'teacher_same', displayName: '同账号教师', role: 'teacher' },
      syncOrder: Date.now() * 1000 + 100,
      senderId: 'web-tab-b',
    })
    refreshDeferred1.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-stale-refresh',
      expiresIn: 1800,
    })
    expect(await p1).toEqual({ status: 'invalid' })
    expect(store.accessToken).toBe('tok-new-login-1')
    expect(meSpy).not.toHaveBeenCalled()

    // Case 2: 旧 refresh 401 延迟返回，不得清空新登录
    const p2 = store.refreshSession()
    await Promise.resolve()
    sender.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'tok-new-login-2',
      expiresIn: 1800,
      user: { id: 'u-b', username: 'teacher_b', displayName: '教师B', role: 'teacher' },
      syncOrder: Date.now() * 1000 + 200,
      senderId: 'web-tab-b',
    })
    refreshDeferred2.reject(
      new ApiError({ kind: 'unauthorized', code: 100004, httpStatus: 401, message: '过期' }),
    )
    expect(await p2).toEqual({ status: 'invalid' })
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-new-login-2')
    sender.close()
  })

  it('skips stale logout request when a new login arrives while waiting for the session lock', async () => {
    const logoutApiSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-old-a',
      { id: 'u-a', username: 'teacher_a', displayName: '教师A', role: 'teacher' },
      'standard',
    )

    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        request: async <T>(_name: string, task: () => Promise<T>): Promise<T> => {
          const tabB = new FakeBroadcastChannel('learnloop_web_auth')
          tabB.postMessage({
            type: 'SESSION_LOGGED_IN',
            accessToken: 'tok-new-b',
            expiresIn: 1800,
            user: { id: 'u-b', username: 'teacher_b', displayName: '教师B', role: 'teacher' },
            syncOrder: Date.now() * 1000 + 500,
            senderId: 'web-tab-b',
          })
          tabB.close()
          return task()
        },
      },
    })

    await store.logout()
    expect(logoutApiSpy).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-new-b')
    expect(FakeBroadcastChannel.posted.filter((m) => m.type === 'SESSION_LOGGED_OUT')).toHaveLength(
      0,
    )
  })

  it('ignores delayed older SESSION_LOGGED_IN, SESSION_REFRESHED, and SESSION_LOGGED_OUT broadcasts by syncOrder', () => {
    const store = useAuthStore(createPinia())
    const sender = new FakeBroadcastChannel('learnloop_web_auth')
    const baseOrder = Date.now() * 1000 + 10000

    sender.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'tok-latest',
      expiresIn: 1800,
      user: { id: 'u2', username: 'latest', displayName: '最新用户', role: 'admin' },
      syncOrder: baseOrder,
      senderId: 'web-tab-b',
    })
    expect(store.accessToken).toBe('tok-latest')

    sender.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'tok-old-login',
      expiresIn: 1800,
      user: { id: 'u1', username: 'old', displayName: '旧用户', role: 'teacher' },
      syncOrder: baseOrder - 10,
      senderId: 'web-tab-a',
    })
    sender.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'tok-old-refresh',
      expiresIn: 1800,
      user: { id: 'u1', username: 'old', displayName: '旧用户', role: 'teacher' },
      syncOrder: baseOrder - 5,
      senderId: 'web-tab-a',
    })
    sender.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'tok-latest',
      userId: 'u2',
      syncOrder: baseOrder - 1,
      senderId: 'web-tab-a',
    })

    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-latest')
    expect(store.user?.id).toBe('u2')
    sender.close()
  })

  it('serializes concurrent multi-tab restoreSession calls via Web Lock without double rotation', async () => {
    const { lockApi } = createSerializingLock()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: lockApi,
    })

    const refreshSpy = vi.spyOn(authApi, 'refreshWebApi').mockImplementation(async () => {
      await new Promise((r) => setTimeout(r, 10))
      return {
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-restored-once',
        expiresIn: 1800,
      }
    })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u1',
      username: 'teacher1',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    const [okA, okB] = await Promise.all([tabA.restoreSession(), tabB.restoreSession()])

    expect(okA).toBe(true)
    expect(okB).toBe(true)
    expect(refreshSpy).toHaveBeenCalledTimes(1)
    expect(tabA.accessToken).toBe('tok-restored-once')
    expect(tabB.accessToken).toBe('tok-restored-once')
  })

  it('handles refresh during login without deadlocking and preserves state on transient login failure', async () => {
    const loginDeferred = createDeferred<authApi.LoginResponsePayload>()
    const { lockApi } = createSerializingLock()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: lockApi,
    })
    vi.spyOn(authApi, 'loginWebApi').mockImplementationOnce(() => loginDeferred.promise)

    const store = useAuthStore(createPinia())
    const loginPromise = store.login({ username: 'teacher1', password: 'Password-2026!' })
    await Promise.resolve()

    const duringLoginRefresh = await store.refreshSession()
    expect(duringLoginRefresh).toEqual({ status: 'invalid' })

    loginDeferred.reject(
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
    )
    await expect(loginPromise).rejects.toThrow('服务暂不可用')
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBe('')
  })

  it('reports missing BroadcastChannel and navigator.locks capabilities and warns once each', async () => {
    vi.resetModules()
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {})
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: undefined,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: undefined,
    })

    const syncMod = await import('@/utils/sessionSync')
    expect(syncMod.getAuthSyncCapabilities()).toEqual({
      broadcastChannel: false,
      webLocks: false,
    })

    const ch1 = syncMod.createAuthSyncChannel(() => {})
    const ch2 = syncMod.createAuthSyncChannel(() => {})
    ch1.post({ type: 'SESSION_LOGGED_OUT', accessToken: 'tok-1' })
    ch1.close()
    ch2.close()

    await syncMod.withSessionLock(async () => 'ok-1')
    await syncMod.withSessionLock(async () => 'ok-2')

    expect(warnSpy).toHaveBeenCalledTimes(2)
    expect(String(warnSpy.mock.calls[0]?.[0])).toContain('BroadcastChannel')
    expect(String(warnSpy.mock.calls[1]?.[0])).toContain('Web Locks')
  })
})

describe('R07 logout intent across token rotation and R08 in-page serial fallback queue', () => {
  const originalBroadcastChannel = globalThis.BroadcastChannel
  const originalLocks = navigator.locks

  function createSerializingLock() {
    let tail: Promise<void> = Promise.resolve()
    return {
      request<T>(_name: string, task: () => Promise<T>): Promise<T> {
        let release!: () => void
        const prev = tail
        tail = new Promise<void>((resolve) => {
          release = resolve
        })
        return prev.then(async () => {
          try {
            return await task()
          } finally {
            release()
          }
        })
      },
    }
  }

  function createDeferred<T>() {
    let resolve!: (val: T) => void
    let reject!: (err: unknown) => void
    const promise = new Promise<T>((res, rej) => {
      resolve = res
      reject = rej
    })
    return { promise, resolve, reject }
  }

  class FakeBroadcastChannel {
    static instances: FakeBroadcastChannel[] = []
    static posted: unknown[] = []
    name: string
    listeners: Array<(event: MessageEvent) => void> = []
    constructor(name: string) {
      this.name = name
      FakeBroadcastChannel.instances.push(this)
    }
    addEventListener(type: string, listener: (event: MessageEvent) => void) {
      if (type === 'message') this.listeners.push(listener)
    }
    postMessage(data: unknown) {
      FakeBroadcastChannel.posted.push(data)
      for (const inst of FakeBroadcastChannel.instances) {
        if (inst !== this && inst.name === this.name) {
          for (const listener of inst.listeners) {
            listener({ data } as MessageEvent)
          }
        }
      }
    }
    close() {
      FakeBroadcastChannel.instances = FakeBroadcastChannel.instances.filter((i) => i !== this)
    }
  }

  beforeEach(() => {
    localStorage.clear()
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    FakeBroadcastChannel.instances = []
    FakeBroadcastChannel.posted = []
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: FakeBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: createSerializingLock(),
    })
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: originalBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: originalLocks,
    })
  })

  it('R07-T01: executes queued logout with rotated Token B when same-session refresh finishes first', async () => {
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u-1',
      username: 'T10001',
      realName: '教师甲',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-a',
      { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
    )
    const epochBefore = store.loginEpoch

    const refreshPromise = store.refreshSession()
    await Promise.resolve()
    const logoutPromise = store.logout()

    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-b',
      expiresIn: 1800,
    })

    expect(await refreshPromise).toEqual({ status: 'ok', accessToken: 'tok-b' })
    expect(await logoutPromise).toBe(true)
    expect(store.loginEpoch).toBe(epochBefore)
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('tok-b')
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBe('')
    expect(store.user).toBeNull()
    expect(FakeBroadcastChannel.posted).toContainEqual(
      expect.objectContaining({ type: 'SESSION_LOGGED_OUT', accessToken: 'tok-b' }),
    )
  })

  it('R07-T02: executes queued logout after peer tab completes same-session refresh', async () => {
    const lockHeld = createDeferred<void>()
    let lockCalls = 0
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          lockCalls += 1
          if (lockCalls === 1) {
            await lockHeld.promise
          }
          return task()
        },
      },
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    tabA.setSession(
      'tok-shared-1',
      { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
    )
    tabB.setSession(
      'tok-shared-1',
      { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
    )

    const logoutPromise = tabA.logout()
    const peer = new FakeBroadcastChannel('learnloop_web_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'tok-shared-2',
      expiresIn: 1800,
      user: { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      syncOrder: Date.now() * 1000 + 50,
      senderId: 'web-peer-b',
    })
    lockHeld.resolve()

    expect(await logoutPromise).toBe(true)
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('tok-shared-2')
    expect(tabA.isAuthenticated).toBe(false)
    expect(tabB.isAuthenticated).toBe(false)
    peer.close()
  })

  it('R07-T03 & R07-T04: protects new login (different user or same user) when old logout resumes', async () => {
    for (const nextUser of [
      { id: 'u-2', username: 'T10002', displayName: '教师乙', role: 'teacher' as const },
      { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' as const },
    ]) {
      FakeBroadcastChannel.posted = []
      const lockGate = createDeferred<void>()
      Object.defineProperty(navigator, 'locks', {
        configurable: true,
        writable: true,
        value: {
          async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
            await lockGate.promise
            return task()
          },
        },
      })
      const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()
      const store = useAuthStore(createPinia())
      store.setSession(
        'tok-old-session',
        { id: 'u-1', username: 'T10001', displayName: '教师甲', role: 'teacher' },
        'standard',
      )

      const logoutPromise = store.logout()
      const peer = new FakeBroadcastChannel('learnloop_web_auth')
      peer.postMessage({
        type: 'SESSION_LOGGED_IN',
        accessToken: 'tok-new-session',
        expiresIn: 1800,
        user: nextUser,
        syncOrder: Date.now() * 1000 + 500,
        senderId: 'web-peer-new',
      })
      lockGate.resolve()

      expect(await logoutPromise).toBe(false)
      expect(logoutSpy).not.toHaveBeenCalled()
      expect(store.isAuthenticated).toBe(true)
      expect(store.accessToken).toBe('tok-new-session')
      expect(store.user?.id).toBe(nextUser.id)
      expect(
        FakeBroadcastChannel.posted.some(
          (m) => (m as { type?: string }).type === 'SESSION_LOGGED_OUT',
        ),
      ).toBe(false)
      peer.close()
      logoutSpy.mockRestore()
    }
  })

  it('R07-T05: handles refresh invalid, 503, and network failure ahead of queued logout', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    // Case 1: refresh returns 401/100004 (invalid) -> logout still clears idempotently
    const d1 = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => d1.promise)
    const s1 = useAuthStore(createPinia())
    s1.setSession(
      'tok-1',
      { id: 'u-1', username: 'T1', displayName: 'T1', role: 'teacher' },
      'standard',
    )
    const r1 = s1.refreshSession()
    await Promise.resolve()
    const l1 = s1.logout()
    d1.reject(
      new ApiError({ kind: 'unauthorized', code: 100004, httpStatus: 401, message: '失效' }),
    )
    expect(await r1).toEqual({ status: 'invalid' })
    expect(await l1).toBe(true)
    expect(s1.isAuthenticated).toBe(false)
    expect(logoutSpy).toHaveBeenCalledWith('tok-1')

    // Case 2 & 3: refresh returns 503 or network error -> queued logout still runs cleanly
    for (const err of [
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
      new ApiError({ kind: 'network', code: null, message: '网络断开' }),
    ]) {
      logoutSpy.mockClear()
      const d = createDeferred<authApi.LoginResponsePayload>()
      vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => d.promise)
      const s = useAuthStore(createPinia())
      s.setSession(
        'tok-t',
        { id: 'u-1', username: 'T1', displayName: 'T1', role: 'teacher' },
        'standard',
      )
      const rp = s.refreshSession()
      await Promise.resolve()
      const lp = s.logout()
      d.reject(err)
      expect((await rp).status).toBe('transient')
      expect(await lp).toBe(true)
      expect(logoutSpy).toHaveBeenCalledTimes(1)
      expect(logoutSpy).toHaveBeenCalledWith('tok-t')
      expect(s.isAuthenticated).toBe(false)
    }
  })

  it('R07-T06 & R07-T07: deduplicates rapid logout clicks and preserves session on 500/503/network/timeout', async () => {
    const logoutDeferred = createDeferred<void>()
    const logoutSpy = vi
      .spyOn(authApi, 'logoutWebApi')
      .mockImplementationOnce(() => logoutDeferred.promise)
    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-dup',
      { id: 'u-1', username: 'T1', displayName: 'T1', role: 'teacher' },
      'standard',
    )
    const p1 = store.logout()
    const p2 = store.logout()
    logoutDeferred.resolve()
    expect(await Promise.all([p1, p2])).toEqual([true, true])
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(
      FakeBroadcastChannel.posted.filter(
        (m) => (m as { type?: string }).type === 'SESSION_LOGGED_OUT',
      ),
    ).toHaveLength(1)

    for (const err of [
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
      new ApiError({ kind: 'timeout', code: null, message: '请求超时' }),
      new ApiError({ kind: 'http', code: 500, httpStatus: 500, message: '内部错误' }),
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '服务暂不可用',
      }),
    ]) {
      FakeBroadcastChannel.posted = []
      logoutSpy.mockRejectedValueOnce(err)
      const s = useAuthStore(createPinia())
      s.setSession(
        'tok-keep',
        { id: 'u-1', username: 'T1', displayName: 'T1', role: 'teacher' },
        'standard',
      )
      await expect(s.logout()).rejects.toBe(err)
      expect(s.isAuthenticated).toBe(true)
      expect(s.accessToken).toBe('tok-keep')
      expect(FakeBroadcastChannel.posted).toHaveLength(0)
    }
  })

  it('R08-T01..T03 & T06: fallback queue runs tasks serially, recovers from sync/async errors, and works without BroadcastChannel', async () => {
    vi.resetModules()
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {})
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: undefined,
    })
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: undefined,
    })

    const syncMod = await import('@/utils/sessionSync')
    const events: string[] = []
    let active = 0
    let maxActive = 0

    const dA = createDeferred<void>()
    const dB = createDeferred<void>()

    const taskA = syncMod.withSessionLock(async () => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('A-start')
      await dA.promise
      events.push('A-end')
      active -= 1
      throw new Error('async-boom')
    })
    const taskSyncErr = syncMod.withSessionLock(() => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('S-throw')
      active -= 1
      throw new Error('sync-boom')
    })
    const taskB = syncMod.withSessionLock(async () => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('B-start')
      await dB.promise
      events.push('B-end')
      active -= 1
      return 'result-B'
    })
    const taskC = syncMod.withSessionLock(async () => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('C')
      active -= 1
      return 42
    })

    await Promise.resolve()
    expect(events).toEqual(['A-start'])

    dA.resolve()
    await expect(taskA).rejects.toThrow('async-boom')
    await expect(taskSyncErr).rejects.toThrow('sync-boom')
    await Promise.resolve()
    expect(events).toEqual(['A-start', 'A-end', 'S-throw', 'B-start'])

    dB.resolve()
    expect(await taskB).toBe('result-B')
    expect(await taskC).toBe(42)
    expect(maxActive).toBe(1)
    expect(events).toEqual(['A-start', 'A-end', 'S-throw', 'B-start', 'B-end', 'C'])
    syncMod.createAuthSyncChannel(() => {})
    expect(warnSpy).toHaveBeenCalledTimes(2)
  })

  it('R08-T04 & T05: serializes real auth ops without Web Locks and never retries throwing task with Web Locks', async () => {
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: undefined,
    })
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u-1',
      username: 'T1',
      realName: 'T1',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-a',
      { id: 'u-1', username: 'T1', displayName: 'T1', role: 'teacher' },
      'standard',
    )
    const rp = store.refreshSession()
    const lp = store.logout()
    await Promise.resolve()
    expect(logoutSpy).not.toHaveBeenCalled()

    refreshDeferred.resolve({ loginState: 'AUTHENTICATED', accessToken: 'tok-b', expiresIn: 1800 })
    expect(await rp).toEqual({ status: 'ok', accessToken: 'tok-b' })
    expect(await lp).toBe(true)
    expect(logoutSpy).toHaveBeenCalledWith('tok-b')

    // R08-T05: With Web Locks present, throwing task runs exactly once with terminal lock name
    const reqSpy = vi.fn(async (_name: string, task: () => Promise<unknown>) => task())
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: { request: reqSpy },
    })
    const syncMod = await import('@/utils/sessionSync')
    let runs = 0
    await expect(
      syncMod.withSessionLock(async () => {
        runs += 1
        throw new Error('once-only')
      }),
    ).rejects.toThrow('once-only')
    expect(runs).toBe(1)
    expect(reqSpy).toHaveBeenCalledWith('learnloop_web_auth_session', expect.any(Function))
  })
})

describe('R10 session ownership across token refresh (C01-C03, C05, C11)', () => {
  const originalBroadcastChannel = globalThis.BroadcastChannel
  const originalLocks = navigator.locks

  function createSerializingLock() {
    let busy = false
    const waiters: Array<() => void> = []
    return {
      request<T>(_name: string, task: () => Promise<T>): Promise<T> {
        const run = (): Promise<T> => {
          busy = true
          let p: Promise<T>
          try {
            p = Promise.resolve(task())
          } catch (err) {
            p = Promise.reject(err)
          }
          return p.finally(() => {
            const next = waiters.shift()
            if (next) next()
            else busy = false
          })
        }
        if (!busy) return run()
        return new Promise<T>((res, rej) => {
          waiters.push(() => run().then(res, rej))
        })
      },
    }
  }

  function createDeferred<T>() {
    let resolve!: (val: T) => void
    let reject!: (err: unknown) => void
    const promise = new Promise<T>((res, rej) => {
      resolve = res
      reject = rej
    })
    return { promise, resolve, reject }
  }

  class FakeBroadcastChannel {
    static instances: FakeBroadcastChannel[] = []
    static posted: unknown[] = []
    name: string
    listeners: Array<(event: MessageEvent) => void> = []
    constructor(name: string) {
      this.name = name
      FakeBroadcastChannel.instances.push(this)
    }
    addEventListener(type: string, listener: (event: MessageEvent) => void) {
      if (type === 'message') this.listeners.push(listener)
    }
    postMessage(data: unknown) {
      FakeBroadcastChannel.posted.push(data)
      for (const inst of FakeBroadcastChannel.instances) {
        if (inst !== this && inst.name === this.name) {
          for (const listener of inst.listeners) {
            listener({ data } as MessageEvent)
          }
        }
      }
    }
    close() {
      FakeBroadcastChannel.instances = FakeBroadcastChannel.instances.filter((i) => i !== this)
    }
  }

  beforeEach(() => {
    localStorage.clear()
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    FakeBroadcastChannel.instances = []
    FakeBroadcastChannel.posted = []
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: FakeBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: createSerializingLock(),
    })
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: originalBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: originalLocks,
    })
  })

  it('R10-T01: local refresh switching account A -> B cancels queued logout from A', async () => {
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-b',
      username: 'T10002',
      realName: '教师乙',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list'],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const epochBefore = store.loginEpoch

    const rp = store.refreshSession()
    const lp = store.logout()

    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-b1',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-b1')
    expect(store.user?.id).toBe('u-b')
    expect(store.user?.permissions).toEqual(['system:user:list'])
    expect(store.sessionId).toBe('202')
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(
      FakeBroadcastChannel.posted.some(
        (m) => (m as { type?: string }).type === 'SESSION_LOGGED_OUT',
      ),
    ).toBe(false)
  })

  it('R10-T02: peer SESSION_REFRESHED switching account A -> B cancels queued logout from A', async () => {
    const gate = createDeferred<void>()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await gate.promise
          return task()
        },
      },
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const epochBefore = store.loginEpoch
    const lp = store.logout()

    const peer = new FakeBroadcastChannel('learnloop_web_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'tok-b1',
      expiresIn: 1800,
      sessionId: '202',
      user: {
        id: 'u-b',
        username: 'T10002',
        displayName: '教师乙',
        role: 'admin',
        roles: ['teacher', 'admin'],
        permissions: ['system:user:list'],
      },
      syncOrder: Date.now() * 1000 + 100,
      senderId: 'web-peer-b',
    })
    gate.resolve()

    expect(await lp).toBe(false)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-b1')
    expect(store.user?.id).toBe('u-b')
    expect(store.user?.permissions).toEqual(['system:user:list'])
    expect(store.sessionId).toBe('202')
    peer.close()
  })

  it('R10-T03 & T04: same sessionId rotation (local or peer) keeps logout intent and uses Token A2', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    // Local rotation (same sessionId=101)
    const d = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => d.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-a',
      username: 'T10001',
      realName: '教师甲',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })
    const s1 = useAuthStore(createPinia())
    s1.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const epoch1 = s1.loginEpoch
    const rp = s1.refreshSession()
    const lp = s1.logout()
    d.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-a2',
      expiresIn: 1800,
      sessionId: '101',
    })
    expect(await rp).toEqual({ status: 'ok', accessToken: 'tok-a2' })
    expect(await lp).toBe(true)
    expect(s1.loginEpoch).toBe(epoch1)
    expect(logoutSpy).toHaveBeenCalledWith('tok-a2')
    expect(s1.isAuthenticated).toBe(false)
    expect(s1.sessionId).toBeUndefined()

    // Peer rotation (same sessionId=101)
    logoutSpy.mockClear()
    const gate = createDeferred<void>()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await gate.promise
          return task()
        },
      },
    })
    const s2 = useAuthStore(createPinia())
    s2.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const lp2 = s2.logout()
    const peer = new FakeBroadcastChannel('learnloop_web_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'tok-a2',
      expiresIn: 1800,
      sessionId: '101',
      user: { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      syncOrder: Date.now() * 1000 + 200,
      senderId: 'web-peer-a',
    })
    gate.resolve()
    expect(await lp2).toBe(true)
    expect(logoutSpy).toHaveBeenCalledWith('tok-a2')
    expect(s2.isAuthenticated).toBe(false)
    peer.close()
  })

  it('R10-T05 & T06 & T07: same-user re-login (lost login broadcast / /me failure) protects S2 via sessionId', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()
    const d = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => d.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-a',
      username: 'T10001',
      realName: '教师甲',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: ['course:view'],
    })

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-s1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const epochBefore = store.loginEpoch

    // No SESSION_LOGGED_IN broadcast delivered; refresh discovers new sessionId=102 for SAME user u-a
    const rp = store.refreshSession()
    const lp = store.logout()
    d.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-s2',
      expiresIn: 1800,
      sessionId: '102',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('tok-s2')
    expect(store.sessionId).toBe('102')
    expect(logoutSpy).not.toHaveBeenCalled()
  })

  it('R10-T08 & T10 & T11: cold-start restore sets sessionId, ignores delayed logout responses, and works without Web Locks', async () => {
    // T08: Cold-start restore establishes ownership for subsequent same-session refresh + logout
    vi.spyOn(authApi, 'refreshWebApi')
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-r1',
        expiresIn: 1800,
        sessionId: '501',
      })
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'tok-r2',
        expiresIn: 1800,
        sessionId: '501',
      })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: 'u-a',
      username: 'T10001',
      realName: '教师甲',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    expect(await store.restoreSession()).toBe(true)
    expect(store.sessionId).toBe('501')

    // T11: Without Web Locks, FIFO queue still keeps refresh -> logout serialized and rotates cleanly
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: undefined,
    })
    const rp = store.refreshSession()
    const lp = store.logout()
    expect(await rp).toEqual({ status: 'ok', accessToken: 'tok-r2' })
    expect(await lp).toBe(true)
    expect(logoutSpy).toHaveBeenCalledWith('tok-r2')

    // T10: Delayed logout 401/200 after new login S601 must not clear S601
    for (const reject401 of [false, true]) {
      const ld = createDeferred<void>()
      logoutSpy.mockImplementationOnce(() => ld.promise)
      const s = useAuthStore(createPinia())
      s.setSession(
        'tok-old-600',
        { id: 'u-a', username: 'T1', displayName: 'A', role: 'teacher' },
        'standard',
        undefined,
        '600',
      )
      const oldLogout = s.logout()
      await Promise.resolve()
      const peer = new FakeBroadcastChannel('learnloop_web_auth')
      peer.postMessage({
        type: 'SESSION_LOGGED_IN',
        accessToken: 'tok-new-601',
        expiresIn: 1800,
        sessionId: '601',
        user: { id: 'u-a', username: 'T1', displayName: 'A', role: 'teacher' },
        syncOrder: Date.now() * 1000 + 800,
        senderId: 'web-peer-601',
      })
      if (reject401) {
        ld.reject(
          new ApiError({ kind: 'unauthorized', code: 100003, httpStatus: 401, message: '已撤销' }),
        )
      } else {
        ld.resolve()
      }
      expect(await oldLogout).toBe(false)
      expect(s.isAuthenticated).toBe(true)
      expect(s.accessToken).toBe('tok-new-601')
      expect(s.sessionId).toBe('601')
      peer.close()
    }
  })

  it('R10-F-P2-1: returns true from queued logout when peer tab already logged out the same session', async () => {
    const gate = createDeferred<void>()
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await gate.promise
          return task()
        },
      },
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'tok-same-out',
      { id: 'u-a', username: 'T1', displayName: 'A', role: 'teacher' },
      'standard',
      undefined,
      '701',
    )
    const lp = store.logout()
    const peer = new FakeBroadcastChannel('learnloop_web_auth')
    peer.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'tok-same-out',
      sessionId: '701',
      syncOrder: Date.now() * 1000 + 900,
      senderId: 'web-peer-701',
    })
    gate.resolve()

    expect(await lp).toBe(true)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(false)
    expect(store.sessionId).toBeUndefined()
    peer.close()
  })
})

describe('R11 ownershipChanged broadcast semantics across tabs (C03, C05, C11)', () => {
  const originalBroadcastChannel = globalThis.BroadcastChannel
  const originalLocks = navigator.locks

  function createSerializingLock() {
    let busy = false
    const waiters: Array<() => void> = []
    return {
      request<T>(_name: string, task: () => Promise<T>): Promise<T> {
        const run = (): Promise<T> => {
          busy = true
          let p: Promise<T>
          try {
            p = Promise.resolve(task())
          } catch (err) {
            p = Promise.reject(err)
          }
          return p.finally(() => {
            const next = waiters.shift()
            if (next) next()
            else busy = false
          })
        }
        if (!busy) return run()
        return new Promise<T>((res, rej) => {
          waiters.push(() => run().then(res, rej))
        })
      },
    }
  }

  function createDeferred<T>() {
    let resolve!: (val: T) => void
    let reject!: (err: unknown) => void
    const promise = new Promise<T>((res, rej) => {
      resolve = res
      reject = rej
    })
    return { promise, resolve, reject }
  }

  class FakeBroadcastChannel {
    static instances: FakeBroadcastChannel[] = []
    static posted: unknown[] = []
    name: string
    listeners: Array<(event: MessageEvent) => void> = []
    constructor(name: string) {
      this.name = name
      FakeBroadcastChannel.instances.push(this)
    }
    addEventListener(type: string, listener: (event: MessageEvent) => void) {
      if (type === 'message') this.listeners.push(listener)
    }
    postMessage(data: unknown) {
      FakeBroadcastChannel.posted.push(data)
      for (const inst of FakeBroadcastChannel.instances) {
        if (inst !== this && inst.name === this.name) {
          for (const listener of inst.listeners) {
            listener({ data } as MessageEvent)
          }
        }
      }
    }
    close() {
      FakeBroadcastChannel.instances = FakeBroadcastChannel.instances.filter((i) => i !== this)
    }
  }

  beforeEach(() => {
    localStorage.clear()
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    FakeBroadcastChannel.instances = []
    FakeBroadcastChannel.posted = []
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: FakeBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: createSerializingLock(),
    })
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
    Object.defineProperty(globalThis, 'BroadcastChannel', {
      configurable: true,
      writable: true,
      value: originalBroadcastChannel,
    })
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      writable: true,
      value: originalLocks,
    })
  })

  it('R11-T01: cross-account refresh broadcasts SESSION_REFRESHED so Tab B queued logout still runs with B2', async () => {
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-b',
      username: 'T10002',
      realName: '教师乙',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list'],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    tabA.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    tabB.setSession(
      'tok-b1',
      { id: 'u-b', username: 'T10002', displayName: '教师乙', role: 'admin' },
      'standard',
      undefined,
      '202',
    )
    const epochA = tabA.loginEpoch
    const epochB = tabB.loginEpoch

    const rp = tabA.refreshSession()
    const lp = tabB.logout()

    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-b2',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(true)
    expect(tabA.loginEpoch).toBeGreaterThan(epochA)
    expect(tabB.loginEpoch).toBe(epochB)
    expect(FakeBroadcastChannel.posted[0]).toEqual(
      expect.objectContaining({
        type: 'SESSION_REFRESHED',
        sessionId: '202',
        accessToken: 'tok-b2',
      }),
    )
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('tok-b2')
    expect(tabB.isAuthenticated).toBe(false)
    expect(tabA.isAuthenticated).toBe(false)
  })

  it('R11-T02: same-user re-login refresh broadcasts SESSION_REFRESHED so Tab B (S2) logs out with A3', async () => {
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-a',
      username: 'T10001',
      realName: '教师甲',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    tabA.setSession(
      'tok-a1',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    tabB.setSession(
      'tok-a2',
      { id: 'u-a', username: 'T10001', displayName: '教师甲', role: 'teacher' },
      'standard',
      undefined,
      '202',
    )
    const epochA = tabA.loginEpoch
    const epochB = tabB.loginEpoch

    const rp = tabA.refreshSession()
    const lp = tabB.logout()
    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'tok-a3',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(true)
    expect(tabA.loginEpoch).toBeGreaterThan(epochA)
    expect(tabB.loginEpoch).toBe(epochB)
    expect(FakeBroadcastChannel.posted[0]).toEqual(
      expect.objectContaining({
        type: 'SESSION_REFRESHED',
        sessionId: '202',
        accessToken: 'tok-a3',
      }),
    )
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('tok-a3')
    expect(tabB.isAuthenticated).toBe(false)
    expect(tabA.isAuthenticated).toBe(false)
  })

  it('R11-T03 & T05: evaluates ownership independently across 3 tabs (S1 sender, S2 same session, S3 other session)', async () => {
    const refreshDeferred = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-b',
      username: 'T10002',
      realName: '教师乙',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    const tabC = useAuthStore(createPinia())
    tabA.setSession(
      't-a1',
      { id: 'u-a', username: 'T1', displayName: '甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    tabB.setSession(
      't-b1',
      { id: 'u-b', username: 'T2', displayName: '乙', role: 'teacher' },
      'standard',
      undefined,
      '202',
    )
    tabC.setSession(
      't-c1',
      { id: 'u-c', username: 'T3', displayName: '丙', role: 'teacher' },
      'standard',
      undefined,
      '303',
    )

    const epochA = tabA.loginEpoch
    const epochB = tabB.loginEpoch
    const epochC = tabC.loginEpoch

    const rp = tabA.refreshSession()
    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 't-b2',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(tabA.loginEpoch).toBeGreaterThan(epochA)
    expect(tabB.loginEpoch).toBe(epochB)
    expect(tabC.loginEpoch).toBeGreaterThan(epochC)
    expect(tabA.accessToken).toBe('t-b2')
    expect(tabB.accessToken).toBe('t-b2')
    expect(tabC.accessToken).toBe('t-b2')
    expect(tabB.sessionId).toBe('202')
  })

  it('R11-T04 & T06: keeps sender old logout returning false and preserves real login SESSION_LOGGED_IN broadcast', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()
    const d = createDeferred<authApi.LoginResponsePayload>()
    vi.spyOn(authApi, 'refreshWebApi').mockImplementationOnce(() => d.promise)
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-b',
      username: 'T2',
      realName: '乙',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

    const tabA = useAuthStore(createPinia())
    tabA.setSession(
      't-a1',
      { id: 'u-a', username: 'T1', displayName: '甲', role: 'teacher' },
      'standard',
      undefined,
      '101',
    )
    const rp = tabA.refreshSession()
    const lp = tabA.logout()
    d.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 't-b2',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(tabA.isAuthenticated).toBe(true)
    expect(tabA.accessToken).toBe('t-b2')

    // T06: actual login() must still emit SESSION_LOGGED_IN
    FakeBroadcastChannel.posted = []
    vi.spyOn(authApi, 'loginWebApi').mockResolvedValueOnce({
      loginState: 'AUTHENTICATED',
      accessToken: 't-real-login',
      expiresIn: 1800,
      sessionId: '909',
    })
    vi.spyOn(authApi, 'fetchMeApi').mockResolvedValueOnce({
      id: 'u-c',
      username: 'T3',
      realName: '丙',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })
    await tabA.login({ username: 'T3', password: 'ValidPassword-2026!' })
    expect(FakeBroadcastChannel.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_IN',
        accessToken: 't-real-login',
        sessionId: '909',
      }),
    )
  })

  it('clearSessionAfterPasswordChange bumps loginEpoch, clears matching session, and ignores stale snapshot', async () => {
    FakeBroadcastChannel.posted = []
    const store = useAuthStore(createPinia())
    store.setSession(
      't-old-pwd',
      { id: 'u-1', username: 'T1', displayName: '甲', role: 'teacher' },
      'standard',
      undefined,
      '808',
    )
    const epochBefore = store.loginEpoch
    expect(
      await store.clearSessionAfterPasswordChange({ loginEpoch: epochBefore, sessionId: '808' }),
    ).toBe(true)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBe('')
    expect(store.user).toBeNull()
    expect(FakeBroadcastChannel.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_OUT',
        accessToken: 't-old-pwd',
        userId: 'u-1',
        sessionId: '808',
      }),
    )

    // Stale snapshot after switching to a newer session must NOT clear the new session
    FakeBroadcastChannel.posted = []
    store.setSession(
      't-new-session',
      { id: 'u-2', username: 'T2', displayName: '乙', role: 'teacher' },
      'standard',
      undefined,
      '909',
    )
    expect(
      await store.clearSessionAfterPasswordChange({ loginEpoch: epochBefore, sessionId: '808' }),
    ).toBe(false)
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('t-new-session')
    expect(FakeBroadcastChannel.posted).toHaveLength(0)
  })
})

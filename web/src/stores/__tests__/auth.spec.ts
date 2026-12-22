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
    expect(FakeBroadcastChannel.posted).toContainEqual({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'token-revoked',
      userId: 'u1',
    })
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

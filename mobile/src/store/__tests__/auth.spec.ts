// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import { createHttpError, MobileApiError } from '@/http/tools/enum'
import {
  LEGACY_ACCESS_TOKEN_STORAGE_KEY,
  LEGACY_USER_STORAGE_KEY,
  useAuthStore,
} from '@/store/auth'

class FakeBroadcastChannel {
  static instances: FakeBroadcastChannel[] = []
  name: string
  listeners: Array<(event: MessageEvent) => void> = []
  posted: unknown[] = []

  constructor(name: string) {
    this.name = name
    FakeBroadcastChannel.instances.push(this)
  }

  addEventListener(type: string, listener: (event: MessageEvent) => void) {
    if (type === 'message') {
      this.listeners.push(listener)
    }
  }

  postMessage(data: unknown) {
    this.posted.push(data)
    for (const inst of FakeBroadcastChannel.instances) {
      if (inst !== this && inst.name === this.name) {
        for (const listener of inst.listeners) {
          listener({ data } as MessageEvent)
        }
      }
    }
  }

  close() {}
}

describe('mobile student auth store', () => {
  beforeEach(() => {
    FakeBroadcastChannel.instances = []
    vi.stubGlobal('BroadcastChannel', FakeBroadcastChannel)
    uni.removeStorageSync(LEGACY_ACCESS_TOKEN_STORAGE_KEY)
    uni.removeStorageSync(LEGACY_USER_STORAGE_KEY)
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
    vi.restoreAllMocks()
  })

  it.each([
    [
      'dev-mobile placeholder token',
      'dev-mobile-student-1700000000000',
      JSON.stringify({ username: 'legacy_stu', displayName: '历史学生', role: 'student' }),
    ],
    [
      'arbitrary forged token',
      'forged-mobile-token',
      JSON.stringify({ username: 'forged_stu', displayName: '伪造学生', role: 'student' }),
    ],
    [
      'orphan user payload without token',
      '',
      JSON.stringify({ username: 'orphan_stu', displayName: '孤立学生', role: 'student' }),
    ],
  ])('unconditionally purges %s on store init and refuses to restore identity', (_label, token, user) => {
    if (token) {
      uni.setStorageSync(LEGACY_ACCESS_TOKEN_STORAGE_KEY, token)
    }
    uni.setStorageSync(LEGACY_USER_STORAGE_KEY, user)

    const authStore = useAuthStore()

    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(authStore.user).toBeNull()
    expect(uni.getStorageSync(LEGACY_ACCESS_TOKEN_STORAGE_KEY)).toBe('')
    expect(uni.getStorageSync(LEGACY_USER_STORAGE_KEY)).toBe('')
  })

  it('logs in with leading-zero student ID into memory only, broadcasts login, and logs out bound session', async () => {
    const loginSpy = vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'mob-opaque-token-1',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-05T08:00:00Z',
    })
    const meSpy = vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const authStore = useAuthStore()
    const user = await authStore.login({
      username: ' 002023001001 ',
      password: 'StudentPassword-2026!',
    })

    expect(loginSpy).toHaveBeenCalledWith({
      username: '002023001001',
      password: 'StudentPassword-2026!',
    })
    expect(meSpy).toHaveBeenCalledWith('mob-opaque-token-1')
    expect(user.username).toBe('002023001001')
    expect(user.realName).toBe('王同学')
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.authStatus).toBe('authenticated')
    expect(authStore.sessionExpiresAt).toBe('2027-01-05T08:00:00Z')
    // 真实访问令牌与用户信息仅存内存
    expect(uni.getStorageSync(LEGACY_ACCESS_TOKEN_STORAGE_KEY)).toBe('')
    expect(uni.getStorageSync(LEGACY_USER_STORAGE_KEY)).toBe('')

    // 验证广播使用隔离频道 learnloop_mobile_auth，且携带完整用户身份，无 refreshToken
    const ch = FakeBroadcastChannel.instances.find(i => i.name === 'learnloop_mobile_auth')
    expect(ch).toBeDefined()
    expect(ch!.posted).toContainEqual(expect.objectContaining({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'mob-opaque-token-1',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-05T08:00:00Z',
      user: expect.objectContaining({ username: '002023001001', role: 'student' }),
    }))
    expect(ch!.posted[0]).not.toHaveProperty('refreshToken')

    await authStore.logout()
    expect(logoutSpy).toHaveBeenCalledWith('mob-opaque-token-1')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
    expect(ch!.posted).toContainEqual(expect.objectContaining({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'mob-opaque-token-1',
      syncOrder: expect.any(Number),
      senderId: expect.stringMatching(/^mobile-/),
    }))
  })

  it('syncs accessToken, user, and sessionExpiresAt atomically across tabs', () => {
    const authStore = useAuthStore()
    authStore.setSession('tok-a', {
      id: '1',
      username: 'stuA',
      realName: '甲同学',
      displayName: '甲同学',
      role: 'student',
    }, '2027-01-01T00:00:00Z')

    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'tok-b',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-02T00:00:00Z',
      user: {
        id: '2',
        username: 'stuB',
        realName: '乙同学',
        displayName: '乙同学',
        role: 'student',
      },
    })

    expect(authStore.accessToken).toBe('tok-b')
    expect(authStore.user?.username).toBe('stuB')
    expect(authStore.sessionExpiresAt).toBe('2027-01-02T00:00:00Z')

    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'tok-c',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-03T00:00:00Z',
      user: {
        id: '3',
        username: 'stuC',
        realName: '丙同学',
        displayName: '丙同学',
        role: 'student',
      },
    })

    expect(authStore.accessToken).toBe('tok-c')
    expect(authStore.user?.username).toBe('stuC')
    expect(authStore.sessionExpiresAt).toBe('2027-01-03T00:00:00Z')
  })

  it('skips duplicate refresh when another tab rotated token while waiting for lock', async () => {
    const refreshSpy = vi.spyOn(authApi, 'refreshMobileApi')
    vi.stubGlobal('navigator', {
      locks: {
        async request(_name: string, task: () => Promise<unknown>) {
          // 模拟等待锁期间另一标签页已刷新令牌
          const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
          peer.postMessage({
            type: 'SESSION_REFRESHED',
            accessToken: 'mob-token-rotated',
            expiresIn: 1800,
            sessionExpiresAt: '2027-01-09T00:00:00Z',
            user: {
              id: '2001',
              username: '002023001001',
              realName: '王同学',
              displayName: '王同学',
              role: 'student',
            },
          })
          return task()
        },
      },
    })

    const authStore = useAuthStore()
    authStore.setSession('mob-token-old', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })

    const result = await authStore.refreshSession()
    expect(result).toEqual({ status: 'ok', accessToken: 'mob-token-rotated' })
    expect(refreshSpy).not.toHaveBeenCalled()
    expect(authStore.accessToken).toBe('mob-token-rotated')
  })

  it('returns invalid when logged out while waiting for refresh lock', async () => {
    const refreshSpy = vi.spyOn(authApi, 'refreshMobileApi')
    vi.stubGlobal('navigator', {
      locks: {
        async request(_name: string, task: () => Promise<unknown>) {
          const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
          peer.postMessage({
            type: 'SESSION_LOGGED_OUT',
            accessToken: 'mob-token-old',
          })
          return task()
        },
      },
    })

    const authStore = useAuthStore()
    authStore.setSession('mob-token-old', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })

    const result = await authStore.refreshSession()
    expect(result).toEqual({ status: 'invalid' })
    expect(refreshSpy).not.toHaveBeenCalled()
    expect(authStore.isAuthenticated).toBe(false)
  })

  it('classifies refresh errors into discriminated MobileRefreshResult without clearing session on transient failures', async () => {
    const authStore = useAuthStore()
    authStore.setSession('mob-token-1', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })

    vi.spyOn(authApi, 'refreshMobileApi').mockRejectedValueOnce(
      createHttpError({ type: 'service_unavailable', statusCode: 503, message: '服务暂不可用' }),
    )
    const transientRes = await authStore.refreshSession()
    expect(transientRes.status).toBe('transient')
    expect(authStore.isAuthenticated).toBe(true)

    vi.spyOn(authApi, 'refreshMobileApi').mockRejectedValueOnce(
      createHttpError({ type: 'network', message: '网络断开' }),
    )
    expect((await authStore.refreshSession()).status).toBe('transient')
    expect(authStore.isAuthenticated).toBe(true)

    vi.spyOn(authApi, 'refreshMobileApi').mockRejectedValueOnce(
      createHttpError({ type: 'auth', code: 100003, statusCode: 401, message: '会话已撤销' }),
    )
    expect(await authStore.refreshSession()).toEqual({ status: 'invalid' })
  })

  it('does not swallow logout failures on network/503 and clears only on success or auth errors', async () => {
    const authStore = useAuthStore()
    authStore.setSession('mob-token-1', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
    const ch = FakeBroadcastChannel.instances.find(i => i.name === 'learnloop_mobile_auth')!

    vi.spyOn(authApi, 'logoutMobileApi').mockRejectedValueOnce(
      createHttpError({ type: 'network', message: '网络错误' }),
    )
    await expect(authStore.logout()).rejects.toBeInstanceOf(MobileApiError)
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('mob-token-1')
    expect(ch.posted.some((m: any) => m.type === 'SESSION_LOGGED_OUT')).toBe(false)

    vi.spyOn(authApi, 'logoutMobileApi').mockRejectedValueOnce(
      createHttpError({ type: 'auth', code: 100003, statusCode: 401, message: '会话已失效' }),
    )
    await authStore.logout()
    expect(authStore.isAuthenticated).toBe(false)
    expect(ch.posted).toContainEqual(expect.objectContaining({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'mob-token-1',
      syncOrder: expect.any(Number),
      senderId: expect.stringMatching(/^mobile-/),
    }))
  })

  it('rejects non-student /auth/me payload without creating session', async () => {
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'bad-role-token',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '99',
      username: 'T10001',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

    const authStore = useAuthStore()
    await expect(
      authStore.login({ username: 'T10001', password: 'Password-2026!' }),
    ).rejects.toThrow('账号或密码错误')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
  })

  it('requires non-empty matching token in invalidateSession', () => {
    const authStore = useAuthStore()
    authStore.setSession('new-mob-token', {
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })

    expect(authStore.invalidateSession(undefined)).toBe(false)
    expect(authStore.invalidateSession('')).toBe(false)
    expect(authStore.invalidateSession('old-mob-token')).toBe(false)
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('new-mob-token')

    expect(authStore.invalidateSession('new-mob-token')).toBe(true)
    expect(authStore.isAuthenticated).toBe(false)
  })

  it('handles forced password-change token lifecycle including 100005 expiry and preserving form on 100012/429/503', async () => {
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'PASSWORD_CHANGE_REQUIRED',
      changePasswordToken: 'mob-pwchg-token',
      expiresIn: 600,
    })
    const changeSpy = vi.spyOn(authApi, 'changeRequiredPasswordMobileApi')
    const cancelSpy = vi.spyOn(authApi, 'cancelPasswordChangeMobileApi').mockResolvedValue()

    const authStore = useAuthStore()
    await expect(
      authStore.login({ username: '002023001001', password: 'temp-password' }),
    ).rejects.toThrow('修改密码')
    expect(authStore.requiresPasswordChange).toBe(true)

    // 100012 / 429 / 503 / network 均保留受限改密表单
    changeSpy.mockRejectedValueOnce(createHttpError({ type: 'business', code: 100012, message: '新密码不合规' }))
    await expect(authStore.completeRequiredPasswordChange('short')).rejects.toThrow('新密码不合规')
    expect(authStore.requiresPasswordChange).toBe(true)

    changeSpy.mockRejectedValueOnce(createHttpError({ type: 'rate_limited', code: 429, statusCode: 429, message: '请求频繁' }))
    await expect(authStore.completeRequiredPasswordChange('my new student passphrase 2026')).rejects.toThrow('请求频繁')
    expect(authStore.requiresPasswordChange).toBe(true)

    changeSpy.mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', code: 503, statusCode: 503, message: '服务暂不可用' }))
    await expect(authStore.completeRequiredPasswordChange('my new student passphrase 2026')).rejects.toThrow('服务暂不可用')
    expect(authStore.requiresPasswordChange).toBe(true)

    // 100005 清空受限凭据并提示重新登录
    changeSpy.mockRejectedValueOnce(createHttpError({ type: 'auth', code: 100005, statusCode: 401, message: 'expired' }))
    await expect(authStore.completeRequiredPasswordChange('my new student passphrase 2026'))
      .rejects
      .toThrow('受限凭据已过期或失效，请重新登录')
    expect(authStore.requiresPasswordChange).toBe(false)
    expect(authStore.pendingPasswordChangeToken).toBe('')
    expect(authStore.pendingPasswordChangeExpiresIn).toBe(0)

    await expect(
      authStore.login({ username: '002023001001', password: 'temp-password' }),
    ).rejects.toThrow('修改密码')
    await authStore.cancelRequiredPasswordChange()
    expect(cancelSpy).toHaveBeenCalledWith('mob-pwchg-token')
    expect(authStore.requiresPasswordChange).toBe(false)
  })

  it('does not broadcast wildcard SESSION_LOGGED_OUT when logged out or clear on empty token broadcast', async () => {
    const authStore = useAuthStore()
    const ch = FakeBroadcastChannel.instances.find(i => i.name === 'learnloop_mobile_auth')!
    await authStore.logout()
    expect(ch.posted.some((m: any) => m.type === 'SESSION_LOGGED_OUT')).toBe(false)

    authStore.setSession('active-mob-tok', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
    for (const listener of ch.listeners) {
      listener({ data: { type: 'SESSION_LOGGED_OUT', accessToken: '' } } as MessageEvent)
    }
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('active-mob-tok')
  })
})

describe('mobile R02 cross-tab session lifecycle consistency', () => {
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
        }
        finally {
          release()
        }
      },
    }
    return { lockApi, acquiredNames }
  }

  beforeEach(() => {
    FakeBroadcastChannel.instances = []
    vi.stubGlobal('BroadcastChannel', FakeBroadcastChannel)
    uni.removeStorageSync(LEGACY_ACCESS_TOKEN_STORAGE_KEY)
    uni.removeStorageSync(LEGACY_USER_STORAGE_KEY)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
    vi.restoreAllMocks()
  })

  it('uses isolated mobile channel and session lock names for login, refresh, and logout', async () => {
    const { lockApi, acquiredNames } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'mob-tok-1',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    vi.spyOn(authApi, 'refreshMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'mob-tok-2',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    await store.login({ username: '002023001001', password: 'Password-2026!' })
    await store.refreshSession()
    await store.logout()

    expect(acquiredNames).toEqual([
      'learnloop_mobile_auth_session',
      'learnloop_mobile_auth_session',
      'learnloop_mobile_auth_session',
    ])
    expect(FakeBroadcastChannel.instances.some(i => i.name === 'learnloop_mobile_auth')).toBe(true)
    expect(FakeBroadcastChannel.instances.some(i => i.name === 'learnloop_web_auth')).toBe(false)
  })

  it('switches account A to B, and creates distinct loginEpoch on same-user re-login', async () => {
    vi.spyOn(authApi, 'loginMobileApi')
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-a', expiresIn: 1800 })
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-b1', expiresIn: 1800 })
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-b2', expiresIn: 1800 })
    vi.spyOn(authApi, 'fetchMobileMeApi')
      .mockResolvedValueOnce({
        id: '101',
        username: 'stuA',
        realName: '甲同学',
        userType: 'student',
        avatarUrl: null,
        roles: ['student'],
        permissions: ['a'],
      })
      .mockResolvedValueOnce({
        id: '202',
        username: 'stuB',
        realName: '乙同学',
        userType: 'student',
        avatarUrl: null,
        roles: ['student'],
        permissions: ['b'],
      })
      .mockResolvedValueOnce({
        id: '202',
        username: 'stuB',
        realName: '乙同学',
        userType: 'student',
        avatarUrl: null,
        roles: ['student'],
        permissions: ['b'],
      })

    const store = useAuthStore(createPinia())
    await store.login({ username: 'stuA', password: 'Password-2026!' })
    const epochA = store.loginEpoch
    await store.login({ username: 'stuB', password: 'Password-2026!' })
    const epochB1 = store.loginEpoch
    await store.login({ username: 'stuB', password: 'Password-2026!' })

    expect(epochB1).toBe(epochA + 1)
    expect(store.loginEpoch).toBe(epochB1 + 1)
    expect(store.accessToken).toBe('m-b2')
    expect(store.user?.id).toBe('202')
    expect(store.user?.permissions).toEqual(['b'])
    expect(store.invalidateSession('m-b1')).toBe(false)
  })

  it('prevents delayed /me from Login A from overwriting Login B', async () => {
    const meADeferred = createDeferred<authApi.MobileAuthMeResponse>()
    vi.spyOn(authApi, 'loginMobileApi')
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-tok-a', expiresIn: 1800 })
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-tok-b', expiresIn: 1800 })
    vi.spyOn(authApi, 'fetchMobileMeApi')
      .mockImplementationOnce(() => meADeferred.promise)
      .mockResolvedValueOnce({
        id: '202',
        username: 'stuB',
        realName: '乙同学',
        userType: 'student',
        avatarUrl: null,
        roles: ['student'],
        permissions: [],
      })

    // 模拟跨标签页无锁交错时，旧登录 /me 不得覆盖新登录
    vi.stubGlobal('navigator', {
      locks: { request: (_name: string, task: () => Promise<unknown>) => task() },
    })

    const store = useAuthStore(createPinia())
    const loginAPromise = store.login({ username: 'stuA', password: 'Password-2026!' })
    await Promise.resolve()
    await store.login({ username: 'stuB', password: 'Password-2026!' })
    expect(store.accessToken).toBe('m-tok-b')

    meADeferred.resolve({
      id: '101',
      username: 'stuA',
      realName: '甲同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    await expect(loginAPromise).rejects.toThrow('登录状态已变更')
    expect(store.accessToken).toBe('m-tok-b')
    expect(store.user?.id).toBe('202')
  })

  it('prevents delayed refresh success/401 and queued stale logout from affecting a newer login', async () => {
    const refreshDeferred = createDeferred<authApi.MobileLoginResponse>()
    const refresh401Deferred = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi')
      .mockImplementationOnce(() => refreshDeferred.promise)
      .mockImplementationOnce(() => refresh401Deferred.promise)
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession('m-old', {
      id: '101',
      username: 'stuA',
      realName: '甲同学',
      displayName: '甲同学',
      role: 'student',
    })
    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')

    const pRefresh = store.refreshSession()
    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'm-new-login',
      expiresIn: 1800,
      user: {
        id: '101',
        username: 'stuA',
        realName: '甲同学',
        displayName: '甲同学',
        role: 'student',
      },
      syncOrder: Date.now() * 1000 + 100,
      senderId: 'mobile-peer-1',
    })
    refreshDeferred.resolve({ loginState: 'AUTHENTICATED', accessToken: 'm-stale-refresh', expiresIn: 1800 })
    expect(await pRefresh).toEqual({ status: 'invalid' })
    expect(store.accessToken).toBe('m-new-login')

    const pRefresh401 = store.refreshSession()
    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'm-new-login-401',
      expiresIn: 1800,
      user: {
        id: '202',
        username: 'stuB',
        realName: '乙同学',
        displayName: '乙同学',
        role: 'student',
      },
      syncOrder: Date.now() * 1000 + 150,
      senderId: 'mobile-peer-1',
    })
    refresh401Deferred.reject(createHttpError({ type: 'auth', code: 100004, statusCode: 401, message: '过期' }))
    expect(await pRefresh401).toEqual({ status: 'invalid' })
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('m-new-login-401')

    vi.stubGlobal('navigator', {
      locks: {
        async request(_name: string, task: () => Promise<unknown>) {
          peer.postMessage({
            type: 'SESSION_LOGGED_IN',
            accessToken: 'm-newer-login',
            expiresIn: 1800,
            user: {
              id: '202',
              username: 'stuB',
              realName: '乙同学',
              displayName: '乙同学',
              role: 'student',
            },
            syncOrder: Date.now() * 1000 + 200,
            senderId: 'mobile-peer-2',
          })
          return task()
        },
      },
    })
    await store.logout()
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('m-newer-login')
  })

  it('ignores older SESSION_LOGGED_IN / SESSION_REFRESHED / SESSION_LOGGED_OUT broadcasts by syncOrder', () => {
    const store = useAuthStore(createPinia())
    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    const baseOrder = Date.now() * 1000 + 5000

    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'm-latest',
      expiresIn: 1800,
      user: { id: '202', username: 'stuB', realName: '乙同学', displayName: '乙同学', role: 'student' },
      syncOrder: baseOrder,
      senderId: 'mobile-peer-b',
    })

    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'm-stale-in',
      expiresIn: 1800,
      user: { id: '101', username: 'stuA', realName: '甲同学', displayName: '甲同学', role: 'student' },
      syncOrder: baseOrder - 10,
      senderId: 'mobile-peer-a',
    })
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'm-stale-ref',
      expiresIn: 1800,
      user: { id: '101', username: 'stuA', realName: '甲同学', displayName: '甲同学', role: 'student' },
      syncOrder: baseOrder - 5,
      senderId: 'mobile-peer-a',
    })
    peer.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'm-latest',
      syncOrder: baseOrder - 1,
      senderId: 'mobile-peer-a',
    })

    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('m-latest')
    expect(store.user?.id).toBe('202')
  })

  it('serializes concurrent multi-tab restoreSession calls via Web Lock and reports missing capabilities once', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const refreshSpy = vi.spyOn(authApi, 'refreshMobileApi').mockImplementation(async () => {
      await new Promise(r => setTimeout(r, 10))
      return { loginState: 'AUTHENTICATED', accessToken: 'm-restored-1', expiresIn: 1800 }
    })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })

    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    const [statusA, statusB] = await Promise.all([tabA.restoreSession(), tabB.restoreSession()])
    expect(statusA).toBe('authenticated')
    expect(statusB).toBe('authenticated')
    expect(refreshSpy).toHaveBeenCalledTimes(1)

    vi.resetModules()
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {})
    vi.stubGlobal('window', {})
    vi.stubGlobal('document', {})
    vi.stubGlobal('BroadcastChannel', undefined)
    vi.stubGlobal('navigator', {})

    const syncMod = await import('@/utils/sessionSync')
    expect(syncMod.getMobileAuthSyncCapabilities()).toEqual({
      broadcastChannel: false,
      webLocks: false,
    })
    syncMod.createMobileAuthSyncChannel(() => {})
    syncMod.createMobileAuthSyncChannel(() => {})
    await syncMod.withMobileSessionLock(async () => 'ok')
    await syncMod.withMobileSessionLock(async () => 'ok')

    expect(warnSpy).toHaveBeenCalledTimes(2)
    expect(String(warnSpy.mock.calls[0]?.[0])).toContain('BroadcastChannel')
    expect(String(warnSpy.mock.calls[1]?.[0])).toContain('Web Locks')
  })

  it('closes BroadcastChannel when Pinia scope is disposed', () => {
    const closeSpy = vi.spyOn(FakeBroadcastChannel.prototype, 'close')
    const pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore(pinia)
    ;(pinia as unknown as { _e: { stop: () => void } })._e.stop()
    expect(closeSpy).toHaveBeenCalledTimes(1)
  })

  it('r07-T01: executes queued logout with rotated Token B when same-session refresh finishes first', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const refreshDeferred = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession('m-tok-a', {
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
    const epochBefore = store.loginEpoch
    const ch = FakeBroadcastChannel.instances.find(i => i.name === 'learnloop_mobile_auth')!

    const rp = store.refreshSession()
    await Promise.resolve()
    const lp = store.logout()

    refreshDeferred.resolve({ loginState: 'AUTHENTICATED', accessToken: 'm-tok-b', expiresIn: 1800 })
    expect(await rp).toEqual({ status: 'ok', accessToken: 'm-tok-b' })
    expect(await lp).toBe(true)
    expect(store.loginEpoch).toBe(epochBefore)
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('m-tok-b')
    expect(store.isAuthenticated).toBe(false)
    expect(ch.posted).toContainEqual(
      expect.objectContaining({ type: 'SESSION_LOGGED_OUT', accessToken: 'm-tok-b' }),
    )
  })

  it('r07-T02..T04: handles peer refresh before logout and protects new login (diff/same user)', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()
    // T02: peer tab refreshes same session while logout awaits lock
    const lockGate1 = createDeferred<void>()
    vi.stubGlobal('navigator', {
      locks: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await lockGate1.promise
          return task()
        },
      },
    })
    const tabA = useAuthStore(createPinia())
    const tabB = useAuthStore(createPinia())
    tabA.setSession('m-s1', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
    tabB.setSession('m-s1', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
    const lpA = tabA.logout()
    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'm-s2',
      expiresIn: 1800,
      user: { id: '2001', username: 'stu1', displayName: '甲', role: 'student' },
      syncOrder: Date.now() * 1000 + 50,
      senderId: 'mobile-peer-b',
    })
    lockGate1.resolve()
    expect(await lpA).toBe(true)
    expect(logoutSpy).toHaveBeenCalledWith('m-s2')
    expect(tabA.isAuthenticated).toBe(false)
    expect(tabB.isAuthenticated).toBe(false)

    // T03 & T04: account switch & same-user re-login protected
    for (const nextUser of [
      { id: '2002', username: 'stu2', displayName: '乙', role: 'student' as const },
      { id: '2001', username: 'stu1', displayName: '甲', role: 'student' as const },
    ]) {
      logoutSpy.mockClear()
      const gate = createDeferred<void>()
      vi.stubGlobal('navigator', {
        locks: {
          async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
            await gate.promise
            return task()
          },
        },
      })
      const s = useAuthStore(createPinia())
      s.setSession('m-old', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
      const ch = FakeBroadcastChannel.instances[FakeBroadcastChannel.instances.length - 1]!
      ch.posted = []
      const lp = s.logout()
      peer.postMessage({
        type: 'SESSION_LOGGED_IN',
        accessToken: 'm-new',
        expiresIn: 1800,
        user: nextUser,
        syncOrder: Date.now() * 1000 + 600,
        senderId: 'mobile-peer-new',
      })
      gate.resolve()
      expect(await lp).toBe(false)
      expect(logoutSpy).not.toHaveBeenCalled()
      expect(s.accessToken).toBe('m-new')
      expect(s.user?.id).toBe(nextUser.id)
      expect(ch.posted.some((m: any) => m.type === 'SESSION_LOGGED_OUT')).toBe(false)
    }
    peer.close()
  })

  it('r07-T05..T07: handles refresh errors before logout, rapid logout dedup, and 500/503/network/timeout failures', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    for (const err of [
      createHttpError({ type: 'auth', code: 100004, statusCode: 401, message: '失效' }),
      createHttpError({ type: 'service_unavailable', code: 503, statusCode: 503, message: '服务暂不可用' }),
      createHttpError({ type: 'network', message: '网络断开' }),
    ]) {
      logoutSpy.mockClear()
      const d = createDeferred<authApi.MobileLoginResponse>()
      vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => d.promise)
      const s = useAuthStore(createPinia())
      s.setSession('m-tok-e', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
      const rp = s.refreshSession()
      await Promise.resolve()
      const lp = s.logout()
      d.reject(err)
      await rp
      expect(await lp).toBe(true)
      expect(logoutSpy).toHaveBeenCalledTimes(1)
      expect(s.isAuthenticated).toBe(false)
    }

    // Rapid double logout deduplicated
    const ld = createDeferred<void>()
    logoutSpy.mockClear()
    logoutSpy.mockImplementationOnce(() => ld.promise)
    const sd = useAuthStore(createPinia())
    sd.setSession('m-dup', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
    const p1 = sd.logout()
    const p2 = sd.logout()
    ld.resolve()
    expect(await Promise.all([p1, p2])).toEqual([true, true])
    expect(logoutSpy).toHaveBeenCalledTimes(1)

    // Failure modes preserve session
    for (const err of [
      createHttpError({ type: 'network', message: '网络错误' }),
      createHttpError({ type: 'timeout', message: '请求超时' }),
      createHttpError({ type: 'http', code: 500, statusCode: 500, message: '内部错误' }),
      createHttpError({ type: 'service_unavailable', code: 503, statusCode: 503, message: '服务不可用' }),
    ]) {
      logoutSpy.mockRejectedValueOnce(err)
      const s = useAuthStore(createPinia())
      s.setSession('m-keep', { id: '2001', username: 'stu1', displayName: '甲', role: 'student' })
      await expect(s.logout()).rejects.toBe(err)
      expect(s.isAuthenticated).toBe(true)
      expect(s.accessToken).toBe('m-keep')
    }
  })

  it('r08-T01..T05: fallback queue serializes tasks, recovers from errors, and preserves Web Locks path', async () => {
    vi.resetModules()
    vi.stubGlobal('window', {})
    vi.stubGlobal('document', {})
    vi.stubGlobal('navigator', {})
    vi.stubGlobal('BroadcastChannel', undefined)
    vi.spyOn(console, 'warn').mockImplementation(() => {})

    const syncMod = await import('@/utils/sessionSync')
    const events: string[] = []
    let active = 0
    let maxActive = 0
    const dA = createDeferred<void>()
    const pA = syncMod.withMobileSessionLock(async () => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('A-start')
      await dA.promise
      events.push('A-end')
      active -= 1
      throw new Error('async-err')
    })
    const pSync = syncMod.withMobileSessionLock(() => {
      events.push('S-throw')
      throw new Error('sync-err')
    })
    const pB = syncMod.withMobileSessionLock(async () => {
      active += 1
      maxActive = Math.max(maxActive, active)
      events.push('B')
      active -= 1
      return 'ok-B'
    })
    await Promise.resolve()
    expect(events).toEqual(['A-start'])
    dA.resolve()
    await expect(pA).rejects.toThrow('async-err')
    await expect(pSync).rejects.toThrow('sync-err')
    expect(await pB).toBe('ok-B')
    expect(maxActive).toBe(1)
    expect(events).toEqual(['A-start', 'A-end', 'S-throw', 'B'])

    // With Web Locks present, throwing task runs once with mobile lock name
    const reqSpy = vi.fn(async (_name: string, task: () => Promise<unknown>) => task())
    vi.stubGlobal('navigator', { locks: { request: reqSpy } })
    let runs = 0
    await expect(
      syncMod.withMobileSessionLock(async () => {
        runs += 1
        throw new Error('once')
      }),
    ).rejects.toThrow('once')
    expect(runs).toBe(1)
    expect(reqSpy).toHaveBeenCalledWith('learnloop_mobile_auth_session', expect.any(Function))
  })

  it('r10-T01: local refresh switching student A -> B cancels queued logout from A', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const refreshDeferred = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2002',
      username: '002023001002',
      realName: '乙同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'm-a1',
      { id: '2001', username: '002023001001', displayName: '甲同学', role: 'student' },
      null,
      '101',
    )
    const epochBefore = store.loginEpoch
    const ch = FakeBroadcastChannel.instances.find(i => i.name === 'learnloop_mobile_auth')!

    const rp = store.refreshSession()
    const lp = store.logout()
    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'm-b1',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('m-b1')
    expect(store.user?.id).toBe('2002')
    expect(store.sessionId).toBe('202')
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(ch.posted.some((m: any) => m.type === 'SESSION_LOGGED_OUT')).toBe(false)
  })

  it('r10-T02..T06: handles peer cross-account refresh, same-session rotation, and same-user re-login without broadcast', async () => {
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    // T02: peer SESSION_REFRESHED switching A -> B cancels queued logout
    const gate1 = createDeferred<void>()
    vi.stubGlobal('navigator', {
      locks: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await gate1.promise
          return task()
        },
      },
    })
    const s1 = useAuthStore(createPinia())
    s1.setSession('m-a1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    const lp1 = s1.logout()
    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    peer.postMessage({
      type: 'SESSION_REFRESHED',
      accessToken: 'm-b1',
      expiresIn: 1800,
      sessionId: '202',
      user: { id: '2002', username: 's2', displayName: '乙', role: 'student' },
      syncOrder: Date.now() * 1000 + 100,
      senderId: 'mobile-peer-b',
    })
    gate1.resolve()
    expect(await lp1).toBe(false)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(s1.accessToken).toBe('m-b1')
    expect(s1.user?.id).toBe('2002')
    expect(s1.sessionId).toBe('202')

    // T03: same sessionId rotation preserves logout intent with m-a2
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const dSame = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => dSame.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2001',
      username: 's1',
      realName: '甲',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const sSame = useAuthStore(createPinia())
    sSame.setSession('m-a1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    const epochSame = sSame.loginEpoch
    const rpSame = sSame.refreshSession()
    const lpSame = sSame.logout()
    dSame.resolve({ loginState: 'AUTHENTICATED', accessToken: 'm-a2', expiresIn: 1800, sessionId: '101' })
    expect(await rpSame).toEqual({ status: 'ok', accessToken: 'm-a2' })
    expect(await lpSame).toBe(true)
    expect(sSame.loginEpoch).toBe(epochSame)
    expect(logoutSpy).toHaveBeenCalledWith('m-a2')

    // T06: same-user re-login with lost login broadcast detected by sessionId 101 -> 102
    logoutSpy.mockClear()
    const dRelogin = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => dRelogin.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2001',
      username: 's1',
      realName: '甲',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const sRel = useAuthStore(createPinia())
    sRel.setSession('m-s1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    const rpRel = sRel.refreshSession()
    const lpRel = sRel.logout()
    dRelogin.resolve({ loginState: 'AUTHENTICATED', accessToken: 'm-s2', expiresIn: 1800, sessionId: '102' })
    expect(await rpRel).toEqual({ status: 'invalid' })
    expect(await lpRel).toBe(false)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(sRel.accessToken).toBe('m-s2')
    expect(sRel.sessionId).toBe('102')
    peer.close()
  })

  it('r10-T08 & T11: restores sessionId on cold start and protects new session without Web Locks', async () => {
    vi.stubGlobal('navigator', {})
    vi.spyOn(authApi, 'refreshMobileApi')
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-r1', expiresIn: 1800, sessionId: '501' })
      .mockResolvedValueOnce({ loginState: 'AUTHENTICATED', accessToken: 'm-r2', expiresIn: 1800, sessionId: '502' })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: 's1',
      realName: '甲',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    expect(await store.restoreSession()).toBe('authenticated')
    expect(store.sessionId).toBe('501')

    const rp = store.refreshSession()
    const lp = store.logout()
    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(store.accessToken).toBe('m-r2')
    expect(store.sessionId).toBe('502')
  })

  it('r10-f-p2-1: returns true from queued logout when peer tab already logged out the same session', async () => {
    const gate = createDeferred<void>()
    vi.stubGlobal('navigator', {
      locks: {
        async request<T>(_name: string, task: () => Promise<T>): Promise<T> {
          await gate.promise
          return task()
        },
      },
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const store = useAuthStore(createPinia())
    store.setSession(
      'm-same-out',
      { id: '2001', username: 's1', displayName: '甲', role: 'student' },
      null,
      '701',
    )
    const lp = store.logout()
    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    peer.postMessage({
      type: 'SESSION_LOGGED_OUT',
      accessToken: 'm-same-out',
      sessionId: '701',
      syncOrder: Date.now() * 1000 + 900,
      senderId: 'mobile-peer-701',
    })
    gate.resolve()

    expect(await lp).toBe(true)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(false)
    expect(store.sessionId).toBeNull()
    peer.close()
  })

  it('r11-T01: cross-account refresh broadcasts SESSION_REFRESHED so Tab B queued logout still runs with B2', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const refreshDeferred = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2002',
      username: '002023001002',
      realName: '乙同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const tabA = useAuthStore(createPinia())
    const chA = FakeBroadcastChannel.instances[FakeBroadcastChannel.instances.length - 1]!
    const tabB = useAuthStore(createPinia())
    tabA.setSession('m-a1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    tabB.setSession('m-b1', { id: '2002', username: 's2', displayName: '乙', role: 'student' }, null, '202')
    const epochA = tabA.loginEpoch
    const epochB = tabB.loginEpoch

    const rp = tabA.refreshSession()
    const lp = tabB.logout()
    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'm-b2',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(true)
    expect(tabA.loginEpoch).toBeGreaterThan(epochA)
    expect(tabB.loginEpoch).toBe(epochB)
    expect(chA.posted[0]).toEqual(
      expect.objectContaining({
        type: 'SESSION_REFRESHED',
        sessionId: '202',
        accessToken: 'm-b2',
      }),
    )
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('m-b2')
    expect(tabB.isAuthenticated).toBe(false)
    expect(tabA.isAuthenticated).toBe(false)
  })

  it('r11-T02 & T05: evaluates ownership independently for same-user re-login and 3-tab broadcast', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const refreshDeferred = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => refreshDeferred.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2001',
      username: 's1',
      realName: '甲',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const tabA = useAuthStore(createPinia())
    const chA = FakeBroadcastChannel.instances[FakeBroadcastChannel.instances.length - 1]!
    const tabB = useAuthStore(createPinia())
    const tabC = useAuthStore(createPinia())
    tabA.setSession('m-a1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    tabB.setSession('m-a2', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '202')
    tabC.setSession('m-c1', { id: '2003', username: 's3', displayName: '丙', role: 'student' }, null, '303')
    const epochA = tabA.loginEpoch
    const epochB = tabB.loginEpoch
    const epochC = tabC.loginEpoch

    const rp = tabA.refreshSession()
    const lp = tabB.logout()
    refreshDeferred.resolve({
      loginState: 'AUTHENTICATED',
      accessToken: 'm-a3',
      expiresIn: 1800,
      sessionId: '202',
    })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(true)
    expect(tabA.loginEpoch).toBeGreaterThan(epochA)
    expect(tabB.loginEpoch).toBe(epochB)
    expect(tabC.loginEpoch).toBeGreaterThan(epochC)
    expect(chA.posted[0]).toEqual(
      expect.objectContaining({
        type: 'SESSION_REFRESHED',
        sessionId: '202',
        accessToken: 'm-a3',
      }),
    )
    expect(logoutSpy).toHaveBeenCalledTimes(1)
    expect(logoutSpy).toHaveBeenCalledWith('m-a3')
    expect(tabA.isAuthenticated).toBe(false)
    expect(tabB.isAuthenticated).toBe(false)
    expect(tabC.isAuthenticated).toBe(false)
  })

  it('r11-T04 & T06: keeps sender old logout returning false and preserves real login SESSION_LOGGED_IN', async () => {
    const { lockApi } = createSerializingLock()
    vi.stubGlobal('navigator', { locks: lockApi })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()
    const d = createDeferred<authApi.MobileLoginResponse>()
    vi.spyOn(authApi, 'refreshMobileApi').mockImplementationOnce(() => d.promise)
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2002',
      username: 's2',
      realName: '乙',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })

    const tabA = useAuthStore(createPinia())
    const chA = FakeBroadcastChannel.instances[FakeBroadcastChannel.instances.length - 1]!
    tabA.setSession('m-a1', { id: '2001', username: 's1', displayName: '甲', role: 'student' }, null, '101')
    const rp = tabA.refreshSession()
    const lp = tabA.logout()
    d.resolve({ loginState: 'AUTHENTICATED', accessToken: 'm-b2', expiresIn: 1800, sessionId: '202' })

    expect(await rp).toEqual({ status: 'invalid' })
    expect(await lp).toBe(false)
    expect(logoutSpy).not.toHaveBeenCalled()
    expect(tabA.isAuthenticated).toBe(true)
    expect(tabA.accessToken).toBe('m-b2')

    chA.posted = []
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValueOnce({
      loginState: 'AUTHENTICATED',
      accessToken: 'm-real-login',
      expiresIn: 1800,
      sessionId: '909',
    })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValueOnce({
      id: '2003',
      username: 's3',
      realName: '丙',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    await tabA.login({ username: 's3', password: 'ValidPassword-2026!' })
    expect(chA.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_IN',
        accessToken: 'm-real-login',
        sessionId: '909',
      }),
    )
  })

  it('clearSessionAfterPasswordChange bumps loginEpoch, clears matching session, and ignores stale snapshot', async () => {
    const store = useAuthStore(createPinia())
    const ch = FakeBroadcastChannel.instances[FakeBroadcastChannel.instances.length - 1]!
    ch.posted = []
    store.setSession(
      'm-old-pwd',
      { id: '2001', username: 's1', displayName: '甲', role: 'student' },
      null,
      '808',
    )
    const epochBefore = store.loginEpoch
    expect(await store.clearSessionAfterPasswordChange({ loginEpoch: epochBefore, sessionId: '808' })).toBe(true)
    expect(store.loginEpoch).toBeGreaterThan(epochBefore)
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBe('')
    expect(store.user).toBeNull()
    expect(ch.posted).toContainEqual(
      expect.objectContaining({
        type: 'SESSION_LOGGED_OUT',
        accessToken: 'm-old-pwd',
        sessionId: '808',
      }),
    )

    ch.posted = []
    store.setSession(
      'm-new-session',
      { id: '2002', username: 's2', displayName: '乙', role: 'student' },
      null,
      '909',
    )
    expect(await store.clearSessionAfterPasswordChange({ loginEpoch: epochBefore, sessionId: '808' })).toBe(false)
    expect(store.isAuthenticated).toBe(true)
    expect(store.accessToken).toBe('m-new-session')
    expect(ch.posted).toHaveLength(0)
  })
})

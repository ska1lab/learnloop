// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import { createHttpError } from '@/http/tools/enum'
import { permission } from '@/router/permission'
import { useAuthStore } from '@/store/auth'

describe('mobile H5 cold-start session restore and route guard', () => {
  beforeEach(() => {
    vi.stubGlobal('window', {})
    vi.stubGlobal('document', {})
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
    vi.restoreAllMocks()
  })

  it('starts initializing on H5, waits for delayed restoreSession, deduplicates calls, and preserves target route on ok', async () => {
    const authStore = useAuthStore()
    expect(authStore.authStatus).toBe('initializing')

    let resolveRefresh!: (val: authApi.MobileLoginResponse) => void
    const refreshSpy = vi.spyOn(authApi, 'refreshMobileApi').mockImplementation(
      () => new Promise((resolve) => {
        resolveRefresh = resolve
      }),
    )
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })

    let guard!: (to: { path: string, fullPath?: string }, from: unknown, next: (target?: any) => void) => Promise<void>
    permission.install({
      beforeEach(fn: any) {
        guard = fn
      },
    })

    const nextSpy = vi.fn()
    const mainRestore = authStore.restoreSession()
    const guardPromise = guard({ path: '/pages/tasks/index', fullPath: '/pages/tasks/index?courseId=9' }, {}, nextSpy)

    // 恢复完成前不得踢回登录页
    expect(nextSpy).not.toHaveBeenCalled()
    expect(refreshSpy).toHaveBeenCalledTimes(1)

    resolveRefresh({
      loginState: 'AUTHENTICATED',
      accessToken: 'restored-token',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-05T08:00:00Z',
    })

    const [status] = await Promise.all([mainRestore, guardPromise])
    expect(status).toBe('authenticated')
    expect(authStore.authStatus).toBe('authenticated')
    expect(authStore.isAuthenticated).toBe(true)
    expect(nextSpy).toHaveBeenCalledTimes(1)
    expect(nextSpy).toHaveBeenCalledWith()
  })

  it('redirects to login only when restoreSession confirms invalid', async () => {
    vi.spyOn(authApi, 'refreshMobileApi').mockRejectedValue(
      createHttpError({ type: 'auth', code: 100002, statusCode: 401, message: '刷新令牌失效' }),
    )

    let guard!: (to: { path: string, fullPath?: string }, from: unknown, next: (target?: any) => void) => Promise<void>
    permission.install({
      beforeEach(fn: any) {
        guard = fn
      },
    })

    const nextSpy = vi.fn()
    await guard({ path: '/pages/profile/index' }, {}, nextSpy)

    const authStore = useAuthStore()
    expect(authStore.authStatus).toBe('unauthenticated')
    expect(authStore.restoreError).toBeNull()
    expect(nextSpy).toHaveBeenCalledWith('/pages/login/index')
  })

  it('does not loop to login on transient error during cold start and supports retryRestoreSession', async () => {
    const toastSpy = vi.spyOn(uni, 'showToast')
    const refreshSpy = vi.spyOn(authApi, 'refreshMobileApi')
      .mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, message: '服务暂不可用' }))
      .mockResolvedValueOnce({
        loginState: 'AUTHENTICATED',
        accessToken: 'retry-token',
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

    let guard!: (to: { path: string, fullPath?: string }, from: unknown, next: (target?: any) => void) => Promise<void>
    permission.install({
      beforeEach(fn: any) {
        guard = fn
      },
    })

    const nextSpy = vi.fn()
    await guard({ path: '/pages/tasks/index', fullPath: '/pages/tasks/index?courseId=9' }, {}, nextSpy)

    const authStore = useAuthStore()
    expect(authStore.authStatus).toBe('error')
    expect(authStore.restoreError).toBe('服务暂不可用')
    expect(authStore.pendingRestoreTargetUrl).toBe('/pages/tasks/index?courseId=9')
    expect(toastSpy).toHaveBeenCalled()
    expect(nextSpy).toHaveBeenCalledWith('/pages/login/index')

    const retryStatus = await authStore.retryRestoreSession()
    expect(retryStatus).toBe('authenticated')
    expect(authStore.authStatus).toBe('authenticated')
    expect(authStore.restoreError).toBeNull()
    expect(authStore.consumePendingRestoreTarget()).toBe('/pages/tasks/index?courseId=9')
    expect(authStore.pendingRestoreTargetUrl).toBeNull()
    expect(refreshSpy).toHaveBeenCalledTimes(2)
  })
})

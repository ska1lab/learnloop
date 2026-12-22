import { createPinia, setActivePinia } from 'pinia'
import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { router } from '@/router'
import { useAuthStore } from '@/stores/auth'
import { ACCESS_TOKEN_STORAGE_KEY, USER_STORAGE_KEY, sanitizeRedirectPath } from '@/utils/session'
import rawClient, { request, setAccessTokenProvider, setUnauthorizedHandler } from '@/utils/request'

function seedStandardSession(token: string, username = 'teacher_real') {
  localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, token)
  localStorage.setItem(
    USER_STORAGE_KEY,
    JSON.stringify({
      username,
      displayName: `${username}（测试）`,
      role: 'teacher',
    }),
  )
}

function createDeferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeHttpError(config: InternalAxiosRequestConfig, status: number, data: unknown) {
  return new AxiosError(
    `Request failed with status code ${status}`,
    AxiosError.ERR_BAD_RESPONSE,
    config,
    undefined,
    {
      data,
      status,
      statusText: String(status),
      headers: {},
      config,
    },
  )
}

describe('request authentication invalidation lifecycle', () => {
  const originalAdapter = rawClient.defaults.adapter
  let authStore: ReturnType<typeof useAuthStore>
  let replaceSpy: ReturnType<typeof vi.spyOn>

  beforeEach(async () => {
    localStorage.clear()
    seedStandardSession('token-session-1')
    setActivePinia(createPinia())
    authStore = useAuthStore()

    await router.replace('/courses?tab=members')
    replaceSpy = vi.spyOn(router, 'replace')

    setAccessTokenProvider(() => authStore.accessToken)
    setUnauthorizedHandler(({ accessToken }) => {
      if (!authStore.invalidateSession(accessToken)) return
      const current = router.currentRoute.value
      if (current.name !== 'login') {
        void router.replace({
          name: 'login',
          query: { redirect: sanitizeRedirectPath(current.fullPath) },
        })
      }
    })
  })

  afterEach(() => {
    rawClient.defaults.adapter = originalAdapter
    setAccessTokenProvider(null)
    setUnauthorizedHandler(null)
    replaceSpy.mockRestore()
    vi.unstubAllEnvs()
  })

  it('invalidates session and redirects once on HTTP 401', async () => {
    const adapter: AxiosAdapter = async (config) => {
      expect(config.headers.Authorization).toBe('Bearer token-session-1')
      throw makeHttpError(config, 401, {
        code: 401,
        data: null,
        msg: '账号未登录',
        success: false,
      })
    }
    rawClient.defaults.adapter = adapter

    await expect(request({ url: '/api/web/courses', method: 'get' })).rejects.toMatchObject({
      code: 401,
    })

    expect(authStore.isAuthenticated).toBe(false)
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(replaceSpy).toHaveBeenCalledTimes(1)
    expect(replaceSpy).toHaveBeenCalledWith({
      name: 'login',
      query: { redirect: '/courses?tab=members' },
    })
  })

  it('invalidates session on HTTP 200 with business code 401', async () => {
    const adapter: AxiosAdapter = async (config) => ({
      data: {
        code: 401,
        data: null,
        msg: '登录已过期',
        success: false,
      },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    })
    rawClient.defaults.adapter = adapter

    await expect(request({ url: '/api/web/courses', method: 'get' })).rejects.toMatchObject({
      code: 401,
    })

    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).toHaveBeenCalledTimes(1)
  })

  it('deduplicates concurrent HTTP 401 and business 401 responses', async () => {
    const d1 = createDeferred<void>()
    const d2 = createDeferred<void>()
    const d3 = createDeferred<void>()

    const adapter: AxiosAdapter = async (config) => {
      if (config.url === '/r1') {
        await d1.promise
        throw makeHttpError(config, 401, { code: 401, data: null, msg: '未登录', success: false })
      }
      if (config.url === '/r2') {
        await d2.promise
        return {
          data: { code: 401, data: null, msg: '过期', success: false },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      await d3.promise
      throw makeHttpError(config, 401, { code: 401, data: null, msg: '未登录', success: false })
    }
    rawClient.defaults.adapter = adapter

    const p1 = request({ url: '/r1', method: 'get' })
    const p2 = request({ url: '/r2', method: 'get' })
    const p3 = request({ url: '/r3', method: 'get' })

    d1.resolve()
    d2.resolve()
    d3.resolve()

    const results = await Promise.allSettled([p1, p2, p3])
    expect(results.every((r) => r.status === 'rejected')).toBe(true)
    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).toHaveBeenCalledTimes(1)
  })

  it('does not clear a newly established session when an old request returns delayed 401', async () => {
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'true')
    setActivePinia(createPinia())
    authStore = useAuthStore()

    const requestDispatched = createDeferred<void>()
    const delayed = createDeferred<void>()
    let seenAuthHeader: unknown = 'unset'

    const adapter: AxiosAdapter = async (config) => {
      seenAuthHeader = config.headers.Authorization
      requestDispatched.resolve()
      await delayed.promise
      throw makeHttpError(config, 401, {
        code: 401,
        data: null,
        msg: '旧会话失效',
        success: false,
      })
    }
    rawClient.defaults.adapter = adapter

    const oldRequest = request({ url: '/api/web/old', method: 'get' })

    // Wait until Axios request interceptor has actually attached the old Bearer token
    await requestDispatched.promise
    expect(seenAuthHeader).toBe('Bearer token-session-1')

    // User logs out and signs in again with a brand-new session
    authStore.logout()
    await authStore.login({
      username: 'teacher_new',
      password: 'password123',
      role: 'teacher',
    })
    const newToken = authStore.accessToken

    delayed.resolve()
    await expect(oldRequest).rejects.toMatchObject({ code: 401 })

    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe(newToken)
    expect(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY)).toBe(newToken)
    expect(localStorage.getItem(USER_STORAGE_KEY)).toContain('teacher_new')
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('preserves session on HTTP 403 and business code 403', async () => {
    const adapter: AxiosAdapter = async (config) => {
      if (config.url === '/http-403') {
        throw makeHttpError(config, 403, {
          code: 403,
          data: null,
          msg: '没有权限',
          success: false,
        })
      }
      return {
        data: {
          code: 403,
          data: null,
          msg: '无权访问该课程',
          success: false,
        },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }
    rawClient.defaults.adapter = adapter

    await expect(request({ url: '/http-403', method: 'get' })).rejects.toMatchObject({ code: 403 })
    await expect(request({ url: '/biz-403', method: 'get' })).rejects.toMatchObject({ code: 403 })

    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('token-session-1')
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('does not redirect repeatedly when already on login page', async () => {
    // Navigate to login while unauthenticated so the guard keeps the user on /login
    authStore.logout()
    await router.replace('/login')
    expect(router.currentRoute.value.name).toBe('login')
    replaceSpy.mockClear()

    const adapter: AxiosAdapter = async (config) => {
      throw makeHttpError(config, 401, {
        code: 401,
        data: null,
        msg: '账号未登录',
        success: false,
      })
    }
    rawClient.defaults.adapter = adapter

    await expect(request({ url: '/api/web/courses', method: 'get' })).rejects.toMatchObject({
      code: 401,
    })

    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('does not attach Authorization header when session is invalid or cleared', async () => {
    authStore.logout()
    let seenAuthHeader: unknown = 'unset'

    const adapter: AxiosAdapter = async (config) => {
      seenAuthHeader = config.headers.Authorization
      return {
        data: { code: 0, data: { status: 'UP' }, msg: '', success: true },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }
    rawClient.defaults.adapter = adapter

    await request({ url: '/api/health', method: 'get' })
    expect(seenAuthHeader).toBeUndefined()
  })
})

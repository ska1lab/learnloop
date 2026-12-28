import { createPinia, setActivePinia } from 'pinia'
import {
  AxiosError,
  CanceledError,
  type AxiosAdapter,
  type InternalAxiosRequestConfig,
} from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import { router } from '@/router'
import { useAuthStore } from '@/stores/auth'
import {
  LEGACY_ACCESS_TOKEN_STORAGE_KEY,
  LEGACY_USER_STORAGE_KEY,
  sanitizeRedirectPath,
} from '@/utils/session'
import {
  ApiError,
  isApiError,
  request,
  requestRaw,
  setAccessTokenProvider,
  setRefreshHandler,
  setSessionIdentityProvider,
  setUnauthorizedHandler,
  type RefreshResult,
} from '@/utils/request'

function createDeferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeResponse(config: InternalAxiosRequestConfig, data: unknown, status = 200) {
  return {
    data,
    status,
    statusText: status === 200 ? 'OK' : String(status),
    headers: {},
    config,
  }
}

function makeHttpError(config: InternalAxiosRequestConfig, status: number, data: unknown) {
  return new AxiosError(
    `Request failed with status code ${status}`,
    AxiosError.ERR_BAD_RESPONSE,
    config,
    undefined,
    makeResponse(config, data, status),
  )
}

async function expectApiError(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise
  } catch (err) {
    expect(isApiError(err)).toBe(true)
    if (isApiError(err)) {
      return err
    }
  }
  throw new Error('Expected promise to reject with ApiError')
}

describe('request API contract validation', () => {
  afterEach(() => {
    setAccessTokenProvider(null)
    setUnauthorizedHandler(null)
  })

  it('unwraps valid CommonResult data in request<T>', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 0,
        data: { id: 1, name: 'LearnLoop' },
        msg: '',
        success: true,
      })

    const data = await request<{ id: number; name: string }>({
      url: '/api/web/demo',
      method: 'GET',
      adapter,
    })

    expect(data).toEqual({ id: 1, name: 'LearnLoop' })
  })

  it('preserves full CommonResult envelope in requestRaw<T>', async () => {
    const envelope = {
      code: 0,
      data: { status: 'UP', service: 'learnloop-admin', timestamp: '2026-12-22T00:00:00Z' },
      msg: '',
      success: true,
    }
    const adapter: AxiosAdapter = async (config) => makeResponse(config, envelope)

    const result = await requestRaw<typeof envelope.data>({
      url: '/api/health',
      method: 'GET',
      adapter,
    })

    expect(result).toEqual(envelope)
  })

  it('allows legal data: null in requestRaw<T>', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 0,
        data: null,
        msg: '',
        success: true,
      })

    const result = await requestRaw<null>({
      url: '/api/web/empty',
      method: 'POST',
      adapter,
    })

    expect(result).toEqual({
      code: 0,
      data: null,
      msg: '',
      success: true,
    })
  })

  it('rejects missing required data (null) in request<T>', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 0,
        data: null,
        msg: '',
        success: true,
      })

    const error = await expectApiError(
      request<{ id: number }>({
        url: '/api/web/item',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('invalid_response')
    expect(error.code).toBeNull()
    expect(error.httpStatus).toBe(200)
  })

  it('rejects responses missing the data property', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 0,
        msg: '',
        success: true,
      })

    const error = await expectApiError(
      requestRaw({
        url: '/api/web/missing-data',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('invalid_response')
    expect(error.code).toBeNull()
  })

  it.each([
    ['null body', null],
    ['string body', 'ok'],
    ['array body', []],
    ['missing code', { data: null, msg: '', success: true }],
    ['string code', { code: '0', data: null, msg: '', success: true }],
    ['float code', { code: 0.5, data: null, msg: '', success: true }],
    ['missing msg', { code: 0, data: null, success: true }],
    ['non-string msg', { code: 0, data: null, msg: 123, success: true }],
    ['missing success', { code: 0, data: null, msg: '' }],
    ['non-boolean success', { code: 0, data: null, msg: '', success: 'true' }],
  ])('rejects invalid CommonResult envelope: %s', async (_label, body) => {
    const adapter: AxiosAdapter = async (config) => makeResponse(config, body)

    const error = await expectApiError(
      requestRaw({
        url: '/api/web/bad-envelope',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('invalid_response')
    expect(error.code).toBeNull()
  })

  it.each([
    ['code 0 with success false', { code: 0, data: null, msg: '', success: false }],
    ['non-zero code with success true', { code: 400, data: null, msg: '参数错误', success: true }],
  ])('rejects contradictory code and success: %s', async (_label, body) => {
    const adapter: AxiosAdapter = async (config) => makeResponse(config, body)

    const error = await expectApiError(
      requestRaw({
        url: '/api/web/contradictory',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('invalid_response')
    expect(error.code).toBeNull()
  })

  it('classifies HTTP 200 with non-zero business code as business error and preserves msg', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 400,
        data: null,
        msg: '请求参数不正确',
        success: false,
      })

    const error = await expectApiError(
      request({
        url: '/api/web/courses',
        method: 'POST',
        adapter,
      }),
    )

    expect(error.kind).toBe('business')
    expect(error.code).toBe(400)
    expect(error.businessCode).toBe(400)
    expect(error.httpStatus).toBe(200)
    expect(error.message).toBe('请求参数不正确')
  })

  it('classifies HTTP 5xx without valid CommonResult body as http error', async () => {
    const adapter: AxiosAdapter = async (config) => {
      throw makeHttpError(config, 502, '<html>Bad Gateway</html>')
    }

    const error = await expectApiError(
      request({
        url: '/api/web/courses',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('http')
    expect(error.code).toBe(502)
    expect(error.httpStatus).toBe(502)
    expect(error.businessCode).toBeUndefined()
    expect(error.message).toContain('HTTP 502')
  })

  it('classifies HTTP 500 with empty body as http error', async () => {
    const adapter: AxiosAdapter = async (config) => {
      throw makeHttpError(config, 500, undefined)
    }

    const error = await expectApiError(
      request({
        url: '/api/web/courses',
        method: 'GET',
        adapter,
      }),
    )

    expect(error.kind).toBe('http')
    expect(error.code).toBe(500)
    expect(error.httpStatus).toBe(500)
  })

  it('distinguishes timeout, network failure, and AbortController cancellation without code 0', async () => {
    const timeoutAdapter: AxiosAdapter = async (config) => {
      throw new AxiosError('timeout of 15000ms exceeded', 'ECONNABORTED', config)
    }
    const timeoutErr = await expectApiError(
      request({ url: '/timeout', method: 'GET', adapter: timeoutAdapter }),
    )
    expect(timeoutErr.kind).toBe('timeout')
    expect(timeoutErr.code).toBeNull()
    expect(timeoutErr.code).not.toBe(0)

    const networkAdapter: AxiosAdapter = async (config) => {
      throw new AxiosError('Network Error', AxiosError.ERR_NETWORK, config)
    }
    const networkErr = await expectApiError(
      request({ url: '/network', method: 'GET', adapter: networkAdapter }),
    )
    expect(networkErr.kind).toBe('network')
    expect(networkErr.code).toBeNull()
    expect(networkErr.code).not.toBe(0)

    const controller = new AbortController()
    const cancelAdapter: AxiosAdapter = async (config) => {
      controller.abort()
      throw new CanceledError('canceled', config)
    }
    const cancelErr = await expectApiError(
      request({
        url: '/cancel',
        method: 'GET',
        signal: controller.signal,
        adapter: cancelAdapter,
      }),
    )
    expect(cancelErr.kind).toBe('canceled')
    expect(cancelErr.code).toBeNull()
    expect(cancelErr.message).not.toContain('无法连接后端')
  })

  it('does not leak Authorization token or request password in ApiError', async () => {
    const secretToken = 'super-secret-bearer-token-xyz'
    const secretPassword = 'my-secret-password-999'
    setAccessTokenProvider(() => secretToken)

    const adapter: AxiosAdapter = async (config) => {
      throw new AxiosError('Network Error', AxiosError.ERR_NETWORK, config)
    }

    const error = await expectApiError(
      request({
        url: '/api/web/auth/login',
        method: 'POST',
        data: { username: 'teacher', password: secretPassword },
        adapter,
      }),
    )

    const serialized = JSON.stringify({
      name: error.name,
      message: error.message,
      kind: error.kind,
      code: error.code,
      httpStatus: error.httpStatus,
      businessCode: error.businessCode,
    })
    expect(serialized).not.toContain(secretToken)
    expect(serialized).not.toContain(secretPassword)
  })
})

describe('request authentication invalidation lifecycle', () => {
  let authStore: ReturnType<typeof useAuthStore>
  let replaceSpy: ReturnType<typeof vi.spyOn>
  let logoutApiSpy: ReturnType<typeof vi.spyOn>

  beforeEach(async () => {
    localStorage.clear()
    setActivePinia(createPinia())
    authStore = useAuthStore()
    authStore.setSession('token-session-1', {
      username: 'teacher_1',
      displayName: '教师1',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list'],
    })

    logoutApiSpy = vi.spyOn(authApi, 'logoutWebApi').mockResolvedValue()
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
    setAccessTokenProvider(null)
    setSessionIdentityProvider(null)
    setRefreshHandler(null)
    setUnauthorizedHandler(null)
    replaceSpy.mockRestore()
    logoutApiSpy.mockRestore()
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

    const error = await expectApiError(request({ url: '/api/web/courses', method: 'get', adapter }))
    expect(error.kind).toBe('unauthorized')
    expect(error.code).toBe(401)
    expect(error.httpStatus).toBe(401)

    expect(authStore.isAuthenticated).toBe(false)
    expect(localStorage.getItem(LEGACY_ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(replaceSpy).toHaveBeenCalledTimes(1)
    expect(replaceSpy).toHaveBeenCalledWith({
      name: 'login',
      query: { redirect: '/courses?tab=members' },
    })
  })

  it('invalidates session on HTTP 200 with business code 401', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, {
        code: 401,
        data: null,
        msg: '登录已过期',
        success: false,
      })

    const error = await expectApiError(request({ url: '/api/web/courses', method: 'get', adapter }))
    expect(error.kind).toBe('unauthorized')
    expect(error.code).toBe(401)
    expect(error.businessCode).toBe(401)
    expect(error.httpStatus).toBe(200)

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
        return makeResponse(config, { code: 401, data: null, msg: '过期', success: false })
      }
      await d3.promise
      throw makeHttpError(config, 401, { code: 401, data: null, msg: '未登录', success: false })
    }

    const p1 = request({ url: '/r1', method: 'get', adapter })
    const p2 = request({ url: '/r2', method: 'get', adapter })
    const p3 = request({ url: '/r3', method: 'get', adapter })

    d1.resolve()
    d2.resolve()
    d3.resolve()

    const results = await Promise.allSettled([p1, p2, p3])
    expect(results.every((r) => r.status === 'rejected')).toBe(true)
    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).toHaveBeenCalledTimes(1)
  })

  it('does not attach Authorization header from legacy localStorage when token provider is unset', async () => {
    setAccessTokenProvider(null)
    localStorage.setItem(LEGACY_ACCESS_TOKEN_STORAGE_KEY, 'legacy-forged-token')
    localStorage.setItem(
      LEGACY_USER_STORAGE_KEY,
      JSON.stringify({ username: 'legacy', displayName: '遗留账号', role: 'admin' }),
    )

    let seenAuthHeader: unknown = 'unset'
    const adapter: AxiosAdapter = async (config) => {
      seenAuthHeader = config.headers.Authorization
      return makeResponse(config, { code: 0, data: 'ok', msg: '', success: true })
    }

    await request({ url: '/api/web/health', method: 'get', adapter })
    expect(seenAuthHeader).toBeUndefined()
  })

  it('does not clear a newly established session when an old request returns delayed 401', async () => {
    const loginSpy = vi.spyOn(authApi, 'loginWebApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'token-session-2',
      expiresIn: 1800,
      sessionExpiresAt: '2026-12-30T00:00:00Z',
    })
    const meSpy = vi.spyOn(authApi, 'fetchMeApi').mockResolvedValue({
      id: '2',
      username: 'teacher_new',
      realName: '新教师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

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

    const oldRequest = request({ url: '/api/web/old', method: 'get', adapter })

    await requestDispatched.promise
    expect(seenAuthHeader).toBe('Bearer token-session-1')

    await authStore.logout()
    await authStore.login({
      username: 'teacher_new',
      password: 'ValidNewPassword-2026!',
    })
    const newToken = authStore.accessToken

    delayed.resolve()
    const error = await expectApiError(oldRequest)
    expect(error.kind).toBe('unauthorized')
    expect(error.code).toBe(401)

    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe(newToken)
    expect(localStorage.getItem(LEGACY_ACCESS_TOKEN_STORAGE_KEY)).toBeNull()
    expect(localStorage.getItem(LEGACY_USER_STORAGE_KEY)).toBeNull()
    expect(replaceSpy).not.toHaveBeenCalled()

    loginSpy.mockRestore()
    meSpy.mockRestore()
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
      return makeResponse(config, {
        code: 403,
        data: null,
        msg: '无权访问该课程',
        success: false,
      })
    }

    const err1 = await expectApiError(request({ url: '/http-403', method: 'get', adapter }))
    expect(err1.kind).toBe('forbidden')
    expect(err1.code).toBe(403)
    expect(err1.httpStatus).toBe(403)

    const err2 = await expectApiError(request({ url: '/biz-403', method: 'get', adapter }))
    expect(err2.kind).toBe('forbidden')
    expect(err2.code).toBe(403)
    expect(err2.businessCode).toBe(403)
    expect(err2.httpStatus).toBe(200)

    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('token-session-1')
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('preserves session on HTTP 429 rate_limited and HTTP 503 service_unavailable', async () => {
    const adapter: AxiosAdapter = async (config) => {
      if (config.url === '/rl') {
        throw makeHttpError(config, 429, {
          code: 429,
          data: null,
          msg: '尝试次数过多',
          success: false,
        })
      }
      throw makeHttpError(config, 503, {
        code: 503,
        data: null,
        msg: '服务暂不可用',
        success: false,
      })
    }

    const err429 = await expectApiError(request({ url: '/rl', method: 'post', adapter }))
    expect(err429.kind).toBe('rate_limited')
    expect(err429.code).toBe(429)

    const err503 = await expectApiError(request({ url: '/down', method: 'get', adapter }))
    expect(err503.kind).toBe('service_unavailable')
    expect(err503.code).toBe(503)

    expect(authStore.isAuthenticated).toBe(true)
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('does not redirect repeatedly when already on login page', async () => {
    await authStore.logout()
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

    const error = await expectApiError(request({ url: '/api/web/courses', method: 'get', adapter }))
    expect(error.kind).toBe('unauthorized')
    expect(error.code).toBe(401)

    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('merges concurrent 100001 refreshes, retries GET once, and skips non-idempotent POST retry', async () => {
    let refreshCalls = 0
    setRefreshHandler(async (): Promise<RefreshResult> => {
      refreshCalls += 1
      await new Promise((r) => setTimeout(r, 10))
      authStore.setSession('token-rotated-2', {
        username: 'teacher_1',
        displayName: '教师1',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-rotated-2' }
    })

    let postAttempts = 0
    const adapter: AxiosAdapter = async (config) => {
      if (config.method === 'post') {
        postAttempts += 1
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      if (config.headers.Authorization === 'Bearer token-session-1') {
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      return makeResponse(config, {
        code: 0,
        data: { ok: true },
        msg: '',
        success: true,
      })
    }

    const [r1, r2, pErr] = await Promise.all([
      request<{ ok: boolean }>({ url: '/get-1', method: 'get', adapter }),
      request<{ ok: boolean }>({ url: '/get-2', method: 'get', adapter }),
      expectApiError(request({ url: '/write-1', method: 'post', adapter })),
    ])

    expect(refreshCalls).toBe(1)
    expect(r1.ok).toBe(true)
    expect(r2.ok).toBe(true)
    expect(postAttempts).toBe(1)
    expect(pErr.kind).toBe('unauthorized')
    expect(authStore.accessToken).toBe('token-rotated-2')
  })

  it.each([
    [
      '503 service_unavailable',
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        businessCode: 503,
        message: '服务暂不可用',
      }),
      'service_unavailable',
      503,
    ],
    [
      '429 rate_limited',
      new ApiError({
        kind: 'rate_limited',
        code: 429,
        httpStatus: 429,
        businessCode: 429,
        message: '请求过于频繁',
      }),
      'rate_limited',
      429,
    ],
    [
      'network error',
      new ApiError({
        kind: 'network',
        code: null,
        message: '无法连接后端服务',
      }),
      'network',
      null,
    ],
  ])(
    'preserves session when 100001 refresh fails transiently (%s)',
    async (_label, transientErr, expectedKind, expectedCode) => {
      setRefreshHandler(async (): Promise<RefreshResult> => {
        return { status: 'transient', error: transientErr }
      })

      const adapter: AxiosAdapter = async (config) => {
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }

      const err = await expectApiError(request({ url: '/protected', method: 'get', adapter }))
      expect(err.kind).toBe(expectedKind)
      expect(err.code).toBe(expectedCode)
      expect(authStore.isAuthenticated).toBe(true)
      expect(authStore.accessToken).toBe('token-session-1')
      expect(replaceSpy).not.toHaveBeenCalled()
    },
  )

  it('clears session when 100001 refresh returns invalid (401/100004)', async () => {
    setRefreshHandler(async (): Promise<RefreshResult> => ({ status: 'invalid' }))

    const adapter: AxiosAdapter = async (config) => {
      throw makeHttpError(config, 401, {
        code: 100001,
        data: null,
        msg: '访问令牌已过期',
        success: false,
      })
    }

    const err = await expectApiError(request({ url: '/protected', method: 'get', adapter }))
    expect(err.kind).toBe('unauthorized')
    expect(err.code).toBe(100001)
    expect(authStore.isAuthenticated).toBe(false)
    expect(replaceSpy).toHaveBeenCalledTimes(1)
  })

  it('handles 100001 on HTTP 200 business envelope by refreshing and retrying GET once', async () => {
    let refreshCalls = 0
    setRefreshHandler(async (): Promise<RefreshResult> => {
      refreshCalls += 1
      authStore.setSession('token-rotated-200', {
        username: 'teacher_1',
        displayName: '教师1',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-rotated-200' }
    })

    const adapter: AxiosAdapter = async (config) => {
      if (config.headers.Authorization === 'Bearer token-session-1') {
        return makeResponse(config, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      return makeResponse(config, {
        code: 0,
        data: { recovered: true },
        msg: '',
        success: true,
      })
    }

    const result = await request<{ recovered: boolean }>({
      url: '/biz-100001',
      method: 'get',
      adapter,
    })

    expect(refreshCalls).toBe(1)
    expect(result.recovered).toBe(true)
    expect(authStore.accessToken).toBe('token-rotated-200')
  })

  it('does not trigger refresh or clear new session when 100001 arrives with stale token', async () => {
    const refreshSpy = vi.fn(async (): Promise<RefreshResult> => ({
      status: 'ok',
      accessToken: 'should-not-run',
    }))
    setRefreshHandler(refreshSpy)

    const dispatched = createDeferred<void>()
    const delayed = createDeferred<void>()

    const adapter: AxiosAdapter = async (config) => {
      dispatched.resolve()
      await delayed.promise
      throw makeHttpError(config, 401, {
        code: 100001,
        data: null,
        msg: '旧访问令牌已过期',
        success: false,
      })
    }

    const oldRequest = request({ url: '/stale-get', method: 'get', adapter })
    await dispatched.promise

    authStore.setSession('token-newer-session', {
      id: '2',
      username: 'teacher_2',
      displayName: '教师2',
      role: 'teacher',
    })

    delayed.resolve()
    const err = await expectApiError(oldRequest)
    expect(err.kind).toBe('unauthorized')
    expect(refreshSpy).not.toHaveBeenCalled()
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('token-newer-session')
    expect(replaceSpy).not.toHaveBeenCalled()
  })

  it('does not retry request when active account switched during refresh', async () => {
    authStore.setSession('token-user-a', {
      id: 'user-a',
      username: 'teacher_a',
      displayName: '教师A',
      role: 'teacher',
    })
    setSessionIdentityProvider(() => authStore.user?.id)

    setRefreshHandler(async (): Promise<RefreshResult> => {
      authStore.setSession('token-user-b', {
        id: 'user-b',
        username: 'teacher_b',
        displayName: '教师B',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-user-b' }
    })

    let attempts = 0
    const adapter: AxiosAdapter = async (config) => {
      attempts += 1
      throw makeHttpError(config, 401, {
        code: 100001,
        data: null,
        msg: '访问令牌已过期',
        success: false,
      })
    }

    const err = await expectApiError(request({ url: '/user-a-data', method: 'get', adapter }))
    expect(err.kind).toBe('unauthorized')
    expect(attempts).toBe(1)
    expect(authStore.user?.id).toBe('user-b')
  })

  it('fails closed when session identity becomes missing after 100001 refresh', async () => {
    authStore.setSession('token-user-a', {
      id: 'user-a',
      username: 'teacher_a',
      displayName: '教师A',
      role: 'teacher',
    })
    setSessionIdentityProvider(() => authStore.user?.id)

    setRefreshHandler(async (): Promise<RefreshResult> => {
      authStore.setSession('token-missing-id', {
        username: 'teacher_a',
        displayName: '教师A',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-missing-id' }
    })

    let attempts = 0
    const adapter: AxiosAdapter = async (config) => {
      attempts += 1
      throw makeHttpError(config, 401, {
        code: 100001,
        data: null,
        msg: '访问令牌已过期',
        success: false,
      })
    }

    const err = await expectApiError(request({ url: '/user-a-data', method: 'get', adapter }))
    expect(err.kind).toBe('unauthorized')
    expect(attempts).toBe(1)
  })

  it('retries POST with idempotentRetry or Idempotency-Key once after 100001 refresh', async () => {
    setRefreshHandler(async (): Promise<RefreshResult> => {
      authStore.setSession('token-rotated-post', {
        username: 'teacher_1',
        displayName: '教师1',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-rotated-post' }
    })

    let attempts = 0
    const adapter: AxiosAdapter = async (config) => {
      attempts += 1
      if (config.headers.Authorization === 'Bearer token-session-1') {
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      return makeResponse(config, {
        code: 0,
        data: { ok: true },
        msg: '',
        success: true,
      })
    }

    const res = await request<{ ok: boolean }>({
      url: '/idempotent-write',
      method: 'post',
      idempotentRetry: true,
      adapter,
    })
    expect(res.ok).toBe(true)
    expect(attempts).toBe(2)
  })

  it('retries POST with Idempotency-Key after refresh preserving the header', async () => {
    setRefreshHandler(async (): Promise<RefreshResult> => {
      authStore.setSession('token-rotated-idempotency', {
        username: 'teacher_1',
        displayName: '教师1',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-rotated-idempotency' }
    })

    let attempts = 0
    const seenKeys: unknown[] = []
    const adapter: AxiosAdapter = async (config) => {
      attempts += 1
      seenKeys.push(config.headers['Idempotency-Key'] ?? config.headers['idempotency-key'])
      if (attempts === 1) {
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      return makeResponse(config, {
        code: 0,
        data: { ok: true },
        msg: '',
        success: true,
      })
    }

    const res = await request<{ ok: boolean }>({
      url: '/idempotency-header-write',
      method: 'post',
      headers: { 'Idempotency-Key': 'key-material-1' },
      adapter,
    })
    expect(res.ok).toBe(true)
    expect(attempts).toBe(2)
    expect(seenKeys).toEqual(['key-material-1', 'key-material-1'])
  })

  it('retries POST with lowercase idempotency-key header after refresh preserving the header', async () => {
    setRefreshHandler(async (): Promise<RefreshResult> => {
      authStore.setSession('token-rotated-idempotency-lower', {
        username: 'teacher_1',
        displayName: '教师1',
        role: 'teacher',
      })
      return { status: 'ok', accessToken: 'token-rotated-idempotency-lower' }
    })

    let attempts = 0
    const seenKeys: unknown[] = []
    const adapter: AxiosAdapter = async (config) => {
      attempts += 1
      seenKeys.push(config.headers['Idempotency-Key'] ?? config.headers['idempotency-key'])
      if (attempts === 1) {
        throw makeHttpError(config, 401, {
          code: 100001,
          data: null,
          msg: '访问令牌已过期',
          success: false,
        })
      }
      return makeResponse(config, {
        code: 0,
        data: { ok: true },
        msg: '',
        success: true,
      })
    }

    const res = await request<{ ok: boolean }>({
      url: '/idempotency-lower-header-write',
      method: 'post',
      headers: { 'idempotency-key': 'key-material-lower' },
      adapter,
    })
    expect(res.ok).toBe(true)
    expect(attempts).toBe(2)
    expect(seenKeys).toEqual(['key-material-lower', 'key-material-lower'])
  })

  it('does not trigger refresh for 100002 invalid or 100003 revoked tokens', async () => {
    const refreshSpy = vi.fn(async (): Promise<RefreshResult> => ({
      status: 'ok',
      accessToken: 'should-not-happen',
    }))
    setRefreshHandler(refreshSpy)

    const adapter: AxiosAdapter = async (config) => {
      throw makeHttpError(config, 401, {
        code: 100003,
        data: null,
        msg: '会话已撤销',
        success: false,
      })
    }

    const err = await expectApiError(request({ url: '/protected', method: 'get', adapter }))
    expect(err.code).toBe(100003)
    expect(refreshSpy).not.toHaveBeenCalled()
    expect(authStore.isAuthenticated).toBe(false)
  })

  it('does not attach Authorization header when session is invalid or cleared', async () => {
    await authStore.logout()
    let seenAuthHeader: unknown = 'unset'

    const adapter: AxiosAdapter = async (config) => {
      seenAuthHeader = config.headers.Authorization
      return makeResponse(config, {
        code: 0,
        data: { status: 'UP', service: 'learnloop-admin', timestamp: '2026-12-22T00:00:00Z' },
        msg: '',
        success: true,
      })
    }

    await request({ url: '/api/health', method: 'get', adapter })
    expect(seenAuthHeader).toBeUndefined()
  })
})

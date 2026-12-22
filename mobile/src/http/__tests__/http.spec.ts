import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { http, httpRaw, setMobileRefreshHandler } from '@/http/http'
import { useAuthStore } from '@/store/auth'

describe('mobile http recovery, retry, and contract validation', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('mob-token-1', {
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
  })

  afterEach(() => {
    setMobileRefreshHandler(null)
    vi.restoreAllMocks()
  })

  it('distinguishes legal data: null from missing data property', async () => {
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      if (options.url === '/ok-null') {
        options.success({ statusCode: 200, data: { code: 0, data: null, msg: '', success: true } })
      }
      else {
        options.success({ statusCode: 200, data: { code: 0, msg: '', success: true } })
      }
    })

    const rawNull = await httpRaw<null>({ url: '/ok-null', method: 'POST', hideErrorToast: true })
    expect(rawNull.code).toBe(0)
    expect(rawNull.data).toBeNull()

    await expect(http<null>({ url: '/ok-null', method: 'POST', hideErrorToast: true })).rejects.toThrow()
    await expect(httpRaw({ url: '/missing-data', method: 'GET', hideErrorToast: true })).rejects.toThrow()
  })

  it('merges concurrent 100001 refreshes, retries GET once, and skips non-idempotent POST retry', async () => {
    let refreshCount = 0
    const auth = useAuthStore()
    setMobileRefreshHandler(async () => {
      refreshCount += 1
      await new Promise(r => setTimeout(r, 10))
      auth.setSession('mob-token-2', auth.user!)
      return 'mob-token-2'
    })

    let postCalls = 0
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      if (options.method === 'POST') {
        postCalls += 1
        options.success({
          statusCode: 401,
          data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
        })
        return
      }
      const authHeader = options.header?.Authorization
      if (authHeader === 'Bearer mob-token-1') {
        options.success({
          statusCode: 401,
          data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
        })
        return
      }
      options.success({
        statusCode: 200,
        data: { code: 0, data: { ok: true }, msg: '', success: true },
      })
    })

    const [r1, r2, pErr] = await Promise.all([
      http<{ ok: boolean }>({ url: '/a', method: 'GET', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }),
      http<{ ok: boolean }>({ url: '/b', method: 'GET', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }),
      http({ url: '/c', method: 'POST', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }).catch((e: { type?: string }) => e) as Promise<{ type?: string }>,
    ])

    expect(refreshCount).toBe(1)
    expect(r1.ok).toBe(true)
    expect(r2.ok).toBe(true)
    expect(postCalls).toBe(1)
    expect(pErr.type).toBe('auth')
    expect(auth.accessToken).toBe('mob-token-2')
  })

  it('preserves session on 403, 429, 503, and network failures', async () => {
    const auth = useAuthStore()
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      if (options.url === '/net') {
        options.fail({ errMsg: 'request:fail' })
        return
      }
      const status = Number(options.url.slice(1))
      options.success({
        statusCode: status,
        data: { code: status, data: null, msg: `err-${status}`, success: false },
      })
    })

    for (const url of ['/403', '/429', '/503', '/net']) {
      await expect(http({ url, method: 'GET', hideErrorToast: true })).rejects.toBeDefined()
      expect(auth.isAuthenticated).toBe(true)
      expect(auth.accessToken).toBe('mob-token-1')
    }
  })

  it('does not refresh on 100003 revoked token and clears only matching session', async () => {
    const auth = useAuthStore()
    const refreshSpy = vi.fn(async () => 'should-not-run')
    setMobileRefreshHandler(refreshSpy)

    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      options.success({
        statusCode: 401,
        data: { code: 100003, data: null, msg: '会话已撤销', success: false },
      })
    })

    await expect(http({
      url: '/stale',
      method: 'GET',
      skipAuthRedirect: true,
      hideErrorToast: true,
      header: { Authorization: 'Bearer old-other-session' },
    })).rejects.toBeDefined()

    expect(refreshSpy).not.toHaveBeenCalled()
    expect(auth.isAuthenticated).toBe(true)

    await expect(http({
      url: '/active',
      method: 'GET',
      skipAuthRedirect: true,
      hideErrorToast: true,
      header: { Authorization: 'Bearer mob-token-1' },
    })).rejects.toBeDefined()
    expect(auth.isAuthenticated).toBe(false)
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick } from 'vue'
import { useAvatar } from '@/api/avatar'
import { http, httpBinary, httpRaw, setMobileRefreshHandler } from '@/http/http'
import { requestInterceptor } from '@/http/interceptor'
import { isMobileApiError, MobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'

describe('mobile http recovery, retry, error contract, and interceptor integration', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('mob-token-1', {
      id: '101',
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

  it('uses the current session for H5 avatar upload, fallback and reload', async () => {
    const auth = useAuthStore()
    const url = '/api/mobile/profile/avatar?v=fb9eabcd-1234-1234-1234-112233445566'
    const file = new File(['png'], 'avatar.png', { type: 'image/png' })
    const upload = vi.fn((options: UniApp.UploadFileOption) => {
      expect(options.files?.[0]?.file).toBe(file)
      options.success?.({ statusCode: 200, data: JSON.stringify({ code: 0, success: true, msg: '', data: { avatarUrl: url } }) })
    })
    vi.stubGlobal('uni', { ...uni, uploadFile: upload })
    const request = vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      expect(options.url).toBe(url)
      options.success({ statusCode: 200, header: { 'content-type': 'image/png' }, data: new ArrayBuffer(20) })
      return {} as any
    })
    const scope = effectScope()
    const avatar = scope.run(useAvatar)!
    try {
      expect(avatar.preview.value).toBe('')
      await avatar.upload(new File(['x'], 'x.jpg', { type: 'image/png' }))
      await avatar.upload(new File([new ArrayBuffer(2097153)], 'x.png', { type: 'image/png' }))
      expect(upload).not.toHaveBeenCalled()
      await avatar.upload(file)
      await nextTick()
      await Promise.resolve()
      expect(auth.user?.avatarUrl).toBe(url)
      expect(avatar.preview.value).toMatch(/^blob:/)
      const reloaded = scope.run(useAvatar)!
      await new Promise(resolve => setTimeout(resolve, 0))
      expect(reloaded.preview.value).toMatch(/^blob:/)
      expect(request).toHaveBeenCalledTimes(2)
      auth.user!.avatarUrl = 'https://example.org/a.png'
      await nextTick()
      expect(avatar.preview.value).toBe('')
      expect(request).toHaveBeenCalledTimes(2)
      auth.user = null
      await avatar.upload(file)
      expect(upload).toHaveBeenCalledTimes(1)
    }
    finally {
      scope.stop()
      vi.unstubAllGlobals()
    }
  })

  it('returns real MobileApiError instances preserving backend msg and classifies fail errors', async () => {
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      if (options.url === '/biz-err') {
        options.success({
          statusCode: 200,
          data: { code: 100012, data: null, msg: '新密码不能与旧密码相同', success: false },
        })
      }
      else if (options.url === '/timeout') {
        options.fail({ errMsg: 'request:fail timeout' })
      }
      else if (options.url === '/abort') {
        options.fail({ errMsg: 'request:fail abort' })
      }
      else {
        options.fail({ errMsg: 'request:fail connection refused' })
      }
    })

    const bizErr = await http({ url: '/biz-err', method: 'POST', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(bizErr).toBeInstanceOf(Error)
    expect(bizErr).toBeInstanceOf(MobileApiError)
    expect(isMobileApiError(bizErr)).toBe(true)
    expect((bizErr as MobileApiError).type).toBe('business')
    expect((bizErr as MobileApiError).code).toBe(100012)
    expect((bizErr as MobileApiError).message).toBe('新密码不能与旧密码相同')

    const timeoutErr = await http({ url: '/timeout', method: 'GET', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(timeoutErr).toBeInstanceOf(MobileApiError)
    expect((timeoutErr as MobileApiError).type).toBe('timeout')

    const cancelErr = await http({ url: '/abort', method: 'GET', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(cancelErr).toBeInstanceOf(MobileApiError)
    expect((cancelErr as MobileApiError).type).toBe('canceled')

    const netErr = await http({ url: '/net', method: 'GET', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(netErr).toBeInstanceOf(MobileApiError)
    expect((netErr as MobileApiError).type).toBe('network')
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

    const nullOnHttp = await http<null>({ url: '/ok-null', method: 'POST', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(nullOnHttp).toBeInstanceOf(MobileApiError)
    expect((nullOnHttp as MobileApiError).type).toBe('invalid_response')

    const missingOnRaw = await httpRaw({ url: '/missing-data', method: 'GET', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(missingOnRaw).toBeInstanceOf(MobileApiError)
    expect((missingOnRaw as MobileApiError).type).toBe('invalid_response')

    const missingOnHttp = await http({ url: '/missing-data', method: 'GET', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(missingOnHttp).toBeInstanceOf(MobileApiError)
    expect((missingOnHttp as MobileApiError).type).toBe('invalid_response')
  })

  it('supports PATCH method returning legal data: null and preserves session on 403', async () => {
    const auth = useAuthStore()
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      if (options.method === 'PATCH' && options.url === '/api/mobile/profile') {
        options.success({ statusCode: 200, data: { code: 0, data: null, msg: '', success: true } })
      }
      else {
        options.success({ statusCode: 403, data: { code: 403, data: null, msg: '无权限', success: false } })
      }
    })

    const patchRes = await httpRaw<null>({
      url: '/api/mobile/profile',
      method: 'PATCH',
      data: { mobile: null },
      hideErrorToast: true,
    })
    expect(patchRes.code).toBe(0)
    expect(patchRes.data).toBeNull()

    const forbiddenErr = await httpRaw({
      url: '/api/web/profile',
      method: 'GET',
      hideErrorToast: true,
    }).catch((e: MobileApiError) => e)
    expect(forbiddenErr).toBeInstanceOf(MobileApiError)
    expect((forbiddenErr as MobileApiError).statusCode).toBe(403)
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('mob-token-1')
  })

  it('merges concurrent 100001 refreshes, retries safe/idempotent requests once, and skips non-idempotent POST retry', async () => {
    let refreshCount = 0
    const auth = useAuthStore()
    setMobileRefreshHandler(async () => {
      refreshCount += 1
      await new Promise(r => setTimeout(r, 10))
      auth.setSession('mob-token-2', auth.user!)
      return { status: 'ok', accessToken: 'mob-token-2' }
    })

    let postCalls = 0
    let idempotentPostCalls = 0
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      const authHeader = options.header?.Authorization
      if (options.url === '/c') {
        postCalls += 1
        options.success({
          statusCode: 401,
          data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
        })
        return
      }
      if (options.url === '/d') {
        idempotentPostCalls += 1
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
        return
      }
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

    const [r1, r2, rIdem, pErr] = await Promise.all([
      http<{ ok: boolean }>({ url: '/a', method: 'GET', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }),
      http<{ ok: boolean }>({ url: '/b', method: 'GET', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }),
      http<{ ok: boolean }>({ url: '/d', method: 'POST', header: { 'Authorization': 'Bearer mob-token-1', 'Idempotency-Key': 'k-1' }, hideErrorToast: true }),
      http({ url: '/c', method: 'POST', header: { Authorization: 'Bearer mob-token-1' }, hideErrorToast: true }).catch((e: MobileApiError) => e),
    ])

    expect(refreshCount).toBe(1)
    expect(r1.ok).toBe(true)
    expect(r2.ok).toBe(true)
    expect(rIdem.ok).toBe(true)
    expect(idempotentPostCalls).toBe(2)
    expect(postCalls).toBe(1)
    expect(pErr).toBeInstanceOf(MobileApiError)
    expect((pErr as MobileApiError).type).toBe('auth')
    expect(auth.accessToken).toBe('mob-token-2')
  })

  it('preserves session on transient refresh failure and clears only on invalid refresh result', async () => {
    const auth = useAuthStore()
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      options.success({
        statusCode: 401,
        data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
      })
    })

    setMobileRefreshHandler(async () => ({
      status: 'transient',
      error: new MobileApiError({ type: 'service_unavailable', statusCode: 503, message: '服务暂不可用' }),
    }))
    const transientErr = await http({
      url: '/courses',
      method: 'GET',
      skipAuthRedirect: true,
      hideErrorToast: true,
      header: { Authorization: 'Bearer mob-token-1' },
    }).catch((e: MobileApiError) => e)
    expect(transientErr).toBeInstanceOf(MobileApiError)
    expect((transientErr as MobileApiError).type).toBe('service_unavailable')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('mob-token-1')

    setMobileRefreshHandler(async () => ({ status: 'invalid' }))
    const invalidErr = await http({
      url: '/courses',
      method: 'GET',
      skipAuthRedirect: true,
      hideErrorToast: true,
      header: { Authorization: 'Bearer mob-token-1' },
    }).catch((e: MobileApiError) => e)
    expect(invalidErr).toBeInstanceOf(MobileApiError)
    expect((invalidErr as MobileApiError).type).toBe('auth')
    expect(auth.isAuthenticated).toBe(false)
  })

  it('never recursively refreshes /api/mobile/auth/refresh', async () => {
    const refreshSpy = vi.fn(async () => ({ status: 'ok' as const, accessToken: 'loop-token' }))
    setMobileRefreshHandler(refreshSpy)

    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      options.success({
        statusCode: 401,
        data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
      })
    })

    await expect(http({
      url: '/api/mobile/auth/refresh',
      method: 'POST',
      skipAuthRedirect: true,
      hideErrorToast: true,
    })).rejects.toBeInstanceOf(MobileApiError)
    expect(refreshSpy).not.toHaveBeenCalled()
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
      await expect(http({ url, method: 'GET', hideErrorToast: true })).rejects.toBeInstanceOf(MobileApiError)
      expect(auth.isAuthenticated).toBe(true)
      expect(auth.accessToken).toBe('mob-token-1')
    }
  })

  it('does not refresh on 100003 revoked token and clears only matching session', async () => {
    const auth = useAuthStore()
    const refreshSpy = vi.fn(async () => ({ status: 'ok' as const, accessToken: 'should-not-run' }))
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
    })).rejects.toBeInstanceOf(MobileApiError)

    expect(refreshSpy).not.toHaveBeenCalled()
    expect(auth.isAuthenticated).toBe(true)

    await expect(http({
      url: '/active',
      method: 'GET',
      skipAuthRedirect: true,
      hideErrorToast: true,
      header: { Authorization: 'Bearer mob-token-1' },
    })).rejects.toBeInstanceOf(MobileApiError)
    expect(auth.isAuthenticated).toBe(false)
  })

  it('runs requestInterceptor and http together to block delayed 401 and 100001 from affecting a newer session without mutating caller headers', async () => {
    let capturedInvoke: ((options: any) => any) | undefined
    vi.spyOn(uni, 'addInterceptor').mockImplementation(((eventOrOptions: any, interceptor?: any) => {
      if (eventOrOptions === 'request' && interceptor?.invoke) {
        capturedInvoke = interceptor.invoke
      }
    }) as typeof uni.addInterceptor)
    requestInterceptor.install()
    expect(capturedInvoke).toBeTypeOf('function')

    const auth = useAuthStore()
    const refreshSpy = vi.fn(async () => ({ status: 'ok' as const, accessToken: 'should-not-run' }))
    setMobileRefreshHandler(refreshSpy)

    const pendingResponses: Array<{ url: string, success: (res: any) => void }> = []
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      // 模拟 uni-app 在调用底层请求前执行 requestInterceptor.invoke
      const intercepted = capturedInvoke!({ ...options })
      pendingResponses.push({
        url: intercepted.url,
        success: intercepted.success,
      })
    })

    const sharedHeader = { 'X-Custom': 'keep-me' }
    const old401Promise = http({
      url: '/api/mobile/old-401',
      method: 'GET',
      header: sharedHeader,
      skipAuthRedirect: true,
      hideErrorToast: true,
    }).catch(e => e)

    const old100001Promise = http({
      url: '/api/mobile/old-100001',
      method: 'GET',
      header: sharedHeader,
      skipAuthRedirect: true,
      hideErrorToast: true,
    }).catch(e => e)

    // 不得污染调用方传入的共享 header 对象
    expect(sharedHeader).toEqual({ 'X-Custom': 'keep-me' })

    // 切换为新登录会话
    auth.setSession('mob-token-new', {
      id: '202',
      username: '002023002002',
      realName: '李同学',
      displayName: '李同学',
      role: 'student',
    })

    // 延迟到达的旧会话 401 和 100001
    pendingResponses[0].success({
      statusCode: 401,
      data: { code: 401, data: null, msg: '未登录', success: false },
    })
    pendingResponses[1].success({
      statusCode: 401,
      data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
    })

    const [err401, err100001] = await Promise.all([old401Promise, old100001Promise])
    expect(err401).toBeInstanceOf(MobileApiError)
    expect(err100001).toBeInstanceOf(MobileApiError)
    expect(refreshSpy).not.toHaveBeenCalled()
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('mob-token-new')
    expect(auth.user?.username).toBe('002023002002')
  })

  it('prevents cross-account or cross-login-session replay after 100001 refresh', async () => {
    const auth = useAuthStore()
    let attempts = 0
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      attempts += 1
      options.success({
        statusCode: 401,
        data: { code: 100001, data: null, msg: '访问令牌已过期', success: false },
      })
    })

    // 场景1：刷新期间账号切换（user.id 变更）
    setMobileRefreshHandler(async () => {
      auth.setSession('mob-token-b', {
        id: '202',
        username: '002023002002',
        realName: '李同学',
        displayName: '李同学',
        role: 'student',
      })
      return { status: 'ok', accessToken: 'mob-token-b' }
    })
    const errSwitch = await http({
      url: '/student-a-data',
      method: 'GET',
      header: { Authorization: 'Bearer mob-token-1' },
      skipAuthRedirect: true,
      hideErrorToast: true,
    }).catch(e => e)
    expect(errSwitch).toBeInstanceOf(MobileApiError)
    expect(attempts).toBe(1)

    // 场景2：刷新期间 user.id 缺失（fail closed）
    attempts = 0
    auth.setSession('mob-token-2', {
      id: '101',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
    setMobileRefreshHandler(async () => {
      auth.setSession('mob-token-missing-id', {
        username: '002023001001',
        realName: '王同学',
        displayName: '王同学',
        role: 'student',
      })
      return { status: 'ok', accessToken: 'mob-token-missing-id' }
    })
    const errMissingId = await http({
      url: '/student-a-data',
      method: 'GET',
      header: { Authorization: 'Bearer mob-token-2' },
      skipAuthRedirect: true,
      hideErrorToast: true,
    }).catch(e => e)
    expect(errMissingId).toBeInstanceOf(MobileApiError)
    expect(attempts).toBe(1)

    // 场景3：同账号重新登录（user.id/username 相同，但 loginEpoch 递增）
    attempts = 0
    auth.setSession('mob-token-3', {
      id: '101',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
    setMobileRefreshHandler(async () => {
      auth.loginEpoch += 1
      auth.setSession('mob-token-relogin', {
        id: '101',
        username: '002023001001',
        realName: '王同学',
        displayName: '王同学',
        role: 'student',
      })
      return { status: 'ok', accessToken: 'mob-token-relogin' }
    })
    const errRelogin = await http({
      url: '/student-a-data',
      method: 'GET',
      header: { Authorization: 'Bearer mob-token-3' },
      skipAuthRedirect: true,
      hideErrorToast: true,
    }).catch(e => e)
    expect(errRelogin).toBeInstanceOf(MobileApiError)
    expect(attempts).toBe(1)
  })
  it('returns protected binary bytes and normalized headers for 200/206 without touching JSON envelopes', async () => {
    const pdfBytes = new Uint8Array([37, 80, 68, 70]).buffer
    const request = vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      expect(options.method).toBe('GET')
      expect(options.responseType).toBe('arraybuffer')
      expect(options.dataType).toBe('other')
      if (options.url === '/partial') {
        options.success({
          statusCode: 206,
          header: { 'Content-Type': 'application/pdf', 'Content-Range': 'bytes 0-3/12', 'Content-Length': '4' },
          data: pdfBytes,
        })
        return
      }
      if (options.url === '/full') {
        options.success({
          statusCode: 200,
          header: { 'Content-Type': 'text/plain; charset=utf-8', 'Content-Disposition': 'attachment; filename="a.txt"' },
          data: new TextEncoder().encode('hello').buffer,
        })
        return
      }
      if (options.url === '/json-error') {
        options.success({
          statusCode: 200,
          header: { 'Content-Type': 'application/json' },
          data: new TextEncoder().encode(JSON.stringify({ code: 300105, msg: '资料不可用', data: null, success: false })).buffer,
        })
        return
      }
      options.success({
        statusCode: 416,
        header: { 'Content-Type': 'application/json' },
        data: new TextEncoder().encode(JSON.stringify({ code: 300110, msg: '请求的字节范围无效', data: null, success: false })).buffer,
      })
    })

    const partial = await httpBinary({
      url: '/partial',
      header: { Range: 'bytes=0-3' },
      hideErrorToast: true,
    })
    expect(request.mock.calls[0][0].header).toEqual({ Range: 'bytes=0-3' })
    expect(partial.statusCode).toBe(206)
    expect(partial.header['content-type']).toBe('application/pdf')
    expect(partial.header['content-range']).toBe('bytes 0-3/12')
    expect(new Uint8Array(partial.data)).toEqual(new Uint8Array([37, 80, 68, 70]))
    expect('code' in partial).toBe(false)

    const full = await httpBinary({ url: '/full', hideErrorToast: true })
    expect(full.statusCode).toBe(200)
    expect(full.header['content-disposition']).toBe('attachment; filename="a.txt"')
    expect(new TextDecoder().decode(full.data)).toBe('hello')

    const jsonBusinessErr = await httpBinary({ url: '/json-error', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(jsonBusinessErr).toBeInstanceOf(MobileApiError)
    expect((jsonBusinessErr as MobileApiError).type).toBe('business')
    expect((jsonBusinessErr as MobileApiError).code).toBe(300105)

    const rangeErr = await httpBinary({ url: '/range-err', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(rangeErr).toBeInstanceOf(MobileApiError)
    expect((rangeErr as MobileApiError).statusCode).toBe(416)
    expect((rangeErr as MobileApiError).code).toBe(300110)
  })

  it('refreshes and retries a binary Range request while preserving 403 session semantics', async () => {
    const auth = useAuthStore()
    let attempts = 0
    setMobileRefreshHandler(async () => {
      auth.setSession('mob-binary-refreshed', auth.user!)
      return { status: 'ok', accessToken: 'mob-binary-refreshed' }
    })
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      attempts += 1
      if (options.url === '/binary-403') {
        options.success({
          statusCode: 403,
          header: { 'Content-Type': 'application/json' },
          data: new TextEncoder().encode(JSON.stringify({ code: 403, msg: '无权访问该资料', data: null, success: false })).buffer,
        })
        return
      }
      if (attempts === 1) {
        expect(options.header.Authorization).toBe('Bearer mob-token-1')
        expect(options.header.Range).toBe('bytes=0-3')
        options.success({
          statusCode: 401,
          header: { 'Content-Type': 'application/json' },
          data: new TextEncoder().encode(JSON.stringify({ code: 100001, msg: '访问令牌已过期', data: null, success: false })).buffer,
        })
        return
      }
      expect(options.header.Authorization).toBe('Bearer mob-binary-refreshed')
      expect(options.header.Range).toBe('bytes=0-3')
      expect(options.responseType).toBe('arraybuffer')
      options.success({
        statusCode: 206,
        header: { 'Content-Type': 'application/pdf', 'Content-Range': 'bytes 0-3/12' },
        data: new Uint8Array([1, 2, 3, 4]).buffer,
      })
    })

    const refreshed = await httpBinary({
      url: '/binary-range',
      header: {
        Authorization: 'Bearer mob-token-1',
        Range: 'bytes=0-3',
      },
      hideErrorToast: true,
    })
    expect(attempts).toBe(2)
    expect(refreshed.statusCode).toBe(206)
    expect(refreshed.header['content-range']).toBe('bytes 0-3/12')
    expect(auth.accessToken).toBe('mob-binary-refreshed')

    const forbidden = await httpBinary({ url: '/binary-403', hideErrorToast: true }).catch((e: MobileApiError) => e)
    expect(forbidden).toBeInstanceOf(MobileApiError)
    expect((forbidden as MobileApiError).statusCode).toBe(403)
    expect((forbidden as MobileApiError).code).toBe(403)
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('mob-binary-refreshed')
  })

  it('aborts an in-flight request via cancelSignal, removes its listener, and ignores late callbacks', async () => {
    const auth = useAuthStore()
    const abortSpy = vi.fn()
    let capturedOptions: any
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      capturedOptions = options
      return { abort: abortSpy } as any
    })
    const controller = new AbortController()
    const removeSpy = vi.spyOn(controller.signal, 'removeEventListener')
    const pending = http({
      url: '/slow-binary',
      method: 'GET',
      cancelSignal: controller.signal,
      hideErrorToast: true,
    }).catch((e: MobileApiError) => e)

    controller.abort()
    const err = await pending
    expect(err).toBeInstanceOf(MobileApiError)
    expect((err as MobileApiError).type).toBe('canceled')
    expect(abortSpy).toHaveBeenCalledTimes(1)
    expect(removeSpy).toHaveBeenCalledWith('abort', expect.any(Function))
    expect(auth.isAuthenticated).toBe(true)

    // 迟到回调不得再次改变结果或抛出异常
    capturedOptions.success({
      statusCode: 200,
      data: { code: 0, data: { ok: true }, msg: '', success: true },
    })
    await Promise.resolve()
  })

  it('rejects immediately with canceled when cancelSignal is already aborted without sending a request', async () => {
    const requestSpy = vi.spyOn(uni, 'request')
    const controller = new AbortController()
    controller.abort()
    const err = await http({
      url: '/never-sent',
      method: 'GET',
      cancelSignal: controller.signal,
      hideErrorToast: true,
    }).catch((e: MobileApiError) => e)
    expect(err).toBeInstanceOf(MobileApiError)
    expect((err as MobileApiError).type).toBe('canceled')
    expect(requestSpy).not.toHaveBeenCalled()
  })

  it('stops retry/toast when cancelSignal aborts while waiting for single-flight refresh', async () => {
    const auth = useAuthStore()
    auth.setSession('mob-expired-token', {
      id: '101',
      username: 's1',
      displayName: '学生',
      role: 'student',
      userType: 'student',
      roles: ['student'],
      permissions: [],
    })
    let resolveRefresh!: (result: { status: 'ok', accessToken: string }) => void
    setMobileRefreshHandler(() => new Promise((resolve) => {
      resolveRefresh = resolve
    }))
    const toastSpy = vi.spyOn(uni, 'showToast')
    let capturedOptions: any
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      capturedOptions = options
      return { abort: vi.fn() } as any
    })
    const controller = new AbortController()
    const promise = http({
      url: '/refresh-abort',
      method: 'GET',
      cancelSignal: controller.signal,
      header: { Authorization: 'Bearer mob-expired-token' },
    }).catch((e: MobileApiError) => e)

    capturedOptions.success({
      statusCode: 200,
      data: { code: 100001, data: null, msg: 'expired', success: false },
    })
    await vi.waitFor(() => expect(resolveRefresh).toBeTypeOf('function'))
    controller.abort()
    resolveRefresh({ status: 'ok', accessToken: 'mob-new-token' })

    const err = await promise
    expect(err).toBeInstanceOf(MobileApiError)
    expect((err as MobileApiError).type).toBe('canceled')
    expect(uni.request).toHaveBeenCalledTimes(1)
    expect(toastSpy).not.toHaveBeenCalled()
  })
})

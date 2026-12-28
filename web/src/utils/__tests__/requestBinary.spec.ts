import { createPinia, setActivePinia } from 'pinia'
import {
  AxiosError,
  type AxiosAdapter,
  type AxiosInstance,
  type InternalAxiosRequestConfig,
} from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const captured = vi.hoisted(() => ({ instance: null as AxiosInstance | null }))

vi.mock('axios', async (importOriginal) => {
  const actual = await importOriginal<typeof import('axios')>()
  const create = (config: Parameters<typeof actual.default.create>[0]) => {
    const instance = actual.default.create(config)
    captured.instance = instance
    return instance
  }
  const mockedDefault = Object.assign(
    (...args: Parameters<typeof actual.default>) => actual.default(...args),
    actual.default,
    { create },
  )
  return { ...actual, default: mockedDefault }
})

import { useAuthStore } from '@/stores/auth'
import {
  ApiError,
  fetchProtectedBinary,
  isApiError,
  setAccessTokenProvider,
  setRefreshHandler,
  setUnauthorizedHandler,
} from '@/utils/request'

function makeResponse(
  config: InternalAxiosRequestConfig,
  data: unknown,
  status: number,
  headers: Record<string, string> = {},
) {
  return {
    data,
    status,
    statusText: status === 206 ? 'Partial Content' : 'OK',
    headers,
    config,
  }
}

function encodeJson(value: unknown): ArrayBuffer {
  const bytes = new TextEncoder().encode(JSON.stringify(value))
  const buffer = new ArrayBuffer(bytes.byteLength)
  new Uint8Array(buffer).set(bytes)
  return buffer
}

async function expectApiError(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise
  } catch (error) {
    expect(isApiError(error)).toBe(true)
    if (isApiError(error)) return error
  }
  throw new Error('Expected ApiError')
}

describe('fetchProtectedBinary protected Range binary requests', () => {
  let token = 'token-1'

  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
    useAuthStore().setSession(token, {
      username: 'teacher_1',
      displayName: '教师1',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:material:list'],
    })
    setAccessTokenProvider(() => token)
    setUnauthorizedHandler(null)
    setRefreshHandler(null)
  })

  afterEach(() => {
    setAccessTokenProvider(null)
    setRefreshHandler(null)
    setUnauthorizedHandler(null)
    token = 'token-1'
  })

  function installAdapter(adapter: AxiosAdapter) {
    if (!captured.instance) throw new Error('axios instance not captured')
    captured.instance.defaults.adapter = adapter
  }

  it('returns 206 bytes with normalized response metadata and sends Range plus bearer header', async () => {
    const pdfBytes = new Uint8Array([0x25, 0x50, 0x44, 0x46]).buffer
    let seenConfig: InternalAxiosRequestConfig | undefined
    const adapter: AxiosAdapter = async (config) => {
      seenConfig = config
      return makeResponse(config, pdfBytes, 206, {
        'content-type': 'application/pdf',
        'content-disposition': 'attachment; filename="lesson.pdf"',
        'content-range': 'bytes 0-3/100',
      })
    }
    installAdapter(adapter)

    const response = await fetchProtectedBinary(
      '/api/web/courses/42/materials/9/versions/1/original',
      {
        range: 'bytes=0-65535',
      },
    )

    expect(response.status).toBe(206)
    expect(response.data).toBe(pdfBytes)
    expect(response.contentType).toBe('application/pdf')
    expect(response.contentDisposition).toBe('attachment; filename="lesson.pdf"')
    expect(response.contentRange).toBe('bytes 0-3/100')
    expect(seenConfig?.responseType).toBe('arraybuffer')
    expect(seenConfig?.timeout).toBe(120000)
    expect(seenConfig?.headers.Range).toBe('bytes=0-65535')
    expect(seenConfig?.headers.Authorization).toBe('Bearer token-1')
    expect(String(seenConfig?.url)).not.toContain('token')
  })

  it('maps 416 JSON body with code 300110 to business ApiError without exposing token', async () => {
    const errorBody = encodeJson({
      code: 300110,
      data: null,
      msg: 'Range 请求范围无效',
      success: false,
    })
    const adapter: AxiosAdapter = async (config) => {
      throw new AxiosError(
        'Request failed with status code 416',
        AxiosError.ERR_BAD_RESPONSE,
        config,
        undefined,
        makeResponse(config, errorBody, 416, { 'content-type': 'application/json' }),
      )
    }
    installAdapter(adapter)

    const err = await expectApiError(
      fetchProtectedBinary('/api/web/courses/42/materials/9/original', { range: 'bytes=999999-' }),
    )
    expect(err.code).toBe(300110)
    expect(err.httpStatus).toBe(416)
    expect(err.kind).toBe('business')
    expect(err.message).toContain('Range')
    expect(JSON.stringify({ message: err.message, code: err.code })).not.toContain('token-1')
  })

  it('preserves session on 403 JSON binary request', async () => {
    const auth = useAuthStore()
    const unauthorized = vi.fn()
    setUnauthorizedHandler(unauthorized)
    const errorBody = encodeJson({ code: 403, data: null, msg: '无权访问', success: false })
    const adapter: AxiosAdapter = async (config) => {
      throw new AxiosError(
        'Request failed with status code 403',
        AxiosError.ERR_BAD_RESPONSE,
        config,
        undefined,
        makeResponse(config, errorBody, 403, { 'content-type': 'application/json' }),
      )
    }
    installAdapter(adapter)

    const err = await expectApiError(
      fetchProtectedBinary('/api/web/courses/42/materials/9/original'),
    )
    expect(err.kind).toBe('forbidden')
    expect(err.httpStatus).toBe(403)
    expect(auth.isAuthenticated).toBe(true)
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('refreshes once on 401 and retries binary request preserving Range and responseType', async () => {
    const calls: Array<{
      responseType?: string
      range?: string
      authorization?: string
      url?: string
    }> = []
    const pdfBytes = new Uint8Array([1, 2, 3]).buffer
    const expiredBody = encodeJson({
      code: 100001,
      data: null,
      msg: '令牌已过期',
      success: false,
    })
    const adapter: AxiosAdapter = async (config) => {
      calls.push({
        responseType: config.responseType,
        range: config.headers.Range as string | undefined,
        authorization: config.headers.Authorization as string | undefined,
        url: String(config.url),
      })
      if (calls.length === 1) {
        throw new AxiosError(
          'Request failed with status code 401',
          AxiosError.ERR_BAD_RESPONSE,
          config,
          undefined,
          makeResponse(config, expiredBody, 401, { 'content-type': 'application/json' }),
        )
      }
      return makeResponse(config, pdfBytes, 206, {
        'content-type': 'application/pdf',
        'content-range': 'bytes 0-2/10',
      })
    }
    installAdapter(adapter)
    setRefreshHandler(async () => {
      token = 'token-2'
      return { status: 'ok', accessToken: token }
    })

    const response = await fetchProtectedBinary('/api/web/courses/42/materials/9/original', {
      range: 'bytes=0-65535',
    })

    expect(response.status).toBe(206)
    expect(response.data).toBe(pdfBytes)
    expect(calls).toHaveLength(2)
    expect(calls.every((call) => call.responseType === 'arraybuffer')).toBe(true)
    expect(calls.map((call) => call.range)).toEqual(['bytes=0-65535', 'bytes=0-65535'])
    expect(calls[0]?.authorization).toBe('Bearer token-1')
    expect(calls[1]?.authorization).toBe('Bearer token-2')
    expect(calls.every((call) => !call.url?.includes('token'))).toBe(true)
  })

  it('rejects non-binary successful payload as invalid_response', async () => {
    const adapter: AxiosAdapter = async (config) =>
      makeResponse(config, { code: 0, data: null, msg: '', success: true }, 200, {
        'content-type': 'application/json',
      })
    installAdapter(adapter)

    const err = await expectApiError(
      fetchProtectedBinary('/api/web/courses/42/materials/9/original'),
    )
    expect(err.kind).toBe('invalid_response')
  })
})

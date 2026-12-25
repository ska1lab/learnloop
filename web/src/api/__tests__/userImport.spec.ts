import type { AxiosAdapter } from 'axios'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { downloadUserTemplateApi, importSystemUsersApi } from '@/api/users'
import { setAccessTokenProvider, setRefreshHandler } from '@/utils/request'

const adapter = vi.hoisted(() => vi.fn<AxiosAdapter>())
vi.mock('axios', async (importOriginal) => {
  const axios = await importOriginal<typeof import('axios')>()
  const create = axios.default.create.bind(axios.default)
  return {
    ...axios,
    default: { ...axios.default, create: (config: object) => create({ ...config, adapter }) },
  }
})

describe('批量导入请求', () => {
  afterEach(() => {
    setAccessTokenProvider(null)
    setRefreshHandler(null)
    adapter.mockReset()
  })
  it('uses the bearer session, decodes JSON errors and retries an expired template GET', async () => {
    let token = 'old'
    setAccessTokenProvider(() => token)
    setRefreshHandler(async () => {
      token = 'fresh'
      return { status: 'ok', accessToken: token }
    })
    adapter
      .mockImplementationOnce(async (config) => {
        expect(config.url).toBe('/api/web/system/users/import-template')
        expect(config.headers.Authorization).toBe('Bearer old')
        expect(config.responseType).toBe('arraybuffer')
        const bytes = new TextEncoder().encode(
          JSON.stringify({ code: 100001, msg: '过期', data: null, success: false }),
        )
        const data = new ArrayBuffer(bytes.length)
        new Uint8Array(data).set(bytes)
        return {
          config,
          status: 200,
          statusText: 'OK',
          headers: { 'content-type': 'application/json' },
          data,
        }
      })
      .mockImplementationOnce(async (config) => {
        expect(config.headers.Authorization).toBe('Bearer fresh')
        return {
          config,
          status: 200,
          statusText: 'OK',
          headers: {
            'content-type': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
          },
          data: new ArrayBuffer(12),
        }
      })
    expect((await downloadUserTemplateApi()).size).toBe(12)
    expect(adapter).toHaveBeenCalledTimes(2)
  })
  it('posts the selected XLSX as multipart without serializing it to JSON', async () => {
    setAccessTokenProvider(() => 'session')
    const file = new File(['data'], 'users.xlsx')
    adapter.mockImplementation(async (config) => {
      expect(config.method).toBe('post')
      expect(config.url).toBe('/api/web/system/users/import')
      expect(config.headers.Authorization).toBe('Bearer session')
      expect(config.data).toBeInstanceOf(FormData)
      expect(config.data.get('file')).toBe(file)
      expect(config.timeout).toBe(180000)
      return {
        config,
        status: 200,
        statusText: 'OK',
        headers: {},
        data: {
          code: 0,
          success: true,
          msg: '',
          data: { imported: false, total: 1, successCount: 0, errors: [] },
        },
      }
    })
    expect((await importSystemUsersApi(file)).imported).toBe(false)
    expect(adapter).toHaveBeenCalledOnce()
  })
})

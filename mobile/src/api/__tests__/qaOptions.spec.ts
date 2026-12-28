import { beforeEach, describe, expect, it, vi } from 'vitest'
import { http } from '@/http/http'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import { fetchMobileQaMaterialOptionsApi } from '@/api/qaOptions'

vi.mock('@/http/http', () => ({ http: vi.fn() }))

const mockedHttp = vi.mocked(http)

function material(id: number) {
  return {
    id: `m-${id}`,
    name: `资料 ${id}`,
    description: null,
    category: 'COURSEWARE',
    currentVersionId: 'v1',
    versionNo: 1,
    originalFileName: 'a.pdf',
    fileFormat: 'PDF',
    sizeBytes: 10,
    updateTime: null,
  }
}

describe('fetchMobileQaMaterialOptionsApi', () => {
  beforeEach(() => {
    vi.resetAllMocks()
  })

  it('loads all 101 materials across pages without truncating', async () => {
    mockedHttp.mockImplementation(async (options) => {
      const pageNo = Number((options.query as { pageNo?: number } | undefined)?.pageNo ?? 1)
      if (pageNo === 1) {
        return { list: Array.from({ length: 100 }, (_, index) => material(index + 1)), total: 101 } as never
      }
      return { list: [material(101)], total: 101 } as never
    })
    const result = await fetchMobileQaMaterialOptionsApi('10')
    expect(result).toHaveLength(101)
    expect(result.at(-1)?.id).toBe('m-101')
    expect(mockedHttp).toHaveBeenCalledTimes(2)
    expect(mockedHttp.mock.calls[0]?.[0].query).toEqual({ pageNo: 1, pageSize: 100 })
    expect(mockedHttp.mock.calls[1]?.[0].query).toEqual({ pageNo: 2, pageSize: 100 })
  })

  it('has no fixed 50-page truncation cap and loads the 5100th material on page 51', async () => {
    mockedHttp.mockImplementation(async (options) => {
      const pageNo = Number((options.query as { pageNo?: number } | undefined)?.pageNo ?? 1)
      return {
        list: Array.from({ length: 100 }, (_, index) => material((pageNo - 1) * 100 + index + 1)),
        total: 5100,
      } as never
    })
    const result = await fetchMobileQaMaterialOptionsApi('10')
    expect(mockedHttp).toHaveBeenCalledTimes(51)
    expect(mockedHttp.mock.calls.map(call => (call[0].query as { pageNo: number }).pageNo))
      .toEqual(Array.from({ length: 51 }, (_, index) => index + 1))
    expect(result).toHaveLength(5100)
    expect(result.at(-1)?.id).toBe('m-5100')
    expect(new Set(result.map(item => item.id)).size).toBe(5100)
  })

  it('deduplicates repeated ids across pages and terminates on the final page', async () => {
    mockedHttp.mockImplementation(async (options) => {
      const pageNo = Number((options.query as { pageNo?: number } | undefined)?.pageNo ?? 1)
      if (pageNo === 1) {
        return {
          list: Array.from({ length: 100 }, (_, index) => material(index + 1)),
          total: 102,
        } as never
      }
      return {
        list: [material(100), material(101)],
        total: 102,
      } as never
    })
    const result = await fetchMobileQaMaterialOptionsApi('10')
    expect(mockedHttp).toHaveBeenCalledTimes(2)
    expect(result).toHaveLength(101)
    expect(new Set(result.map(item => item.id)).size).toBe(101)
    expect(result.at(-1)?.id).toBe('m-101')
  })

  it('stops requesting further pages when the caller context becomes inactive', async () => {
    let allowed = 1
    mockedHttp.mockImplementation(async () => {
      allowed -= 1
      return {
        list: Array.from({ length: 100 }, (_, index) => material(index + 1)),
        total: 500,
      } as never
    })
    const result = await fetchMobileQaMaterialOptionsApi('10', () => allowed > 0)
    expect(mockedHttp).toHaveBeenCalledTimes(1)
    expect(result).toHaveLength(100)
  })

  it('propagates a later page 403 error without loading further pages', async () => {
    mockedHttp.mockImplementation(async (options) => {
      const pageNo = Number((options.query as { pageNo?: number } | undefined)?.pageNo ?? 1)
      if (pageNo === 1) {
        return {
          list: Array.from({ length: 100 }, (_, index) => material(index + 1)),
          total: 500,
        } as never
      }
      throw createHttpError({
        type: HttpErrorType.Business,
        code: 403,
        statusCode: 403,
        message: '403 forbidden on page 2',
      })
    })
    await expect(fetchMobileQaMaterialOptionsApi('10')).rejects.toThrow('403 forbidden on page 2')
    expect(mockedHttp).toHaveBeenCalledTimes(2)
  })
})

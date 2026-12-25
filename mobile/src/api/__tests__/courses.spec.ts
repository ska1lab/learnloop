// @vitest-environment node
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  fetchMobileCourseDetailApi,
  fetchMobileCoursesApi,
  leaveMobileCourseApi,
} from '@/api/courses'
import { http, httpRaw } from '@/http/http'

vi.mock('@/http/http', () => ({
  http: vi.fn(),
  httpRaw: vi.fn(),
}))

const mockedHttp = vi.mocked(http)
const mockedHttpRaw = vi.mocked(httpRaw)

describe('mobile course api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('requests mobile courses with status filter', async () => {
    mockedHttp.mockResolvedValue({ list: [], total: 0 })
    await fetchMobileCoursesApi({ pageNo: 1, pageSize: 20, status: 'ONGOING' })
    expect(mockedHttp).toHaveBeenCalledWith({
      url: '/api/mobile/courses',
      method: 'GET',
      query: { pageNo: 1, pageSize: 20, status: 'ONGOING' },
      hideErrorToast: true,
    })
  })

  it('encodes courseId for detail and leave calls', async () => {
    mockedHttp.mockResolvedValue({} as any)
    mockedHttpRaw.mockResolvedValue({ code: 0, data: null, msg: '', success: true })

    await fetchMobileCourseDetailApi('101')
    expect(mockedHttp).toHaveBeenCalledWith({
      url: '/api/mobile/courses/101',
      method: 'GET',
      hideErrorToast: true,
    })

    await leaveMobileCourseApi('101')
    expect(mockedHttpRaw).toHaveBeenCalledWith({
      url: '/api/mobile/courses/101/leave',
      method: 'POST',
      hideErrorToast: true,
    })
  })
})

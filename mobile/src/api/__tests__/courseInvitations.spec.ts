import { beforeEach, describe, expect, it, vi } from 'vitest'
import { joinCourseInvitationApi, previewCourseInvitationApi } from '@/api/courseInvitations'
import { http } from '@/http/http'

vi.mock('@/http/http', () => ({
  http: vi.fn(),
  httpRaw: vi.fn(),
}))

const mockedHttp = vi.mocked(http)

describe('courseInvitations api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('posts code to preview and join endpoints with hideErrorToast', async () => {
    mockedHttp.mockResolvedValueOnce({
      courseName: '数据库原理',
      className: '软件1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '演示教师甲',
    })
    mockedHttp.mockResolvedValueOnce({
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
    })

    const preview = await previewCourseInvitationApi('ab23cd89')
    expect(preview.courseName).toBe('数据库原理')
    expect(mockedHttp).toHaveBeenNthCalledWith(1, {
      url: '/api/mobile/course-invitations/preview',
      method: 'POST',
      data: { code: 'ab23cd89' },
      hideErrorToast: true,
    })

    const joined = await joinCourseInvitationApi('AB23CD89')
    expect(joined.courseId).toBe('101')
    expect(mockedHttp).toHaveBeenNthCalledWith(2, {
      url: '/api/mobile/course-invitations/join',
      method: 'POST',
      data: { code: 'AB23CD89' },
      hideErrorToast: true,
    })
  })
})

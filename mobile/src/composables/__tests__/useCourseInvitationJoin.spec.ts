import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  joinCourseInvitationApi,
  previewCourseInvitationApi,
} from '@/api/courseInvitations'
import { useCourseInvitationJoin } from '@/composables/useCourseInvitationJoin'
import { HttpErrorType, MobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileCourseStore } from '@/store/mobileCourse'

vi.mock('@/api/courseInvitations', async () => {
  const actual = await vi.importActual<typeof import('@/api/courseInvitations')>('@/api/courseInvitations')
  return {
    ...actual,
    previewCourseInvitationApi: vi.fn(),
    joinCourseInvitationApi: vi.fn(),
  }
})

const mockedPreview = vi.mocked(previewCourseInvitationApi)
const mockedJoin = vi.mocked(joinCourseInvitationApi)

describe('useCourseInvitationJoin', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('discards pending previews when another tab clears the session', async () => {
    const auth = useAuthStore()
    auth.sessionId = 'old-session'
    const joiner = useCourseInvitationJoin()
    mockedPreview.mockResolvedValueOnce({
      courseName: '数据库原理',
      className: '1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '教师',
    })
    joiner.updateCode('AB23CD89')
    const pending = joiner.requestPreview()
    auth.clearSession()
    expect(await pending).toBe(false)
    expect(joiner.codeInput.value).toBe('')
    expect(joiner.preview.value).toBeNull()
  })

  it('invalidates preview after a forbidden join', async () => {
    const joiner = useCourseInvitationJoin()
    mockedPreview.mockResolvedValueOnce({
      courseName: '数据库原理',
      className: '1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '教师',
    })
    mockedJoin.mockRejectedValueOnce(new MobileApiError({
      type: HttpErrorType.Http,
      statusCode: 403,
      code: 403,
      message: '无权加入',
    }))
    joiner.updateCode('AB23CD89')
    await joiner.requestPreview()
    await joiner.confirmJoin()
    expect(joiner.preview.value).toBeNull()
    expect(joiner.canJoin.value).toBe(false)
    expect(joiner.errorMessage.value).toContain('无权加入')
  })

  it('normalizes input, ignores stale preview responses, and clears preview on code edit', async () => {
    let resolveFirst!: (value: Awaited<ReturnType<typeof previewCourseInvitationApi>>) => void
    mockedPreview.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveFirst = resolve
        }),
    )

    const joiner = useCourseInvitationJoin()
    joiner.updateCode(' ab23cd89 ')
    const firstPromise = joiner.requestPreview()

    // Edit code before first preview finishes -> stale response must be ignored
    joiner.updateCode('ZX98CV76')
    resolveFirst({
      courseName: '旧课程',
      className: '1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '旧教师',
    })
    const ok = await firstPromise
    expect(ok).toBe(false)
    expect(joiner.preview.value).toBeNull()
    expect(joiner.canJoin.value).toBe(false)
    expect(joiner.previewing.value).toBe(false)
    mockedPreview.mockResolvedValueOnce({
      courseName: '新课程',
      className: '2班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '新教师',
    })
    expect(await joiner.requestPreview()).toBe(true)
    expect(joiner.preview.value?.className).toBe('2班')
  })

  it('discards a pending join after resetting the session without refreshing the next account', async () => {
    const load = vi.spyOn(useMobileCourseStore(), 'loadCourses').mockResolvedValue(undefined)
    mockedPreview.mockResolvedValueOnce({
      courseName: '数据库原理',
      className: '1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '教师',
    })
    mockedJoin.mockResolvedValueOnce({ courseId: '101', courseName: '数据库原理', className: '1班' })
    const joiner = useCourseInvitationJoin()
    joiner.updateCode('AB23CD89')
    await joiner.requestPreview()
    const pending = joiner.confirmJoin()
    joiner.reset()
    expect(await pending).toBeNull()
    expect(load).not.toHaveBeenCalled()
    expect(joiner.codeInput.value).toBe('')
  })

  it('previews, joins, and refreshes ongoing courses', async () => {
    const store = useMobileCourseStore()
    const loadSpy = vi.spyOn(store, 'loadCourses').mockResolvedValue(undefined)

    mockedPreview.mockResolvedValue({
      courseName: '数据库原理',
      className: '软件1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '演示教师甲',
    })
    mockedJoin.mockResolvedValue({
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
    })

    const joiner = useCourseInvitationJoin()
    joiner.updateCode('ab23cd89')
    expect(await joiner.requestPreview()).toBe(true)
    expect(joiner.canJoin.value).toBe(true)

    const joined = await joiner.confirmJoin()
    expect(joined?.courseId).toBe('101')
    expect(mockedJoin).toHaveBeenCalledWith('AB23CD89')
    expect(loadSpy).toHaveBeenCalledWith('ONGOING')
    expect(joiner.preview.value).toBeNull()
  })

  it('clears stale preview on 200201 during join and surfaces 429/503/200102 errors clearly', async () => {
    mockedPreview.mockResolvedValue({
      courseName: '数据库原理',
      className: '软件1班',
      academicYear: 2026,
      term: 'FIRST',
      ownerName: '演示教师甲',
    })
    mockedJoin.mockRejectedValueOnce(
      new MobileApiError({
        type: HttpErrorType.Business,
        code: 200201,
        statusCode: 200,
        message: '邀请码不可用',
      }),
    )

    const joiner = useCourseInvitationJoin()
    joiner.updateCode('AB23CD89')
    await joiner.requestPreview()
    expect(await joiner.confirmJoin()).toBeNull()
    expect(joiner.preview.value).toBeNull()
    expect(joiner.canJoin.value).toBe(false)
    expect(joiner.errorMessage.value).toContain('邀请码不可用')

    mockedPreview.mockRejectedValueOnce(
      new MobileApiError({
        type: HttpErrorType.RateLimited,
        code: 429,
        statusCode: 429,
        message: '尝试次数过多，请稍后再试',
      }),
    )
    await joiner.requestPreview()
    expect(joiner.errorMessage.value).toContain('尝试次数过多')

    mockedPreview.mockRejectedValueOnce(
      new MobileApiError({
        type: HttpErrorType.ServiceUnavailable,
        code: 503,
        statusCode: 503,
        message: '服务暂不可用，请稍后重试',
      }),
    )
    await joiner.requestPreview()
    expect(joiner.errorMessage.value).toContain('服务暂不可用')

    mockedPreview.mockRejectedValueOnce(
      new MobileApiError({
        type: HttpErrorType.Business,
        code: 200102,
        statusCode: 200,
        message: '您曾被教师移出该课程，请联系授课教师手动恢复',
      }),
    )
    await joiner.requestPreview()
    expect(joiner.errorMessage.value).toContain('手动恢复')
  })
})

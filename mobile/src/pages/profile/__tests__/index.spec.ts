// @vitest-environment jsdom
import type { MobileCourseCard } from '@/api/courses'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import type { App } from 'vue'
import * as coursesApi from '@/api/courses'
import * as profileApi from '@/api/profile'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import ProfilePage from '@/pages/profile/index.vue'
import { useAuthStore } from '@/store/auth'

const hooks = vi.hoisted(() => ({
  onShow: vi.fn(),
  onHide: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

vi.mock('@/api/avatar', async () => {
  const { ref } = await import('vue')
  return { useAvatar: () => ({ preview: ref('') }) }
})
vi.mock('@/api/profile', () => ({ fetchMobileProfileApi: vi.fn() }))
vi.mock('@/api/courses', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courses')>()
  return { ...actual, fetchMobileCoursesApi: vi.fn() }
})

const mockedCourses = vi.mocked(coursesApi.fetchMobileCoursesApi)
const mockedProfile = vi.mocked(profileApi.fetchMobileProfileApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeCourse(id: string, status: 'ONGOING' | 'ARCHIVED' = 'ONGOING', name = `课程${id}`): MobileCourseCard {
  return {
    id,
    courseNo: `C${id}`,
    name,
    className: `计科${id}班`,
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: null,
    endDate: null,
    status,
    owner: { userId: '10', realName: '张老师', username: 'T10001' },
    joinedAt: '2026-12-01T08:00:00Z',
    updateTime: '2026-12-20T08:00:00Z',
  }
}

async function flush() {
  await Promise.resolve()
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('mobile profile learning entries (M5.1 1A)', () => {
  let container: HTMLDivElement
  let app: App | null = null
  let navigateTo: ReturnType<typeof vi.fn>
  let switchTab: ReturnType<typeof vi.fn>
  let showToast: ReturnType<typeof vi.fn>
  let showModal: ReturnType<typeof vi.fn>
  let onHideCallback: (() => void) | undefined

  function seedAuth(permissions = ['course:course:list', 'course:record:manage', 'course:plan:manage']) {
    const auth = useAuthStore()
    auth.setSession('token-1', {
      id: '2001',
      username: 'S2024001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
      userType: 'student',
      permissions,
    })
    return auth
  }

  function mountPage() {
    app = createApp(ProfilePage)
    app.mount(container)
  }

  beforeEach(() => {
    setActivePinia(createPinia())
    container = document.createElement('div')
    document.body.appendChild(container)
    navigateTo = vi.fn()
    switchTab = vi.fn()
    showToast = vi.fn()
    showModal = vi.fn()
    onHideCallback = undefined
    hooks.onShow.mockReset()
    hooks.onHide.mockImplementation((cb: () => void) => {
      onHideCallback = cb
    })
    mockedProfile.mockReset()
    mockedProfile.mockResolvedValue({
      id: '2001',
      username: 'S2024001',
      realName: '王同学',
      displayName: '王同学',
      avatarUrl: '',
      college: '计算机学院',
      studentProfile: { major: '软件工程', grade: 2024, className: '1班' },
    } as any)
    mockedCourses.mockReset()
    vi.stubGlobal('definePage', vi.fn())
    vi.stubGlobal('uni', {
      navigateTo,
      switchTab,
      showToast,
      showModal,
      reLaunch: vi.fn(),
    })
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    vi.unstubAllGlobals()
  })

  it('removes placeholder copy and gates entries by permissions', async () => {
    seedAuth(['course:course:list', 'course:record:manage'])
    mountPage()
    await flush()

    expect(container.textContent).not.toContain('暂未开放')
    expect(container.textContent).not.toContain('未实现')
    expect(container.textContent).not.toContain('待开发')
    expect(container.querySelector('[data-testid="profile-entry-note"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="profile-entry-mistake"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="profile-entry-plan"]')).toBeNull()
  })

  it('navigates directly when exactly one accessible course exists', async () => {
    seedAuth()
    mockedCourses.mockResolvedValue({
      list: [makeCourse('101', 'ONGOING')],
      total: 1,
    })
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    expect(mockedCourses).toHaveBeenCalledWith({ pageNo: 1, pageSize: 50 })
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=101&tab=NOTE',
    })
    expect(container.querySelector('[data-testid="profile-course-picker"]')).toBeNull()

    ;(container.querySelector('[data-testid="profile-entry-mistake"]') as HTMLElement).click()
    await flush()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=101&tab=MISTAKE',
    })

    ;(container.querySelector('[data-testid="profile-entry-plan"]') as HTMLElement).click()
    await flush()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/study-plan?courseId=101',
    })
  })

  it('shows picker for multiple courses, prioritizes ongoing before archived, and marks archived read-only', async () => {
    seedAuth()
    mockedCourses.mockResolvedValue({
      list: [
        makeCourse('202', 'ARCHIVED', '归档课程'),
        makeCourse('101', 'ONGOING', '进行中课程'),
      ],
      total: 2,
    })
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-mistake"]') as HTMLElement).click()
    await flush()

    const picker = container.querySelector('[data-testid="profile-course-picker"]')
    expect(picker).not.toBeNull()
    const options = Array.from(container.querySelectorAll('[data-testid^="profile-course-option-"]'))
    expect(options.map(el => el.getAttribute('data-testid'))).toEqual([
      'profile-course-option-101',
      'profile-course-option-202',
    ])
    expect(options[1].textContent).toContain('已归档 · 只读')

    ;(options[1] as HTMLElement).click()
    await flush()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=202&tab=MISTAKE',
    })
    expect(container.querySelector('[data-testid="profile-course-picker"]')).toBeNull()
  })

  it('shows empty state and navigates to course tab when user has no accessible courses', async () => {
    seedAuth()
    mockedCourses.mockResolvedValue({
      list: [],
      total: 0,
    })
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-plan"]') as HTMLElement).click()
    await flush()

    expect(container.querySelector('[data-testid="profile-courses-empty"]')).not.toBeNull()
    expect(navigateTo).not.toHaveBeenCalled()
    ;(container.querySelector('[data-testid="profile-go-courses"]') as HTMLElement).click()
    await flush()
    expect(switchTab).toHaveBeenCalledWith({ url: '/pages/course/index' })
  })

  it('supports load-more pagination when total exceeds 50 courses', async () => {
    seedAuth()
    const firstPage = Array.from({ length: 50 }, (_, i) => makeCourse(String(i + 1), 'ONGOING'))
    mockedCourses
      .mockResolvedValueOnce({ list: firstPage, total: 51 })
      .mockResolvedValueOnce({ list: [makeCourse('51', 'ONGOING')], total: 51 })
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    expect(container.querySelector('[data-testid="profile-courses-more"]')).not.toBeNull()
    ;(container.querySelector('[data-testid="profile-courses-more"]') as HTMLElement).click()
    await flush()
    expect(mockedCourses).toHaveBeenNthCalledWith(2, { pageNo: 2, pageSize: 50 })
    expect(container.querySelector('[data-testid="profile-course-option-51"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="profile-courses-more"]')).toBeNull()
  })

  it('clears cached page-1 courses when load-more fails with 403', async () => {
    seedAuth()
    const firstPage = Array.from({ length: 50 }, (_, i) => makeCourse(String(i + 1), 'ONGOING'))
    mockedCourses
      .mockResolvedValueOnce({ list: firstPage, total: 51 })
      .mockRejectedValueOnce(createHttpError({
        type: HttpErrorType.Auth,
        message: '无权访问课程列表',
        statusCode: 403,
        code: 403,
      }))
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    expect(container.querySelectorAll('[data-testid^="profile-course-option-"]')).toHaveLength(50)

    ;(container.querySelector('[data-testid="profile-courses-more"]') as HTMLElement).click()
    await flush()
    expect(container.querySelector('[data-testid="profile-courses-error"]')?.textContent).toContain('无权访问')
    expect(container.querySelectorAll('[data-testid^="profile-course-option-"]')).toHaveLength(0)
  })

  it('clears stale courses and shows explicit error on missing permission or API failure', async () => {
    const auth = seedAuth(['course:record:manage'])
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    expect(mockedCourses).not.toHaveBeenCalled()
    expect(container.querySelector('[data-testid="profile-courses-error"]')?.textContent).toContain('权限')

    ;(container.querySelector('[data-testid="profile-picker-close"]') as HTMLElement).click()
    await flush()
    auth.user!.permissions = ['course:course:list', 'course:record:manage']
    mockedCourses.mockRejectedValueOnce(createHttpError({
      type: HttpErrorType.ServiceUnavailable,
      message: '服务暂不可用',
      statusCode: 503,
      code: 503,
    }))
    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    expect(container.querySelector('[data-testid="profile-courses-error"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="profile-courses-empty"]')).toBeNull()
    expect(container.querySelectorAll('[data-testid^="profile-course-option-"]')).toHaveLength(0)

    mockedCourses.mockResolvedValueOnce({ list: [makeCourse('101')], total: 1 })
    ;(container.querySelector('[data-testid="profile-courses-retry"]') as HTMLElement).click()
    await flush()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=101&tab=NOTE',
    })
  })

  it('discards stale responses across rapid entry switches and closes on hide', async () => {
    seedAuth()
    const first = deferred<{ list: MobileCourseCard[], total: number }>()
    const second = deferred<{ list: MobileCourseCard[], total: number }>()
    mockedCourses.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    mountPage()
    await flush()

    ;(container.querySelector('[data-testid="profile-entry-note"]') as HTMLElement).click()
    await flush()
    ;(container.querySelector('[data-testid="profile-entry-plan"]') as HTMLElement).click()
    await flush()

    // Second request resolves first for plan -> course 202
    second.resolve({ list: [makeCourse('202')], total: 1 })
    await flush()
    expect(navigateTo).toHaveBeenCalledTimes(1)
    expect(navigateTo).toHaveBeenCalledWith({ url: '/pages/course/study-plan?courseId=202' })

    // Stale first request resolves later -> must be ignored
    first.resolve({ list: [makeCourse('101')], total: 1 })
    await flush()
    expect(navigateTo).toHaveBeenCalledTimes(1)

    // Verify onHide clears open picker and ignores pending fetch
    const third = deferred<{ list: MobileCourseCard[], total: number }>()
    mockedCourses.mockReturnValueOnce(third.promise)
    ;(container.querySelector('[data-testid="profile-entry-mistake"]') as HTMLElement).click()
    await flush()
    expect(container.querySelector('[data-testid="profile-course-picker"]')).not.toBeNull()
    onHideCallback?.()
    await flush()
    expect(container.querySelector('[data-testid="profile-course-picker"]')).toBeNull()
    third.resolve({ list: [makeCourse('303')], total: 1 })
    await flush()
    expect(navigateTo).toHaveBeenCalledTimes(1)
  })
})

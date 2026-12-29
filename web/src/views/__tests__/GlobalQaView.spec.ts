import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchCoursesApi } from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { CourseCard } from '@/types/course'
import GlobalQaView from '@/views/GlobalQaView.vue'

vi.mock('@/api/courses', () => ({
  fetchCoursesApi: vi.fn(),
}))

const mockedFetchCourses = vi.mocked(fetchCoursesApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeCourse(id: string): CourseCard {
  return {
    id,
    courseNo: `C${id}`,
    name: `课程${id}`,
    className: `班级${id}`,
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'software-engineering',
    startDate: null,
    endDate: null,
    owner: { userId: '1', realName: '教师', username: 'T1' },
    status: 'ONGOING',
    version: 1,
    myCourseRole: 'OWNER',
    studentCount: 0,
    teacherCount: 1,
    dateReminder: null,
    allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    updateTime: '2026-12-20T08:00:00Z',
  }
}

async function flushAsync() {
  for (let i = 0; i < 10; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

describe('GlobalQaView course pagination', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    vi.clearAllMocks()
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore().setSession('token', {
      id: 'T1',
      username: 'T1',
      displayName: '教师A',
      realName: '教师A',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list', 'course:course:query', 'course:qa:list'],
    })
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  async function mount() {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: ROUTE_NAMES.courses, component: { render: () => null } },
        {
          path: '/courses/:courseId/qa',
          name: ROUTE_NAMES.courseQa,
          component: { render: () => null },
        },
      ],
    })
    await router.push({ name: ROUTE_NAMES.courses })
    await router.isReady()
    app = createApp(GlobalQaView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()
  }

  it('loads the 51st course with load-more and ignores duplicate clicks while pending', async () => {
    const page2 = deferred<{ list: CourseCard[]; total: number }>()
    mockedFetchCourses
      .mockResolvedValueOnce({
        list: Array.from({ length: 50 }, (_, index) => makeCourse(String(index + 1))),
        total: 51,
      })
      .mockReturnValueOnce(page2.promise)
    await mount()
    expect(mockedFetchCourses).toHaveBeenCalledTimes(1)
    const loadMore = query('global-qa-load-more') as HTMLButtonElement
    expect(loadMore).toBeTruthy()
    loadMore.click()
    loadMore.click()
    expect(mockedFetchCourses).toHaveBeenCalledTimes(2)
    expect(mockedFetchCourses.mock.calls[1]?.[0]).toEqual({ pageNo: 2, pageSize: 50 })
    page2.resolve({ list: [makeCourse('51')], total: 51 })
    await flushAsync()
    expect(query('global-qa-course-51')).toBeTruthy()
    expect(query('global-qa-load-more')).toBeNull()
  })

  it('retries a failed load-more page instead of resetting to page 1', async () => {
    mockedFetchCourses
      .mockResolvedValueOnce({
        list: Array.from({ length: 50 }, (_, index) => makeCourse(String(index + 1))),
        total: 51,
      })
      .mockRejectedValueOnce(new Error('分页失败'))
      .mockResolvedValueOnce({ list: [makeCourse('51')], total: 51 })
    await mount()
    ;(query('global-qa-load-more') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('global-qa-error')?.textContent).toContain('分页失败')
    expect(query('global-qa-course-1')).toBeTruthy()
    ;(query('global-qa-retry') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetchCourses).toHaveBeenCalledTimes(3)
    expect(mockedFetchCourses.mock.calls[2]?.[0]).toEqual({ pageNo: 2, pageSize: 50 })
    expect(query('global-qa-course-51')).toBeTruthy()
    expect(query('global-qa-error')).toBeNull()
  })

  it('clears old courses and reloads on auth switch while ignoring the stale response', async () => {
    const oldRequest = deferred<{ list: CourseCard[]; total: number }>()
    const newRequest = deferred<{ list: CourseCard[]; total: number }>()
    mockedFetchCourses
      .mockReturnValueOnce(oldRequest.promise)
      .mockReturnValueOnce(newRequest.promise)
    await mount()
    const auth = useAuthStore()
    auth.setSession('token-b', {
      ...auth.user!,
      id: 'T2',
      username: 'T2',
      displayName: '教师B',
    })
    await flushAsync()
    expect(mockedFetchCourses).toHaveBeenCalledTimes(2)
    oldRequest.resolve({ list: [makeCourse('10')], total: 1 })
    await flushAsync()
    expect(query('global-qa-course-10')).toBeNull()
    newRequest.resolve({ list: [makeCourse('20')], total: 1 })
    await flushAsync()
    expect(query('global-qa-course-20')).toBeTruthy()
    expect(query('global-qa-course-10')).toBeNull()
  })
})

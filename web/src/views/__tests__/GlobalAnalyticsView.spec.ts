import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchCoursesApi } from '@/api/courses'
import type { CourseCard } from '@/types/course'
import GlobalAnalyticsView from '@/views/GlobalAnalyticsView.vue'

vi.mock('@/api/courses', () => ({
  fetchCoursesApi: vi.fn(),
}))

const mockCourse: CourseCard = {
  id: '10',
  courseNo: 'LL-2026-001',
  name: '数据库原理',
  className: '软件1班',
  academicYear: 2026,
  term: 'FIRST',
  coverKey: 'preset-emerald',
  startDate: null,
  endDate: null,
  owner: { userId: '1', realName: '张老师', username: 'T10001' },
  status: 'ONGOING',
  version: 1,
  myCourseRole: 'OWNER',
  studentCount: 2,
  teacherCount: 1,
  dateReminder: null,
  allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
  updateTime: '2026-12-26T00:00:00Z',
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('GlobalAnalyticsView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
  })

  it('lists authorized courses and navigates to the selected course analytics page', async () => {
    vi.mocked(fetchCoursesApi).mockResolvedValue({
      list: [mockCourse],
      total: 1,
    })

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/analytics', name: 'analytics', component: GlobalAnalyticsView },
        { path: '/courses', name: 'courses', component: { template: '<div>Courses</div>' } },
        {
          path: '/courses/:courseId/analytics',
          name: 'course-analytics',
          component: { template: '<div>CourseAnalytics</div>' },
        },
      ],
    })
    await router.push('/analytics')
    await router.isReady()

    app = createApp(GlobalAnalyticsView)
    app.use(createPinia())
    app.use(router)
    app.mount(container)
    await flushAsync()

    expect(container.textContent).toContain('数据库原理')
    expect(container.textContent).toContain('软件1班')

    const pushSpy = vi.spyOn(router, 'push')
    const btn = container.querySelector(
      '[data-testid="enter-course-analytics-10"]',
    ) as HTMLButtonElement
    btn.click()
    await flushAsync()
    expect(pushSpy).toHaveBeenCalledWith({ name: 'course-analytics', params: { courseId: '10' } })
    await pushSpy.mock.results[0]!.value
    await flushAsync()
    expect(router.currentRoute.value.fullPath).toBe('/courses/10/analytics')
  })
})

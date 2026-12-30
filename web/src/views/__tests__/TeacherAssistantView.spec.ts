import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  confirmAgentDraftApi,
  confirmAgentFeedbackDraftApi,
  confirmClassSummaryDraftApi,
  fetchCourseAgentSettingApi,
  generateAgentFeedbackDraftApi,
  generateAgentTaskDraftApi,
  generateClassSummaryDraftApi,
} from '@/api/agent'
import { fetchCoursesApi } from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { CourseAgentSetting } from '@/types/agent'
import type { CourseCard } from '@/types/course'
import { ApiError } from '@/utils/request'
import TeacherAssistantView from '@/views/TeacherAssistantView.vue'

vi.mock('@/api/courses', () => ({
  fetchCoursesApi: vi.fn(),
}))

vi.mock('@/api/agent', () => ({
  fetchCourseAgentSettingApi: vi.fn(),
  generateAgentTaskDraftApi: vi.fn(),
  confirmAgentDraftApi: vi.fn(),
  generateAgentFeedbackDraftApi: vi.fn(),
  confirmAgentFeedbackDraftApi: vi.fn(),
  generateClassSummaryDraftApi: vi.fn(),
  confirmClassSummaryDraftApi: vi.fn(),
}))

const mockedCourses = vi.mocked(fetchCoursesApi)
const mockedSetting = vi.mocked(fetchCourseAgentSettingApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeCourse(overrides: Partial<CourseCard> = {}): CourseCard {
  return {
    id: '101',
    courseNo: 'C101',
    name: '软件工程',
    className: '软工 2024 级 1 班',
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: null,
    endDate: null,
    owner: { userId: '1', realName: '张老师', username: 'T10001' },
    status: 'ONGOING',
    version: 1,
    myCourseRole: 'OWNER',
    studentCount: 40,
    teacherCount: 2,
    dateReminder: null,
    allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    updateTime: '2026-12-28T00:00:00Z',
    ...overrides,
  }
}

function makeSetting(overrides: Partial<CourseAgentSetting> = {}): CourseAgentSetting {
  return {
    enabled: true,
    platformAllowed: true,
    canManage: true,
    version: 1,
    updatedAt: null,
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
  await new Promise((resolve) => setTimeout(resolve, 0))
  await nextTick()
}

const DEFAULT_TEACHER_PERMS = [
  'course:course:list',
  'course:course:query',
  'course:task:list',
  'course:task:create',
  'course:task:grade',
  'course:analytics:query',
  'course:agent:task:generate',
  'course:agent:feedback:generate',
  'course:agent:summary:generate',
  'course:agent:setting:manage',
]

describe('TeacherAssistantView (M5.1 1B)', () => {
  let container: HTMLDivElement
  let app: App | null = null

  function createTestRouter() {
    return createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/agent-teacher',
          name: ROUTE_NAMES.agentTeacher,
          component: TeacherAssistantView,
        },
        {
          path: '/courses',
          name: ROUTE_NAMES.courses,
          component: { template: '<div data-testid="courses-page">courses</div>' },
        },
        {
          path: '/courses/:courseId/tasks',
          name: ROUTE_NAMES.courseTasks,
          component: { template: '<div data-testid="course-tasks-page">tasks</div>' },
        },
        {
          path: '/courses/:courseId/analytics',
          name: ROUTE_NAMES.courseAnalytics,
          component: { template: '<div data-testid="course-analytics-page">analytics</div>' },
        },
        {
          path: '/courses/:courseId/settings',
          name: ROUTE_NAMES.courseSettings,
          component: { template: '<div data-testid="course-settings-page">settings</div>' },
        },
      ],
    })
  }

  async function mountView(initialPath = '/agent-teacher', permissions = DEFAULT_TEACHER_PERMS) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('token-1', {
      id: '1',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions,
    })
    const router = createTestRouter()
    await router.push(initialPath)
    await router.isReady()
    app = createApp(TeacherAssistantView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()
    return { router, auth }
  }

  beforeEach(() => {
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.clearAllMocks()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
  })

  it('shows convergence notice when redirected from legacy /agent-approvals', async () => {
    mockedCourses.mockResolvedValue({ list: [], total: 0 })
    await mountView('/agent-teacher?from=approvals')

    const banner = container.querySelector('[data-testid="approvals-redirect-banner"]')
    expect(banner).not.toBeNull()
    expect(banner?.textContent).toContain('不设跨课程集中队列')
  })

  it('renders empty state with link to /courses when teacher has no authorized courses', async () => {
    mockedCourses.mockResolvedValue({ list: [], total: 0 })
    await mountView()

    expect(container.querySelector('[data-testid="assistant-courses-empty"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="assistant-go-courses"]')).not.toBeNull()
    expect(mockedSetting).not.toHaveBeenCalled()
  })

  it('shows error state and retries loading courses on failure', async () => {
    mockedCourses.mockRejectedValueOnce(
      new ApiError({
        kind: 'service_unavailable',
        message: '服务暂不可用',
        code: 503,
        httpStatus: 503,
      }),
    )
    await mountView()

    expect(container.querySelector('[data-testid="assistant-courses-error"]')).not.toBeNull()
    mockedCourses.mockResolvedValueOnce({ list: [makeCourse()], total: 1 })
    mockedSetting.mockResolvedValueOnce(makeSetting())
    ;(
      container.querySelector('[data-testid="assistant-courses-retry"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="assistant-course-101"]')).not.toBeNull()
  })

  it('auto-selects single course without navigating and navigates read-only on three actions', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse()], total: 1 })
    mockedSetting.mockResolvedValue(makeSetting())
    const { router } = await mountView()

    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.agentTeacher)
    expect(mockedSetting).toHaveBeenCalledWith('101')

    ;(
      container.querySelector('[data-testid="assistant-action-tasks"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseTasks)
    expect(router.currentRoute.value.params.courseId).toBe('101')

    await router.push('/agent-teacher')
    await flushAsync()
    ;(
      container.querySelector('[data-testid="assistant-action-grading"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseTasks)
    expect(router.currentRoute.value.query.status).toBe('PUBLISHED')

    await router.push('/agent-teacher')
    await flushAsync()
    ;(
      container.querySelector('[data-testid="assistant-action-summary"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseAnalytics)
    expect(router.currentRoute.value.query.tab).toBe('summary')

    // Zero side effects: no generation/confirm API called
    expect(generateAgentTaskDraftApi).not.toHaveBeenCalled()
    expect(confirmAgentDraftApi).not.toHaveBeenCalled()
    expect(generateAgentFeedbackDraftApi).not.toHaveBeenCalled()
    expect(confirmAgentFeedbackDraftApi).not.toHaveBeenCalled()
    expect(generateClassSummaryDraftApi).not.toHaveBeenCalled()
    expect(confirmClassSummaryDraftApi).not.toHaveBeenCalled()
  })

  it('explains archived and AI-disabled states while keeping manual paths accessible', async () => {
    mockedCourses.mockResolvedValue({
      list: [
        makeCourse({ id: '101', name: '停用课程', status: 'ONGOING' }),
        makeCourse({ id: '202', name: '归档课程', status: 'ARCHIVED' }),
      ],
      total: 2,
    })
    mockedSetting.mockResolvedValueOnce(
      makeSetting({ enabled: false, platformAllowed: true, canManage: true }),
    )
    await mountView()

    ;(container.querySelector('[data-testid="assistant-course-101"]') as HTMLElement).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="assistant-status-ai-disabled"]')).not.toBeNull()
    expect(
      container.querySelector('[data-testid="assistant-status-ai-disabled"]')?.textContent,
    ).toContain('本课已停用')
    expect(container.querySelector('[data-testid="assistant-goto-settings"]')).not.toBeNull()
    expect(
      (container.querySelector('[data-testid="assistant-action-tasks"]') as HTMLButtonElement)
        .disabled,
    ).toBe(false)
    expect(
      (container.querySelector('[data-testid="assistant-action-grading"]') as HTMLButtonElement)
        .disabled,
    ).toBe(false)

    // Switch to archived course
    mockedSetting.mockResolvedValueOnce(
      makeSetting({ enabled: true, platformAllowed: false, canManage: false }),
    )
    ;(container.querySelector('[data-testid="assistant-course-202"]') as HTMLElement).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="assistant-status-archived"]')).not.toBeNull()
    expect(
      container.querySelector('[data-testid="assistant-status-ai-disabled"]')?.textContent,
    ).toContain('平台已停用')
    expect(
      (container.querySelector('[data-testid="assistant-action-tasks"]') as HTMLButtonElement)
        .disabled,
    ).toBe(false)
  })

  it('discards stale course agent setting response when switching courses quickly', async () => {
    mockedCourses.mockResolvedValue({
      list: [makeCourse({ id: '101', name: '课程A' }), makeCourse({ id: '202', name: '课程B' })],
      total: 2,
    })
    const first = deferred<CourseAgentSetting>()
    const second = deferred<CourseAgentSetting>()
    mockedSetting.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    await mountView()

    ;(container.querySelector('[data-testid="assistant-course-101"]') as HTMLElement).click()
    await flushAsync()
    ;(container.querySelector('[data-testid="assistant-course-202"]') as HTMLElement).click()
    await flushAsync()

    second.resolve(makeSetting({ enabled: true, platformAllowed: true }))
    await flushAsync()
    expect(container.querySelector('[data-testid="assistant-status-ai-disabled"]')).toBeNull()

    // Late response for course 101 says AI disabled -> must NOT leak onto course 202
    first.resolve(makeSetting({ enabled: false, platformAllowed: true }))
    await flushAsync()
    expect(container.querySelector('[data-testid="assistant-status-ai-disabled"]')).toBeNull()
  })

  it('disables missing-permission actions and falls back to overview analytics without summary permission', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse()], total: 1 })
    const { router } = await mountView('/agent-teacher', [
      'course:course:list',
      'course:course:query',
      'course:analytics:query',
    ])

    // Without course:agent:setting:manage, do not fetch settings
    expect(mockedSetting).not.toHaveBeenCalled()
    expect(
      (container.querySelector('[data-testid="assistant-action-tasks"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)
    expect(
      (container.querySelector('[data-testid="assistant-action-grading"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)
    expect(
      (container.querySelector('[data-testid="assistant-action-summary"]') as HTMLButtonElement)
        .disabled,
    ).toBe(false)

    ;(
      container.querySelector('[data-testid="assistant-action-summary"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseAnalytics)
    expect(router.currentRoute.value.query.tab).toBeUndefined()
  })

  it('supports load-more pagination when total exceeds 50 courses', async () => {
    const firstPage = Array.from({ length: 50 }, (_, i) =>
      makeCourse({ id: String(i + 1), name: `课程${i + 1}` }),
    )
    mockedCourses
      .mockResolvedValueOnce({ list: firstPage, total: 51 })
      .mockResolvedValueOnce({ list: [makeCourse({ id: '51', name: '课程51' })], total: 51 })
    await mountView()

    expect(container.querySelector('[data-testid="assistant-load-more"]')).not.toBeNull()
    ;(container.querySelector('[data-testid="assistant-load-more"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCourses).toHaveBeenNthCalledWith(2, { pageNo: 2, pageSize: 50 })
    expect(container.querySelector('[data-testid="assistant-course-51"]')).not.toBeNull()
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchTeachingOverviewApi } from '@/api/courses'
import { fetchPendingHandoversApi } from '@/api/courseTeam'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { TeachingOverview } from '@/types/course'
import { ApiError } from '@/utils/request'
import DashboardView from '@/views/DashboardView.vue'

vi.mock('@/api/courses', () => ({
  fetchTeachingOverviewApi: vi.fn(),
  createCourseApi: vi.fn(),
  fetchCourseDetailApi: vi.fn(),
  updateCourseApi: vi.fn(),
}))

vi.mock('@/api/courseTeam', () => ({
  fetchPendingHandoversApi: vi.fn(),
}))

const mockedOverview = vi.mocked(fetchTeachingOverviewApi)
const mockedHandovers = vi.mocked(fetchPendingHandoversApi)

const sampleOverview: TeachingOverview = {
  ongoingCourseCount: 2,
  preparingCourseCount: 1,
  archivedCourseCount: 3,
  pendingDraftTaskCount: 4,
  upcomingDueTaskCount: 2,
  pendingGradingCount: 3,
  pendingGradingTasks: [
    {
      courseId: '11',
      courseName: '编译原理',
      className: '计科 2024 级 1班',
      taskId: '88',
      title: '词法分析练习',
      taskType: 'PRACTICE',
      priority: 'URGENT',
      dueAt: '2026-12-28T15:59:00Z',
      pendingCount: 3,
    },
  ],
  recentCourses: [
    {
      id: '11',
      courseNo: 'C20260011',
      name: '编译原理',
      className: '计科 2024 级 1班',
      academicYear: 2026,
      term: 'FIRST',
      coverKey: 'preset-ocean',
      startDate: '2026-09-01',
      endDate: null,
      owner: { userId: '2', realName: '张老师', username: 'T10001' },
      status: 'ONGOING',
      version: 2,
      myCourseRole: 'OWNER',
      studentCount: 52,
      teacherCount: 2,
      dateReminder: null,
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
      updateTime: '2026-12-20T08:00:00Z',
    },
  ],
  upcomingArrangements: [
    {
      type: 'TASK_DUE',
      courseId: '11',
      courseName: '编译原理',
      className: '计科 2024 级 1班',
      courseStatus: 'ONGOING',
      taskId: '88',
      title: '词法分析练习',
      taskType: 'PRACTICE',
      requirement: 'REQUIRED',
      priority: 'URGENT',
      dueAt: '2026-12-28T15:59:00Z',
      date: null,
    },
    {
      type: 'COURSE_END',
      courseId: '11',
      courseName: '编译原理',
      className: '计科 2024 级 1班',
      courseStatus: 'ONGOING',
      taskId: null,
      title: null,
      taskType: null,
      requirement: null,
      priority: null,
      dueAt: null,
      date: '2026-12-31',
    },
  ],
  capabilities: { tasksReady: true, analyticsReady: true, gradingReady: true },
}

async function flushAsync() {
  for (let i = 0; i < 4; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function makeTestRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/dashboard', name: ROUTE_NAMES.dashboard, component: { template: '<div />' } },
      { path: '/courses', name: ROUTE_NAMES.courses, component: { template: '<div />' } },
      {
        path: '/courses/:courseId/tasks',
        name: ROUTE_NAMES.courseTasks,
        component: { template: '<div />' },
      },
      {
        path: '/courses/:courseId/tasks/:taskId',
        name: ROUTE_NAMES.courseTaskEdit,
        component: { template: '<div />' },
      },
      {
        path: '/courses/:courseId/overview',
        name: ROUTE_NAMES.courseOverview,
        component: { template: '<div />' },
      },
      { path: '/system/users', name: ROUTE_NAMES.systemUsers, component: { template: '<div />' } },
      {
        path: '/system/sessions',
        name: ROUTE_NAMES.systemSessions,
        component: { template: '<div />' },
      },
      { path: '/system/audit', name: ROUTE_NAMES.systemAudit, component: { template: '<div />' } },
      {
        path: '/system/course-handovers',
        name: ROUTE_NAMES.systemCourseHandovers,
        component: { template: '<div />' },
      },
    ],
  })
}

describe('DashboardView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    mockedOverview.mockReset()
    mockedHandovers.mockReset()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  async function mountDashboard(userOverrides: {
    userType: 'teacher' | 'admin'
    roles: string[]
    permissions: string[]
  }) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('tok', {
      id: '2',
      username: userOverrides.userType === 'admin' ? 'admin' : 'T10001',
      realName: '测试用户',
      displayName: '测试用户',
      role: userOverrides.roles.includes('admin') ? 'admin' : 'teacher',
      userType: userOverrides.userType,
      roles: userOverrides.roles,
      permissions: userOverrides.permissions,
    })

    const router = makeTestRouter()
    await router.push('/dashboard')
    app = createApp(DashboardView)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()
  }

  it('renders teacher workbench with real counts, upcoming arrangements and no tech-stack cards', async () => {
    mockedOverview.mockResolvedValueOnce(sampleOverview)
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview', 'course:course:create', 'course:course:list'],
    })

    const text = container!.textContent ?? ''
    expect(mockedOverview).toHaveBeenCalledTimes(1)
    expect(container!.querySelector('[data-testid="stat-ongoing"]')?.textContent).toContain('2')
    expect(container!.querySelector('[data-testid="stat-preparing"]')?.textContent).toContain('1')
    expect(container!.querySelector('[data-testid="stat-archived"]')?.textContent).toContain('3')
    expect(container!.querySelector('[data-testid="stat-draft-tasks"]')?.textContent).toContain('4')
    expect(container!.querySelector('[data-testid="stat-upcoming-tasks"]')?.textContent).toContain(
      '2',
    )
    expect(text).toContain('编译原理')
    expect(text).not.toContain('M2.3 教学任务接入后展示')
    const dueCard = container!.querySelector('[data-testid="upcoming-arrangement-TASK_DUE-88"]')
    expect(dueCard).not.toBeNull()
    expect(dueCard?.textContent).toContain('任务截止')
    expect(dueCard?.textContent).toContain('词法分析练习')
    expect(dueCard?.textContent).toContain('2026-12-28 23:59（北京时间）')
    expect(dueCard?.textContent).toContain('练习')
    expect(dueCard?.textContent).toContain('必做')
    expect(dueCard?.textContent).toContain('紧急')
    const endCard = container!.querySelector('[data-testid="upcoming-arrangement-COURSE_END-11"]')
    expect(endCard?.textContent).toContain('课程结束')
    expect(endCard?.textContent).toContain('2026-12-31（北京时间）')
    const gradingSection = container!.querySelector('[data-testid="pending-grading-section"]')
    expect(gradingSection).not.toBeNull()
    expect(gradingSection?.textContent).toContain('待批改 3')
    const gradingItem = container!.querySelector(
      '[data-testid="pending-grading-task-88"]',
    ) as HTMLElement
    expect(gradingItem).not.toBeNull()
    expect(gradingItem.textContent).toContain('词法分析练习')
    expect(gradingItem.textContent).toContain('编译原理')
    expect(gradingItem.textContent).toContain('3 份待批改')
    expect(gradingItem.textContent).toContain('2026-12-28 23:59（北京时间）')
    expect(gradingItem.getAttribute('href')).toBe('/courses/11/tasks/88?grading=1')
    // Must NOT include old engineering placeholders
    expect(text).not.toContain('Spring Boot')
    expect(text).not.toContain('GET /api/health')
    expect(text).not.toContain('工程化底座阶段')
    // Normal teacher must NOT see admin shortcuts
    expect(container!.querySelector('[data-testid="dual-role-admin-shortcuts"]')).toBeNull()
    expect(container!.querySelector('[data-testid="admin-dashboard-section"]')).toBeNull()
  })

  it('renders explicit empty state when no upcoming arrangements in window', async () => {
    mockedOverview.mockResolvedValueOnce({
      ...sampleOverview,
      pendingDraftTaskCount: 0,
      upcomingDueTaskCount: 0,
      upcomingArrangements: [],
    })
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview'],
    })

    expect(container!.querySelector('[data-testid="stat-draft-tasks"]')?.textContent).toContain('0')
    expect(container!.querySelector('[data-testid="stat-upcoming-tasks"]')?.textContent).toContain(
      '0',
    )
    expect(
      container!.querySelector('[data-testid="upcoming-arrangements-empty"]')?.textContent,
    ).toContain('未来 7 天内暂无教学安排')
  })

  it('renders teacher workbench plus admin shortcuts for dual-role teacher', async () => {
    mockedOverview.mockResolvedValueOnce(sampleOverview)
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: [
        'course:course:overview',
        'course:course:create',
        'system:user:list',
        'system:session:list',
        'system:audit:list',
      ],
    })

    expect(container!.querySelector('[data-testid="teacher-stats-grid"]')).not.toBeNull()
    const adminSection = container!.querySelector('[data-testid="dual-role-admin-shortcuts"]')
    expect(adminSection).not.toBeNull()
    expect(adminSection?.textContent).toContain('用户与角色')
    expect(adminSection?.textContent).toContain('在线会话')
    expect(adminSection?.textContent).toContain('系统与审计')
  })

  it('renders admin management shortcuts only for independent admin without calling teaching overview', async () => {
    mockedHandovers.mockResolvedValueOnce({ list: [], total: 3 })
    await mountDashboard({
      userType: 'admin',
      roles: ['admin'],
      permissions: [
        'system:user:list',
        'system:session:list',
        'system:audit:list',
        'system:course-handover:list',
      ],
    })

    expect(mockedOverview).not.toHaveBeenCalled()
    expect(mockedHandovers).toHaveBeenCalledWith({ pageNo: 1, pageSize: 1 })
    expect(container!.querySelector('[data-testid="admin-dashboard-section"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="admin-handover-card"]')?.textContent).toContain(
      '待交接 3 门',
    )
    expect(container!.querySelector('[data-testid="dashboard-create-course-btn"]')).toBeNull()
    expect(container!.textContent).not.toContain('Spring Boot')
    expect(container!.textContent).not.toContain('GET /api/health')
  })

  it('shows explicit pending grading empty state when ready and count is zero', async () => {
    mockedOverview.mockResolvedValueOnce({
      ...sampleOverview,
      pendingGradingCount: 0,
      pendingGradingTasks: [],
    })
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview', 'course:task:grade'],
    })

    const section = container!.querySelector('[data-testid="pending-grading-section"]')
    expect(section?.textContent).toContain('待批改 0')
    expect(
      container!.querySelector('[data-testid="pending-grading-empty"]')?.textContent,
    ).toContain('暂无待批改作业')
    expect(container!.querySelector('[data-testid="pending-grading-no-permission"]')).toBeNull()
    expect(container!.querySelector('[data-testid="pending-grading-list"]')).toBeNull()
  })

  it('shows no-permission hint instead of zero when grading capability is unavailable', async () => {
    mockedOverview.mockResolvedValueOnce({
      ...sampleOverview,
      pendingGradingCount: null,
      pendingGradingTasks: [],
      capabilities: { tasksReady: true, analyticsReady: true, gradingReady: false },
    })
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview'],
    })

    const section = container!.querySelector('[data-testid="pending-grading-section"]')
    expect(section).not.toBeNull()
    expect(
      container!.querySelector('[data-testid="pending-grading-no-permission"]')?.textContent,
    ).toContain('暂无批改权限')
    expect(section?.textContent).not.toContain('待批改 0')
    expect(section?.textContent).not.toContain('暂无待批改作业')
    expect(container!.querySelector('[data-testid="pending-grading-empty"]')).toBeNull()
    expect(container!.querySelector('[data-testid="pending-grading-list"]')).toBeNull()
  })

  it('refreshes pending grading counts and list after returning to workbench', async () => {
    mockedOverview.mockResolvedValueOnce(sampleOverview).mockResolvedValueOnce({
      ...sampleOverview,
      pendingGradingCount: 1,
      pendingGradingTasks: [
        {
          ...sampleOverview.pendingGradingTasks[0]!,
          taskId: '99',
          title: '语法分析作业',
          pendingCount: 1,
        },
      ],
    })
    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview', 'course:task:grade'],
    })

    expect(
      container!.querySelector('[data-testid="pending-grading-section"]')?.textContent,
    ).toContain('待批改 3')
    const refreshBtn = container!.querySelector(
      'button[data-testid="dashboard-refresh-btn"]',
    ) as HTMLButtonElement | null
    expect(refreshBtn).not.toBeNull()
    refreshBtn!.click()
    await flushAsync()

    expect(mockedOverview).toHaveBeenCalledTimes(2)
    expect(
      container!.querySelector('[data-testid="pending-grading-section"]')?.textContent,
    ).toContain('待批改 1')
    expect(
      container!.querySelector('[data-testid="pending-grading-task-99"]')?.textContent,
    ).toContain('语法分析作业')
    expect(container!.querySelector('[data-testid="pending-grading-task-88"]')).toBeNull()
  })

  it('shows retryable error alert on 503 instead of fake zeros', async () => {
    mockedOverview
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'service_unavailable',
          code: 503,
          httpStatus: 503,
          message: '数据库暂时不可用',
        }),
      )
      .mockResolvedValueOnce(sampleOverview)

    await mountDashboard({
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:overview'],
    })

    expect(container!.querySelector('[data-testid="dashboard-error-alert"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="teacher-stats-grid"]')).toBeNull()
    expect(container!.querySelector('[data-testid="pending-grading-section"]')).toBeNull()

    const retryBtn = container!.querySelector(
      '[data-testid="dashboard-retry-btn"]',
    ) as HTMLButtonElement
    retryBtn.click()
    await flushAsync()

    expect(mockedOverview).toHaveBeenCalledTimes(2)
    expect(container!.querySelector('[data-testid="teacher-stats-grid"]')).not.toBeNull()
  })
})

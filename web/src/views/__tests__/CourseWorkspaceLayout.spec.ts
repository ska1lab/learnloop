import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchCourseDetailApi } from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { CourseDetail } from '@/types/course'
import CourseWorkspaceLayout from '@/views/courses/CourseWorkspaceLayout.vue'

vi.mock('@/api/courses', () => ({
  fetchCourseDetailApi: vi.fn(),
  updateCourseApi: vi.fn(),
  openCourseApi: vi.fn(),
  archiveCourseApi: vi.fn(),
  restoreCourseApi: vi.fn(),
  deleteCourseApi: vi.fn(),
  createCourseApi: vi.fn(),
}))

const course: CourseDetail = {
  id: '101',
  courseNo: 'C20260101',
  name: '软件工程',
  className: '软工 2024 级 1班',
  academicYear: 2026,
  term: 'FIRST',
  coverKey: 'software-engineering',
  startDate: '2026-09-01',
  endDate: '2027-01-15',
  owner: { userId: '2', realName: '张老师', username: 'T10001' },
  status: 'ONGOING',
  version: 3,
  myCourseRole: 'OWNER',
  studentCount: 0,
  teacherCount: 1,
  dateReminder: null,
  allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
  updateTime: '2026-12-20T08:00:00Z',
  description: null,
  objective: null,
  openedAt: null,
  archivedAt: null,
  createTime: '2026-12-01T08:00:00Z',
  lifecycleHistory: [],
}

async function flushAsync() {
  for (let i = 0; i < 5; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function createWorkspaceRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: ROUTE_NAMES.courses, component: { render: () => null } },
      {
        path: '/courses/:courseId/materials',
        name: ROUTE_NAMES.courseMaterials,
        component: { render: () => null },
      },
      {
        path: '/courses/:courseId/qa',
        name: ROUTE_NAMES.courseQa,
        component: { render: () => null },
      },
      ...[
        ROUTE_NAMES.courseOverview,
        ROUTE_NAMES.courseMembers,
        ROUTE_NAMES.courseKnowledge,
        ROUTE_NAMES.courseTasks,
        ROUTE_NAMES.courseAnalytics,
        ROUTE_NAMES.courseSettings,
      ].map((name) => ({
        path: `/courses/:courseId/${String(name)}`,
        name,
        component: { render: () => null },
      })),
    ],
  })
}

describe('CourseWorkspaceLayout navigation tabs', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchCourseDetailApi).mockReset().mockResolvedValue(course)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  it('shows eight workspace tabs with 教学资料 and 课程问答 between 知识点 and 教学任务 and activates it by route', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore().setSession('token', {
      id: '2',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [
        'course:course:query',
        'course:material:list',
        'course:qa:list',
        'course:task:list',
        'course:analytics:query',
      ],
    })
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: ROUTE_NAMES.courses, component: { render: () => null } },
        {
          path: '/courses/:courseId/materials',
          name: ROUTE_NAMES.courseMaterials,
          component: { render: () => null },
        },
        {
          path: '/courses/:courseId/qa',
          name: ROUTE_NAMES.courseQa,
          component: { render: () => null },
        },
        ...[
          ROUTE_NAMES.courseOverview,
          ROUTE_NAMES.courseMembers,
          ROUTE_NAMES.courseKnowledge,
          ROUTE_NAMES.courseTasks,
          ROUTE_NAMES.courseAnalytics,
          ROUTE_NAMES.courseSettings,
        ].map((name) => ({
          path: `/courses/:courseId/${String(name)}`,
          name,
          component: { render: () => null },
        })),
      ],
    })
    await router.push({ name: ROUTE_NAMES.courseMaterials, params: { courseId: '101' } })
    await router.isReady()

    app = createApp(CourseWorkspaceLayout)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()

    const tabLinks = Array.from(
      container!.querySelectorAll<HTMLAnchorElement>('[data-testid^="workspace-tab-"]'),
    )
    expect(tabLinks.map((link) => link.textContent?.trim())).toEqual([
      '概览',
      '成员管理',
      '知识点',
      '教学资料',
      '课程问答',
      '教学任务',
      '学情分析',
      '课程设置',
    ])
    expect(tabLinks.map((link) => link.dataset.testid)).toEqual([
      `workspace-tab-${ROUTE_NAMES.courseOverview}`,
      `workspace-tab-${ROUTE_NAMES.courseMembers}`,
      `workspace-tab-${ROUTE_NAMES.courseKnowledge}`,
      `workspace-tab-${ROUTE_NAMES.courseMaterials}`,
      `workspace-tab-${ROUTE_NAMES.courseQa}`,
      `workspace-tab-${ROUTE_NAMES.courseTasks}`,
      `workspace-tab-${ROUTE_NAMES.courseAnalytics}`,
      `workspace-tab-${ROUTE_NAMES.courseSettings}`,
    ])
    const materialsTab = container!.querySelector<HTMLAnchorElement>(
      `[data-testid="workspace-tab-${ROUTE_NAMES.courseMaterials}"]`,
    )
    expect(materialsTab?.getAttribute('aria-current')).toBe('page')
    expect(materialsTab?.getAttribute('href')).toBe('/courses/101/materials')
    expect(fetchCourseDetailApi).toHaveBeenCalledWith('101', expect.any(AbortSignal))
  })

  it('hides each workspace tab when its permission is removed', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    const baseUser = {
      id: '2',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      role: 'teacher' as const,
      userType: 'teacher' as const,
      roles: ['teacher'],
      permissions: [
        'course:course:query',
        'course:material:list',
        'course:qa:list',
        'course:task:list',
        'course:analytics:query',
      ],
    }
    auth.setSession('token', baseUser)
    const router = createWorkspaceRouter()
    await router.push({ name: ROUTE_NAMES.courseMaterials, params: { courseId: '101' } })
    await router.isReady()
    app = createApp(CourseWorkspaceLayout)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()

    const tabIds = () =>
      Array.from(
        container!.querySelectorAll<HTMLAnchorElement>('[data-testid^="workspace-tab-"]'),
      ).map((link) => link.dataset.testid)
    expect(tabIds()).toHaveLength(8)

    const cases: Array<[string, string]> = [
      ['course:material:list', ROUTE_NAMES.courseMaterials],
      ['course:qa:list', ROUTE_NAMES.courseQa],
      ['course:task:list', ROUTE_NAMES.courseTasks],
      ['course:analytics:query', ROUTE_NAMES.courseAnalytics],
      ['course:course:query', ROUTE_NAMES.courseOverview],
    ]
    let remaining = [...baseUser.permissions]
    for (const [permission, hiddenTab] of cases) {
      remaining = remaining.filter((item) => item !== permission)
      auth.setSession('token', {
        ...baseUser,
        permissions: remaining,
      })
      await flushAsync()
      expect(tabIds()).not.toContain(`workspace-tab-${hiddenTab}`)
    }
    expect(tabIds()).toEqual([])

    for (const permission of ['course:qa:ask', 'course:rag:test']) {
      auth.setSession('token', { ...baseUser, permissions: ['course:course:query', permission] })
      await flushAsync()
      expect(tabIds()).toContain(`workspace-tab-${ROUTE_NAMES.courseQa}`)
    }
  })
})

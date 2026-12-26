import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { deleteCourseTaskDraftApi, fetchCourseTasksApi } from '@/api/courseTasks'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseTaskListItem } from '@/types/courseTask'
import CourseTasksView from '@/views/courses/CourseTasksView.vue'

vi.mock('@/api/courseTasks', () => ({
  fetchCourseTasksApi: vi.fn(),
  deleteCourseTaskDraftApi: vi.fn(),
}))

vi.mock('@/api/courseKnowledge', () => ({
  fetchKnowledgeTreeApi: vi.fn(),
}))

const sampleDraft: CourseTaskListItem = {
  id: '99',
  courseId: '10',
  title: '预习第 1 章',
  taskType: 'PREVIEW',
  priority: 'NORMAL',
  requirement: 'REQUIRED',
  dueAt: '2026-12-28T15:59:00Z',
  status: 'DRAFT',
  source: 'MANUAL',
  version: 2,
  knowledgePointCount: 1,
  assignedCount: 0,
  hasArchivedKnowledgePoint: true,
  createdBy: { userId: '1', username: 'T10001', realName: '张老师' },
  updatedBy: { userId: '2', username: 'T10002', realName: '李老师' },
  publishedBy: null,
  publishedAt: null,
  createTime: '2026-12-26T01:00:00Z',
  updateTime: '2026-12-26T02:00:00Z',
  knowledgePoints: [
    { id: '5', name: '旧知识点', fullPath: '第一章 / 旧知识点', status: 'ARCHIVED' },
  ],
  allowedActions: { edit: true, publish: true, delete: true },
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseTasksView', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    pinia = createPinia()
    setActivePinia(pinia)
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)

    const auth = useAuthStore()
    auth.user = {
      id: '1',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      userType: 'teacher',
      role: 'teacher',
      roles: ['teacher'],
      permissions: ['course:task:list', 'course:task:create', 'course:task:delete'],
    }
    const ctx = useCourseContextStore()
    ctx.setCourse({
      id: '10',
      courseNo: 'LL-2026-001',
      name: '数据库原理',
      className: '软件1班',
      academicYear: 2026,
      term: 'FIRST',
      coverKey: 'preset-emerald',
      startDate: null,
      endDate: null,
      description: null,
      objective: null,
      owner: { userId: '1', realName: '张老师', username: 'T10001' },
      status: 'ONGOING',
      version: 1,
      myCourseRole: 'OWNER',
      studentCount: 2,
      teacherCount: 2,
      dateReminder: null,
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
      openedAt: null,
      archivedAt: null,
      createTime: '2026-12-26T00:00:00Z',
      updateTime: '2026-12-26T00:00:00Z',
      lifecycleHistory: [],
    })
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
  })

  it('renders task list with Beijing due time, archived kp hint, collaborators, and deletes draft', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 1,
      chapterCount: 0,
      pointCount: 1,
      archivedCount: 1,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({
      list: [sampleDraft],
      total: 1,
    })
    vi.mocked(deleteCourseTaskDraftApi).mockResolvedValue({
      code: 0,
      msg: 'ok',
      data: null,
      success: true,
    })

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses/:courseId/tasks', name: 'course-tasks', component: CourseTasksView },
        {
          path: '/courses/:courseId/tasks/new',
          name: 'course-task-new',
          component: { template: '<div>New</div>' },
        },
        {
          path: '/courses/:courseId/tasks/:taskId',
          name: 'course-task-edit',
          component: { template: '<div>Edit</div>' },
        },
      ],
    })
    await router.push('/courses/10/tasks')
    await router.isReady()

    app = createApp(CourseTasksView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()

    expect(container.textContent).toContain('预习第 1 章')
    expect(container.textContent).toContain('2026-12-28 23:59（北京时间）')
    expect(container.textContent).toContain('含停用点')
    expect(container.textContent).toContain('创建：张老师')
    expect(container.textContent).toContain('修改：李老师')

    ;(container.querySelector('[data-testid="delete-task-btn-99"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      container.querySelector('[data-testid="confirm-delete-task-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(deleteCourseTaskDraftApi).toHaveBeenCalledWith('10', '99', 2)
  })
})

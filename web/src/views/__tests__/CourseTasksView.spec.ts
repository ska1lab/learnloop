import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import {
  copyCourseTaskApi,
  deleteCourseTaskDraftApi,
  fetchCourseTaskDetailApi,
  fetchCourseTaskProgressApi,
  fetchCourseTasksApi,
  withdrawCourseTaskApi,
} from '@/api/courseTasks'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseTaskDetail, CourseTaskListItem, CourseTaskProgress } from '@/types/courseTask'
import { ApiError } from '@/utils/request'
import CourseTasksView from '@/views/courses/CourseTasksView.vue'

vi.mock('@/api/courseTasks', () => ({
  fetchCourseTasksApi: vi.fn(),
  deleteCourseTaskDraftApi: vi.fn(),
  withdrawCourseTaskApi: vi.fn(),
  copyCourseTaskApi: vi.fn(),
  fetchCourseTaskProgressApi: vi.fn(),
  fetchCourseTaskDetailApi: vi.fn(),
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
  allowedActions: {
    edit: true,
    publish: true,
    delete: true,
    withdraw: false,
    copy: true,
    progress: false,
  },
}

const samplePublished: CourseTaskListItem = {
  id: '100',
  courseId: '10',
  title: '已发布思考题',
  taskType: 'STUDY',
  priority: 'IMPORTANT',
  requirement: 'REQUIRED',
  dueAt: '2026-12-30T15:59:00Z',
  status: 'PUBLISHED',
  source: 'MANUAL',
  version: 3,
  knowledgePointCount: 1,
  assignedCount: 2,
  hasArchivedKnowledgePoint: false,
  createdBy: { userId: '1', username: 'T10001', realName: '张老师' },
  updatedBy: { userId: '1', username: 'T10001', realName: '张老师' },
  publishedBy: { userId: '1', username: 'T10001', realName: '张老师' },
  publishedAt: '2026-12-20T01:00:00Z',
  createTime: '2026-12-20T00:00:00Z',
  updateTime: '2026-12-20T01:00:00Z',
  knowledgePoints: [{ id: '5', name: '索引', fullPath: '第一章 / 索引', status: 'ACTIVE' }],
  allowedActions: {
    edit: true,
    publish: false,
    delete: false,
    withdraw: true,
    copy: true,
    progress: true,
  },
}

const archivedPublished: CourseTaskListItem = {
  ...samplePublished,
  id: '102',
  title: '归档课程已发布任务',
  allowedActions: {
    edit: false,
    publish: false,
    delete: false,
    withdraw: false,
    copy: false,
    progress: true,
  },
}

function makeProgress(overrides: Partial<CourseTaskProgress> = {}): CourseTaskProgress {
  return {
    taskId: '100',
    courseId: '10',
    courseName: '数据库原理',
    className: '软件1班',
    courseStatus: 'ONGOING',
    title: '已发布思考题',
    taskType: 'STUDY',
    priority: 'IMPORTANT',
    requirement: 'REQUIRED',
    status: 'PUBLISHED',
    dueAt: '2026-12-30T15:59:00Z',
    withdrawnAt: null,
    taskVersion: 3,
    readOnly: false,
    assignedCount: 2,
    completedCount: 1,
    incompleteCount: 1,
    viewedCount: 2,
    total: 0,
    pageNo: 1,
    pageSize: 1,
    items: [],
    ...overrides,
  }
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
      permissions: [
        'course:task:list',
        'course:task:create',
        'course:task:delete',
        'course:task:withdraw',
        'course:task:progress',
        'course:task:publish',
      ],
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

  it('renders published actions, copies to draft, opens progress and history with before/after values', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 1,
      chapterCount: 0,
      pointCount: 1,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({
      list: [samplePublished, archivedPublished],
      total: 2,
    })
    const copiedDetail: CourseTaskDetail = {
      ...samplePublished,
      id: '101',
      title: '已发布思考题（副本）',
      status: 'DRAFT',
      version: 1,
      assignedCount: 0,
      publishedBy: null,
      publishedAt: null,
      withdrawnAt: null,
      instructions: '说明',
      learningObjective: null,
      estimatedMinutes: 20,
      events: [],
      allowedActions: {
        edit: true,
        publish: true,
        delete: true,
        withdraw: false,
        copy: true,
        progress: false,
      },
    }
    vi.mocked(copyCourseTaskApi).mockResolvedValue(copiedDetail)
    const historyDetail: CourseTaskDetail = {
      ...samplePublished,
      instructions: '新说明',
      learningObjective: null,
      estimatedMinutes: 30,
      withdrawnAt: null,
      events: [
        {
          id: '9',
          eventType: 'DUE_EXTENDED',
          taskVersion: 3,
          actor: { userId: '1', username: 'T10001', realName: '张老师' },
          reason: null,
          occurredAt: '2026-12-25T02:00:00Z',
          beforeData: { dueAt: '2026-12-29T15:59:00Z', title: '旧标题' },
          afterData: { dueAt: '2026-12-30T15:59:00Z', title: '已发布思考题' },
        },
      ],
    }
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue(historyDetail)

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses/:courseId/tasks', name: 'course-tasks', component: CourseTasksView },
        {
          path: '/courses/:courseId/tasks/:taskId/edit',
          name: 'course-task-edit',
          component: { template: '<div>Edit</div>' },
        },
        {
          path: '/courses/:courseId/tasks/:taskId/progress',
          name: 'course-task-progress',
          component: { template: '<div>Progress</div>' },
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

    expect(container.querySelector('[data-testid="withdraw-task-btn-100"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="progress-task-btn-100"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="history-task-btn-100"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="delete-task-btn-100"]')).toBeNull()
    // 已发布但当前不可编辑（例如归档课程/只读范围）展示“查看”而非可点击“纠错”
    const archivedEditBtn = container.querySelector(
      '[data-testid="edit-task-btn-102"]',
    ) as HTMLButtonElement
    expect(archivedEditBtn).not.toBeNull()
    expect(archivedEditBtn.textContent).toContain('查看')
    expect(archivedEditBtn.textContent).not.toContain('纠错')
    expect(archivedEditBtn.disabled).toBe(false)

    ;(container.querySelector('[data-testid="copy-task-btn-100"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(copyCourseTaskApi).toHaveBeenCalledWith('10', '100', expect.any(String))
    expect(container.querySelector('[data-testid="tasks-action-success"]')?.textContent).toContain(
      '未继承原任务的分配、进度与变更记录',
    )

    ;(container.querySelector('[data-testid="history-task-btn-100"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(fetchCourseTaskDetailApi).toHaveBeenCalledWith('10', '100')
    const drawer = container.querySelector('[data-testid="task-history-drawer"]')
    expect(drawer?.textContent).toContain('延期截止')
    expect(drawer?.textContent).toContain('旧标题')
    expect(drawer?.textContent).toContain('2026-12-29 23:59（北京时间）')
    expect(drawer?.textContent).toContain('2026-12-30 23:59（北京时间）')
    expect(drawer?.textContent).toContain('张老师')

    ;(container.querySelector('[data-testid="progress-task-btn-100"]') as HTMLButtonElement).click()
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushAsync()
    expect(router.currentRoute.value.name).toBe('course-task-progress')
    expect(router.currentRoute.value.params.taskId).toBe('100')
  })

  it('shows withdraw completion count, requires reason and second confirmation before withdrawing', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 1,
      chapterCount: 0,
      pointCount: 1,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({ list: [samplePublished], total: 1 })
    vi.mocked(fetchCourseTaskProgressApi).mockResolvedValue(makeProgress())
    const withdrawnDetail: CourseTaskDetail = {
      ...samplePublished,
      status: 'WITHDRAWN',
      version: 4,
      withdrawnAt: '2026-12-26T03:00:00Z',
      instructions: '说明',
      learningObjective: null,
      estimatedMinutes: 30,
      events: [],
      allowedActions: {
        edit: false,
        publish: false,
        delete: false,
        withdraw: false,
        copy: true,
        progress: true,
      },
    }
    vi.mocked(withdrawCourseTaskApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 200901,
          businessCode: 200901,
          message: '任务版本冲突',
        }),
      )
      .mockResolvedValueOnce(withdrawnDetail)

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses/:courseId/tasks', name: 'course-tasks', component: CourseTasksView },
      ],
    })
    await router.push('/courses/10/tasks')
    await router.isReady()
    const ctx = useCourseContextStore()
    const loadCourseSpy = vi.spyOn(ctx, 'loadCourse').mockResolvedValue(null)

    app = createApp(CourseTasksView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()

    ;(container.querySelector('[data-testid="withdraw-task-btn-100"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(fetchCourseTaskProgressApi).toHaveBeenCalledWith('10', '100', { pageNo: 1, pageSize: 1 })
    expect(
      container.querySelector('[data-testid="withdraw-completed-count"]')?.textContent,
    ).toContain('1 名学生完成')

    const nextBtn = container.querySelector(
      '[data-testid="withdraw-next-btn"]',
    ) as HTMLButtonElement
    expect(nextBtn.disabled).toBe(true)
    const reasonInput = container.querySelector(
      '[data-testid="withdraw-reason-input"]',
    ) as HTMLTextAreaElement
    reasonInput.value = '任务说明有误，需重新布置'
    reasonInput.dispatchEvent(new Event('input'))
    await flushAsync()
    expect(nextBtn.disabled).toBe(false)

    nextBtn.click()
    await flushAsync()
    expect(container.querySelector('[data-testid="withdraw-confirm-step"]')?.textContent).toContain(
      '任务说明有误，需重新布置',
    )
    expect(container.querySelector('[data-testid="withdraw-confirm-step"]')?.textContent).toContain(
      '1',
    )

    // 冲突：不误报成功，保留关闭后的错误并刷新列表与课程状态
    ;(container.querySelector('[data-testid="confirm-withdraw-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(withdrawCourseTaskApi).toHaveBeenCalledWith('10', '100', {
      version: 3,
      reason: '任务说明有误，需重新布置',
    })
    expect(container.querySelector('[data-testid="withdraw-dialog"]')).toBeNull()
    expect(container.querySelector('[data-testid="tasks-action-error"]')?.textContent).toContain(
      '任务版本冲突',
    )
    expect(loadCourseSpy).toHaveBeenCalledWith('10')

    // 重新打开并成功撤回
    ;(container.querySelector('[data-testid="withdraw-task-btn-100"]') as HTMLButtonElement).click()
    await flushAsync()
    const reasonInput2 = container.querySelector(
      '[data-testid="withdraw-reason-input"]',
    ) as HTMLTextAreaElement
    reasonInput2.value = '再次确认撤回'
    reasonInput2.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(container.querySelector('[data-testid="withdraw-next-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(container.querySelector('[data-testid="confirm-withdraw-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(container.querySelector('[data-testid="withdraw-dialog"]')).toBeNull()
    expect(container.querySelector('[data-testid="tasks-action-success"]')?.textContent).toContain(
      '已撤回',
    )
    expect(vi.mocked(fetchCourseTasksApi).mock.calls.length).toBeGreaterThanOrEqual(2)
  })

  it('keeps withdraw dialog open and reports error when withdraw fails with generic error', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 1,
      chapterCount: 0,
      pointCount: 1,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({ list: [samplePublished], total: 1 })
    vi.mocked(fetchCourseTaskProgressApi).mockResolvedValue(makeProgress())
    vi.mocked(withdrawCourseTaskApi).mockRejectedValueOnce(new Error('网络异常'))

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses/:courseId/tasks', name: 'course-tasks', component: CourseTasksView },
      ],
    })
    await router.push('/courses/10/tasks')
    await router.isReady()

    app = createApp(CourseTasksView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()

    ;(container.querySelector('[data-testid="withdraw-task-btn-100"]') as HTMLButtonElement).click()
    await flushAsync()
    const reasonInput = container.querySelector(
      '[data-testid="withdraw-reason-input"]',
    ) as HTMLTextAreaElement
    reasonInput.value = '测试原因'
    reasonInput.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(container.querySelector('[data-testid="withdraw-next-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(container.querySelector('[data-testid="confirm-withdraw-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(container.querySelector('[data-testid="withdraw-dialog"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="withdraw-error"]')?.textContent).toContain(
      '网络异常',
    )
    expect(container.querySelector('[data-testid="tasks-action-success"]')).toBeNull()
  })

  it('shows AI generation entry only with required permissions and keeps manual create entry', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 0,
      chapterCount: 0,
      pointCount: 0,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({ list: [], total: 0 })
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

    expect(container.querySelector('[data-testid="task-ai-generate-btn"]')).toBeNull()
    expect(container.querySelector('[data-testid="create-task-btn"]')).not.toBeNull()

    const auth = useAuthStore()
    auth.user = auth.user
      ? {
          ...auth.user,
          permissions: [...(auth.user.permissions ?? []), 'course:agent:task:generate'],
        }
      : null
    await flushAsync()
    expect(container.querySelector('[data-testid="task-ai-generate-btn"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="create-task-btn"]')).not.toBeNull()

    ;(container.querySelector('[data-testid="task-ai-generate-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="task-gen-point-select"]')).not.toBeNull()
  })

  it('initializes statusTab from whitelisted route query status and falls back on invalid value', async () => {
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 0,
      chapterCount: 0,
      pointCount: 0,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    })
    vi.mocked(fetchCourseTasksApi).mockResolvedValue({ list: [], total: 0 })

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses/:courseId/tasks', name: 'course-tasks', component: CourseTasksView },
      ],
    })
    await router.push('/courses/10/tasks?status=PUBLISHED')
    await router.isReady()
    app = createApp(CourseTasksView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()

    expect(fetchCourseTasksApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ status: 'PUBLISHED' }),
      expect.any(AbortSignal),
    )

    vi.mocked(fetchCourseTasksApi).mockClear()
    await router.push('/courses/10/tasks?status=DRAFT')
    await flushAsync()
    expect(fetchCourseTasksApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ status: 'DRAFT' }),
      expect.any(AbortSignal),
    )

    vi.mocked(fetchCourseTasksApi).mockClear()
    await router.push('/courses/20/tasks?status=INVALID')
    await flushAsync()
    expect(fetchCourseTasksApi).toHaveBeenCalledWith(
      '20',
      expect.objectContaining({ status: '' }),
      expect.any(AbortSignal),
    )
  })
})

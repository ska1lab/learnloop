import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchCourseTaskDetailApi, updateCourseTaskDraftApi } from '@/api/courseTasks'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseTaskDetail } from '@/types/courseTask'
import { ApiError } from '@/utils/request'
import CourseTaskEditorView from '@/views/courses/CourseTaskEditorView.vue'

vi.mock('@/api/courseTasks', () => ({
  createCourseTaskDraftApi: vi.fn(),
  deleteCourseTaskDraftApi: vi.fn(),
  fetchCourseTaskDetailApi: vi.fn(),
  updateCourseTaskDraftApi: vi.fn(),
}))

vi.mock('@/api/courseKnowledge', () => ({
  fetchKnowledgeTreeApi: vi.fn(),
}))

vi.mock('@/components/courses/TaskGradingSheet.vue', () => ({
  default: {
    name: 'TaskGradingSheet',
    props: {
      open: Boolean,
      courseId: String,
      taskId: String,
      initialStatus: { type: String, default: '' },
    },
    emits: ['update:open'],
    template:
      '<div data-testid="grading-sheet-stub" :data-open="String(open)" :data-task-id="taskId" :data-initial-status="initialStatus"><button type="button" data-testid="grading-sheet-close-stub" @click="$emit(\'update:open\', false)">关闭</button></div>',
  },
}))

const publishedDetail: CourseTaskDetail = {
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
  instructions: '完成课本练习',
  learningObjective: '掌握词法分析',
  estimatedMinutes: 30,
  withdrawnAt: null,
  events: [],
}

const emptyTree = {
  courseId: '10',
  courseStatus: 'ONGOING' as const,
  writable: true,
  totalCount: 1,
  chapterCount: 0,
  pointCount: 1,
  archivedCount: 0,
  matchedCount: 0,
  nodes: [],
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function setInputValue(
  el: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
  value: string,
) {
  el.value = value
  el.dispatchEvent(new Event('input'))
  el.dispatchEvent(new Event('change'))
}

describe('CourseTaskEditorView', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)

    pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.user = {
      id: '1',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      userType: 'teacher',
      role: 'teacher',
      roles: ['teacher'],
      permissions: ['course:task:list', 'course:task:update', 'course:task:create'],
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
    vi.mocked(fetchKnowledgeTreeApi).mockResolvedValue(emptyTree)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
  })

  async function mountEditor(query?: Record<string, string>) {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/courses/:courseId/tasks',
          name: ROUTE_NAMES.courseTasks,
          component: { template: '<div />' },
        },
        {
          path: '/courses/:courseId/tasks/new',
          name: ROUTE_NAMES.courseTaskNew,
          component: { template: '<div />' },
        },
        {
          path: '/courses/:courseId/tasks/:taskId',
          name: ROUTE_NAMES.courseTaskEdit,
          component: CourseTaskEditorView,
        },
      ],
    })
    app = createApp({ template: '<router-view />' })
    app.use(pinia)
    app.use(router)
    await router.push({
      name: ROUTE_NAMES.courseTaskEdit,
      params: { courseId: '10', taskId: '100' },
      query,
    })
    await router.isReady()
    app.mount(container)
    await flushAsync()
    return { router }
  }

  it('freezes published fields, rejects shorter/cleared due date and PATCHes only whitelist fields', async () => {
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue(publishedDetail)
    await mountEditor()

    expect(container.querySelector('[data-testid="published-edit-rules-alert"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="editor-task-history-btn"]')).not.toBeNull()
    expect(
      (container.querySelector('[data-testid="task-type-select"]') as HTMLSelectElement).disabled,
    ).toBe(true)
    expect(
      (container.querySelector('[data-testid="task-requirement-select"]') as HTMLSelectElement)
        .disabled,
    ).toBe(true)
    const dueInput = container.querySelector('[data-testid="task-due-input"]') as HTMLInputElement
    expect(dueInput.disabled).toBe(false)
    expect(dueInput.value).toBe('2026-12-30T23:59')
    expect(dueInput.min).toBe('2026-12-30T23:59')
    expect(container.querySelector('[data-testid="clear-task-due-btn"]')).toBeNull()

    const saveBtn = container.querySelector('[data-testid="save-draft-btn"]') as HTMLButtonElement
    expect(saveBtn.textContent).toContain('保存已发布修改')

    // 缩短截止时间被前端拒绝且无写入
    setInputValue(dueInput, '2026-12-29T23:59')
    await flushAsync()
    saveBtn.click()
    await flushAsync()
    expect(container.querySelector('[data-testid="task-save-error"]')?.textContent).toContain(
      '只能延后',
    )
    expect(updateCourseTaskDraftApi).not.toHaveBeenCalled()

    // 清空截止时间被拒绝
    setInputValue(dueInput, '')
    await flushAsync()
    saveBtn.click()
    await flushAsync()
    expect(container.querySelector('[data-testid="task-save-error"]')?.textContent).toContain(
      '不能清空',
    )
    expect(updateCourseTaskDraftApi).not.toHaveBeenCalled()

    // 延后 + 纠错：仅提交白名单字段
    const updated: CourseTaskDetail = {
      ...publishedDetail,
      title: '已发布思考题（纠错）',
      priority: 'URGENT',
      dueAt: '2026-12-31T15:59:00Z',
      version: 4,
    }
    vi.mocked(updateCourseTaskDraftApi).mockResolvedValue(updated)
    setInputValue(
      container.querySelector('[data-testid="task-title-input"]') as HTMLInputElement,
      '已发布思考题（纠错）',
    )
    setInputValue(dueInput, '2026-12-31T23:59')
    setInputValue(
      container.querySelector('[data-testid="task-priority-select"]') as HTMLSelectElement,
      'URGENT',
    )
    await flushAsync()
    saveBtn.click()
    await flushAsync()

    expect(updateCourseTaskDraftApi).toHaveBeenCalledWith('10', '100', {
      version: 3,
      title: '已发布思考题（纠错）',
      instructions: '完成课本练习',
      learningObjective: '掌握词法分析',
      estimatedMinutes: 30,
      priority: 'URGENT',
      dueAt: '2026-12-31T15:59:00Z',
    })
    const payload = vi.mocked(updateCourseTaskDraftApi).mock.calls[0]?.[2] as unknown as Record<
      string,
      unknown
    >
    expect(payload).not.toHaveProperty('taskType')
    expect(payload).not.toHaveProperty('requirement')
    expect(payload).not.toHaveProperty('pointIds')
    expect(container.querySelector('[data-testid="task-save-success"]')?.textContent).toContain(
      '不会扩大原分配范围',
    )
    expect(dueInput.min).toBe('2026-12-31T23:59')
  })

  it('shows conflict error and preserves local input when task version conflicts', async () => {
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue(publishedDetail)
    vi.mocked(updateCourseTaskDraftApi).mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 200901,
        businessCode: 200901,
        message: '任务版本冲突',
      }),
    )
    await mountEditor()

    const titleInput = container.querySelector(
      '[data-testid="task-title-input"]',
    ) as HTMLInputElement
    setInputValue(titleInput, '本地未保存标题')
    await flushAsync()
    ;(container.querySelector('[data-testid="save-draft-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(container.querySelector('[data-testid="task-save-error"]')?.textContent).toContain(
      '检测到版本冲突',
    )
    expect(titleInput.value).toBe('本地未保存标题')
    expect(container.querySelector('[data-testid="reload-latest-task-btn"]')).not.toBeNull()
  })

  it('shows frozen completion mode and opens grading entry for published submission task', async () => {
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: [
        'course:task:list',
        'course:task:update',
        'course:task:create',
        'course:task:grade',
      ],
    }
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      completionMode: 'SUBMISSION',
    })
    await mountEditor()
    const modeSelect = container.querySelector(
      '[data-testid="task-completion-mode-select"]',
    ) as HTMLSelectElement
    expect(modeSelect.value).toBe('SUBMISSION')
    expect(modeSelect.disabled).toBe(true)
    expect(container.querySelector('[data-testid="editor-grading-btn"]')).not.toBeNull()
  })

  it('auto-opens grading sheet from grading query when permitted and strips query', async () => {
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: [
        'course:task:list',
        'course:task:update',
        'course:task:create',
        'course:task:grade',
      ],
    }
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      completionMode: 'SUBMISSION',
    })
    const { router } = await mountEditor({ grading: '1' })
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushAsync()

    const stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub).not.toBeNull()
    expect(stub?.getAttribute('data-open')).toBe('true')
    expect(stub?.getAttribute('data-task-id')).toBe('100')
    expect(stub?.getAttribute('data-initial-status')).toBe('SUBMITTED')
    expect(router.currentRoute.value.query.grading).toBeUndefined()
  })

  it('opens manual grading with the all-status default and resets after closing the pending-grading entry', async () => {
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: [
        'course:task:list',
        'course:task:update',
        'course:task:create',
        'course:task:grade',
      ],
    }
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      completionMode: 'SUBMISSION',
    })
    await mountEditor({ grading: '1' })
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushAsync()

    let stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub?.getAttribute('data-open')).toBe('true')
    expect(stub?.getAttribute('data-initial-status')).toBe('SUBMITTED')

    ;(
      container.querySelector('[data-testid="grading-sheet-close-stub"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub?.getAttribute('data-open')).toBe('false')

    ;(container.querySelector('[data-testid="editor-grading-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub?.getAttribute('data-open')).toBe('true')
    expect(stub?.getAttribute('data-initial-status')).toBe('')
  })

  it('ignores grading query when teacher lacks grade permission and keeps query', async () => {
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      completionMode: 'SUBMISSION',
    })
    const { router } = await mountEditor({ grading: '1' })

    const stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub).not.toBeNull()
    expect(stub?.getAttribute('data-open')).toBe('false')
    expect(stub?.getAttribute('data-initial-status')).toBe('')
    expect(router.currentRoute.value.query.grading).toBe('1')
  })

  it('does not auto-open grading sheet for non-submission task query', async () => {
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: [
        'course:task:list',
        'course:task:update',
        'course:task:create',
        'course:task:grade',
      ],
    }
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      completionMode: 'SELF_MARK',
    })
    const { router } = await mountEditor({ grading: '1' })

    const stub = container.querySelector('[data-testid="grading-sheet-stub"]')
    expect(stub).not.toBeNull()
    expect(stub?.getAttribute('data-open')).toBe('false')
    expect(router.currentRoute.value.query.grading).toBe('1')
  })

  it('renders withdrawn task read-only with withdrawn time and no save button', async () => {
    vi.mocked(fetchCourseTaskDetailApi).mockResolvedValue({
      ...publishedDetail,
      status: 'WITHDRAWN',
      version: 5,
      withdrawnAt: '2026-12-26T03:00:00Z',
      allowedActions: {
        edit: false,
        publish: false,
        delete: false,
        withdraw: false,
        copy: true,
        progress: true,
      },
    })
    await mountEditor()

    expect(container.querySelector('[data-testid="save-draft-btn"]')).toBeNull()
    expect(container.querySelector('[data-testid="withdrawn-readonly-alert"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="editor-withdrawn-at"]')?.textContent).toContain(
      '2026-12-26 11:00（北京时间）',
    )
    expect(
      (container.querySelector('[data-testid="task-title-input"]') as HTMLInputElement).disabled,
    ).toBe(true)
    expect(
      (container.querySelector('[data-testid="task-type-select"]') as HTMLSelectElement).disabled,
    ).toBe(true)
    expect(container.querySelector('[data-testid="editor-task-history-btn"]')).not.toBeNull()
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchCourseTaskProgressApi } from '@/api/courseTasks'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseTaskProgress } from '@/types/courseTask'
import { ApiError } from '@/utils/request'
import CourseTaskProgressView from '@/views/courses/CourseTaskProgressView.vue'

vi.mock('@/api/courseTasks', () => ({
  fetchCourseTaskProgressApi: vi.fn(),
}))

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
    viewedCount: 1,
    total: 45,
    pageNo: 1,
    pageSize: 20,
    items: [
      {
        studentId: '201',
        username: 'S2026001',
        realName: '王同学',
        memberStatus: 'ACTIVE',
        assignmentSource: 'PUBLISH_REQUIRED',
        assignedAt: '2026-12-20T01:00:00Z',
        requiredForStudent: true,
        dueAtAssignment: '2026-12-30T15:59:00Z',
        assignmentScope: 'REQUIRED',
        completed: true,
        completedAt: '2026-12-29T10:00:00Z',
        firstViewedAt: '2026-12-21T02:00:00Z',
        lastViewedAt: '2026-12-29T09:00:00Z',
        progressVersion: 2,
        progressState: 'COMPLETED',
        overdue: false,
      },
      {
        studentId: '202',
        username: 'S2026002',
        realName: '李同学',
        memberStatus: 'ACTIVE',
        assignmentSource: 'PUBLISH_REQUIRED',
        assignedAt: '2026-12-20T01:00:00Z',
        requiredForStudent: true,
        dueAtAssignment: '2026-12-30T15:59:00Z',
        assignmentScope: 'REQUIRED',
        completed: false,
        completedAt: null,
        firstViewedAt: null,
        lastViewedAt: null,
        progressVersion: 0,
        progressState: 'OVERDUE',
        overdue: true,
      },
    ],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseTaskProgressView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
  })

  async function mountProgress() {
    const pinia = createPinia()
    setActivePinia(pinia)
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/courses/:courseId/tasks',
          name: ROUTE_NAMES.courseTasks,
          component: { template: '<div />' },
        },
        {
          path: '/courses/:courseId/tasks/:taskId/progress',
          name: ROUTE_NAMES.courseTaskProgress,
          component: CourseTaskProgressView,
        },
      ],
    })
    await router.push({
      name: ROUTE_NAMES.courseTaskProgress,
      params: { courseId: '10', taskId: '100' },
    })
    await router.isReady()
    app = createApp(CourseTaskProgressView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()
    return { router, ctx: useCourseContextStore() }
  }

  it('renders read-only progress summary, student facts, filters and pagination without grade override controls', async () => {
    vi.mocked(fetchCourseTaskProgressApi).mockResolvedValue(makeProgress())
    await mountProgress()

    expect(fetchCourseTaskProgressApi).toHaveBeenCalledWith(
      '10',
      '100',
      { pageNo: 1, pageSize: 20, completion: '', scope: '' },
      expect.any(AbortSignal),
    )
    expect(
      container.querySelector('[data-testid="progress-assigned-count"]')?.textContent,
    ).toContain('2')
    expect(
      container.querySelector('[data-testid="progress-completed-count"]')?.textContent,
    ).toContain('1')
    expect(
      container.querySelector('[data-testid="progress-incomplete-count"]')?.textContent,
    ).toContain('1')
    expect(container.querySelector('[data-testid="progress-due-at"]')?.textContent).toContain(
      '2026-12-30 23:59（北京时间）',
    )
    expect(container.textContent).toContain('不提供代标完成')
    const completedRow = container.querySelector('[data-testid="progress-row-201"]')
    expect(completedRow?.textContent).toContain('王同学')
    expect(completedRow?.textContent).toContain('已完成')
    expect(completedRow?.textContent).toContain('2026-12-29 18:00（北京时间）')
    const overdueRow = container.querySelector('[data-testid="progress-row-202"]')
    expect(overdueRow?.textContent).toContain('已逾期')
    const buttonTexts = Array.from(container.querySelectorAll('button')).map(
      (b) => b.textContent ?? '',
    )
    expect(buttonTexts.some((t) => /代标|标记完成|撤销完成/.test(t))).toBe(false)

    // 筛选后回到第 1 页
    const completionFilter = container.querySelector(
      '[data-testid="progress-completion-filter"]',
    ) as HTMLSelectElement
    completionFilter.value = 'COMPLETED'
    completionFilter.dispatchEvent(new Event('change'))
    await flushAsync()
    expect(fetchCourseTaskProgressApi).toHaveBeenLastCalledWith(
      '10',
      '100',
      { pageNo: 1, pageSize: 20, completion: 'COMPLETED', scope: '' },
      expect.any(AbortSignal),
    )

    // 分页进入第 2 页
    const nextBtn = Array.from(container.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('下一页'),
    )
    nextBtn?.click()
    await flushAsync()
    expect(fetchCourseTaskProgressApi).toHaveBeenLastCalledWith(
      '10',
      '100',
      { pageNo: 2, pageSize: 20, completion: 'COMPLETED', scope: '' },
      expect.any(AbortSignal),
    )
  })

  it('marks withdrawn/archived progress as read-only with reason and withdrawn time', async () => {
    vi.mocked(fetchCourseTaskProgressApi).mockResolvedValue(
      makeProgress({
        status: 'WITHDRAWN',
        readOnly: true,
        withdrawnAt: '2026-12-26T03:00:00Z',
        total: 0,
        items: [],
        completedCount: 1,
        incompleteCount: 1,
      }),
    )
    await mountProgress()

    expect(
      container.querySelector('[data-testid="task-progress-readonly-alert"]')?.textContent,
    ).toContain('任务已撤回（只读追溯）')
    expect(container.querySelector('[data-testid="progress-withdrawn-at"]')?.textContent).toContain(
      '2026-12-26 11:00（北京时间）',
    )
    expect(container.querySelector('[data-testid="task-progress-empty"]')).not.toBeNull()
    expect(container.textContent).toContain('只读追溯')
  })

  it('marks forbidden course context on 403 instead of showing student data', async () => {
    vi.mocked(fetchCourseTaskProgressApi).mockRejectedValue(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        message: '无权查看该课程任务',
      }),
    )
    const { ctx } = await mountProgress()

    expect(ctx.errorKind).toBe('forbidden')
    expect(ctx.currentCourse).toBeNull()
    expect(container.querySelector('[data-testid="task-progress-summary"]')).toBeNull()
    expect(container.querySelector('[data-testid="progress-row-201"]')).toBeNull()
  })

  it('shows retryable error on generic failure instead of empty success', async () => {
    vi.mocked(fetchCourseTaskProgressApi)
      .mockRejectedValueOnce(new Error('网络异常'))
      .mockResolvedValueOnce(makeProgress())
    await mountProgress()

    expect(container.querySelector('[data-testid="task-progress-error"]')?.textContent).toContain(
      '网络异常',
    )
    expect(container.querySelector('[data-testid="task-progress-summary"]')).toBeNull()
    const retry = Array.from(container.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('重试'),
    )
    retry?.click()
    await flushAsync()
    expect(container.querySelector('[data-testid="task-progress-summary"]')).not.toBeNull()
  })
})

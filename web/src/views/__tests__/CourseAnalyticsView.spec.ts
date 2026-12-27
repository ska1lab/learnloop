import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  fetchCourseAnalyticsKnowledgePointsApi,
  fetchCourseAnalyticsOverviewApi,
  fetchCourseAnalyticsSnapshotsApi,
  fetchCourseAnalyticsStudentDetailApi,
  fetchCourseAnalyticsStudentsApi,
  fetchCourseAnalyticsTasksApi,
} from '@/api/courseAnalytics'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import type {
  AnalyticsDeadline,
  AnalyticsMeta,
  AnalyticsRatio,
  CourseAnalyticsKnowledgeList,
  CourseAnalyticsOverview,
  CourseAnalyticsSnapshotList,
  CourseAnalyticsStudentDetail,
  CourseAnalyticsStudentPage,
  CourseAnalyticsTaskPage,
} from '@/types/courseAnalytics'
import { ApiError } from '@/utils/request'
import CourseAnalyticsView from '@/views/courses/CourseAnalyticsView.vue'

vi.mock('@/api/courseAnalytics', () => ({
  fetchCourseAnalyticsOverviewApi: vi.fn(),
  fetchCourseAnalyticsTasksApi: vi.fn(),
  fetchCourseAnalyticsStudentsApi: vi.fn(),
  fetchCourseAnalyticsStudentDetailApi: vi.fn(),
  fetchCourseAnalyticsKnowledgePointsApi: vi.fn(),
  fetchCourseAnalyticsSnapshotsApi: vi.fn(),
}))

const meta: AnalyticsMeta = {
  source: 'LIVE',
  asOf: '2026-12-28T16:00:00Z',
  metricVersion: 'M2.4-v1',
  snapshotId: null,
}

function emptySnapshots(): CourseAnalyticsSnapshotList {
  return { courseId: '10', defaultSnapshotId: null, items: [] }
}

function ratio(numerator: number, denominator: number, percent: number | null): AnalyticsRatio {
  return { numerator, denominator, percent }
}

function deadline(overrides: Partial<AnalyticsDeadline> = {}): AnalyticsDeadline {
  return {
    denominator: 4,
    onTime: ratio(3, 4, 75),
    overdueCompleted: ratio(0, 4, 0),
    overdueIncomplete: ratio(1, 4, 25),
    dueCompleted: ratio(3, 4, 75),
    overdueStudentCount: 1,
    ...overrides,
  }
}

function makeOverview(overrides: Partial<CourseAnalyticsOverview> = {}): CourseAnalyticsOverview {
  return {
    meta,
    courseId: '10',
    courseName: '数据库原理',
    className: '软件1班',
    courseStatus: 'ONGOING',
    activeStudentCount: 3,
    publishedTaskCount: 2,
    requiredTaskCount: 1,
    optionalTaskCount: 1,
    requiredCompletion: ratio(3, 5, 60),
    deadlines: deadline(),
    statusDistribution: {
      pendingIncomplete: 1,
      onTimeCompleted: 2,
      overdueCompleted: 1,
      overdueIncomplete: 0,
      noDueCompleted: 1,
    },
    lowCompletionTasks: [],
    ...overrides,
  }
}

function makeTaskPage(overrides: Partial<CourseAnalyticsTaskPage> = {}): CourseAnalyticsTaskPage {
  return {
    meta,
    total: 2,
    pageNo: 1,
    pageSize: 20,
    activeStudentCount: 3,
    requiredTaskCount: 1,
    optionalTaskCount: 1,
    items: [
      {
        taskId: '100',
        title: '必做阅读',
        taskType: 'STUDY',
        requirement: 'REQUIRED',
        dueAt: '2026-12-30T15:59:00Z',
        publishedAt: '2026-12-20T01:00:00Z',
        requiredCompletion: ratio(3, 5, 60),
        deadlines: deadline(),
        optionalParticipation: null,
      },
      {
        taskId: '101',
        title: '选做练习',
        taskType: 'PRACTICE',
        requirement: 'OPTIONAL',
        dueAt: null,
        publishedAt: '2026-12-21T01:00:00Z',
        requiredCompletion: null,
        deadlines: null,
        optionalParticipation: ratio(1, 3, 33.3),
      },
    ],
    ...overrides,
  }
}

function makeStudentPage(
  overrides: Partial<CourseAnalyticsStudentPage> = {},
): CourseAnalyticsStudentPage {
  return {
    meta,
    scope: 'CURRENT',
    total: 2,
    pageNo: 1,
    pageSize: 20,
    activeStudentCount: 2,
    items: [
      {
        userId: '201',
        username: 'S2026001',
        realName: '王同学',
        className: '软件1班',
        memberStatus: 'ACTIVE',
        accountStatus: 'ENABLED',
        includedInCurrentStats: true,
        requiredCompletion: ratio(2, 2, 100),
        overdueIncompleteCount: 0,
        optionalAssignedCount: 1,
        optionalCompletedCount: 1,
        historicalAssignedCount: 1,
        recordedTaskCount: null,
        recordedCompletedCount: null,
      },
      {
        userId: '202',
        username: 'S2026002',
        realName: '李同学',
        className: '软件1班',
        memberStatus: 'ACTIVE',
        accountStatus: 'ENABLED',
        includedInCurrentStats: true,
        requiredCompletion: ratio(0, 0, null),
        overdueIncompleteCount: 0,
        optionalAssignedCount: 0,
        optionalCompletedCount: 0,
        historicalAssignedCount: 0,
        recordedTaskCount: null,
        recordedCompletedCount: null,
      },
    ],
    ...overrides,
  }
}

function makeStudentDetail(
  overrides: Partial<CourseAnalyticsStudentDetail> = {},
): CourseAnalyticsStudentDetail {
  return {
    meta,
    userId: '201',
    username: 'S2026001',
    realName: '王同学',
    className: '软件1班',
    memberStatus: 'ACTIVE',
    accountStatus: 'ENABLED',
    includedInCurrentStats: true,
    requiredCompletion: ratio(2, 2, 100),
    deadlines: deadline(),
    optionalAssignedCount: 1,
    optionalCompletedCount: 1,
    historicalAssignedCount: 1,
    pendingRequiredTasks: [
      {
        taskId: '102',
        title: '补充必做',
        taskType: 'REVIEW',
        priority: 'IMPORTANT',
        dueAt: '2026-12-29T15:59:00Z',
        overdue: true,
      },
    ],
    recordedTasks: [],
    ...overrides,
  }
}

function makeKnowledge(
  overrides: Partial<CourseAnalyticsKnowledgeList> = {},
): CourseAnalyticsKnowledgeList {
  return {
    meta,
    courseId: '10',
    activeStudentCount: 2,
    items: [
      {
        pointId: '1',
        parentId: null,
        nodeType: 'CHAPTER',
        name: '第一章',
        fullPath: '第一章',
        depth: 0,
        status: 'ACTIVE',
        requiredTaskCount: 1,
        optionalTaskCount: 1,
        involvedStudentCount: 2,
        requiredCompletion: ratio(1, 2, 50),
      },
      {
        pointId: '2',
        parentId: '1',
        nodeType: 'POINT',
        name: '停用知识点',
        fullPath: '第一章 / 停用知识点',
        depth: 1,
        status: 'ARCHIVED',
        requiredTaskCount: 1,
        optionalTaskCount: 0,
        involvedStudentCount: 2,
        requiredCompletion: ratio(1, 2, 50),
      },
    ],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseAnalyticsView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue(emptySnapshots())
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
  })

  async function mountAnalytics(courseId = '10') {
    const pinia = createPinia()
    setActivePinia(pinia)
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/courses/:courseId/analytics',
          name: ROUTE_NAMES.courseAnalytics,
          component: CourseAnalyticsView,
        },
      ],
    })
    await router.push({ name: ROUTE_NAMES.courseAnalytics, params: { courseId } })
    await router.isReady()
    app = createApp(CourseAnalyticsView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()
    return { router, ctx: useCourseContextStore() }
  }

  it('renders LIVE overview with 3/5=60.0%, meta bar, deadlines, status distribution and zero-denominator empty text', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())

    await mountAnalytics()

    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const metaBar = container.querySelector('[data-testid="analytics-meta-bar"]')
    expect(metaBar?.textContent).toContain('实时统计 LIVE')
    expect(metaBar?.textContent).toContain('2026-12-29 00:00（北京时间）')
    expect(metaBar?.textContent).toContain('M2.4-v1')
    expect(metaBar?.textContent).toContain('非归档冻结快照')

    const requiredCard = container.querySelector('[data-testid="overview-required-completion"]')
    expect(requiredCard?.textContent).toContain('60.0%')
    expect(requiredCard?.textContent).toContain('3 / 5')
    expect(
      container.querySelector('[data-testid="overview-overdue-students"]')?.textContent,
    ).toContain('1')
    expect(container.querySelector('[data-testid="deadline-onTime"]')?.textContent).toContain(
      '75.0%',
    )
    expect(
      container.querySelector('[data-testid="status-dist-pendingIncomplete"]')?.textContent,
    ).toContain('1 人次')
    expect(
      container.querySelector('[data-testid="overview-low-completion-empty"]')?.textContent,
    ).toContain('暂无数据')
    expect(container.textContent).not.toContain('掌握度')
  })

  it('displays 暂无数据 for zero denominator ratios without faking 0% or failure', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({
        requiredCompletion: ratio(0, 0, null),
        deadlines: deadline({
          denominator: 0,
          onTime: ratio(0, 0, null),
          overdueCompleted: ratio(0, 0, null),
          overdueIncomplete: ratio(0, 0, null),
          dueCompleted: ratio(0, 0, null),
          overdueStudentCount: 0,
        }),
      }),
    )
    vi.mocked(fetchCourseAnalyticsTasksApi).mockResolvedValue(
      makeTaskPage({
        items: [
          {
            taskId: '100',
            title: '必做阅读',
            taskType: 'STUDY',
            requirement: 'REQUIRED',
            dueAt: '2026-12-30T15:59:00Z',
            publishedAt: '2026-12-20T01:00:00Z',
            requiredCompletion: ratio(0, 0, null),
            deadlines: deadline({
              denominator: 0,
              onTime: ratio(0, 0, null),
              overdueCompleted: ratio(0, 0, null),
              overdueIncomplete: ratio(0, 0, null),
              dueCompleted: ratio(0, 0, null),
              overdueStudentCount: 0,
            }),
            optionalParticipation: null,
          },
        ],
        total: 1,
        requiredTaskCount: 1,
        optionalTaskCount: 0,
      }),
    )

    await mountAnalytics()

    const requiredCard = container.querySelector('[data-testid="overview-required-completion"]')
    expect(requiredCard?.textContent).toContain('暂无数据')
    expect(requiredCard?.querySelector('[role="progressbar"]')).toBeNull()
    expect(container.querySelector('[data-testid="deadline-onTime"]')?.textContent).toContain(
      '暂无数据',
    )
    expect(container.querySelector('[data-testid="analytics-error"]')).toBeNull()

    const tasksTab = container.querySelector(
      '[data-testid="analytics-tab-tasks"]',
    ) as HTMLButtonElement
    tasksTab.click()
    await flushAsync()

    const taskRow = container.querySelector('[data-testid="analytics-task-row-100"]')
    expect(taskRow?.textContent).toContain('暂无数据')
  })

  it('switches to tasks with filters and distinguishes required deadlines from optional participation', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    vi.mocked(fetchCourseAnalyticsTasksApi).mockResolvedValue(makeTaskPage())

    await mountAnalytics()

    const tasksTab = container.querySelector(
      '[data-testid="analytics-tab-tasks"]',
    ) as HTMLButtonElement
    tasksTab.click()
    await flushAsync()

    expect(fetchCourseAnalyticsTasksApi).toHaveBeenCalledWith(
      '10',
      { pageNo: 1, pageSize: 20, requirement: '', keyword: '' },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const requiredRow = container.querySelector('[data-testid="analytics-task-row-100"]')
    expect(requiredRow?.textContent).toContain('必做阅读')
    expect(requiredRow?.textContent).toContain('60.0%')
    expect(requiredRow?.textContent).toContain('按时完成 3 / 4')
    expect(requiredRow?.textContent).toContain('逾期完成 0 / 4')
    expect(requiredRow?.textContent).toContain('逾期未完成 1 / 4')
    expect(requiredRow?.textContent).toContain('逾期未完成学生（去重）1 人')

    const optionalRow = container.querySelector('[data-testid="analytics-task-row-101"]')
    expect(optionalRow?.textContent).toContain('选做参与率')
    expect(optionalRow?.textContent).toContain('33.3%')
    expect(optionalRow?.textContent).toContain('1 / 3')
    expect(optionalRow?.textContent).toContain('选做不计逾期指标')

    const filter = container.querySelector(
      '[data-testid="analytics-task-requirement-filter"]',
    ) as HTMLSelectElement
    filter.value = 'REQUIRED'
    filter.dispatchEvent(new Event('change'))
    await flushAsync()
    expect(fetchCourseAnalyticsTasksApi).toHaveBeenLastCalledWith(
      '10',
      { pageNo: 1, pageSize: 20, requirement: 'REQUIRED', keyword: '' },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
  })

  it('shows students current and historical scopes separately and opens detail sheet', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(makeStudentPage())
    vi.mocked(fetchCourseAnalyticsStudentDetailApi).mockResolvedValue(makeStudentDetail())

    await mountAnalytics()

    const studentsTab = container.querySelector(
      '[data-testid="analytics-tab-students"]',
    ) as HTMLButtonElement
    studentsTab.click()
    await flushAsync()

    const row201 = container.querySelector('[data-testid="analytics-student-row-201"]')
    expect(row201?.textContent).toContain('王同学')
    expect(row201?.textContent).toContain('100.0%')
    expect(row201?.textContent).toContain('历史补学 1 项')
    const row202 = container.querySelector('[data-testid="analytics-student-row-202"]')
    expect(row202?.textContent).toContain('暂无数据')

    const detailBtn = container.querySelector(
      '[data-testid="analytics-student-detail-201"]',
    ) as HTMLButtonElement
    detailBtn.click()
    await flushAsync()

    expect(fetchCourseAnalyticsStudentDetailApi).toHaveBeenCalledWith(
      '10',
      '201',
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const sheet = document.body.querySelector('[data-testid="analytics-student-detail-sheet"]')
    expect(sheet?.textContent).toContain('计入当前统计')
    expect(sheet?.textContent).toContain('待完成必做任务')
    expect(sheet?.textContent).toContain('补充必做')
    expect(sheet?.textContent).toContain('已逾期')

    const scopeFilter = container.querySelector(
      '[data-testid="analytics-student-scope-filter"]',
    ) as HTMLSelectElement
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({
        scope: 'HISTORICAL',
        total: 1,
        activeStudentCount: 2,
        items: [
          {
            userId: '203',
            username: 'S2025009',
            realName: '赵同学',
            className: '软件1班',
            memberStatus: 'LEFT',
            accountStatus: 'ENABLED',
            includedInCurrentStats: false,
            requiredCompletion: null,
            overdueIncompleteCount: null,
            optionalAssignedCount: null,
            optionalCompletedCount: null,
            historicalAssignedCount: null,
            recordedTaskCount: 2,
            recordedCompletedCount: 1,
          },
        ],
      }),
    )
    scopeFilter.value = 'HISTORICAL'
    scopeFilter.dispatchEvent(new Event('change'))
    await flushAsync()
    expect(fetchCourseAnalyticsStudentsApi).toHaveBeenLastCalledWith(
      '10',
      { pageNo: 1, pageSize: 20, scope: 'HISTORICAL', keyword: '' },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const row203 = container.querySelector('[data-testid="analytics-student-row-203"]')
    expect(row203?.textContent).toContain('未计入当前统计')
    expect(row203?.textContent).toContain('已退出')
    expect(row203?.textContent).toContain('已记录完成 1 / 2 项')
  })

  it('renders historical student detail without counting it into current stats', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({
        scope: 'HISTORICAL',
        total: 1,
        items: [
          {
            userId: '203',
            username: 'S2025009',
            realName: '赵同学',
            className: '软件1班',
            memberStatus: 'REMOVED',
            accountStatus: 'DISABLED',
            includedInCurrentStats: false,
            requiredCompletion: null,
            overdueIncompleteCount: null,
            optionalAssignedCount: null,
            optionalCompletedCount: null,
            historicalAssignedCount: null,
            recordedTaskCount: 1,
            recordedCompletedCount: 1,
          },
        ],
      }),
    )
    vi.mocked(fetchCourseAnalyticsStudentDetailApi).mockResolvedValue(
      makeStudentDetail({
        userId: '203',
        username: 'S2025009',
        realName: '赵同学',
        memberStatus: 'REMOVED',
        accountStatus: 'DISABLED',
        includedInCurrentStats: false,
        requiredCompletion: null,
        deadlines: null,
        optionalAssignedCount: null,
        optionalCompletedCount: null,
        historicalAssignedCount: null,
        pendingRequiredTasks: [],
        recordedTasks: [
          {
            taskId: '100',
            title: '必做阅读',
            taskType: 'STUDY',
            requirement: 'REQUIRED',
            assignmentScope: 'REQUIRED',
            dueAt: '2026-12-30T15:59:00Z',
            completed: true,
            completedAt: '2026-12-29T10:00:00Z',
          },
        ],
      }),
    )

    await mountAnalytics()
    ;(
      container.querySelector('[data-testid="analytics-tab-students"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container.querySelector('[data-testid="analytics-student-detail-203"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    const sheet = document.body.querySelector('[data-testid="analytics-student-detail-sheet"]')
    expect(sheet?.textContent).toContain('未计入当前统计')
    expect(sheet?.textContent).toContain('非当前有效学生')
    expect(sheet?.textContent).toContain('已记录任务事实')
    expect(sheet?.textContent).toContain('必做阅读')
  })

  it('renders knowledge point dedupe progress with archived point marker', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    vi.mocked(fetchCourseAnalyticsKnowledgePointsApi).mockResolvedValue(makeKnowledge())

    await mountAnalytics()
    ;(
      container.querySelector('[data-testid="analytics-tab-knowledge"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(fetchCourseAnalyticsKnowledgePointsApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    expect(
      container.querySelector('[data-testid="analytics-knowledge-row-1"]')?.textContent,
    ).toContain('50.0%')
    expect(
      container.querySelector('[data-testid="analytics-knowledge-archived-2"]')?.textContent,
    ).toContain('已停用')
    expect(
      container.querySelector('[data-testid="analytics-knowledge-row-2"]')?.textContent,
    ).toContain('第一章 / 停用知识点')
    expect(container.textContent).not.toContain('掌握度')
  })

  it('cancels stale responses when switching tabs', async () => {
    let resolveOverview!: (value: CourseAnalyticsOverview) => void
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockReturnValue(
      new Promise<CourseAnalyticsOverview>((resolve) => {
        resolveOverview = resolve
      }),
    )
    vi.mocked(fetchCourseAnalyticsKnowledgePointsApi).mockResolvedValue(makeKnowledge())

    await mountAnalytics()

    ;(
      container.querySelector('[data-testid="analytics-tab-knowledge"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    resolveOverview(makeOverview())
    await flushAsync()

    expect(container.querySelector('[data-testid="analytics-knowledge-table"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="analytics-overview-panel"]')).toBeNull()
  })

  it('shows dedicated archived 200601 state without live values and course-status 200002 state', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 200601,
        httpStatus: 200,
        businessCode: 200601,
        message: '该课程统计批次暂不可用',
      }),
    )

    await mountAnalytics()

    const archived = container.querySelector('[data-testid="analytics-batch-unavailable"]')
    expect(archived?.textContent).toContain('统计批次暂不可用')
    expect(archived?.textContent).toContain('课程暂无可用归档快照或指定批次不存在')
    expect(archived?.textContent).not.toContain('尚未接入')
    expect(container.querySelector('[data-testid="analytics-overview-panel"]')).toBeNull()
    expect(container.querySelector('[data-testid="analytics-meta-bar"]')).toBeNull()

    app?.unmount()
    app = null
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 200002,
        httpStatus: 200,
        businessCode: 200002,
        message: '当前课程状态不允许执行该操作',
      }),
    )
    await mountAnalytics()
    expect(
      container.querySelector('[data-testid="analytics-course-status-alert"]')?.textContent,
    ).toContain('当前课程状态暂无学情统计')
  })

  it('shows retryable 503 service unavailable instead of empty data', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'service_unavailable',
          code: 503,
          httpStatus: 503,
          businessCode: 503,
          message: '服务暂不可用',
        }),
      )
      .mockResolvedValueOnce(makeOverview())

    await mountAnalytics()

    const alert = container.querySelector('[data-testid="analytics-service-unavailable"]')
    expect(alert?.textContent).toContain('503')
    expect(container.querySelector('[data-testid="analytics-overview-panel"]')).toBeNull()
    expect(container.querySelector('[data-testid="overview-low-completion-empty"]')).toBeNull()

    const retry = alert?.querySelector('button') as HTMLButtonElement
    retry.click()
    await flushAsync()
    expect(container.querySelector('[data-testid="analytics-overview-panel"]')).not.toBeNull()
  })

  it('marks course forbidden on 403 response and preserves no live data', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockRejectedValue(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '没有该操作权限',
      }),
    )

    const { ctx } = await mountAnalytics()

    expect(ctx.errorKind).toBe('forbidden')
    expect(ctx.forbiddenMessage).toContain('没有该操作权限')
    expect(container.querySelector('[data-testid="analytics-overview-panel"]')).toBeNull()
  })

  it('loads archived default snapshot, labels baseline truthfully and passes selected batch to detail', async () => {
    const archiveMeta: AnalyticsMeta = {
      source: 'ARCHIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '901',
      archivedAt: '2026-12-28T16:00:00Z',
      capturedAt: '2026-12-28T16:00:00Z',
      sequenceNo: 2,
    }
    const baselineMeta: AnalyticsMeta = {
      source: 'UPGRADE_BASELINE',
      asOf: '2026-12-28T01:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '900',
      archivedAt: '2026-12-27T16:00:00Z',
      capturedAt: '2026-12-28T01:00:00Z',
      sequenceNo: 1,
    }
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue({
      courseId: '10',
      defaultSnapshotId: '901',
      items: [
        {
          id: '901',
          sequenceNo: 2,
          source: 'ARCHIVE',
          archivedAt: '2026-12-28T16:00:00Z',
          capturedAt: '2026-12-28T16:00:00Z',
          actorUserId: '7',
          metricVersion: 'M2.4-v1',
          defaultSnapshot: true,
        },
        {
          id: '900',
          sequenceNo: 1,
          source: 'UPGRADE_BASELINE',
          archivedAt: '2026-12-27T16:00:00Z',
          capturedAt: '2026-12-28T01:00:00Z',
          actorUserId: null,
          metricVersion: 'M2.4-v1',
          defaultSnapshot: false,
        },
      ],
    })
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: archiveMeta }),
    )

    await mountAnalytics()

    expect(fetchCourseAnalyticsSnapshotsApi).toHaveBeenCalledWith('10', expect.any(AbortSignal))
    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ snapshotId: '901', signal: expect.any(AbortSignal) }),
    )
    const metaBar = container.querySelector('[data-testid="analytics-meta-bar"]')
    expect(metaBar?.textContent).toContain('归档快照 ARCHIVE')
    expect(metaBar?.textContent).toContain('批次 #2')
    expect(metaBar?.textContent).toContain('归档统计时点：2026-12-29 00:00（北京时间）')
    expect(metaBar?.textContent).toContain('归档冻结快照')
    expect(metaBar?.textContent).not.toContain('实时计算')
    expect(
      container.querySelector('[data-testid="analytics-header-source"]')?.textContent,
    ).toContain('归档冻结 ARCHIVE')

    const selector = container.querySelector(
      '[data-testid="analytics-snapshot-selector"]',
    ) as HTMLSelectElement
    expect(selector).not.toBeNull()
    expect(selector.value).toBe('901')
    expect(selector.textContent).toContain('批次 #2 · 归档快照 ARCHIVE · 归档于 2026-12-29 00:00')
    expect(selector.textContent).toContain(
      '批次 #1 · 升级时补建 · 采集于 2026-12-28 09:00（北京时间）',
    )

    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: baselineMeta }),
    )
    selector.value = '900'
    selector.dispatchEvent(new Event('change'))
    await flushAsync()

    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenLastCalledWith(
      '10',
      expect.objectContaining({ snapshotId: '900', signal: expect.any(AbortSignal) }),
    )
    const baselineBar = container.querySelector('[data-testid="analytics-meta-bar"]')
    expect(baselineBar?.textContent).toContain('升级时补建 · 采集于 2026-12-28 09:00（北京时间）')
    expect(baselineBar?.textContent).toContain('原课程归档时间：2026-12-28 00:00（北京时间）')
    expect(baselineBar?.textContent).toContain('不代表原始归档时点数据')
    expect(
      container.querySelector('[data-testid="analytics-header-source"]')?.textContent,
    ).toContain('升级时补建')

    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({ meta: baselineMeta }),
    )
    vi.mocked(fetchCourseAnalyticsStudentDetailApi).mockResolvedValue(
      makeStudentDetail({ meta: baselineMeta }),
    )
    ;(
      container.querySelector('[data-testid="analytics-tab-students"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(fetchCourseAnalyticsStudentsApi).toHaveBeenLastCalledWith(
      '10',
      { pageNo: 1, pageSize: 20, scope: 'CURRENT', keyword: '' },
      expect.objectContaining({ snapshotId: '900' }),
    )
    ;(
      container.querySelector('[data-testid="analytics-student-detail-201"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(fetchCourseAnalyticsStudentDetailApi).toHaveBeenLastCalledWith(
      '10',
      '201',
      expect.objectContaining({ snapshotId: '900' }),
    )
    const sheet = document.body.querySelector('[data-testid="analytics-student-detail-sheet"]')
    expect(sheet?.textContent).toContain('升级时补建 · 采集于 2026-12-28 09:00（北京时间）')
  })

  it('defaults restored course to LIVE while keeping archived batches selectable', async () => {
    const archiveMeta: AnalyticsMeta = {
      source: 'ARCHIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '901',
      archivedAt: '2026-12-28T16:00:00Z',
      capturedAt: '2026-12-28T16:00:00Z',
      sequenceNo: 1,
    }
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue({
      courseId: '10',
      defaultSnapshotId: null,
      items: [
        {
          id: '901',
          sequenceNo: 1,
          source: 'ARCHIVE',
          archivedAt: '2026-12-28T16:00:00Z',
          capturedAt: '2026-12-28T16:00:00Z',
          actorUserId: '7',
          metricVersion: 'M2.4-v1',
          defaultSnapshot: false,
        },
      ],
    })
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())

    await mountAnalytics()

    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const selector = container.querySelector(
      '[data-testid="analytics-snapshot-selector"]',
    ) as HTMLSelectElement
    expect(selector.value).toBe('')
    expect(selector.textContent).toContain('实时统计 LIVE（默认）')
    expect(selector.textContent).toContain('批次 #1 · 归档快照 ARCHIVE')
    expect(container.querySelector('[data-testid="analytics-meta-bar"]')?.textContent).toContain(
      '当前为实时计算，非归档冻结快照',
    )

    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: archiveMeta }),
    )
    selector.value = '901'
    selector.dispatchEvent(new Event('change'))
    await flushAsync()

    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenLastCalledWith(
      '10',
      expect.objectContaining({ snapshotId: '901', signal: expect.any(AbortSignal) }),
    )
    expect(container.querySelector('[data-testid="analytics-meta-bar"]')?.textContent).toContain(
      '归档冻结快照：按归档时点课程事实只读展示',
    )
  })
})

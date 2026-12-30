import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  exportCourseAnalyticsApi,
  fetchCourseAnalyticsAttentionApi,
  fetchCourseAnalyticsKnowledgePointsApi,
  fetchCourseAnalyticsOverviewApi,
  fetchCourseAnalyticsSnapshotsApi,
  fetchCourseAnalyticsStudentDetailApi,
  fetchCourseAnalyticsStudentsApi,
  fetchCourseAnalyticsTasksApi,
  fetchCourseAnalyticsTrendApi,
} from '@/api/courseAnalytics'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type {
  AnalyticsDeadline,
  AnalyticsMeta,
  AnalyticsRatio,
  CourseAnalyticsAttention,
  CourseAnalyticsKnowledgeList,
  CourseAnalyticsOverview,
  CourseAnalyticsSnapshotList,
  CourseAnalyticsStudentDetail,
  CourseAnalyticsStudentPage,
  CourseAnalyticsTaskPage,
  CourseAnalyticsTrend,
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
  fetchCourseAnalyticsTrendApi: vi.fn(),
  fetchCourseAnalyticsAttentionApi: vi.fn(),
  exportCourseAnalyticsApi: vi.fn(),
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

function makeTrend(overrides: Partial<CourseAnalyticsTrend> = {}): CourseAnalyticsTrend {
  return {
    meta,
    courseId: '10',
    mode: 'RANGE',
    presetDays: 14,
    from: '2026-12-16',
    to: '2026-12-18',
    totalCompletedCount: 2,
    items: [
      { date: '2026-12-16', completedCount: 0 },
      { date: '2026-12-17', completedCount: 2 },
      { date: '2026-12-18', completedCount: 0 },
    ],
    ...overrides,
  }
}

function makeAttention(
  overrides: Partial<CourseAnalyticsAttention> = {},
): CourseAnalyticsAttention {
  return {
    meta,
    courseId: '10',
    ruleVersion: 'M2.4-attention-v1',
    activeStudentCount: 3,
    items: [
      {
        userId: '201',
        username: 'S2026001',
        realName: '王同学',
        className: '软件1班',
        rules: [
          {
            code: 'OVERDUE_REQUIRED',
            label: '存在逾期未完成必做',
            overdueRequiredCount: 2,
            relatedTasks: [
              {
                taskId: '100',
                title: '必做阅读',
                taskType: 'STUDY',
                priority: 'IMPORTANT',
                dueAt: '2026-12-27T15:59:00Z',
                overdue: true,
                assignedAt: '2026-12-20T01:00:00Z',
                lastViewedAt: '2026-12-25T01:00:00Z',
              },
            ],
          },
          {
            code: 'LOW_DUE_COMPLETION',
            label: '已截止必做完成率偏低',
            dueRequiredDenominator: 5,
            dueCompletedCount: 2,
            dueCompletion: ratio(2, 5, 40),
            relatedTasks: [
              {
                taskId: '101',
                title: '已截止未完成必做',
                taskType: 'PRACTICE',
                priority: 'URGENT',
                dueAt: '2026-12-26T15:59:00Z',
                overdue: true,
                assignedAt: '2026-12-20T01:00:00Z',
                lastViewedAt: null,
              },
            ],
          },
          {
            code: 'LONG_UNVIEWED_REQUIRED',
            label: '长期未查看待完成必做',
            joinedAt: '2026-12-01T00:00:00Z',
            sevenDaysBeforeAsOf: '2026-12-21T16:00:00Z',
            relatedTasks: [
              {
                taskId: '102',
                title: '待完成任务',
                taskType: 'REVIEW',
                priority: 'NORMAL',
                dueAt: null,
                overdue: false,
                assignedAt: '2026-12-10T00:00:00Z',
                lastViewedAt: null,
              },
            ],
          },
        ],
      },
    ],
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
        planProgress: { completedCount: 1, totalCount: 2, percent: 50 },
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
        planProgress: null,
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

function setInputValue(input: HTMLInputElement, value: string) {
  input.value = value
  input.dispatchEvent(new Event('input'))
}

describe('CourseAnalyticsView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue(emptySnapshots())
    vi.mocked(fetchCourseAnalyticsTrendApi).mockResolvedValue(makeTrend())
    vi.mocked(fetchCourseAnalyticsAttentionApi).mockResolvedValue(makeAttention({ items: [] }))
    vi.mocked(exportCourseAnalyticsApi).mockResolvedValue({
      blob: new Blob(['xlsx']),
      fileName: 'course-analytics-10.xlsx',
    })
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
  })

  function unmountApp() {
    if (app) {
      app.unmount()
      app = null
    }
  }

  function stubDownload() {
    const createUrl = vi.fn((_blob: Blob) => 'blob:export')
    const revokeUrl = vi.fn()
    const originalCreate = URL.createObjectURL
    const originalRevoke = URL.revokeObjectURL
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      writable: true,
      value: createUrl,
    })
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      writable: true,
      value: revokeUrl,
    })
    const anchorClick = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    return {
      createUrl,
      revokeUrl,
      anchorClick,
      restore() {
        anchorClick.mockRestore()
        Object.defineProperty(URL, 'createObjectURL', {
          configurable: true,
          writable: true,
          value: originalCreate,
        })
        Object.defineProperty(URL, 'revokeObjectURL', {
          configurable: true,
          writable: true,
          value: originalRevoke,
        })
      },
    }
  }

  async function mountAnalytics(courseId = '10', permissions?: string[]) {
    const pinia = createPinia()
    setActivePinia(pinia)
    if (permissions) {
      useAuthStore().setSession('tok', {
        id: '2',
        username: 'T10002',
        realName: '张老师',
        displayName: '张老师',
        role: 'teacher',
        userType: 'teacher',
        roles: ['teacher'],
        permissions,
      })
    }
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
    expect(
      container.querySelector('[data-testid="analytics-student-plan-progress-201"]')?.textContent,
    ).toContain('1 / 2（50%）')
    const row202 = container.querySelector('[data-testid="analytics-student-row-202"]')
    expect(row202?.textContent).toContain('暂无数据')
    expect(
      container.querySelector('[data-testid="analytics-student-plan-progress-202"]')?.textContent,
    ).toContain('未共享')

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

  it('does not label snapshot plan progress as unshared', async () => {
    const archiveMeta = { ...meta, source: 'ARCHIVE', snapshotId: '77' }
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue({
      courseId: '10',
      defaultSnapshotId: '77',
      items: [
        {
          id: '77',
          sequenceNo: 1,
          source: 'ARCHIVE',
          archivedAt: '2026-12-29T00:00:00Z',
          capturedAt: '2026-12-29T00:00:00Z',
          actorUserId: '2',
          metricVersion: 'M2.4-v1',
          defaultSnapshot: true,
        },
      ],
    })
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: archiveMeta }),
    )
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({
        meta: archiveMeta,
        items: [{ ...makeStudentPage().items[0], planProgress: null }],
        total: 1,
        activeStudentCount: 1,
      }),
    )
    await mountAnalytics()
    ;(
      container.querySelector('[data-testid="analytics-tab-students"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    const row = container.querySelector('[data-testid="analytics-student-row-201"]')
    expect(row?.textContent).not.toContain('未共享')
    expect(row?.querySelector('[data-testid="analytics-student-plan-progress-201"]')).toBeNull()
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
    expect(container.querySelector('[data-testid="analytics-snapshot-selector"]')).toBeNull()
    expect(container.querySelector('[data-testid="analytics-snapshot-error"]')).toBeNull()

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

  it('reports snapshot list failure with retry and does not offer LIVE as fallback', async () => {
    const archiveMeta: AnalyticsMeta = {
      source: 'ARCHIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '901',
      archivedAt: '2026-12-28T16:00:00Z',
      capturedAt: '2026-12-28T16:00:00Z',
      sequenceNo: 1,
    }
    vi.mocked(fetchCourseAnalyticsSnapshotsApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'service_unavailable',
          code: 503,
          httpStatus: 503,
          businessCode: 503,
          message: '服务暂不可用',
        }),
      )
      .mockResolvedValueOnce({
        courseId: '10',
        defaultSnapshotId: '901',
        items: [
          {
            id: '901',
            sequenceNo: 1,
            source: 'ARCHIVE',
            archivedAt: '2026-12-28T16:00:00Z',
            capturedAt: '2026-12-28T16:00:00Z',
            actorUserId: '7',
            metricVersion: 'M2.4-v1',
            defaultSnapshot: true,
          },
        ],
      })
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: archiveMeta, courseStatus: 'ARCHIVED' }),
    )

    await mountAnalytics()

    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    const alert = container.querySelector('[data-testid="analytics-snapshot-error"]')
    expect(alert?.textContent).toContain('批次列表加载失败')
    expect(alert?.textContent).toContain('503')
    expect(container.querySelector('[data-testid="analytics-snapshot-selector"]')).toBeNull()
    expect(container.querySelector('[data-testid="analytics-meta-bar"]')?.textContent).toContain(
      '归档快照 ARCHIVE',
    )

    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
      makeOverview({ meta: archiveMeta, courseStatus: 'ARCHIVED' }),
    )
    ;(alert?.querySelector('button') as HTMLButtonElement).click()
    await flushAsync()

    expect(fetchCourseAnalyticsSnapshotsApi).toHaveBeenCalledTimes(2)
    expect(container.querySelector('[data-testid="analytics-snapshot-error"]')).toBeNull()
    const selector = container.querySelector(
      '[data-testid="analytics-snapshot-selector"]',
    ) as HTMLSelectElement
    expect(selector).not.toBeNull()
    expect(selector.value).toBe('901')
    expect(selector.textContent).not.toContain('实时统计 LIVE')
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

  it('switches trend range and custom dates independently without reloading overview stats', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    vi.mocked(fetchCourseAnalyticsTrendApi)
      .mockResolvedValueOnce(makeTrend())
      .mockResolvedValueOnce(
        makeTrend({
          presetDays: 7,
          from: '2026-12-23',
          to: '2026-12-29',
          totalCompletedCount: 5,
          items: [
            { date: '2026-12-23', completedCount: 0 },
            { date: '2026-12-29', completedCount: 5 },
          ],
        }),
      )

    await mountAnalytics()

    expect(fetchCourseAnalyticsTrendApi).toHaveBeenNthCalledWith(
      1,
      '10',
      { range: 14 },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledTimes(1)
    expect(
      container.querySelector('[data-testid="analytics-trend-summary"]')?.textContent,
    ).toContain('2026-12-16 至 2026-12-18')

    ;(
      container.querySelector('[data-testid="analytics-trend-range-7"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(fetchCourseAnalyticsTrendApi).toHaveBeenNthCalledWith(
      2,
      '10',
      { range: 7 },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledTimes(1)
    expect(fetchCourseAnalyticsTasksApi).not.toHaveBeenCalled()
    expect(fetchCourseAnalyticsStudentsApi).not.toHaveBeenCalled()
    expect(fetchCourseAnalyticsKnowledgePointsApi).not.toHaveBeenCalled()
    expect(
      container.querySelector('[data-testid="analytics-trend-summary"]')?.textContent,
    ).toContain('2026-12-23 至 2026-12-29')
    expect(
      container.querySelector('[data-testid="analytics-trend-day-2026-12-23"]')?.textContent,
    ).toContain('0')

    ;(
      container.querySelector('[data-testid="analytics-trend-range-custom"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    const apply = container.querySelector(
      '[data-testid="analytics-trend-apply"]',
    ) as HTMLButtonElement
    apply.click()
    await flushAsync()
    expect(
      container.querySelector('[data-testid="analytics-trend-custom-error"]')?.textContent,
    ).toContain('请选择完整的自定义起止日期')
    expect(fetchCourseAnalyticsTrendApi).toHaveBeenCalledTimes(2)

    const fromInput = container.querySelector(
      '[data-testid="analytics-trend-from"]',
    ) as HTMLInputElement
    const toInput = container.querySelector(
      '[data-testid="analytics-trend-to"]',
    ) as HTMLInputElement
    setInputValue(fromInput, '2026-12-30')
    setInputValue(toInput, '2026-12-29')
    apply.click()
    await flushAsync()
    expect(
      container.querySelector('[data-testid="analytics-trend-custom-error"]')?.textContent,
    ).toContain('起始日期不能晚于结束日期')
    expect(fetchCourseAnalyticsTrendApi).toHaveBeenCalledTimes(2)

    setInputValue(fromInput, '2024-01-01')
    setInputValue(toInput, '2025-12-31')
    apply.click()
    await flushAsync()
    expect(
      container.querySelector('[data-testid="analytics-trend-custom-error"]')?.textContent,
    ).toContain('自定义日期范围最多 366 天')
    expect(fetchCourseAnalyticsTrendApi).toHaveBeenCalledTimes(2)

    vi.mocked(fetchCourseAnalyticsTrendApi).mockResolvedValueOnce(
      makeTrend({
        mode: 'CUSTOM',
        presetDays: null,
        from: '2026-12-24',
        to: '2026-12-29',
        totalCompletedCount: 4,
        items: [{ date: '2026-12-24', completedCount: 4 }],
      }),
    )
    setInputValue(fromInput, '2026-12-24')
    setInputValue(toInput, '2026-12-29')
    apply.click()
    await flushAsync()

    expect(fetchCourseAnalyticsTrendApi).toHaveBeenNthCalledWith(
      3,
      '10',
      { from: '2026-12-24', to: '2026-12-29' },
      expect.objectContaining({ snapshotId: null, signal: expect.any(AbortSignal) }),
    )
    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledTimes(1)
    expect(
      container.querySelector('[data-testid="analytics-trend-panel"] [data-trend-mode="CUSTOM"]'),
    ).not.toBeNull()
  })

  it('aborts and discards stale trend responses when range changes quickly', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
    let resolve14!: (value: CourseAnalyticsTrend) => void
    let resolve7!: (value: CourseAnalyticsTrend) => void
    vi.mocked(fetchCourseAnalyticsTrendApi)
      .mockImplementationOnce(
        () =>
          new Promise<CourseAnalyticsTrend>((resolve) => {
            resolve14 = resolve
          }),
      )
      .mockImplementationOnce(
        () =>
          new Promise<CourseAnalyticsTrend>((resolve) => {
            resolve7 = resolve
          }),
      )

    await mountAnalytics()

    ;(
      container.querySelector('[data-testid="analytics-trend-range-7"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(vi.mocked(fetchCourseAnalyticsTrendApi).mock.calls[0]?.[2]?.signal?.aborted).toBe(true)

    resolve7(
      makeTrend({
        presetDays: 7,
        from: '2026-12-23',
        to: '2026-12-29',
        totalCompletedCount: 7,
        items: [{ date: '2026-12-23', completedCount: 7 }],
      }),
    )
    await flushAsync()
    resolve14(
      makeTrend({
        presetDays: 14,
        from: '2026-12-16',
        to: '2026-12-29',
        totalCompletedCount: 99,
        items: [{ date: '2026-12-16', completedCount: 99 }],
      }),
    )
    await flushAsync()

    const summary = container.querySelector('[data-testid="analytics-trend-summary"]')?.textContent
    expect(summary).toContain('2026-12-23 至 2026-12-29')
    expect(summary).toContain('7')
    expect(summary).not.toContain('99')
  })

  it('loads attention clues only on demand and binds them to the selected snapshot', async () => {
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
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({ meta: archiveMeta }),
    )
    vi.mocked(fetchCourseAnalyticsAttentionApi).mockResolvedValue(
      makeAttention({ meta: archiveMeta }),
    )

    await mountAnalytics()

    expect(fetchCourseAnalyticsTrendApi).toHaveBeenCalledWith(
      '10',
      { range: 14 },
      expect.objectContaining({ snapshotId: '901' }),
    )
    ;(
      container.querySelector('[data-testid="analytics-tab-students"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(fetchCourseAnalyticsAttentionApi).not.toHaveBeenCalled()

    ;(
      container.querySelector(
        '[data-testid="analytics-students-mode-attention"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(fetchCourseAnalyticsAttentionApi).toHaveBeenLastCalledWith(
      '10',
      expect.objectContaining({ snapshotId: '901', signal: expect.any(AbortSignal) }),
    )
    const panel = container.querySelector('[data-testid="analytics-attention-panel"]')
    expect(panel?.textContent).toContain('王同学')
    expect(panel?.textContent).toContain('存在逾期未完成必做')
    expect(panel?.textContent).toContain('已截止必做完成率偏低')
    expect(panel?.textContent).toContain('2/5')
    expect(panel?.textContent).toContain('40.0%')
    expect(panel?.textContent).toContain('长期未查看待完成必做')
    expect(panel?.textContent).toContain('必做阅读')
    expect(panel?.textContent).toContain('未查看')
    expect(panel?.textContent).toContain('逾期未完成')
    expect(panel?.textContent).not.toContain('风险')
    expect(panel?.textContent).not.toContain('掌握度')
    expect(container.querySelector('[data-testid="analytics-students-table"]')).toBeNull()

    ;(
      container.querySelector('[data-testid="analytics-students-mode-list"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="analytics-students-table"]')).not.toBeNull()

    ;(
      container.querySelector(
        '[data-testid="analytics-students-mode-attention"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    vi.mocked(fetchCourseAnalyticsStudentsApi).mockResolvedValue(
      makeStudentPage({ meta: baselineMeta }),
    )
    vi.mocked(fetchCourseAnalyticsAttentionApi).mockResolvedValue(
      makeAttention({ meta: baselineMeta }),
    )
    const selector = container.querySelector(
      '[data-testid="analytics-snapshot-selector"]',
    ) as HTMLSelectElement
    selector.value = '900'
    selector.dispatchEvent(new Event('change'))
    await flushAsync()

    expect(fetchCourseAnalyticsStudentsApi).toHaveBeenLastCalledWith(
      '10',
      { pageNo: 1, pageSize: 20, scope: 'CURRENT', keyword: '' },
      expect.objectContaining({ snapshotId: '900' }),
    )
    expect(fetchCourseAnalyticsAttentionApi).toHaveBeenLastCalledWith(
      '10',
      expect.objectContaining({ snapshotId: '900', signal: expect.any(AbortSignal) }),
    )
    expect(container.querySelector('[data-testid="analytics-attention-panel"]')).not.toBeNull()
  })

  it('shows export entry only when both query and export permissions exist', async () => {
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())

    await mountAnalytics('10', ['course:analytics:query'])
    expect(container.querySelector('[data-testid="analytics-export-open"]')).toBeNull()
    unmountApp()

    await mountAnalytics('10', ['course:analytics:export'])
    expect(container.querySelector('[data-testid="analytics-export-open"]')).toBeNull()
    unmountApp()

    await mountAnalytics('10', ['course:analytics:query', 'course:analytics:export'])
    expect(container.querySelector('[data-testid="analytics-export-open"]')).not.toBeNull()
  })

  it('requires second confirmation before export and downloads the file only after success', async () => {
    const download = stubDownload()
    try {
      vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
      vi.mocked(exportCourseAnalyticsApi).mockResolvedValue({
        blob: new Blob(['xlsx']),
        fileName: '',
      })

      await mountAnalytics('10', ['course:analytics:query', 'course:analytics:export'])

      const openButton = container.querySelector(
        '[data-testid="analytics-export-open"]',
      ) as HTMLButtonElement
      openButton.click()
      await flushAsync()

      const dialog = container.querySelector('[data-testid="analytics-export-dialog"]')
      expect(dialog).not.toBeNull()
      expect(dialog?.textContent).toContain('数据库原理')
      expect(dialog?.textContent).toContain('软件1班')
      expect(dialog?.textContent).toContain('实时统计 LIVE')
      expect(dialog?.textContent).toContain('课程概览')
      expect(dialog?.textContent).toContain('学生学习进度')
      expect(dialog?.textContent).toContain('教学任务分析')
      expect(dialog?.textContent).toContain('知识点分析')
      expect(dialog?.textContent).toContain(
        '含学生学号姓名和任务执行统计，不含笔记、错题、问答或完整行为日志',
      )
      expect(exportCourseAnalyticsApi).not.toHaveBeenCalled()
      expect(download.createUrl).not.toHaveBeenCalled()
      expect(download.anchorClick).not.toHaveBeenCalled()

      ;(
        container.querySelector('[data-testid="analytics-export-cancel"]') as HTMLButtonElement
      ).click()
      await flushAsync()
      expect(container.querySelector('[data-testid="analytics-export-dialog"]')).toBeNull()
      expect(exportCourseAnalyticsApi).not.toHaveBeenCalled()

      openButton.click()
      await flushAsync()
      ;(
        container.querySelector('[data-testid="analytics-export-confirm"]') as HTMLButtonElement
      ).click()
      await flushAsync()

      expect(exportCourseAnalyticsApi).toHaveBeenCalledTimes(1)
      expect(exportCourseAnalyticsApi).toHaveBeenCalledWith('10', null, expect.any(AbortSignal))
      expect(download.createUrl).toHaveBeenCalledTimes(1)
      expect(download.revokeUrl).toHaveBeenCalledTimes(1)
      expect(download.anchorClick).toHaveBeenCalledTimes(1)
      const anchor = download.anchorClick.mock.instances[0] as unknown as HTMLAnchorElement
      expect(anchor.download).toBe('course-analytics-10-live.xlsx')
      expect(anchor.getAttribute('href')).toBe('blob:export')
      expect(container.querySelector('[data-testid="analytics-export-dialog"]')).toBeNull()
    } finally {
      download.restore()
    }
  })

  it('shows export failures without download, stays open for retry and prevents duplicate submits', async () => {
    const download = stubDownload()
    try {
      vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())
      let resolveExport!: (value: { blob: Blob; fileName: string | null }) => void
      vi.mocked(exportCourseAnalyticsApi)
        .mockRejectedValueOnce(
          new ApiError({
            kind: 'service_unavailable',
            code: 503,
            httpStatus: 503,
            businessCode: 503,
            message: '导出审计写入失败，未导出文件',
          }),
        )
        .mockRejectedValueOnce(
          new ApiError({
            kind: 'forbidden',
            code: 403,
            httpStatus: 403,
            businessCode: 403,
            message: '没有该操作权限',
          }),
        )
        .mockImplementationOnce(
          () =>
            new Promise((resolve) => {
              resolveExport = resolve
            }),
        )

      const { ctx } = await mountAnalytics('10', [
        'course:analytics:query',
        'course:analytics:export',
      ])
      ;(
        container.querySelector('[data-testid="analytics-export-open"]') as HTMLButtonElement
      ).click()
      await flushAsync()

      const confirmButton = () =>
        container.querySelector('[data-testid="analytics-export-confirm"]') as HTMLButtonElement

      confirmButton().click()
      await flushAsync()
      expect(
        container.querySelector('[data-testid="analytics-export-error"]')?.textContent,
      ).toContain('导出审计写入失败，未导出文件')
      expect(container.querySelector('[data-testid="analytics-export-dialog"]')).not.toBeNull()
      expect(download.createUrl).not.toHaveBeenCalled()
      expect(download.anchorClick).not.toHaveBeenCalled()

      confirmButton().click()
      await flushAsync()
      expect(
        container.querySelector('[data-testid="analytics-export-error"]')?.textContent,
      ).toContain('没有该操作权限')
      expect(ctx.errorKind).toBe('forbidden')
      expect(container.querySelector('[data-testid="analytics-export-dialog"]')).not.toBeNull()
      expect(download.createUrl).not.toHaveBeenCalled()

      confirmButton().click()
      confirmButton().click()
      await flushAsync()
      expect(exportCourseAnalyticsApi).toHaveBeenCalledTimes(3)
      expect(confirmButton().disabled).toBe(true)
      resolveExport({
        blob: new Blob(['xlsx']),
        fileName: 'course-analytics-10.xlsx',
      })
      await flushAsync()
      expect(download.createUrl).toHaveBeenCalledTimes(1)
      expect(download.anchorClick).toHaveBeenCalledTimes(1)
      expect(container.querySelector('[data-testid="analytics-export-dialog"]')).toBeNull()
    } finally {
      download.restore()
    }
  })

  it('exports the selected archived or baseline snapshot shown in the confirmation dialog', async () => {
    const download = stubDownload()
    try {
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

      await mountAnalytics('10', ['course:analytics:query', 'course:analytics:export'])
      ;(
        container.querySelector('[data-testid="analytics-export-open"]') as HTMLButtonElement
      ).click()
      await flushAsync()

      const archiveDialog = container.querySelector('[data-testid="analytics-export-dialog"]')
      expect(archiveDialog?.textContent).toContain('归档冻结快照 ARCHIVE')
      expect(archiveDialog?.textContent).toContain('批次 #2')
      expect(archiveDialog?.textContent).toContain('归档于 2026-12-29 00:00（北京时间）')
      ;(
        container.querySelector('[data-testid="analytics-export-confirm"]') as HTMLButtonElement
      ).click()
      await flushAsync()
      expect(exportCourseAnalyticsApi).toHaveBeenLastCalledWith(
        '10',
        '901',
        expect.any(AbortSignal),
      )
      expect(download.anchorClick).toHaveBeenCalledTimes(1)

      vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(
        makeOverview({ meta: baselineMeta }),
      )
      const selector = container.querySelector(
        '[data-testid="analytics-snapshot-selector"]',
      ) as HTMLSelectElement
      selector.value = '900'
      selector.dispatchEvent(new Event('change'))
      await flushAsync()
      ;(
        container.querySelector('[data-testid="analytics-export-open"]') as HTMLButtonElement
      ).click()
      await flushAsync()

      const baselineDialog = container.querySelector('[data-testid="analytics-export-dialog"]')
      expect(baselineDialog?.textContent).toContain('升级时补建基线')
      expect(baselineDialog?.textContent).toContain('批次 #1')
      expect(baselineDialog?.textContent).toContain('采集于 2026-12-28 09:00（北京时间）')
      ;(
        container.querySelector('[data-testid="analytics-export-confirm"]') as HTMLButtonElement
      ).click()
      await flushAsync()
      expect(exportCourseAnalyticsApi).toHaveBeenLastCalledWith(
        '10',
        '900',
        expect.any(AbortSignal),
      )
      expect(download.anchorClick).toHaveBeenCalledTimes(2)
    } finally {
      download.restore()
    }
  })

  it('initializes active tab from whitelisted route query tab and falls back to overview on invalid value', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('token', {
      id: '1',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:query', 'course:analytics:query'],
    })
    const courseContext = useCourseContextStore()
    courseContext.currentCourse = {
      id: '10',
      courseNo: 'C10',
      name: '数据结构',
      className: '计科1班',
      academicYear: 2026,
      term: 'FIRST',
      coverKey: 'preset-emerald',
      startDate: null,
      endDate: null,
      owner: { userId: '1', realName: '张老师', username: 'T10001' },
      status: 'ONGOING',
      version: 1,
      myCourseRole: 'OWNER',
      studentCount: 10,
      teacherCount: 1,
      dateReminder: null,
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
      updateTime: '2026-12-28T00:00:00Z',
      description: null,
      objective: null,
      openedAt: null,
      archivedAt: null,
      createTime: '2026-12-01T00:00:00Z',
      lifecycleHistory: [],
    }
    vi.mocked(fetchCourseAnalyticsSnapshotsApi).mockResolvedValue(emptySnapshots())
    vi.mocked(fetchCourseAnalyticsOverviewApi).mockResolvedValue(makeOverview())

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
    await router.push('/courses/10/analytics?tab=summary')
    await router.isReady()
    app = createApp(CourseAnalyticsView)
    app.use(pinia)
    app.use(router)
    app.mount(container)
    await flushAsync()

    const summaryTab = container.querySelector(
      '[data-testid="analytics-tab-summary"]',
    ) as HTMLButtonElement | null
    expect(summaryTab?.getAttribute('aria-selected')).toBe('true')
    expect(fetchCourseAnalyticsOverviewApi).not.toHaveBeenCalled()

    vi.mocked(fetchCourseAnalyticsTasksApi).mockResolvedValue(makeTaskPage())
    await router.push('/courses/10/analytics?tab=tasks')
    await flushAsync()
    const tasksTab = container.querySelector(
      '[data-testid="analytics-tab-tasks"]',
    ) as HTMLButtonElement | null
    expect(tasksTab?.getAttribute('aria-selected')).toBe('true')
    expect(fetchCourseAnalyticsTasksApi).toHaveBeenCalledWith(
      '10',
      expect.objectContaining({ pageNo: 1 }),
      expect.objectContaining({ snapshotId: null }),
    )

    await router.push('/courses/20/analytics?tab=invalid')
    await flushAsync()
    const overviewTab = container.querySelector(
      '[data-testid="analytics-tab-overview"]',
    ) as HTMLButtonElement | null
    expect(overviewTab?.getAttribute('aria-selected')).toBe('true')
    expect(fetchCourseAnalyticsOverviewApi).toHaveBeenCalledWith(
      '20',
      expect.objectContaining({ snapshotId: null }),
    )
  })
})

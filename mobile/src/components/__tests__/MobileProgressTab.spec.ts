// @vitest-environment node
import type { MobileCourseAnalytics, MobileCourseAnalyticsTrend } from '@/api/courseAnalytics'
import { createSSRApp, effectScope, nextTick, ssrContextKey, unref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as analyticsApi from '@/api/courseAnalytics'
import MobileProgressTab from '@/components/MobileProgressTab.vue'
import { createHttpError } from '@/http/tools/enum'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'

vi.mock('@/api/courseAnalytics', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courseAnalytics')>()
  return {
    ...actual,
    fetchMobileCourseAnalyticsApi: vi.fn(),
    fetchMobileCourseAnalyticsTrendApi: vi.fn(),
  }
})

const mockedFetch = vi.mocked(analyticsApi.fetchMobileCourseAnalyticsApi)
const mockedTrendFetch = vi.mocked(analyticsApi.fetchMobileCourseAnalyticsTrendApi)

function makeAnalytics(overrides: Partial<MobileCourseAnalytics> = {}): MobileCourseAnalytics {
  return {
    meta: {
      source: 'LIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: null,
    },
    courseId: '101',
    courseStatus: 'ONGOING',
    requiredCompletion: { numerator: 3, denominator: 5, percent: 60 },
    requiredCompletedCount: 3,
    requiredIncompleteCount: 2,
    deadlines: {
      denominator: 4,
      onTime: { numerator: 3, denominator: 4, percent: 75 },
      overdueCompleted: { numerator: 0, denominator: 4, percent: 0 },
      overdueIncomplete: { numerator: 1, denominator: 4, percent: 25 },
      dueCompleted: { numerator: 3, denominator: 4, percent: 75 },
    },
    optionalAssignedCount: 1,
    optionalCompletedCount: 1,
    historicalAssignedCount: 2,
    historicalCompletedCount: 1,
    upcomingDeadlines: [
      {
        taskId: '9',
        title: '索引练习',
        taskType: 'PRACTICE',
        priority: 'IMPORTANT',
        dueAt: '2026-12-30T15:59:00Z',
      },
    ],
    knowledgePoints: [
      {
        pointId: '11',
        name: 'B+树索引',
        fullPath: '第一章 / B+树索引',
        pointStatus: 'ACTIVE',
        completedCount: 1,
        totalCount: 2,
        percent: 50,
      },
    ],
    ...overrides,
  }
}

function makeTrend(overrides: Partial<MobileCourseAnalyticsTrend> = {}): MobileCourseAnalyticsTrend {
  return {
    meta: {
      source: 'LIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: null,
    },
    courseId: '101',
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

function createEmitSpy() {
  return vi.fn()
}

function setupComponent(courseId = '101', emit = createEmitSpy()) {
  const scope = effectScope()
  const app = createSSRApp(MobileProgressTab)
  app.provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (MobileProgressTab as any).setup(
    { courseId },
    { attrs: {}, slots: {}, emit, expose: vi.fn() },
  )))
  return { page, scope, emit }
}

async function renderWithStore(pinia: ReturnType<typeof createPinia>, props: Record<string, unknown> = { courseId: '101' }) {
  const app = createSSRApp(MobileProgressTab, props)
  app.use(pinia)
  return renderToString(app)
}

describe('mobileProgressTab', () => {
  let scope: ReturnType<typeof effectScope> | null = null

  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  afterEach(() => {
    scope?.stop()
    scope = null
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('loads and renders only personal task progress without mastery wording, classmates or rankings', async () => {
    mockedFetch.mockResolvedValueOnce(makeAnalytics())
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadAnalytics('101')

    const html = await renderWithStore(pinia)

    expect(mockedFetch).toHaveBeenCalledWith('101')
    expect(html).toContain('仅本人任务执行进度，不代表知识掌握程度，不含同学数据或排名')
    expect(html).toContain('实时统计 LIVE')
    expect(html).toContain('口径版本：M2.4-v1')
    expect(html).toContain('当前为实时计算，非归档冻结快照')
    expect(html).toContain('60.0%')
    expect(html).toContain('3 / 5')
    expect(html).toContain('已完成 3 项')
    expect(html).toContain('未完成 2 项')
    expect(html).toContain('75.0%')
    expect(html).toContain('25.0%')
    expect(html).toContain('选做任务（单列）')
    expect(html).toContain('已完成 1 / 已分配 1 项')
    expect(html).toContain('历史补学（单列）')
    expect(html).toContain('已完成 1 / 已分配 2 项')
    expect(html).toContain('索引练习')
    expect(html).toContain('2026-12-30 23:59')
    expect(html).toContain('B+树索引')
    expect(html).toContain('1 / 2 项')
    expect(html).toContain('不代表知识掌握程度')
    expect(html).not.toContain('掌握度')
    expect(html).not.toContain('排名第')
    expect(html).not.toContain('同学姓名')
    expect(html).not.toContain('overdueStudentCount')
  })

  it('renders 暂无数据 for zero denominator instead of 0% or blank', async () => {
    mockedFetch.mockResolvedValueOnce(makeAnalytics({
      requiredCompletion: { numerator: 0, denominator: 0, percent: null },
      requiredCompletedCount: 0,
      requiredIncompleteCount: 0,
      deadlines: {
        denominator: 0,
        onTime: { numerator: 0, denominator: 0, percent: null },
        overdueCompleted: { numerator: 0, denominator: 0, percent: null },
        overdueIncomplete: { numerator: 0, denominator: 0, percent: null },
        dueCompleted: { numerator: 0, denominator: 0, percent: null },
      },
      upcomingDeadlines: [],
      knowledgePoints: [],
    }))
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadAnalytics('101')

    const html = await renderWithStore(pinia)

    expect(html).toContain('暂无数据')
    expect(html).toContain('暂无即将截止的未完成必做任务')
    expect(html).toContain('暂无关联知识点的必做任务记录')
    expect(html).not.toContain('0.0%')
    expect(html).not.toContain('NaN')
  })

  it('renders dedicated batch-unavailable state with no live values or placeholder', async () => {
    mockedFetch.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 200601,
      message: '该课程统计批次暂不可用',
    }))
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadAnalytics('101')

    const html = await renderWithStore(pinia)

    expect(html).toContain('统计批次暂不可用')
    expect(html).toContain('不包含本人记录')
    expect(html).not.toContain('归档学情快照尚未接入')
    expect(html).not.toContain('60.0%')
    expect(html).not.toContain('实时统计 LIVE')
  })

  it('renders archived own snapshot and upgrade baseline labels without live wording', async () => {
    mockedFetch.mockResolvedValueOnce(makeAnalytics({
      meta: {
        source: 'UPGRADE_BASELINE',
        asOf: '2026-12-28T01:00:00Z',
        metricVersion: 'M2.4-v1',
        snapshotId: '900',
        archivedAt: '2026-12-27T16:00:00Z',
        capturedAt: '2026-12-28T01:00:00Z',
        sequenceNo: 1,
      },
      courseStatus: 'ARCHIVED',
    }))
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadAnalytics('101')

    const baselineHtml = await renderWithStore(pinia)

    expect(baselineHtml).toContain('升级时补建 · 采集于 2026-12-28 09:00（北京时间）')
    expect(baselineHtml).toContain('批次 #1')
    expect(baselineHtml).toContain('原课程归档时间：2026-12-28 00:00（北京时间）')
    expect(baselineHtml).toContain('不代表原始归档时点数据')
    expect(baselineHtml).toContain('60.0%')
    expect(baselineHtml).not.toContain('当前为实时计算，非归档冻结快照')
    expect(baselineHtml).not.toContain('归档学情快照尚未接入')

    mockedFetch.mockResolvedValueOnce(makeAnalytics({
      meta: {
        source: 'ARCHIVE',
        asOf: '2026-12-28T16:00:00Z',
        metricVersion: 'M2.4-v1',
        snapshotId: '901',
        archivedAt: '2026-12-28T16:00:00Z',
        capturedAt: '2026-12-28T16:00:00Z',
        sequenceNo: 2,
      },
      courseStatus: 'ARCHIVED',
    }))
    const archivePinia = createPinia()
    setActivePinia(archivePinia)
    const archiveStore = useMobileAnalyticsStore()
    await archiveStore.loadAnalytics('101')

    const archiveHtml = await renderWithStore(archivePinia)

    expect(archiveHtml).toContain('归档快照 ARCHIVE')
    expect(archiveHtml).toContain('归档统计时点：2026-12-29 00:00（北京时间）')
    expect(archiveHtml).toContain('归档冻结快照：按归档时点课程事实只读展示')
    expect(archiveHtml).not.toContain('当前为实时计算，非归档冻结快照')
  })

  it('emits forbidden on 403, clears course cache and refreshes on visibility restore', async () => {
    const emit = createEmitSpy()
    const { page, scope: localScope } = setupComponent('101', emit)
    scope = localScope

    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权限访问' }))
    await (page.load as () => Promise<void>)()
    await vi.waitFor(() => expect(emit).toHaveBeenCalledWith('forbidden', '无权限访问'))
    const store = useMobileAnalyticsStore()
    expect(store.errorType).toBe('forbidden')
    expect(store.getAnalytics('101')).toBeNull()

    mockedFetch.mockResolvedValueOnce(makeAnalytics())
    const doc = Object.assign(new EventTarget(), { visibilityState: 'hidden' })
    vi.stubGlobal('document', doc)
    ;(page.handleVisibilityChange as () => void)()
    doc.visibilityState = 'visible'
    ;(page.handleVisibilityChange as () => void)()
    await vi.waitFor(() => expect(mockedFetch).toHaveBeenCalledTimes(2))
    await nextTick()
    expect(unref(page.errorType)).toBeNull()
    expect(unref(page.analytics)?.courseId).toBe('101')
  })

  it('renders personal trend and range changes keep overview metrics without reloading overview', async () => {
    mockedFetch.mockResolvedValueOnce(makeAnalytics())
    mockedTrendFetch.mockResolvedValueOnce(makeTrend())
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadAnalytics('101')
    await store.loadTrend('101', { range: 14 })

    const html = await renderWithStore(pinia)
    expect(html).toContain('本人完成趋势（北京时间自然日）')
    expect(html).toContain('2026-12-16 至 2026-12-18（北京时间）')
    expect(html).toContain('12-16：0')
    expect(html).toContain('60.0%')
    expect(html).toContain('3 / 5')
    expect(html).not.toContain('待关注')

    mockedTrendFetch.mockResolvedValueOnce(makeTrend({
      presetDays: 7,
      from: '2026-12-23',
      to: '2026-12-29',
      totalCompletedCount: 5,
      items: [
        { date: '2026-12-23', completedCount: 0 },
        { date: '2026-12-29', completedCount: 5 },
      ],
    }))
    await store.loadTrend('101', { range: 7 })
    expect(mockedFetch).toHaveBeenCalledTimes(1)

    expect(store.getTrend('101', { range: 14 })?.presetDays).toBe(14)
    expect(store.getTrend('101', { range: 7 })?.presetDays).toBe(7)
    expect(store.getTrend('101', { range: 7 })?.totalCompletedCount).toBe(5)

    const rerenderedHtml = await renderWithStore(pinia)
    expect(rerenderedHtml).toContain('2026-12-16 至 2026-12-18（北京时间）')
    expect(rerenderedHtml).toContain('60.0%')
    expect(rerenderedHtml).toContain('3 / 5')
    expect(rerenderedHtml).toContain('B+树索引')
  })

  it('supports retry after 503 and navigates upcoming deadline tasks to task detail', async () => {
    const emit = createEmitSpy()
    const { page, scope: localScope } = setupComponent('101', emit)
    scope = localScope

    mockedFetch
      .mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '服务暂不可用' }))
      .mockResolvedValueOnce(makeAnalytics())
    await (page.load as () => Promise<void>)()
    expect(unref(page.errorType)).toBe('service_unavailable')
    expect(unref(page.analytics)).toBeNull()

    await (page.retry as () => Promise<void>)()
    await vi.waitFor(() => expect(unref(page.analytics)?.courseId).toBe('101'))
    expect(unref(page.errorType)).toBeNull()
    expect(unref(page.deadlineItems)).toHaveLength(4)

    const navigateTo = vi.fn()
    vi.stubGlobal('uni', { navigateTo })
    ;(page.openTask as (taskId: string) => void)('9')
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/task-detail?courseId=101&taskId=9',
    })
  })
})

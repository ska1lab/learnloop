// @vitest-environment node
import type { MobileCourseAnalytics, MobileCourseAnalyticsTrend } from '@/api/courseAnalytics'
import { createSSRApp, effectScope, nextTick, ssrContextKey, unref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as analyticsApi from '@/api/courseAnalytics'
import MobileAnalyticsTrendPanel from '@/components/MobileAnalyticsTrendPanel.vue'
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

const mockedTrendFetch = vi.mocked(analyticsApi.fetchMobileCourseAnalyticsTrendApi)
const mockedOverviewFetch = vi.mocked(analyticsApi.fetchMobileCourseAnalyticsApi)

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

function setupPanel(courseId = '101') {
  const emit = vi.fn()
  const scope = effectScope()
  const app = createSSRApp(MobileAnalyticsTrendPanel)
  app.provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (MobileAnalyticsTrendPanel as any).setup(
    { courseId },
    { attrs: {}, slots: {}, emit, expose: vi.fn() },
  )))
  return { page, scope, emit }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1)
    await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('mobileAnalyticsTrendPanel', () => {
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

  it('loads default 14-day trend and switches range without touching overview analytics', async () => {
    mockedTrendFetch
      .mockResolvedValueOnce(makeTrend())
      .mockResolvedValueOnce(makeTrend({
        presetDays: 7,
        from: '2026-12-23',
        to: '2026-12-29',
        totalCompletedCount: 5,
        items: [
          { date: '2026-12-23', completedCount: 0 },
          { date: '2026-12-29', completedCount: 5 },
        ],
      }))
    const { page, scope: localScope } = setupPanel('101')
    scope = localScope

    await (page.loadTrend as () => Promise<void>)()
    expect(mockedTrendFetch).toHaveBeenNthCalledWith(1, '101', { range: 14 })
    expect(unref(page.trend)?.presetDays).toBe(14)

    ;(page.selectRange as (value: string) => void)('7')
    await flushAsync()
    expect(mockedTrendFetch).toHaveBeenNthCalledWith(2, '101', { range: 7 })
    expect(unref(page.rangeSelection)).toBe('7')
    expect(unref(page.trend)?.presetDays).toBe(7)
    expect(mockedOverviewFetch).not.toHaveBeenCalled()
  })

  it('validates custom dates locally and only requests valid custom ranges', async () => {
    mockedTrendFetch.mockResolvedValue(makeTrend())
    const { page, scope: localScope } = setupPanel('101')
    scope = localScope

    await (page.loadTrend as () => Promise<void>)()
    ;(page.selectRange as (value: string) => void)('custom')
    expect(unref(page.rangeSelection)).toBe('custom')
    expect(mockedTrendFetch).toHaveBeenCalledTimes(1)

    await (page.applyCustomRange as () => Promise<void>)()
    expect(unref(page.customError)).toContain('请填写完整的自定义起止日期')
    expect(mockedTrendFetch).toHaveBeenCalledTimes(1)

    page.customFrom.value = '2026-12-30'
    page.customTo.value = '2026-12-29'
    await (page.applyCustomRange as () => Promise<void>)()
    expect(unref(page.customError)).toContain('起始日期不能晚于结束日期')
    expect(mockedTrendFetch).toHaveBeenCalledTimes(1)

    page.customFrom.value = '2024-01-01'
    page.customTo.value = '2025-12-31'
    await (page.applyCustomRange as () => Promise<void>)()
    expect(unref(page.customError)).toContain('自定义日期范围最多 366 天')
    expect(mockedTrendFetch).toHaveBeenCalledTimes(1)

    mockedTrendFetch.mockResolvedValueOnce(makeTrend({
      mode: 'CUSTOM',
      presetDays: null,
      from: '2026-12-24',
      to: '2026-12-29',
      totalCompletedCount: 3,
      items: [{ date: '2026-12-24', completedCount: 3 }],
    }))
    page.customFrom.value = '2026-12-24'
    page.customTo.value = '2026-12-29'
    await (page.applyCustomRange as () => Promise<void>)()
    expect(mockedTrendFetch).toHaveBeenLastCalledWith('101', { from: '2026-12-24', to: '2026-12-29' })
    expect(unref(page.customError)).toBe('')
    expect(unref(page.trend)?.mode).toBe('CUSTOM')
  })

  it('renders personal trend with zero-count days and no peer or export content', async () => {
    mockedTrendFetch.mockResolvedValue(makeTrend())
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    await store.loadTrend('101', { range: 14 })

    const app = createSSRApp(MobileAnalyticsTrendPanel, { courseId: '101' })
    app.use(pinia)
    const html = await renderToString(app)

    expect(html).toContain('本人完成趋势（北京时间自然日）')
    expect(html).toContain('2026-12-16 至 2026-12-18（北京时间）')
    expect(html).toContain('合计完成 2 人次')
    expect(html).toContain('12-16：0')
    expect(html).toContain('12-17：2')
    expect(html).toContain('近 7 天')
    expect(html).toContain('自定义')
    expect(html).not.toContain('同学姓名')
    expect(html).not.toContain('待关注')
    expect(html).not.toContain('导出')
    expect(html).not.toContain('风险')
    expect(html).not.toContain('掌握度')
  })

  it('emits forbidden on 403 trend error and supports retry after 503', async () => {
    mockedTrendFetch
      .mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权限访问' }))
      .mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '服务暂不可用' }))
      .mockResolvedValueOnce(makeTrend())
    const emit = vi.fn()
    const localScope = effectScope()
    scope = localScope
    const app = createSSRApp(MobileAnalyticsTrendPanel)
    app.provide(ssrContextKey, {})
    const page = localScope.run(() => app.runWithContext(() => (MobileAnalyticsTrendPanel as any).setup(
      { courseId: '101' },
      { attrs: {}, slots: {}, emit, expose: vi.fn() },
    )))

    await (page.loadTrend as () => Promise<void>)()
    expect(emit).toHaveBeenCalledWith('forbidden', '无权限访问')
    expect(unref(page.errorType)).toBe('forbidden')

    await (page.loadTrend as () => Promise<void>)()
    expect(unref(page.errorType)).toBe('service_unavailable')
    expect(unref(page.error)).toContain('服务暂不可用')

    await (page.loadTrend as () => Promise<void>)()
    expect(unref(page.error)).toBe('')
    expect(unref(page.trend)?.courseId).toBe('101')
  })

  it('reloads trend when the overview source changes while mounted', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileAnalyticsStore()
    const liveMeta = makeTrend().meta
    mockedOverviewFetch.mockResolvedValueOnce({
      courseId: '101',
      meta: liveMeta,
    } as unknown as MobileCourseAnalytics)
    await store.loadAnalytics('101')

    mockedTrendFetch
      .mockResolvedValueOnce(makeTrend())
      .mockResolvedValueOnce(makeTrend({
        meta: {
          source: 'ARCHIVE',
          asOf: '2026-12-28T16:00:00Z',
          metricVersion: 'M2.4-v1',
          snapshotId: '901',
          archivedAt: '2026-12-28T16:00:00Z',
          capturedAt: '2026-12-28T16:00:00Z',
          sequenceNo: 1,
        },
        presetDays: 7,
        from: '2026-12-23',
        to: '2026-12-29',
        totalCompletedCount: 5,
        items: [{ date: '2026-12-29', completedCount: 5 }],
      }))
    const { page, scope: localScope } = setupPanel('101')
    scope = localScope
    await (page.loadTrend as () => Promise<void>)()
    expect(mockedTrendFetch).toHaveBeenCalledTimes(1)
    expect(unref(page.trend)?.meta.source).toBe('LIVE')

    mockedOverviewFetch.mockResolvedValueOnce({
      courseId: '101',
      courseStatus: 'ARCHIVED',
      meta: {
        source: 'ARCHIVE',
        asOf: '2026-12-28T16:00:00Z',
        metricVersion: 'M2.4-v1',
        snapshotId: '901',
        archivedAt: '2026-12-28T16:00:00Z',
        capturedAt: '2026-12-28T16:00:00Z',
        sequenceNo: 1,
      },
    } as unknown as MobileCourseAnalytics)
    await store.loadAnalytics('101')
    await flushAsync()

    expect(mockedTrendFetch).toHaveBeenCalledTimes(2)
    expect(mockedTrendFetch).toHaveBeenLastCalledWith('101', { range: 14 })
    expect(unref(page.trend)?.meta.source).toBe('ARCHIVE')
    expect(unref(page.trend)?.meta.snapshotId).toBe('901')
  })

  it('discards stale responses when switching range quickly', async () => {
    let resolve14!: (value: MobileCourseAnalyticsTrend) => void
    let resolve7!: (value: MobileCourseAnalyticsTrend) => void
    mockedTrendFetch
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolve14 = resolve
      }))
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolve7 = resolve
      }))
    const { page, scope: localScope } = setupPanel('101')
    scope = localScope
    const first = (page.loadTrend as () => Promise<void>)()
    ;(page.selectRange as (value: string) => void)('7')
    await flushAsync()

    resolve7(makeTrend({
      presetDays: 7,
      from: '2026-12-23',
      to: '2026-12-29',
      totalCompletedCount: 7,
      items: [{ date: '2026-12-23', completedCount: 7 }],
    }))
    await flushAsync()
    expect(unref(page.trend)?.presetDays).toBe(7)

    resolve14(makeTrend({
      presetDays: 14,
      from: '2026-12-16',
      to: '2026-12-29',
      totalCompletedCount: 99,
      items: [{ date: '2026-12-16', completedCount: 99 }],
    }))
    await first
    await flushAsync()
    expect(unref(page.trend)?.presetDays).toBe(7)
    expect(unref(page.trend)?.totalCompletedCount).toBe(7)
  })
})

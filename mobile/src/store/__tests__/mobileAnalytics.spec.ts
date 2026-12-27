// @vitest-environment node
import type { MobileCourseAnalytics } from '@/api/courseAnalytics'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as analyticsApi from '@/api/courseAnalytics'
import { createHttpError } from '@/http/tools/enum'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'

vi.mock('@/api/courseAnalytics', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courseAnalytics')>()
  return {
    ...actual,
    fetchMobileCourseAnalyticsApi: vi.fn(),
  }
})

const mockedFetch = vi.mocked(analyticsApi.fetchMobileCourseAnalyticsApi)

function makeAnalytics(courseId: string, overrides: Partial<MobileCourseAnalytics> = {}): MobileCourseAnalytics {
  return {
    meta: {
      source: 'LIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: null,
    },
    courseId,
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
    historicalAssignedCount: 1,
    historicalCompletedCount: 0,
    upcomingDeadlines: [],
    knowledgePoints: [],
    ...overrides,
  }
}

describe('useMobileAnalyticsStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('caches analytics per course and discards stale responses across course switches', async () => {
    let resolveFirst!: (value: MobileCourseAnalytics) => void
    mockedFetch
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolveFirst = resolve
      }))
      .mockResolvedValueOnce(makeAnalytics('202'))

    const store = useMobileAnalyticsStore()
    const pendingA = store.loadAnalytics('101')
    expect(store.loading).toBe(true)
    expect(store.activeCourseId).toBe('101')

    const resultB = await store.loadAnalytics('202')
    expect(resultB?.courseId).toBe('202')
    expect(store.getAnalytics('202')?.courseId).toBe('202')
    expect(store.loading).toBe(false)

    resolveFirst(makeAnalytics('101'))
    expect(await pendingA).toBeNull()
    expect(store.getAnalytics('101')).toBeNull()
    expect(store.getAnalytics('202')?.courseId).toBe('202')

    mockedFetch.mockResolvedValueOnce(makeAnalytics('101'))
    await store.loadAnalytics('101')
    expect(store.getAnalytics('101')?.courseId).toBe('101')
    expect(store.getAnalytics('202')?.courseId).toBe('202')
  })

  it('separates forbidden, batch unavailable, service unavailable and other errors', async () => {
    const store = useMobileAnalyticsStore()
    mockedFetch.mockResolvedValueOnce(makeAnalytics('101'))
    await store.loadAnalytics('101')
    expect(store.getAnalytics('101')).not.toBeNull()

    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权限访问' }))
    await store.loadAnalytics('101')
    expect(store.errorType).toBe('forbidden')
    expect(store.error).toContain('无权限访问')
    expect(store.getAnalytics('101')).toBeNull()

    mockedFetch.mockResolvedValueOnce(makeAnalytics('101'))
    await store.loadAnalytics('101')
    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'business', statusCode: 200, code: 200601, message: '批次不可用' }))
    await store.loadAnalytics('101')
    expect(store.errorType).toBe('batch_unavailable')
    expect(store.error).toContain('暂无可用的归档学情快照或不包含本人记录')
    expect(store.error).not.toContain('尚未接入')
    expect(store.getAnalytics('101')).toBeNull()

    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '服务暂不可用' }))
    await store.loadAnalytics('101')
    expect(store.errorType).toBe('service_unavailable')
    expect(store.error).toContain('暂不可用')

    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 500, code: 500, message: '内部错误' }))
    await store.loadAnalytics('101')
    expect(store.errorType).toBe('other')
  })

  it('clears cache on invalidation, invalid id and supports retry after 503', async () => {
    const store = useMobileAnalyticsStore()
    mockedFetch.mockResolvedValueOnce(makeAnalytics('101'))
    mockedFetch.mockResolvedValueOnce(makeAnalytics('202'))
    await store.loadAnalytics('101')
    await store.loadAnalytics('202')

    store.clearCache('101')
    expect(store.getAnalytics('101')).toBeNull()
    expect(store.getAnalytics('202')).not.toBeNull()

    mockedFetch.mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '服务暂不可用' }))
    await store.loadAnalytics('202')
    expect(store.errorType).toBe('service_unavailable')

    mockedFetch.mockResolvedValueOnce(makeAnalytics('202'))
    const retried = await store.loadAnalytics('202')
    expect(retried?.courseId).toBe('202')
    expect(store.errorType).toBeNull()
    expect(store.loading).toBe(false)

    mockedFetch.mockClear()
    const invalid = await store.loadAnalytics('   ')
    expect(invalid).toBeNull()
    expect(store.errorType).toBe('other')
    expect(mockedFetch).not.toHaveBeenCalled()

    store.clearCache()
    expect(store.getAnalytics('202')).toBeNull()
  })
})

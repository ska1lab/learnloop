// @vitest-environment node
import {
  buildMobileDeadlineItems,
  fetchMobileCourseAnalyticsApi,
  fetchMobileCourseAnalyticsTrendApi,
  formatMobileAnalyticsPercent,
  formatMobileAnalyticsPercentValue,
  formatMobileAnalyticsRatioCount,
  formatMobileAnalyticsSourceLabel,
  mobileAnalyticsPercentWidth,
  mobileAnalyticsPercentWidthValue,
} from '@/api/courseAnalytics'
import { http } from '@/http/http'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/http/http', () => ({
  http: vi.fn(),
}))

const mockedHttp = vi.mocked(http)

describe('mobile course analytics api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockedHttp.mockResolvedValue({} as any)
  })

  it('requests the own analytics endpoint without studentId parameter', async () => {
    await fetchMobileCourseAnalyticsApi('101')
    expect(mockedHttp).toHaveBeenCalledWith({
      url: '/api/mobile/courses/101/analytics/me',
      method: 'GET',
      hideErrorToast: true,
    })
    expect(JSON.stringify(mockedHttp.mock.calls[0])).not.toContain('studentId')
  })

  it('requests the own trend endpoint with range or custom dates and no studentId or snapshotId', async () => {
    await fetchMobileCourseAnalyticsTrendApi('101', { range: 7 })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/analytics/me/trend',
      method: 'GET',
      query: { range: 7 },
      hideErrorToast: true,
    })
    expect(JSON.stringify(mockedHttp.mock.calls[0])).not.toContain('studentId')
    expect(JSON.stringify(mockedHttp.mock.calls[0])).not.toContain('snapshotId')

    await fetchMobileCourseAnalyticsTrendApi('101', { from: '2026-12-01', to: '2026-12-07' })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/analytics/me/trend',
      method: 'GET',
      query: { from: '2026-12-01', to: '2026-12-07' },
      hideErrorToast: true,
    })
  })

  it('formats ratios with 暂无数据 for null or missing percent', () => {
    expect(formatMobileAnalyticsPercent({ numerator: 3, denominator: 5, percent: 60 })).toBe('60.0%')
    expect(formatMobileAnalyticsPercent({ numerator: 1, denominator: 3, percent: 33.3 })).toBe('33.3%')
    expect(formatMobileAnalyticsPercent({ numerator: 0, denominator: 0, percent: null })).toBe('暂无数据')
    expect(formatMobileAnalyticsPercent(null)).toBe('暂无数据')
    expect(formatMobileAnalyticsRatioCount({ numerator: 3, denominator: 5, percent: 60 })).toBe('3 / 5')
    expect(formatMobileAnalyticsRatioCount(null)).toBe('0 / 0')
    expect(mobileAnalyticsPercentWidth({ numerator: 1, denominator: 2, percent: 50 })).toBe(50)
    expect(mobileAnalyticsPercentWidth({ numerator: 0, denominator: 0, percent: null })).toBe(0)
    expect(mobileAnalyticsPercentWidth({ numerator: 1, denominator: 1, percent: 120 })).toBe(100)
    expect(formatMobileAnalyticsPercentValue(50)).toBe('50.0%')
    expect(formatMobileAnalyticsPercentValue(null)).toBe('暂无数据')
    expect(mobileAnalyticsPercentWidthValue(null)).toBe(0)
    expect(mobileAnalyticsPercentWidthValue(120)).toBe(100)
  })

  it('labels live, archive and upgrade baseline metadata truthfully', () => {
    expect(formatMobileAnalyticsSourceLabel({
      source: 'LIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: null,
    })).toBe('实时统计 LIVE')
    expect(formatMobileAnalyticsSourceLabel({
      source: 'ARCHIVE',
      asOf: '2026-12-28T16:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '901',
    })).toBe('归档快照 ARCHIVE')
    expect(formatMobileAnalyticsSourceLabel({
      source: 'UPGRADE_BASELINE',
      asOf: '2026-12-28T01:00:00Z',
      metricVersion: 'M2.4-v1',
      snapshotId: '900',
      archivedAt: '2026-12-27T16:00:00Z',
      capturedAt: '2026-12-28T01:00:00Z',
      sequenceNo: 1,
    })).toBe('升级时补建 · 采集于 2026-12-28 09:00（北京时间）')
  })

  it('builds personal deadline items without exposing class-level ranking', () => {
    const ratio = { numerator: 1, denominator: 2, percent: 50 }
    const items = buildMobileDeadlineItems({
      denominator: 2,
      onTime: ratio,
      overdueCompleted: { numerator: 0, denominator: 2, percent: 0 },
      overdueIncomplete: ratio,
      dueCompleted: ratio,
    })
    expect(items.map(item => item.key)).toEqual(['onTime', 'overdueCompleted', 'overdueIncomplete', 'dueCompleted'])
    expect(items.map(item => item.label)).toEqual(['按时完成', '逾期完成', '逾期未完成', '已截止完成率'])
    expect(JSON.stringify(items)).not.toContain('overdueStudentCount')
    expect(JSON.stringify(items)).not.toContain('排名')
  })
})

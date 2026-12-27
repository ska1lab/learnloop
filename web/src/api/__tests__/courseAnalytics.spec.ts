import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  exportCourseAnalyticsApi,
  fetchCourseAnalyticsAttentionApi,
  fetchCourseAnalyticsTrendApi,
} from '@/api/courseAnalytics'
import { downloadXlsxPost, request } from '@/utils/request'

vi.mock('@/utils/request', () => ({
  request: vi.fn(),
  downloadXlsxPost: vi.fn(),
}))

describe('courseAnalytics api P1 wrappers', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('requests the teacher trend with explicit range or custom dates and snapshot', async () => {
    vi.mocked(request).mockResolvedValue({})

    await fetchCourseAnalyticsTrendApi('10', { range: 7 }, { snapshotId: '901' })
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/analytics/trend',
      method: 'GET',
      params: { snapshotId: '901', range: 7 },
      signal: undefined,
    })

    await fetchCourseAnalyticsTrendApi(
      '10',
      { from: '2026-12-01', to: '2026-12-07' },
      { snapshotId: null },
    )
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/analytics/trend',
      method: 'GET',
      params: { from: '2026-12-01', to: '2026-12-07' },
      signal: undefined,
    })
  })

  it('requests attention clues with snapshotId only when selected', async () => {
    vi.mocked(request).mockResolvedValue({})

    await fetchCourseAnalyticsAttentionApi('10', { snapshotId: '901' })
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/analytics/attention',
      method: 'GET',
      params: { snapshotId: '901' },
      signal: undefined,
    })

    await fetchCourseAnalyticsAttentionApi('10')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/analytics/attention',
      method: 'GET',
      params: undefined,
      signal: undefined,
    })
  })

  it('posts the strict export confirmation body with the selected snapshot or null', async () => {
    vi.mocked(downloadXlsxPost).mockResolvedValue({
      blob: new Blob(['xlsx']),
      fileName: 'snapshot-901.xlsx',
    })

    await exportCourseAnalyticsApi('10', '901')
    expect(downloadXlsxPost).toHaveBeenLastCalledWith(
      '/api/web/courses/10/analytics/export',
      { snapshotId: '901', confirmed: true },
      undefined,
    )

    await exportCourseAnalyticsApi('10', null)
    expect(downloadXlsxPost).toHaveBeenLastCalledWith(
      '/api/web/courses/10/analytics/export',
      { snapshotId: null, confirmed: true },
      undefined,
    )
  })
})

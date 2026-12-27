import { http } from '@/http/http'
import { formatBeijingDateTime } from '@/utils/beijingTime'

export const COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE = 200601

export interface MobileAnalyticsMeta {
  source: string
  asOf: string
  metricVersion: string
  snapshotId: string | null
  archivedAt?: string | null
  capturedAt?: string | null
  sequenceNo?: number | null
}

export function formatMobileAnalyticsSourceLabel(meta: MobileAnalyticsMeta): string {
  if (meta.source === 'LIVE')
    return '实时统计 LIVE'
  if (meta.source === 'ARCHIVE')
    return '归档快照 ARCHIVE'
  if (meta.source === 'UPGRADE_BASELINE') {
    const captured = formatBeijingDateTime(meta.capturedAt ?? meta.asOf, '—')
    return `升级时补建 · 采集于 ${captured}（北京时间）`
  }
  return meta.source
}

export interface MobileAnalyticsRatio {
  numerator: number
  denominator: number
  percent: number | null
}

export interface MobileAnalyticsDeadline {
  denominator: number
  onTime: MobileAnalyticsRatio
  overdueCompleted: MobileAnalyticsRatio
  overdueIncomplete: MobileAnalyticsRatio
  dueCompleted: MobileAnalyticsRatio
}

export interface MobileAnalyticsUpcomingTask {
  taskId: string
  title: string | null
  taskType: string | null
  priority: string | null
  dueAt: string | null
}

export interface MobileAnalyticsKnowledgePoint {
  pointId: string
  name: string
  fullPath: string
  pointStatus: string
  completedCount: number
  totalCount: number
  percent: number | null
}

export interface MobileCourseAnalytics {
  meta: MobileAnalyticsMeta
  courseId: string
  courseStatus: string
  requiredCompletion: MobileAnalyticsRatio
  requiredCompletedCount: number
  requiredIncompleteCount: number
  deadlines: MobileAnalyticsDeadline
  optionalAssignedCount: number
  optionalCompletedCount: number
  historicalAssignedCount: number
  historicalCompletedCount: number
  upcomingDeadlines: MobileAnalyticsUpcomingTask[]
  knowledgePoints: MobileAnalyticsKnowledgePoint[]
}

export interface MobileAnalyticsDeadlineItem {
  key: 'onTime' | 'overdueCompleted' | 'overdueIncomplete' | 'dueCompleted'
  label: string
  ratio: MobileAnalyticsRatio
}

export function fetchMobileCourseAnalyticsApi(courseId: string): Promise<MobileCourseAnalytics> {
  return http<MobileCourseAnalytics>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/analytics/me`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export function formatMobileAnalyticsPercentValue(percent: number | null | undefined): string {
  if (percent === null || percent === undefined)
    return '暂无数据'
  const value = Number(percent)
  if (!Number.isFinite(value))
    return '暂无数据'
  return `${value.toFixed(1)}%`
}

export function formatMobileAnalyticsPercent(ratio: MobileAnalyticsRatio | null | undefined): string {
  if (!ratio)
    return '暂无数据'
  return formatMobileAnalyticsPercentValue(ratio.percent)
}

export function formatMobileAnalyticsRatioCount(ratio: MobileAnalyticsRatio | null | undefined): string {
  if (!ratio)
    return '0 / 0'
  return `${ratio.numerator} / ${ratio.denominator}`
}

export function mobileAnalyticsPercentWidthValue(percent: number | null | undefined): number {
  if (percent === null || percent === undefined)
    return 0
  const value = Number(percent)
  if (!Number.isFinite(value))
    return 0
  return Math.min(100, Math.max(0, value))
}

export function mobileAnalyticsPercentWidth(ratio: MobileAnalyticsRatio | null | undefined): number {
  if (!ratio)
    return 0
  return mobileAnalyticsPercentWidthValue(ratio.percent)
}

export function buildMobileDeadlineItems(deadlines: MobileAnalyticsDeadline): MobileAnalyticsDeadlineItem[] {
  return [
    { key: 'onTime', label: '按时完成', ratio: deadlines.onTime },
    { key: 'overdueCompleted', label: '逾期完成', ratio: deadlines.overdueCompleted },
    { key: 'overdueIncomplete', label: '逾期未完成', ratio: deadlines.overdueIncomplete },
    { key: 'dueCompleted', label: '已截止完成率', ratio: deadlines.dueCompleted },
  ]
}

export const MOBILE_ANALYTICS_TREND_RANGE_OPTIONS = [7, 14, 30] as const
export type MobileAnalyticsTrendPreset = (typeof MOBILE_ANALYTICS_TREND_RANGE_OPTIONS)[number]

export interface MobileAnalyticsTrendDay {
  date: string
  completedCount: number
}

export interface MobileCourseAnalyticsTrend {
  meta: MobileAnalyticsMeta
  courseId: string
  mode: 'RANGE' | 'CUSTOM'
  presetDays: number | null
  from: string
  to: string
  totalCompletedCount: number
  items: MobileAnalyticsTrendDay[]
}

export interface MobileAnalyticsTrendQuery {
  range?: MobileAnalyticsTrendPreset | ''
  from?: string
  to?: string
}

export function fetchMobileCourseAnalyticsTrendApi(
  courseId: string,
  query: MobileAnalyticsTrendQuery = {},
): Promise<MobileCourseAnalyticsTrend> {
  const params: Record<string, string | number> = {}
  if (query.range !== undefined && query.range !== '')
    params.range = query.range
  if (query.from?.trim())
    params.from = query.from.trim()
  if (query.to?.trim())
    params.to = query.to.trim()
  return http<MobileCourseAnalyticsTrend>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/analytics/me/trend`,
    method: 'GET',
    query: Object.keys(params).length > 0 ? params : undefined,
    hideErrorToast: true,
  })
}

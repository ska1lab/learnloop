import type {
  CourseAnalyticsAttention,
  CourseAnalyticsExportFile,
  CourseAnalyticsKnowledgeList,
  CourseAnalyticsOverview,
  CourseAnalyticsSnapshotList,
  CourseAnalyticsStudentDetail,
  CourseAnalyticsStudentPage,
  CourseAnalyticsStudentQuery,
  CourseAnalyticsTaskPage,
  CourseAnalyticsTaskQuery,
  CourseAnalyticsTrend,
  CourseAnalyticsTrendPreset,
} from '@/types/courseAnalytics'
import { downloadXlsxPost, request } from '@/utils/request'

export interface CourseAnalyticsRequestOptions {
  snapshotId?: string | null
  signal?: AbortSignal
}

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/analytics`
}

function snapshotParams(snapshotId: string | null | undefined): Record<string, string> | undefined {
  const trimmed = snapshotId?.trim()
  return trimmed ? { snapshotId: trimmed } : undefined
}

export function fetchCourseAnalyticsOverviewApi(
  courseId: string,
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsOverview> {
  return request<CourseAnalyticsOverview>({
    url: basePath(courseId),
    method: 'GET',
    params: snapshotParams(options.snapshotId),
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsTasksApi(
  courseId: string,
  query: CourseAnalyticsTaskQuery = {},
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsTaskPage> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.requirement) params.requirement = query.requirement
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  const snapshotId = options.snapshotId?.trim()
  if (snapshotId) params.snapshotId = snapshotId
  return request<CourseAnalyticsTaskPage>({
    url: `${basePath(courseId)}/tasks`,
    method: 'GET',
    params,
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsStudentsApi(
  courseId: string,
  query: CourseAnalyticsStudentQuery = {},
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsStudentPage> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.scope) params.scope = query.scope
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  const snapshotId = options.snapshotId?.trim()
  if (snapshotId) params.snapshotId = snapshotId
  return request<CourseAnalyticsStudentPage>({
    url: `${basePath(courseId)}/students`,
    method: 'GET',
    params,
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsStudentDetailApi(
  courseId: string,
  userId: string,
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsStudentDetail> {
  return request<CourseAnalyticsStudentDetail>({
    url: `${basePath(courseId)}/students/${encodeURIComponent(userId)}`,
    method: 'GET',
    params: snapshotParams(options.snapshotId),
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsKnowledgePointsApi(
  courseId: string,
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsKnowledgeList> {
  return request<CourseAnalyticsKnowledgeList>({
    url: `${basePath(courseId)}/knowledge-points`,
    method: 'GET',
    params: snapshotParams(options.snapshotId),
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsSnapshotsApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<CourseAnalyticsSnapshotList> {
  return request<CourseAnalyticsSnapshotList>({
    url: `${basePath(courseId)}/snapshots`,
    method: 'GET',
    signal,
  })
}

export interface CourseAnalyticsTrendQuery {
  range?: CourseAnalyticsTrendPreset | ''
  from?: string
  to?: string
}

export function fetchCourseAnalyticsTrendApi(
  courseId: string,
  query: CourseAnalyticsTrendQuery = {},
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsTrend> {
  const params: Record<string, string | number> = {}
  const snapshotId = options.snapshotId?.trim()
  if (snapshotId) params.snapshotId = snapshotId
  if (query.range !== undefined && query.range !== '') params.range = query.range
  if (query.from?.trim()) params.from = query.from.trim()
  if (query.to?.trim()) params.to = query.to.trim()
  return request<CourseAnalyticsTrend>({
    url: `${basePath(courseId)}/trend`,
    method: 'GET',
    params,
    signal: options.signal,
  })
}

export function fetchCourseAnalyticsAttentionApi(
  courseId: string,
  options: CourseAnalyticsRequestOptions = {},
): Promise<CourseAnalyticsAttention> {
  return request<CourseAnalyticsAttention>({
    url: `${basePath(courseId)}/attention`,
    method: 'GET',
    params: snapshotParams(options.snapshotId),
    signal: options.signal,
  })
}

export function exportCourseAnalyticsApi(
  courseId: string,
  snapshotId: string | null,
  signal?: AbortSignal,
): Promise<CourseAnalyticsExportFile> {
  return downloadXlsxPost(
    `${basePath(courseId)}/export`,
    { snapshotId: snapshotId ?? null, confirmed: true },
    signal,
  )
}

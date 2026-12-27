import type {
  CourseAnalyticsKnowledgeList,
  CourseAnalyticsOverview,
  CourseAnalyticsStudentDetail,
  CourseAnalyticsStudentPage,
  CourseAnalyticsStudentQuery,
  CourseAnalyticsTaskPage,
  CourseAnalyticsTaskQuery,
} from '@/types/courseAnalytics'
import { request } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/analytics`
}

export function fetchCourseAnalyticsOverviewApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<CourseAnalyticsOverview> {
  return request<CourseAnalyticsOverview>({
    url: basePath(courseId),
    method: 'GET',
    signal,
  })
}

export function fetchCourseAnalyticsTasksApi(
  courseId: string,
  query: CourseAnalyticsTaskQuery = {},
  signal?: AbortSignal,
): Promise<CourseAnalyticsTaskPage> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.requirement) params.requirement = query.requirement
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  return request<CourseAnalyticsTaskPage>({
    url: `${basePath(courseId)}/tasks`,
    method: 'GET',
    params,
    signal,
  })
}

export function fetchCourseAnalyticsStudentsApi(
  courseId: string,
  query: CourseAnalyticsStudentQuery = {},
  signal?: AbortSignal,
): Promise<CourseAnalyticsStudentPage> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.scope) params.scope = query.scope
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  return request<CourseAnalyticsStudentPage>({
    url: `${basePath(courseId)}/students`,
    method: 'GET',
    params,
    signal,
  })
}

export function fetchCourseAnalyticsStudentDetailApi(
  courseId: string,
  userId: string,
  signal?: AbortSignal,
): Promise<CourseAnalyticsStudentDetail> {
  return request<CourseAnalyticsStudentDetail>({
    url: `${basePath(courseId)}/students/${encodeURIComponent(userId)}`,
    method: 'GET',
    signal,
  })
}

export function fetchCourseAnalyticsKnowledgePointsApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<CourseAnalyticsKnowledgeList> {
  return request<CourseAnalyticsKnowledgeList>({
    url: `${basePath(courseId)}/knowledge-points`,
    method: 'GET',
    signal,
  })
}

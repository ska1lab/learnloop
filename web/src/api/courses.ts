import type { CommonResult, PageResult } from '@/types/api'
import type {
  CourseCard,
  CourseDetail,
  CoursePageQuery,
  CreateCoursePayload,
  TeachingOverview,
  UpdateCoursePayload,
} from '@/types/course'
import { request, requestRaw } from '@/utils/request'

function sanitizeCourseQuery(query: CoursePageQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  if (typeof query.academicYear === 'number' && Number.isFinite(query.academicYear)) {
    params.academicYear = query.academicYear
  }
  if (query.term) {
    params.term = query.term
  }
  if (query.courseRole) {
    params.courseRole = query.courseRole
  }
  if (query.status) {
    params.status = query.status
  }
  return params
}

export function fetchTeachingOverviewApi(signal?: AbortSignal): Promise<TeachingOverview> {
  return request<TeachingOverview>({
    url: '/api/web/teaching-overview',
    method: 'GET',
    signal,
  })
}

export function fetchCoursesApi(
  query: CoursePageQuery,
  signal?: AbortSignal,
): Promise<PageResult<CourseCard>> {
  return request<PageResult<CourseCard>>({
    url: '/api/web/courses',
    method: 'GET',
    params: sanitizeCourseQuery(query),
    signal,
  })
}

export function createCourseApi(
  payload: CreateCoursePayload,
  idempotencyKey: string,
): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: '/api/web/courses',
    method: 'POST',
    headers: {
      'Idempotency-Key': idempotencyKey,
    },
    data: payload,
  })
}

export function fetchCourseDetailApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}`,
    method: 'GET',
    signal,
  })
}

export function updateCourseApi(
  courseId: string,
  payload: UpdateCoursePayload,
): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}`,
    method: 'PATCH',
    data: payload,
  })
}

export function openCourseApi(courseId: string, version: number): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/open`,
    method: 'POST',
    data: { version },
  })
}

export function archiveCourseApi(courseId: string, version: number): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/archive`,
    method: 'POST',
    data: { version },
  })
}

export function restoreCourseApi(courseId: string, version: number): Promise<CourseDetail> {
  return request<CourseDetail>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/restore`,
    method: 'POST',
    data: { version },
  })
}

export function deleteCourseApi(courseId: string, version: number): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}`,
    method: 'DELETE',
    params: { version },
  })
}

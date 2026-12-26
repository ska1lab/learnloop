import type { CommonResult, PageResult } from '@/types/api'
import type {
  CourseTaskDetail,
  CourseTaskListItem,
  CourseTaskListQuery,
  CourseTaskPublishPreview,
  CreateCourseTaskPayload,
  UpdateCourseTaskPayload,
} from '@/types/courseTask'
import { request, requestRaw } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/tasks`
}

export function fetchCourseTasksApi(
  courseId: string,
  params: CourseTaskListQuery,
  signal?: AbortSignal,
): Promise<PageResult<CourseTaskListItem>> {
  const query: Record<string, string | number> = {
    pageNo: params.pageNo ?? 1,
    pageSize: params.pageSize ?? 20,
  }
  if (params.status) query.status = params.status
  if (params.taskType) query.taskType = params.taskType
  if (params.requirement) query.requirement = params.requirement
  if (params.keyword?.trim()) query.keyword = params.keyword.trim()
  if (params.pointId) query.pointId = params.pointId
  if (params.dueFrom) query.dueFrom = params.dueFrom
  if (params.dueTo) query.dueTo = params.dueTo

  return request<PageResult<CourseTaskListItem>>({
    url: basePath(courseId),
    method: 'GET',
    params: query,
    signal,
  })
}

export function fetchCourseTaskDetailApi(
  courseId: string,
  taskId: string,
  signal?: AbortSignal,
): Promise<CourseTaskDetail> {
  return request<CourseTaskDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}`,
    method: 'GET',
    signal,
  })
}

export function createCourseTaskDraftApi(
  courseId: string,
  payload: CreateCourseTaskPayload,
  idempotencyKey?: string,
): Promise<CourseTaskDetail> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  return request<CourseTaskDetail>({
    url: basePath(courseId),
    method: 'POST',
    headers,
    data: payload,
  })
}

export function updateCourseTaskDraftApi(
  courseId: string,
  taskId: string,
  payload: UpdateCourseTaskPayload,
): Promise<CourseTaskDetail> {
  return request<CourseTaskDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}`,
    method: 'PATCH',
    data: payload,
  })
}

export function deleteCourseTaskDraftApi(
  courseId: string,
  taskId: string,
  version: number,
): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}`,
    method: 'DELETE',
    params: { version },
  })
}

export function fetchTaskPublishPreviewApi(
  courseId: string,
  taskId: string,
  signal?: AbortSignal,
): Promise<CourseTaskPublishPreview> {
  return request<CourseTaskPublishPreview>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/publish-preview`,
    method: 'GET',
    signal,
  })
}

export function publishCourseTaskApi(
  courseId: string,
  taskId: string,
  version: number,
): Promise<CourseTaskDetail> {
  return request<CourseTaskDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/publish`,
    method: 'POST',
    data: { version },
  })
}

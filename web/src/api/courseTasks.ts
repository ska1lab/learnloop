import type { CommonResult, PageResult } from '@/types/api'
import type {
  CourseTaskDetail,
  CourseTaskEvaluation,
  CourseTaskEvaluationCorrectPayload,
  CourseTaskEvaluationPublishPayload,
  CourseTaskListItem,
  CourseTaskListQuery,
  CourseTaskProgress,
  CourseTaskProgressQuery,
  CourseTaskPublishPreview,
  CourseTaskSubmissionDetail,
  CourseTaskSubmissionPage,
  CourseTaskSubmissionQuery,
  CreateCourseTaskPayload,
  UpdateCourseTaskPayload,
  WithdrawCourseTaskPayload,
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

export function withdrawCourseTaskApi(
  courseId: string,
  taskId: string,
  payload: WithdrawCourseTaskPayload,
): Promise<CourseTaskDetail> {
  return request<CourseTaskDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/withdraw`,
    method: 'POST',
    data: { version: payload.version, reason: payload.reason },
  })
}

export function copyCourseTaskApi(
  courseId: string,
  taskId: string,
  idempotencyKey: string,
): Promise<CourseTaskDetail> {
  return request<CourseTaskDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/copy`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

export function fetchCourseTaskProgressApi(
  courseId: string,
  taskId: string,
  query: CourseTaskProgressQuery = {},
  signal?: AbortSignal,
): Promise<CourseTaskProgress> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.completion) params.completion = query.completion
  if (query.scope) params.scope = query.scope
  return request<CourseTaskProgress>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/progress`,
    method: 'GET',
    params,
    signal,
  })
}

export function fetchTaskSubmissionsApi(
  courseId: string,
  taskId: string,
  query: CourseTaskSubmissionQuery = {},
  signal?: AbortSignal,
): Promise<CourseTaskSubmissionPage> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo ?? 1,
    pageSize: query.pageSize ?? 20,
  }
  if (query.status) params.status = query.status
  return request<CourseTaskSubmissionPage>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/submissions`,
    method: 'GET',
    params,
    signal,
  })
}

export function fetchTaskSubmissionDetailApi(
  courseId: string,
  taskId: string,
  submissionId: string,
  signal?: AbortSignal,
): Promise<CourseTaskSubmissionDetail> {
  return request<CourseTaskSubmissionDetail>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}`,
    method: 'GET',
    signal,
  })
}

export function publishTaskEvaluationApi(
  courseId: string,
  taskId: string,
  submissionId: string,
  payload: CourseTaskEvaluationPublishPayload,
): Promise<CourseTaskEvaluation> {
  return request<CourseTaskEvaluation>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/evaluations`,
    method: 'POST',
    data: payload,
  })
}

export function correctTaskEvaluationApi(
  courseId: string,
  taskId: string,
  submissionId: string,
  evaluationId: string,
  payload: CourseTaskEvaluationCorrectPayload,
): Promise<CourseTaskEvaluation> {
  return request<CourseTaskEvaluation>({
    url: `${basePath(courseId)}/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/evaluations/${encodeURIComponent(evaluationId)}`,
    method: 'PATCH',
    data: payload,
  })
}

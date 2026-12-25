import type { CommonResult, PageResult } from '@/types/api'
import type {
  CourseHandoverResult,
  CourseTransferResult,
  HandoverPageQuery,
  HandoverTargetLookupResult,
  PendingHandoverCourse,
  TeacherLookupResult,
  TeacherMemberItem,
  TeacherMemberPageQuery,
} from '@/types/courseTeam'
import { request, requestRaw } from '@/utils/request'

function sanitizeTeacherMemberQuery(
  query: TeacherMemberPageQuery,
): Record<string, string | number> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
    memberRole: 'TEACHER',
  }
  if (query.memberStatus) {
    params.memberStatus = query.memberStatus
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return params
}

export function fetchTeacherMembersApi(
  courseId: string,
  query: TeacherMemberPageQuery,
  signal?: AbortSignal,
): Promise<PageResult<TeacherMemberItem>> {
  return request<PageResult<TeacherMemberItem>>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members`,
    method: 'GET',
    params: sanitizeTeacherMemberQuery(query),
    signal,
  })
}

export function lookupTeacherApi(courseId: string, username: string): Promise<TeacherLookupResult> {
  return request<TeacherLookupResult>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members/lookup`,
    method: 'POST',
    data: {
      username: username.trim(),
      memberRole: 'TEACHER',
    },
  })
}

export function addCollaboratorApi(
  courseId: string,
  payload: { userId: string; username: string },
): Promise<TeacherMemberItem> {
  return request<TeacherMemberItem>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members`,
    method: 'POST',
    data: {
      userId: payload.userId,
      username: payload.username,
      memberRole: 'TEACHER',
    },
  })
}

export function removeCollaboratorApi(
  courseId: string,
  userId: string,
): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members/${encodeURIComponent(userId)}`,
    method: 'DELETE',
  })
}

export function leaveCourseAsTeacherApi(courseId: string): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/leave`,
    method: 'POST',
  })
}

export function transferCourseOwnerApi(
  courseId: string,
  payload: { targetUserId: string; version: number },
): Promise<CourseTransferResult> {
  return request<CourseTransferResult>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/transfer`,
    method: 'POST',
    data: payload,
  })
}

export function fetchPendingHandoversApi(
  query: HandoverPageQuery,
  signal?: AbortSignal,
): Promise<PageResult<PendingHandoverCourse>> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return request<PageResult<PendingHandoverCourse>>({
    url: '/api/web/system/course-handovers',
    method: 'GET',
    params,
    signal,
  })
}

export function lookupHandoverTargetApi(
  courseId: string,
  username: string,
): Promise<HandoverTargetLookupResult> {
  return request<HandoverTargetLookupResult>({
    url: `/api/web/system/course-handovers/${encodeURIComponent(courseId)}/lookup`,
    method: 'POST',
    data: { username: username.trim() },
  })
}

export function executeHandoverApi(
  courseId: string,
  payload: { targetUserId: string; reason: string; version: number },
): Promise<CourseHandoverResult> {
  return request<CourseHandoverResult>({
    url: `/api/web/system/course-handovers/${encodeURIComponent(courseId)}/transfer`,
    method: 'POST',
    data: {
      targetUserId: payload.targetUserId,
      reason: payload.reason.trim(),
      version: payload.version,
    },
  })
}

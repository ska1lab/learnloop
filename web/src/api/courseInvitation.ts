import { request } from '@/utils/request'
import type { CourseInvitationInfo, CourseInvitationIssuedInfo } from '@/types/courseInvitation'

export function fetchCourseInvitationApi(
  courseId: string,
  signal?: AbortSignal,
): Promise<CourseInvitationInfo> {
  return request<CourseInvitationInfo>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/invitation`,
    method: 'GET',
    signal,
  })
}

export function openCourseInvitationApi(
  courseId: string,
  payload: { validForSeconds?: number; version?: number | null },
): Promise<CourseInvitationIssuedInfo> {
  return request<CourseInvitationIssuedInfo>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/invitation/open`,
    method: 'POST',
    data: payload,
  })
}

export function resetCourseInvitationApi(
  courseId: string,
  payload: { version: number; validForSeconds?: number },
): Promise<CourseInvitationIssuedInfo> {
  return request<CourseInvitationIssuedInfo>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/invitation/reset`,
    method: 'POST',
    data: payload,
  })
}

export function closeCourseInvitationApi(
  courseId: string,
  version: number,
): Promise<CourseInvitationInfo> {
  return request<CourseInvitationInfo>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/invitation`,
    method: 'DELETE',
    params: { version },
  })
}

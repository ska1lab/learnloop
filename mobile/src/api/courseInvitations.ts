import type { MobileCourseTerm } from '@/api/courses'
import { http } from '@/http/http'

export interface MobileInvitationPreview {
  courseName: string
  className: string
  academicYear: number
  term: MobileCourseTerm
  ownerName: string
}

export interface MobileInvitationJoinResult {
  courseId: string
  courseName: string
  className: string
}

export const COURSE_INVITATION_UNAVAILABLE_CODE = 200201
export const COURSE_MEMBER_ALREADY_JOINED_CODE = 200101
export const COURSE_MEMBER_CONDITION_NOT_MET_CODE = 200102

export function previewCourseInvitationApi(code: string): Promise<MobileInvitationPreview> {
  return http<MobileInvitationPreview>({
    url: '/api/mobile/course-invitations/preview',
    method: 'POST',
    data: { code },
    hideErrorToast: true,
  })
}

export function joinCourseInvitationApi(code: string): Promise<MobileInvitationJoinResult> {
  return http<MobileInvitationJoinResult>({
    url: '/api/mobile/course-invitations/join',
    method: 'POST',
    data: { code },
    hideErrorToast: true,
  })
}

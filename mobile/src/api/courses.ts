import type { PageResult } from '@/http/types'
import { http, httpRaw } from '@/http/http'

export type MobileCourseStatus = 'ONGOING' | 'ARCHIVED'

export type MobileCourseTerm = 'FIRST' | 'SECOND' | 'SHORT'

export interface MobileCourseOwner {
  userId: string
  realName: string
  username: string
}

export interface MobileCourseCard {
  id: string
  courseNo: string
  name: string
  className: string
  academicYear: number
  term: MobileCourseTerm
  coverKey: string | null
  startDate: string | null
  endDate: string | null
  status: MobileCourseStatus
  owner: MobileCourseOwner
  joinedAt: string
  updateTime: string
}

export interface MobileCourseTeacher {
  userId: string
  username: string
  realName: string
  college: string | null
  professionalTitle: string | null
  isOwner: boolean
}

export interface MobileCourseDetail {
  id: string
  courseNo: string
  name: string
  className: string
  academicYear: number
  term: MobileCourseTerm
  coverKey: string | null
  description: string | null
  objective: string | null
  startDate: string | null
  endDate: string | null
  status: MobileCourseStatus
  openedAt: string | null
  archivedAt: string | null
  owner: MobileCourseOwner
  teachers: MobileCourseTeacher[]
  joinedAt: string
  canLeave: boolean
  readOnly: boolean
  updateTime: string
}

const TERM_LABELS: Record<MobileCourseTerm, string> = {
  FIRST: '第一学期',
  SECOND: '第二学期',
  SHORT: '短学期',
}

const STATUS_LABELS: Record<MobileCourseStatus, string> = {
  ONGOING: '进行中',
  ARCHIVED: '已归档',
}

const COVER_GRADIENTS: Record<string, string> = {
  'preset-emerald': 'linear-gradient(135deg, #1f5e5b 0%, #2f8a7d 100%)',
  'preset-ocean': 'linear-gradient(135deg, #1e4f78 0%, #2d74b0 100%)',
  'preset-amber': 'linear-gradient(135deg, #9a5b13 0%, #c87b23 100%)',
  'preset-indigo': 'linear-gradient(135deg, #3c3a7d 0%, #5e5bb5 100%)',
  'preset-rose': 'linear-gradient(135deg, #7d2d45 0%, #b04a68 100%)',
  'preset-slate': 'linear-gradient(135deg, #334155 0%, #52627a 100%)',
}

export function formatMobileCourseTerm(term: MobileCourseTerm): string {
  return TERM_LABELS[term] ?? term
}

export function formatMobileCourseSemester(academicYear: number, term: MobileCourseTerm): string {
  return `${academicYear}–${academicYear + 1}学年 ${formatMobileCourseTerm(term)}`
}

export function formatMobileCourseStatus(status: MobileCourseStatus): string {
  return STATUS_LABELS[status] ?? status
}

export function resolveMobileCoverGradient(coverKey?: string | null): string {
  if (coverKey && COVER_GRADIENTS[coverKey]) {
    return COVER_GRADIENTS[coverKey]
  }
  return COVER_GRADIENTS['preset-emerald']
}

export interface MobileCourseListQuery {
  pageNo: number
  pageSize: number
  status?: MobileCourseStatus
}

export function fetchMobileCoursesApi(
  query: MobileCourseListQuery,
): Promise<PageResult<MobileCourseCard>> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http<PageResult<MobileCourseCard>>({
    url: '/api/mobile/courses',
    method: 'GET',
    query: params,
    hideErrorToast: true,
  })
}

export function fetchMobileCourseDetailApi(courseId: string): Promise<MobileCourseDetail> {
  return http<MobileCourseDetail>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export async function leaveMobileCourseApi(courseId: string): Promise<void> {
  await httpRaw<null>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/leave`,
    method: 'POST',
    hideErrorToast: true,
  })
}

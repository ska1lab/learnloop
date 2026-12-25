import type { CommonResult, PageResult } from '@/types/api'
import {
  sanitizeSpreadsheetFormulaText,
  type CourseMemberEventItem,
  type CourseMemberEventPageQuery,
  type CourseMemberItem,
  type CourseMemberLookupResult,
  type CourseStudentImportResult,
  type CourseStudentImportRowResult,
  type CourseStudentPageQuery,
} from '@/types/courseStudents'
import { downloadXlsx, request, requestRaw } from '@/utils/request'
import { loadWriter } from '@/utils/userCredentialsWorkbook'

function sanitizeStudentQuery(query: CourseStudentPageQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
    memberRole: 'STUDENT',
  }
  if (query.memberStatus) {
    params.memberStatus = query.memberStatus
  }
  const className = query.className?.trim()
  if (className) {
    params.className = className
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return params
}

function sanitizeEventQuery(query: CourseMemberEventPageQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {
    pageNo: query.pageNo,
    pageSize: query.pageSize,
  }
  if (query.memberRole) {
    params.memberRole = query.memberRole
  }
  if (query.eventType) {
    params.eventType = query.eventType
  }
  return params
}

export function fetchStudentMembersApi(
  courseId: string,
  query: CourseStudentPageQuery,
  signal?: AbortSignal,
): Promise<PageResult<CourseMemberItem>> {
  return request<PageResult<CourseMemberItem>>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members`,
    method: 'GET',
    params: sanitizeStudentQuery(query),
    signal,
  })
}

export function fetchCourseMemberEventsApi(
  courseId: string,
  query: CourseMemberEventPageQuery,
  signal?: AbortSignal,
): Promise<PageResult<CourseMemberEventItem>> {
  return request<PageResult<CourseMemberEventItem>>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/member-events`,
    method: 'GET',
    params: sanitizeEventQuery(query),
    signal,
  })
}

export function lookupCourseStudentApi(
  courseId: string,
  username: string,
): Promise<CourseMemberLookupResult> {
  return request<CourseMemberLookupResult>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members/lookup`,
    method: 'POST',
    data: {
      username: username.trim(),
      memberRole: 'STUDENT',
    },
  })
}

export function addOrRestoreCourseStudentApi(
  courseId: string,
  payload: {
    userId: string
    username: string
    confirmRestore?: boolean
  },
): Promise<CourseMemberItem> {
  return request<CourseMemberItem>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members`,
    method: 'POST',
    data: {
      userId: payload.userId,
      username: payload.username.trim(),
      memberRole: 'STUDENT',
      confirmRestore: Boolean(payload.confirmRestore),
    },
  })
}

export function removeCourseStudentApi(
  courseId: string,
  userId: string,
): Promise<CommonResult<null>> {
  return requestRaw<null>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members/${encodeURIComponent(userId)}`,
    method: 'DELETE',
  })
}

export function downloadStudentImportTemplateApi(courseId: string): Promise<Blob> {
  return downloadXlsx(`/api/web/courses/${encodeURIComponent(courseId)}/members/import-template`)
}

export function importCourseStudentsApi(
  courseId: string,
  file: File,
): Promise<CourseStudentImportResult> {
  const form = new FormData()
  form.append('file', file)
  return request<CourseStudentImportResult>({
    url: `/api/web/courses/${encodeURIComponent(courseId)}/members/import`,
    method: 'POST',
    data: form,
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000,
  })
}

export async function buildStudentImportFailureWorkbook(
  rows: CourseStudentImportRowResult[],
): Promise<Blob> {
  const { default: write } = await loadWriter()
  const sheetRows = [
    ['Excel行号', '学号', '处理结果', '原因码', '说明'],
    ...rows.map((row) => [
      String(row.rowNumber),
      sanitizeSpreadsheetFormulaText(row.username),
      row.status === 'SKIPPED' ? '跳过' : '失败',
      sanitizeSpreadsheetFormulaText(row.reasonCode),
      sanitizeSpreadsheetFormulaText(row.message),
    ]),
  ]
  return write(
    sheetRows.map((line) => line.map((value) => ({ type: String, value }))),
    {
      columns: [{ width: 12 }, { width: 22 }, { width: 12 }, { width: 24 }, { width: 42 }],
    },
  ).toBlob()
}

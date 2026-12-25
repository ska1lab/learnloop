import type { PageResult } from '@/types/api'
import type {
  UserImportResult,
  CreateUserPayload,
  SystemRoleItem,
  TemporaryPasswordResult,
  UpdateUserPayload,
  UpdateUserRolesPayload,
  UpdateUserStatusPayload,
  UserDetail,
  UserPageQuery,
  UserSummary,
} from '@/types/user'
import { downloadXlsx, request, requestRaw } from '@/utils/request'

function sanitizeQuery(query: UserPageQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {}
  if (typeof query.pageNo === 'number' && Number.isFinite(query.pageNo)) {
    params.pageNo = query.pageNo
  }
  if (typeof query.pageSize === 'number' && Number.isFinite(query.pageSize)) {
    params.pageSize = query.pageSize
  }
  const stringFields: Array<keyof Omit<UserPageQuery, 'pageNo' | 'pageSize'>> = [
    'keyword',
    'userType',
    'status',
    'roleCode',
    'college',
    'major',
    'grade',
    'className',
    'professionalTitle',
  ]
  for (const field of stringFields) {
    const raw = query[field]
    if (typeof raw === 'string') {
      const trimmed = raw.trim()
      if (trimmed) {
        params[field] = trimmed
      }
    }
  }
  return params
}

export function fetchSystemUsersApi(query: UserPageQuery): Promise<PageResult<UserSummary>> {
  return request<PageResult<UserSummary>>({
    url: '/api/web/system/users',
    method: 'GET',
    params: sanitizeQuery(query),
  })
}

export function fetchSystemUserDetailApi(id: string): Promise<UserDetail> {
  return request<UserDetail>({
    url: `/api/web/system/users/${encodeURIComponent(id)}`,
    method: 'GET',
  })
}

export function createSystemUserApi(payload: CreateUserPayload): Promise<TemporaryPasswordResult> {
  return request<TemporaryPasswordResult>({
    url: '/api/web/system/users',
    method: 'POST',
    data: payload,
  })
}

export function resetSystemUserPasswordApi(id: string): Promise<TemporaryPasswordResult> {
  return request<TemporaryPasswordResult>({
    url: `/api/web/system/users/${encodeURIComponent(id)}/reset-password`,
    method: 'POST',
  })
}

export async function updateSystemUserApi(id: string, payload: UpdateUserPayload): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/system/users/${encodeURIComponent(id)}`,
    method: 'PATCH',
    data: payload,
  })
}

export async function updateSystemUserStatusApi(
  id: string,
  payload: UpdateUserStatusPayload,
): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/system/users/${encodeURIComponent(id)}/status`,
    method: 'PUT',
    data: payload,
  })
}

export function fetchSystemRolesApi(): Promise<SystemRoleItem[]> {
  return request<SystemRoleItem[]>({
    url: '/api/web/system/roles',
    method: 'GET',
  })
}

export async function updateSystemUserRolesApi(
  id: string,
  payload: UpdateUserRolesPayload,
): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/system/users/${encodeURIComponent(id)}/roles`,
    method: 'PUT',
    data: payload,
  })
}

export function downloadUserTemplateApi() {
  return downloadXlsx('/api/web/system/users/import-template')
}

export function importSystemUsersApi(file: File) {
  const data = new FormData()
  data.append('file', file)
  return request<UserImportResult>({
    url: '/api/web/system/users/import',
    method: 'POST',
    data,
    headers: { 'Content-Type': undefined },
    timeout: 180000,
  })
}

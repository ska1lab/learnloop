import type { MySessionItem } from '@/types/session'
import type { ChangePasswordPayload, UpdateProfilePayload, UserProfile } from '@/types/user'
import { request, requestRaw } from '@/utils/request'

export function fetchWebProfileApi(): Promise<UserProfile> {
  return request<UserProfile>({
    url: '/api/web/profile',
    method: 'GET',
  })
}

export async function updateWebProfileApi(payload: UpdateProfilePayload): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/profile',
    method: 'PATCH',
    data: payload,
  })
}

export async function changeWebPasswordApi(payload: ChangePasswordPayload): Promise<void> {
  await requestRaw<null>({
    url: '/api/web/profile/change-password',
    method: 'POST',
    data: payload,
  })
}

export function fetchWebMySessionsApi(): Promise<MySessionItem[]> {
  return request<MySessionItem[]>({
    url: '/api/web/profile/sessions',
    method: 'GET',
  })
}

export async function revokeWebMySessionApi(id: string): Promise<void> {
  await requestRaw<null>({
    url: `/api/web/profile/sessions/${encodeURIComponent(id)}`,
    method: 'DELETE',
    withCredentials: true,
  })
}

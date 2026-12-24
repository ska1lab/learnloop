import type { UpdateProfilePayload, UserProfile } from '@/types/user'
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

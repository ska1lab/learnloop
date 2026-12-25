import { request } from '@/utils/request'

export function validateAvatar(file: File) {
  const types: Record<string, string> = {
    jpg: 'image/jpeg',
    jpeg: 'image/jpeg',
    png: 'image/png',
    webp: 'image/webp',
  }
  const ext = file.name.split('.').pop()?.toLowerCase() ?? ''
  if (
    !file.name.includes('.') ||
    types[ext] !== file.type ||
    !file.size ||
    file.size > 2 * 1024 * 1024
  )
    throw new Error('请选择 2 MB 以内的 JPG、PNG 或 WebP 图片')
}

export async function uploadAvatar(file: File, id?: string) {
  validateAvatar(file)
  const data = new FormData()
  data.append('file', file)
  return request<{ avatarUrl: string }>({
    url: id ? '/api/web/system/users/' + id + '/avatar' : '/api/web/profile/avatar',
    method: 'POST',
    data,
    headers: { 'Content-Type': undefined },
  })
}

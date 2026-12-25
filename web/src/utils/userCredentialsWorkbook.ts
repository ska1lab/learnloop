import type { ImportCredential } from '@/types/user'

export const loadWriter = () => import('write-excel-file/universal-single-thread')

export async function credentialsWorkbook(credentials: ImportCredential[]) {
  const { default: write } = await loadWriter()
  const rows = [
    ['登录名', '姓名', '用户类型', '临时密码'],
    ...credentials.map((c) => [c.username, c.realName, c.userType, c.temporaryPassword]),
  ]
  return write(
    rows.map((row) => row.map((value) => ({ type: String, value }))),
    {
      columns: [{ width: 24 }, { width: 20 }, { width: 16 }, { width: 32 }],
    },
  ).toBlob()
}

export function saveWorkbook(blob: Blob, filename: string) {
  const link = document.createElement('a')
  const url = URL.createObjectURL(blob)
  try {
    link.href = url
    link.download = filename
    link.click()
  } finally {
    setTimeout(() => URL.revokeObjectURL(url), 0)
  }
}

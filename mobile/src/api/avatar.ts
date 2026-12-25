import { onScopeDispose, ref, watch } from 'vue'
import { http } from '@/http/http'
import { useAuthStore } from '@/store/auth'

export function validateAvatar(file: File) {
  const types: Record<string, string> = { jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp' }
  const ext = file.name.split('.').pop()?.toLowerCase() ?? ''
  if (!file.name.includes('.') || types[ext] !== file.type || !file.size || file.size > 2 * 1024 * 1024)
    throw new Error('请选择 2 MB 以内的 JPG、PNG 或 WebP 图片')
}

export function useAvatar() {
  const auth = useAuthStore()
  const preview = ref('')
  const busy = ref(false)
  const error = ref('')
  let disposed = false
  onScopeDispose(() => {
    disposed = true
  })

  watch([() => auth.user?.avatarUrl, () => auth.loginEpoch], async ([url], _, cleanup) => {
    preview.value = ''
    if (!auth.isAuthenticated || auth.isDevPreviewSession || !url || !/^\/api\/mobile\/profile\/avatar\?v=[a-f0-9-]{36}$/.test(url))
      return
    let active = true
    let objectUrl = ''
    cleanup(() => {
      active = false
      if (objectUrl)
        URL.revokeObjectURL(objectUrl)
    })
    try {
      const bytes = await http<ArrayBuffer>({ url, responseType: 'arraybuffer', hideErrorToast: true })
      if (active) {
        objectUrl = URL.createObjectURL(new Blob([bytes], { type: 'image/png' }))
        preview.value = objectUrl
      }
    }
    catch {
      // 文件不可用时保留默认图。
    }
  }, { immediate: true })

  async function upload(file: File) {
    if (disposed || busy.value || !auth.isAuthenticated || auth.isDevPreviewSession)
      return
    const epoch = auth.loginEpoch
    const actorId = auth.user?.id
    busy.value = true
    error.value = ''
    try {
      validateAvatar(file)
      const result = await http<{ avatarUrl: string }>({
        url: '/api/mobile/profile/avatar',
        method: 'POST',
        uploadFile: file,
        hideErrorToast: true,
      })
      if (auth.user && auth.user.id === actorId && epoch === auth.loginEpoch)
        auth.user.avatarUrl = result.avatarUrl
    }
    catch (err) {
      error.value = err instanceof Error ? err.message : '上传失败，请重试'
    }
    finally {
      busy.value = false
    }
  }

  function chooseAvatar() {
    const input = document.createElement('input')
    input.type = 'file'
    input.accept = 'image/jpeg,image/png,image/webp'
    input.onchange = () => {
      if (input.files?.[0])
        void upload(input.files[0])
    }
    input.click()
  }

  return { preview, busy, error, chooseAvatar, upload }
}

import type { MobileMySession } from '@/api/profile'
import { computed, ref } from 'vue'
import { logoutAllMobileApi } from '@/api/auth'
import { fetchMobileMySessionsApi, revokeMobileMySessionApi } from '@/api/profile'
import { useAuthStore } from '@/store/auth'

export function formatSessionTime(iso: string | null | undefined): string {
  if (!iso) {
    return '—'
  }
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) {
    return iso
  }
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
}

export function useMobileDevices() {
  const authStore = useAuthStore()

  const sessions = ref<MobileMySession[]>([])
  const loading = ref(false)
  const loadError = ref('')
  const actionError = ref('')
  const revokingSessionId = ref<string | null>(null)
  const loggingOutAll = ref(false)

  const busy = computed(() => loading.value || Boolean(revokingSessionId.value) || loggingOutAll.value)

  async function loadSessions(): Promise<void> {
    if (authStore.isDevPreviewSession) {
      sessions.value = []
      loadError.value = ''
      return
    }
    loading.value = true
    loadError.value = ''
    actionError.value = ''
    try {
      sessions.value = await fetchMobileMySessionsApi()
    }
    catch (err) {
      loadError.value = err instanceof Error && err.message ? err.message : '加载登录设备失败，请重试'
    }
    finally {
      loading.value = false
    }
  }

  async function revokeSession(item: MobileMySession): Promise<boolean> {
    if (revokingSessionId.value || loggingOutAll.value || authStore.isDevPreviewSession) {
      return false
    }
    actionError.value = ''
    revokingSessionId.value = item.id
    const isCurrent = item.current || (Boolean(authStore.sessionId) && item.id === authStore.sessionId)
    const snapshot = {
      loginEpoch: authStore.loginEpoch,
      sessionId: authStore.sessionId,
    }

    try {
      await revokeMobileMySessionApi(item.id)
    }
    catch (err) {
      actionError.value = err instanceof Error && err.message ? err.message : '退出该设备失败，请重试'
      revokingSessionId.value = null
      return false
    }

    if (isCurrent) {
      try {
        const cleared = await authStore.clearLocalSessionAfterRevoke(snapshot)
        if (cleared) {
          uni.reLaunch({
            url: '/pages/login/index?reason=session-revoked',
          })
        }
      }
      finally {
        revokingSessionId.value = null
      }
      return true
    }

    revokingSessionId.value = null
    uni.showToast({
      title: '已退出选定设备',
      icon: 'success',
    })
    await loadSessions()
    return true
  }

  async function logoutAll(): Promise<boolean> {
    if (revokingSessionId.value || loggingOutAll.value || authStore.isDevPreviewSession) {
      return false
    }
    actionError.value = ''
    loggingOutAll.value = true
    const snapshot = {
      loginEpoch: authStore.loginEpoch,
      sessionId: authStore.sessionId,
    }

    try {
      await logoutAllMobileApi()
    }
    catch (err) {
      actionError.value = err instanceof Error && err.message ? err.message : '退出全部设备失败，请重试'
      loggingOutAll.value = false
      return false
    }

    try {
      const cleared = await authStore.clearLocalSessionAfterRevoke(snapshot)
      if (cleared) {
        uni.showToast({
          title: '已退出全部设备',
          icon: 'success',
        })
        uni.reLaunch({
          url: '/pages/login/index?reason=logout-all',
        })
      }
    }
    finally {
      loggingOutAll.value = false
    }
    return true
  }

  return {
    sessions,
    loading,
    loadError,
    actionError,
    revokingSessionId,
    loggingOutAll,
    busy,
    loadSessions,
    revokeSession,
    logoutAll,
    formatSessionTime,
  }
}

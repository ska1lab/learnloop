import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  clearStoredSession,
  createDevPlaceholderToken,
  isDevAuthEnabled as checkDevAuthEnabled,
  readStoredSession,
  writeStoredSession,
  type AuthSessionKind,
  type UserInfo,
  type UserRole,
} from '@/utils/session'

export type { AuthSessionKind, UserInfo, UserRole }

export interface LoginPayload {
  username: string
  password: string
  role: UserRole
}

export const useAuthStore = defineStore('auth', () => {
  const isDevAuthEnabled = computed(() => checkDevAuthEnabled())
  const initialSession = readStoredSession({ allowDevPreview: isDevAuthEnabled.value })

  const accessToken = ref<string>(initialSession?.accessToken ?? '')
  const user = ref<UserInfo | null>(initialSession?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialSession?.kind ?? null)
  const sessionVersion = ref<number>(initialSession ? 1 : 0)
  let lastInvalidatedVersion = -1

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')

  function setSession(token: string, info: UserInfo, kind: AuthSessionKind) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionVersion.value += 1
    writeStoredSession(token, info)
  }

  function resetMemoryState() {
    accessToken.value = ''
    user.value = null
    sessionKind.value = null
    sessionVersion.value += 1
  }

  function clearSession(expectedAccessToken?: string) {
    resetMemoryState()
    if (expectedAccessToken) {
      clearStoredSession(expectedAccessToken)
    }
  }

  /**
   * TODO: 对接 POST /api/web/auth/login
   * 当前后端仅完成工程化底座（无业务登录接口）。
   * 仅在开发环境（import.meta.env.DEV === true）且 VITE_ENABLE_DEV_AUTH === 'true' 时启用本地占位预览登录。
   */
  async function login(payload: LoginPayload): Promise<UserInfo> {
    if (!import.meta.env.DEV || !isDevAuthEnabled.value) {
      throw new Error('当前环境登录功能暂不可用（后端 POST /api/web/auth/login 尚未接入）')
    }

    const username = payload.username.trim()
    const password = payload.password

    if (!username || !password) {
      throw new Error('请输入账号和密码')
    }

    await new Promise((resolve) => setTimeout(resolve, 260))

    const roleLabel = payload.role === 'admin' ? '管理员预览' : '教师预览'
    const mockUser: UserInfo = {
      username,
      displayName: `${username}（${roleLabel}）`,
      role: payload.role,
    }
    const devPlaceholderToken = createDevPlaceholderToken(payload.role)

    setSession(devPlaceholderToken, mockUser, 'dev-preview')
    return mockUser
  }

  function logout() {
    clearSession(accessToken.value)
  }

  /**
   * 处理请求层上报的 401 会话失效通知。
   * 返回 true 表示当前会话确因本次失效被清理，调用方应执行一次登录页跳转；
   * 并发 401、已退出状态或来自旧会话请求的延迟 401 将返回 false。
   * 清理持久化凭据前会校验 localStorage 中仍为待清理 Token，避免跨标签页误删新会话。
   */
  function invalidateSession(requestAccessToken?: string): boolean {
    const activeToken = accessToken.value
    if (!activeToken || !isAuthenticated.value) {
      return false
    }
    if (requestAccessToken !== activeToken) {
      return false
    }
    if (lastInvalidatedVersion === sessionVersion.value) {
      return false
    }
    lastInvalidatedVersion = sessionVersion.value
    clearSession(activeToken)
    return true
  }

  return {
    accessToken,
    user,
    sessionKind,
    isAuthenticated,
    isDevAuthEnabled,
    isDevPreviewSession,
    login,
    logout,
    invalidateSession,
  }
})

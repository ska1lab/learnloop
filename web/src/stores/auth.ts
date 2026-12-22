import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  cancelPasswordChangeWebApi,
  changeRequiredPasswordWebApi,
  fetchMeApi,
  loginWebApi,
  logoutWebApi,
} from '@/api/auth'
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
  role?: UserRole
}

export const useAuthStore = defineStore('auth', () => {
  const isDevAuthEnabled = computed(() => checkDevAuthEnabled())
  // 真实会话仅存内存；仅开发预览模式读取本地占位会话，禁用时顺带清理历史 dev-local-* 残留
  const storedSession = readStoredSession({ allowDevPreview: isDevAuthEnabled.value })
  const initialSession = isDevAuthEnabled.value ? storedSession : null

  const accessToken = ref<string>(initialSession?.accessToken ?? '')
  const user = ref<UserInfo | null>(initialSession?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialSession?.kind ?? null)
  const sessionVersion = ref<number>(initialSession ? 1 : 0)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  let lastInvalidatedVersion = -1

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  function setSession(token: string, info: UserInfo, kind: AuthSessionKind) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionVersion.value += 1
    if (kind === 'dev-preview') {
      writeStoredSession(token, info)
    }
  }

  function resetMemoryState() {
    accessToken.value = ''
    user.value = null
    sessionKind.value = null
    sessionVersion.value += 1
  }

  function clearSession(expectedAccessToken?: string, clearStorage = false) {
    resetMemoryState()
    if (clearStorage && expectedAccessToken) {
      clearStoredSession(expectedAccessToken)
    }
  }

  async function login(payload: LoginPayload): Promise<UserInfo> {
    const username = payload.username.trim()
    const password = payload.password

    if (!username || !password) {
      throw new Error('请输入账号和密码')
    }

    if (import.meta.env.DEV && isDevAuthEnabled.value && payload.role) {
      await new Promise((resolve) => setTimeout(resolve, 120))
      const roleLabel = payload.role === 'admin' ? '管理员预览' : '教师预览'
      const mockUser: UserInfo = {
        username,
        displayName: `${username}（${roleLabel}）`,
        role: payload.role,
        userType: payload.role,
        roles: [payload.role],
        permissions: [],
      }
      const devPlaceholderToken = createDevPlaceholderToken(payload.role)
      setSession(devPlaceholderToken, mockUser, 'dev-preview')
      return mockUser
    }

    const result = await loginWebApi({ username, password })
    if (result.loginState === 'PASSWORD_CHANGE_REQUIRED') {
      if (!result.changePasswordToken) {
        throw new Error('响应缺少受限改密凭据')
      }
      pendingPasswordChangeToken.value = result.changePasswordToken
      pendingPasswordChangeExpiresIn.value = result.expiresIn
      throw new Error('首次登录或密码已重置，请先修改密码')
    }
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
    if (!result.accessToken) {
      throw new Error('登录响应缺少访问令牌')
    }

    const token = result.accessToken
    const me = await fetchMeApi(token)
    const primaryRole: UserRole =
      me.userType === 'admin' || me.roles.includes('admin') ? 'admin' : 'teacher'
    const resolvedUser: UserInfo = {
      id: me.id,
      username: me.username,
      displayName: me.realName,
      realName: me.realName,
      role: primaryRole,
      userType: me.userType,
      avatarUrl: me.avatarUrl,
      roles: me.roles,
      permissions: me.permissions,
    }
    setSession(token, resolvedUser, 'standard')
    return resolvedUser
  }

  async function completeRequiredPasswordChange(newPassword: string): Promise<void> {
    const token = pendingPasswordChangeToken.value
    if (!token) {
      throw new Error('受限凭据已失效，请重新登录')
    }
    await changeRequiredPasswordWebApi(token, newPassword)
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
  }

  async function cancelRequiredPasswordChange(): Promise<void> {
    const token = pendingPasswordChangeToken.value
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
    if (token) {
      try {
        await cancelPasswordChangeWebApi(token)
      } catch {
        // 凭据已过期或失效时直接回到登录态
      }
    }
  }

  async function logout(): Promise<void> {
    const activeToken = accessToken.value
    const wasPreview = sessionKind.value === 'dev-preview'
    if (activeToken && !wasPreview) {
      try {
        await logoutWebApi(activeToken)
      } catch {
        // 即使后端会话已失效，仍继续清理绑定于本次发起会话的本地内存状态
      }
    }
    if (accessToken.value === activeToken) {
      clearSession(activeToken, wasPreview)
    }
  }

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
    clearSession(activeToken, sessionKind.value === 'dev-preview')
    return true
  }

  return {
    accessToken,
    user,
    sessionKind,
    isAuthenticated,
    isDevAuthEnabled,
    isDevPreviewSession,
    pendingPasswordChangeToken,
    pendingPasswordChangeExpiresIn,
    requiresPasswordChange,
    login,
    logout,
    invalidateSession,
    setSession,
    completeRequiredPasswordChange,
    cancelRequiredPasswordChange,
  }
})

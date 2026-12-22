import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import {
  cancelPasswordChangeMobileApi,
  changeRequiredPasswordMobileApi,
  fetchMobileMeApi,
  loginMobileApi,
  logoutMobileApi,
  refreshMobileApi,
} from '@/api/auth'
import { createMobileAuthSyncChannel, withMobileRefreshLock } from '@/utils/sessionSync'

export type StudentRole = 'student'
export type AuthSessionKind = 'dev-preview' | 'standard'

export interface StudentUser {
  id?: string
  username: string
  realName?: string
  displayName: string
  role: StudentRole
  userType?: 'student'
  avatarUrl?: string | null
  roles?: string[]
  permissions?: string[]
}

export interface LoginPayload {
  username: string
  password: string
}

export const ACCESS_TOKEN_STORAGE_KEY = 'learnloop_mobile_access_token'
export const USER_STORAGE_KEY = 'learnloop_mobile_user'

function readStoredPreviewSession(): { token: string, user: StudentUser } | null {
  const token = uni.getStorageSync(ACCESS_TOKEN_STORAGE_KEY)
  const raw = uni.getStorageSync(USER_STORAGE_KEY)
  if (typeof token !== 'string' || !token.startsWith('dev-mobile-') || !raw) {
    if (token || raw) {
      uni.removeStorageSync(ACCESS_TOKEN_STORAGE_KEY)
      uni.removeStorageSync(USER_STORAGE_KEY)
    }
    return null
  }
  try {
    const parsed = (typeof raw === 'string' ? JSON.parse(raw) : raw) as Partial<StudentUser>
    if (
      typeof parsed.username === 'string'
      && typeof parsed.displayName === 'string'
      && parsed.role === 'student'
    ) {
      return {
        token,
        user: {
          username: parsed.username,
          displayName: parsed.displayName,
          role: parsed.role,
        },
      }
    }
  }
  catch {
    uni.removeStorageSync(USER_STORAGE_KEY)
  }
  return null
}

export const useAuthStore = defineStore('auth', () => {
  const isDevAuthEnabled = computed(
    () => import.meta.env.DEV && import.meta.env.VITE_ENABLE_DEV_AUTH === 'true',
  )
  // 真实会话仅存内存；仅开发预览模式允许读取本地占位会话
  const initialPreview = isDevAuthEnabled.value ? readStoredPreviewSession() : null
  if (!isDevAuthEnabled.value) {
    const staleToken = uni.getStorageSync(ACCESS_TOKEN_STORAGE_KEY)
    if (staleToken) {
      uni.removeStorageSync(ACCESS_TOKEN_STORAGE_KEY)
      uni.removeStorageSync(USER_STORAGE_KEY)
    }
  }

  const accessToken = ref<string>(initialPreview?.token ?? '')
  const user = ref<StudentUser | null>(initialPreview?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialPreview ? 'dev-preview' : null)
  const sessionVersion = ref<number>(initialPreview ? 1 : 0)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  let lastInvalidatedVersion = -1
  let refreshPromise: Promise<string | null> | null = null
  let sessionRestoreAttempted = false

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  const syncChannel = createMobileAuthSyncChannel((msg) => {
    if (msg.type === 'SESSION_REFRESHED' && sessionKind.value === 'standard') {
      if (msg.accessToken && accessToken.value !== msg.accessToken) {
        accessToken.value = msg.accessToken
        sessionVersion.value += 1
      }
    }
    else if (msg.type === 'SESSION_LOGGED_OUT') {
      if (!msg.accessToken || accessToken.value === msg.accessToken) {
        clearSession(false)
      }
    }
  })

  function setSession(token: string, info: StudentUser, kind: AuthSessionKind = 'standard') {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionVersion.value += 1
    if (kind === 'dev-preview') {
      uni.setStorageSync(ACCESS_TOKEN_STORAGE_KEY, token)
      uni.setStorageSync(USER_STORAGE_KEY, JSON.stringify(info))
    }
  }

  function clearSession(clearStorage = false) {
    accessToken.value = ''
    user.value = null
    sessionKind.value = null
    sessionVersion.value += 1
    if (clearStorage) {
      uni.removeStorageSync(ACCESS_TOKEN_STORAGE_KEY)
      uni.removeStorageSync(USER_STORAGE_KEY)
    }
  }

  function invalidateSession(requestAccessToken?: string): boolean {
    const activeToken = accessToken.value
    if (!activeToken || !isAuthenticated.value) {
      return false
    }
    if (requestAccessToken !== undefined && requestAccessToken !== activeToken) {
      return false
    }
    if (lastInvalidatedVersion === sessionVersion.value) {
      return false
    }
    lastInvalidatedVersion = sessionVersion.value
    clearSession(sessionKind.value === 'dev-preview')
    return true
  }

  async function login(payload: LoginPayload): Promise<StudentUser> {
    const username = payload.username.trim()
    const password = payload.password

    if (!username || !password) {
      throw new Error('请输入学号/账号和密码')
    }

    if (isDevAuthEnabled.value) {
      await new Promise(resolve => setTimeout(resolve, 120))
      const mockUser: StudentUser = {
        username,
        displayName: `${username}（学生预览）`,
        role: 'student',
        userType: 'student',
        roles: ['student'],
        permissions: [],
      }
      const devPlaceholderToken = `dev-mobile-student-${Date.now()}`
      setSession(devPlaceholderToken, mockUser, 'dev-preview')
      return mockUser
    }

    const res = await loginMobileApi({ username, password })
    if (res.loginState === 'PASSWORD_CHANGE_REQUIRED') {
      if (!res.changePasswordToken) {
        throw new Error('响应缺少受限改密凭据')
      }
      pendingPasswordChangeToken.value = res.changePasswordToken
      pendingPasswordChangeExpiresIn.value = res.expiresIn
      throw new Error('首次登录或密码已重置，请先修改密码')
    }
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
    if (!res.accessToken) {
      throw new Error('登录响应缺少访问令牌')
    }

    const token = res.accessToken
    const me = await fetchMobileMeApi(token)
    if (me.userType !== 'student') {
      throw new Error('账号或密码错误')
    }
    const student: StudentUser = {
      id: me.id,
      username: me.username,
      realName: me.realName,
      displayName: me.realName,
      role: 'student',
      userType: 'student',
      avatarUrl: me.avatarUrl,
      roles: me.roles,
      permissions: me.permissions,
    }
    setSession(token, student, 'standard')
    return student
  }

  async function completeRequiredPasswordChange(newPassword: string): Promise<void> {
    const token = pendingPasswordChangeToken.value
    if (!token) {
      throw new Error('受限凭据已失效，请重新登录')
    }
    await changeRequiredPasswordMobileApi(token, newPassword)
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
  }

  async function cancelRequiredPasswordChange(): Promise<void> {
    const token = pendingPasswordChangeToken.value
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
    if (token) {
      try {
        await cancelPasswordChangeMobileApi(token)
      }
      catch {
        // 忽略已过期或失效异常
      }
    }
  }

  async function refreshSession(): Promise<string | null> {
    if (isDevPreviewSession.value) {
      return null
    }
    if (!refreshPromise) {
      const startToken = accessToken.value
      const startVersion = sessionVersion.value
      refreshPromise = withMobileRefreshLock(async () => {
        try {
          const res = await refreshMobileApi()
          if (!res.accessToken) {
            return null
          }
          if (sessionVersion.value !== startVersion && accessToken.value !== startToken) {
            return accessToken.value || null
          }
          const me = await fetchMobileMeApi(res.accessToken)
          if (me.userType !== 'student') {
            return null
          }
          setSession(res.accessToken, {
            id: me.id,
            username: me.username,
            realName: me.realName,
            displayName: me.realName,
            role: 'student',
            userType: 'student',
            avatarUrl: me.avatarUrl,
            roles: me.roles,
            permissions: me.permissions,
          }, 'standard')
          syncChannel.post({
            type: 'SESSION_REFRESHED',
            accessToken: res.accessToken,
            expiresIn: res.expiresIn,
            sessionExpiresAt: res.sessionExpiresAt,
          })
          return res.accessToken
        }
        catch {
          return null
        }
      }).finally(() => {
        refreshPromise = null
      })
    }
    return refreshPromise
  }

  async function restoreSession(): Promise<boolean> {
    if (sessionRestoreAttempted || isAuthenticated.value || isDevAuthEnabled.value) {
      return isAuthenticated.value
    }
    sessionRestoreAttempted = true
    const token = await refreshSession()
    return Boolean(token && isAuthenticated.value)
  }

  async function logout(): Promise<void> {
    const activeToken = accessToken.value
    const wasPreview = sessionKind.value === 'dev-preview'
    if (activeToken && !wasPreview) {
      try {
        await logoutMobileApi(activeToken)
      }
      catch {
        // 忽略网络或已失效异常，仍清理发起时对应的本地内存会话
      }
    }
    if (accessToken.value === activeToken) {
      clearSession(wasPreview)
      if (!wasPreview) {
        syncChannel.post({ type: 'SESSION_LOGGED_OUT', accessToken: activeToken })
      }
    }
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
    setSession,
    clearSession,
    invalidateSession,
    login,
    logout,
    refreshSession,
    restoreSession,
    completeRequiredPasswordChange,
    cancelRequiredPasswordChange,
  }
})

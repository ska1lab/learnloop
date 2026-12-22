import type { MobileRefreshResult } from '@/http/types'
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
import { createHttpError, isMobileApiError } from '@/http/tools/enum'
import { createMobileAuthSyncChannel, withMobileRefreshLock } from '@/utils/sessionSync'

export type StudentRole = 'student'
export type AuthSessionKind = 'dev-preview' | 'standard'
export type AuthStatus = 'initializing' | 'authenticated' | 'unauthenticated' | 'error'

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

function isH5Runtime(): boolean {
  return typeof window !== 'undefined' && typeof document !== 'undefined'
}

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

function classifyRefreshError(err: unknown): MobileRefreshResult {
  if (isMobileApiError(err) && err.type === 'auth') {
    return { status: 'invalid' }
  }
  return { status: 'transient', error: err }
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

  const initialAuthStatus: AuthStatus = initialPreview
    ? 'authenticated'
    : (!isDevAuthEnabled.value && isH5Runtime() ? 'initializing' : 'unauthenticated')

  const accessToken = ref<string>(initialPreview?.token ?? '')
  const user = ref<StudentUser | null>(initialPreview?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialPreview ? 'dev-preview' : null)
  const sessionExpiresAt = ref<string | null>(null)
  const sessionVersion = ref<number>(initialPreview ? 1 : 0)
  const authStatus = ref<AuthStatus>(initialAuthStatus)
  const restoreError = ref<string | null>(null)
  const pendingRestoreTargetUrl = ref<string | null>(null)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  let lastInvalidatedVersion = -1
  let refreshPromise: Promise<MobileRefreshResult> | null = null
  let restorePromise: Promise<AuthStatus> | null = null
  let restoreAttempted = false

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  function applySyncedSession(
    token: string,
    info: StudentUser,
    expiresAt?: string,
  ) {
    accessToken.value = token
    user.value = { ...info }
    sessionKind.value = 'standard'
    sessionExpiresAt.value = expiresAt ?? null
    sessionVersion.value += 1
    authStatus.value = 'authenticated'
    restoreError.value = null
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
  }

  const syncChannel = createMobileAuthSyncChannel((msg) => {
    if (msg.type === 'SESSION_REFRESHED' || msg.type === 'SESSION_LOGGED_IN') {
      if (sessionKind.value === 'dev-preview') {
        return
      }
      if (msg.accessToken && msg.user) {
        applySyncedSession(msg.accessToken, msg.user, msg.sessionExpiresAt)
      }
    }
    else if (msg.type === 'SESSION_LOGGED_OUT') {
      if (typeof msg.accessToken === 'string' && msg.accessToken && accessToken.value === msg.accessToken) {
        clearSession(false)
      }
    }
  })

  function setSession(
    token: string,
    info: StudentUser,
    kind: AuthSessionKind = 'standard',
    expiresAt: string | null = null,
  ) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionExpiresAt.value = expiresAt
    sessionVersion.value += 1
    authStatus.value = 'authenticated'
    restoreError.value = null
    if (kind === 'dev-preview') {
      uni.setStorageSync(ACCESS_TOKEN_STORAGE_KEY, token)
      uni.setStorageSync(USER_STORAGE_KEY, JSON.stringify(info))
    }
  }

  function clearSession(clearStorage = false) {
    accessToken.value = ''
    user.value = null
    sessionKind.value = null
    sessionExpiresAt.value = null
    sessionVersion.value += 1
    authStatus.value = 'unauthenticated'
    restoreError.value = null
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
    // 必须提供非空且与当前会话一致的请求令牌，防止缺失或延迟响应误清活跃会话
    if (!requestAccessToken || requestAccessToken !== activeToken) {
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
    setSession(token, student, 'standard', res.sessionExpiresAt ?? null)
    syncChannel.post({
      type: 'SESSION_LOGGED_IN',
      accessToken: token,
      user: student,
      expiresIn: res.expiresIn,
      sessionExpiresAt: res.sessionExpiresAt,
    })
    return student
  }

  async function completeRequiredPasswordChange(newPassword: string): Promise<void> {
    const token = pendingPasswordChangeToken.value
    if (!token) {
      throw new Error('受限凭据已失效，请重新登录')
    }
    try {
      await changeRequiredPasswordMobileApi(token, newPassword)
      pendingPasswordChangeToken.value = ''
      pendingPasswordChangeExpiresIn.value = 0
    }
    catch (err) {
      if (isMobileApiError(err) && err.code === 100005) {
        pendingPasswordChangeToken.value = ''
        pendingPasswordChangeExpiresIn.value = 0
        throw createHttpError({
          type: 'auth',
          code: 100005,
          statusCode: err.statusCode,
          message: '受限凭据已过期或失效，请重新登录',
          raw: err.raw,
        })
      }
      throw err
    }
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

  async function refreshSession(): Promise<MobileRefreshResult> {
    if (isDevPreviewSession.value) {
      return { status: 'invalid' }
    }
    if (!refreshPromise) {
      const startToken = accessToken.value
      const startVersion = sessionVersion.value
      refreshPromise = withMobileRefreshLock(async (): Promise<MobileRefreshResult> => {
        // 获取锁后复检：若等待期间另一标签页已完成轮换或登出，直接复用结果避免重复刷新
        if (accessToken.value !== startToken) {
          if (accessToken.value) {
            return { status: 'ok', accessToken: accessToken.value }
          }
          return { status: 'invalid' }
        }
        try {
          const res = await refreshMobileApi()
          if (!res.accessToken) {
            return { status: 'invalid' }
          }
          if (sessionVersion.value !== startVersion) {
            return accessToken.value
              ? { status: 'ok', accessToken: accessToken.value }
              : { status: 'invalid' }
          }
          const me = await fetchMobileMeApi(res.accessToken)
          if (me.userType !== 'student') {
            return { status: 'invalid' }
          }
          if (sessionVersion.value !== startVersion) {
            return accessToken.value
              ? { status: 'ok', accessToken: accessToken.value }
              : { status: 'invalid' }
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
          setSession(res.accessToken, student, 'standard', res.sessionExpiresAt ?? null)
          syncChannel.post({
            type: 'SESSION_REFRESHED',
            accessToken: res.accessToken,
            user: student,
            expiresIn: res.expiresIn,
            sessionExpiresAt: res.sessionExpiresAt,
          })
          return { status: 'ok', accessToken: res.accessToken }
        }
        catch (err) {
          return classifyRefreshError(err)
        }
      }).finally(() => {
        refreshPromise = null
      })
    }
    return refreshPromise
  }

  async function restoreSession(): Promise<AuthStatus> {
    if (isAuthenticated.value || isDevAuthEnabled.value) {
      authStatus.value = isAuthenticated.value ? 'authenticated' : 'unauthenticated'
      restoreError.value = null
      return authStatus.value
    }
    if (restorePromise) {
      return restorePromise
    }
    if (restoreAttempted && authStatus.value !== 'initializing') {
      return authStatus.value
    }
    restoreAttempted = true
    authStatus.value = 'initializing'
    restoreError.value = null

    restorePromise = (async (): Promise<AuthStatus> => {
      const result = await refreshSession()
      if (isAuthenticated.value) {
        authStatus.value = 'authenticated'
        restoreError.value = null
        return 'authenticated'
      }
      if (result.status === 'ok') {
        authStatus.value = isAuthenticated.value ? 'authenticated' : 'unauthenticated'
        restoreError.value = null
        return authStatus.value
      }
      if (result.status === 'invalid') {
        authStatus.value = 'unauthenticated'
        restoreError.value = null
        return 'unauthenticated'
      }
      authStatus.value = 'error'
      restoreError.value = result.error instanceof Error && result.error.message
        ? result.error.message
        : '会话恢复失败，请检查网络后重试'
      return 'error'
    })().finally(() => {
      restorePromise = null
    })

    return restorePromise
  }

  async function retryRestoreSession(): Promise<AuthStatus> {
    restoreAttempted = false
    if (authStatus.value === 'error') {
      authStatus.value = 'initializing'
    }
    return restoreSession()
  }

  async function logout(): Promise<void> {
    const activeToken = accessToken.value
    const wasPreview = sessionKind.value === 'dev-preview'
    if (activeToken && !wasPreview) {
      try {
        await logoutMobileApi(activeToken)
      }
      catch (err) {
        // 仅在服务端已判定认证失效时视作退出完成；网络/500/503 等错误保留本地会话并上抛
        if (!(isMobileApiError(err) && err.type === 'auth')) {
          throw err
        }
      }
    }
    if (accessToken.value === activeToken) {
      clearSession(wasPreview)
      if (!wasPreview && activeToken) {
        syncChannel.post({ type: 'SESSION_LOGGED_OUT', accessToken: activeToken })
      }
    }
  }

  function setPendingRestoreTarget(url: string | null) {
    pendingRestoreTargetUrl.value = url && !url.startsWith('/pages/login/index') ? url : null
  }

  function consumePendingRestoreTarget(): string | null {
    const target = pendingRestoreTargetUrl.value
    pendingRestoreTargetUrl.value = null
    return target
  }

  return {
    accessToken,
    user,
    sessionKind,
    sessionExpiresAt,
    sessionVersion,
    authStatus,
    restoreError,
    pendingRestoreTargetUrl,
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
    retryRestoreSession,
    setPendingRestoreTarget,
    consumePendingRestoreTarget,
    completeRequiredPasswordChange,
    cancelRequiredPasswordChange,
  }
})

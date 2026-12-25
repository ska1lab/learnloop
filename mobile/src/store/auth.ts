import type { MobileRefreshResult } from '@/http/types'
import type { MobileAuthSyncMessage } from '@/utils/sessionSync'
import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref } from 'vue'
import {
  cancelPasswordChangeMobileApi,
  changeRequiredPasswordMobileApi,
  fetchMobileMeApi,
  loginMobileApi,
  logoutMobileApi,
  refreshMobileApi,
} from '@/api/auth'
import { createHttpError, isMobileApiError } from '@/http/tools/enum'
import {
  createMobileAuthSyncChannel,
  createMobileSyncSenderId,
  nextMobileSyncOrder,
  withMobileSessionLock,
} from '@/utils/sessionSync'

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

function isSameLoginSession(
  prevSessionId: string | null,
  prevUser: StudentUser | null,
  nextSessionId: string | undefined,
  nextUser: StudentUser,
): boolean {
  if (prevSessionId && nextSessionId) {
    return prevSessionId === nextSessionId
  }
  // 仅一方具备 sessionId 时无法可靠确认同会话，保守判定为新会话以保护可能的新登录
  if (prevSessionId || nextSessionId) {
    return false
  }
  if (prevUser?.id || nextUser.id) {
    return Boolean(prevUser?.id && nextUser.id && prevUser.id === nextUser.id)
  }
  return Boolean(prevUser?.username && prevUser.username === nextUser.username)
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
  const sessionId = ref<string | null>(null)
  const sessionVersion = ref<number>(initialPreview ? 1 : 0)
  const loginEpoch = ref<number>(0)
  const authStatus = ref<AuthStatus>(initialAuthStatus)
  const restoreError = ref<string | null>(null)
  const pendingRestoreTargetUrl = ref<string | null>(null)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  const syncSenderId = createMobileSyncSenderId()
  let lastAppliedSyncOrder = 0
  let lastAppliedSenderId = ''
  let latestLoginAttemptId = 0
  let activeLoginOps = 0
  let lastInvalidatedVersion = -1
  let refreshPromise: Promise<MobileRefreshResult> | null = null
  let logoutPromise: Promise<boolean> | null = null
  let logoutPromiseEpoch = -1
  let restorePromise: Promise<AuthStatus> | null = null
  let restoreAttempted = false

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  function isStaleSyncMessage(msg: MobileAuthSyncMessage): boolean {
    if (typeof msg.syncOrder !== 'number' || !Number.isFinite(msg.syncOrder)) {
      return false
    }
    if (msg.syncOrder < lastAppliedSyncOrder) {
      return true
    }
    if (msg.syncOrder === lastAppliedSyncOrder && msg.senderId && lastAppliedSenderId) {
      if (msg.senderId === lastAppliedSenderId) {
        return true
      }
      if (msg.senderId < lastAppliedSenderId) {
        return true
      }
    }
    return false
  }

  function recordSyncOrder(order?: number, senderId?: string) {
    if (typeof order !== 'number' || !Number.isFinite(order)) {
      return
    }
    if (order > lastAppliedSyncOrder) {
      lastAppliedSyncOrder = order
      lastAppliedSenderId = senderId ?? ''
    }
    else if (
      order === lastAppliedSyncOrder
      && senderId
      && (!lastAppliedSenderId || senderId > lastAppliedSenderId)
    ) {
      lastAppliedSenderId = senderId
    }
  }

  function applySyncedSession(
    token: string,
    info: StudentUser,
    expiresAt?: string,
    isNewLogin = false,
    nextSessionId?: string,
  ) {
    const isSameToken = accessToken.value === token && sessionKind.value === 'standard'
    const sameSession = !isNewLogin
      && Boolean(accessToken.value)
      && isSameLoginSession(sessionId.value, user.value, nextSessionId, info)
    accessToken.value = token
    user.value = {
      ...info,
      ...(info.roles ? { roles: [...info.roles] } : {}),
      ...(info.permissions ? { permissions: [...info.permissions] } : {}),
    }
    sessionKind.value = 'standard'
    sessionExpiresAt.value = expiresAt ?? null
    if (isSameToken) {
      if (nextSessionId) {
        sessionId.value = nextSessionId
      }
    }
    else {
      if (isNewLogin || !sameSession) {
        loginEpoch.value += 1
        sessionId.value = nextSessionId ?? null
      }
      else if (nextSessionId) {
        sessionId.value = nextSessionId
      }
      sessionVersion.value += 1
    }
    authStatus.value = 'authenticated'
    restoreError.value = null
    pendingPasswordChangeToken.value = ''
    pendingPasswordChangeExpiresIn.value = 0
  }

  const syncChannel = createMobileAuthSyncChannel((msg) => {
    if (isStaleSyncMessage(msg)) {
      return
    }
    if (msg.type === 'SESSION_REFRESHED' || msg.type === 'SESSION_LOGGED_IN') {
      if (sessionKind.value === 'dev-preview') {
        return
      }
      if (msg.accessToken && msg.user) {
        recordSyncOrder(msg.syncOrder, msg.senderId)
        applySyncedSession(
          msg.accessToken,
          msg.user,
          msg.sessionExpiresAt,
          msg.type === 'SESSION_LOGGED_IN',
          msg.sessionId,
        )
      }
    }
    else if (msg.type === 'SESSION_LOGGED_OUT') {
      const sameToken = typeof msg.accessToken === 'string'
        && Boolean(msg.accessToken)
        && accessToken.value === msg.accessToken
      const sameSessionId = !msg.sessionId || !sessionId.value || msg.sessionId === sessionId.value
      if (sameToken && sameSessionId) {
        recordSyncOrder(msg.syncOrder, msg.senderId)
        clearSession(false)
      }
    }
  })

  function emitSyncMessage(msg: MobileAuthSyncMessage) {
    const syncOrder = nextMobileSyncOrder(lastAppliedSyncOrder)
    recordSyncOrder(syncOrder, syncSenderId)
    syncChannel.post({
      ...msg,
      syncOrder,
      senderId: syncSenderId,
    })
  }

  onScopeDispose(() => {
    syncChannel.close()
  })

  function applyRefreshedSession(
    token: string,
    info: StudentUser,
    expiresAt: string | null = null,
    nextSessionId: string | null = null,
  ) {
    accessToken.value = token
    user.value = info
    sessionKind.value = 'standard'
    sessionExpiresAt.value = expiresAt
    if (nextSessionId !== null) {
      sessionId.value = nextSessionId
    }
    sessionVersion.value += 1
    authStatus.value = 'authenticated'
    restoreError.value = null
  }

  function setSession(
    token: string,
    info: StudentUser,
    kind: AuthSessionKind = 'standard',
    expiresAt: string | null = null,
    nextSessionId: string | null = null,
  ) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionExpiresAt.value = expiresAt
    sessionId.value = nextSessionId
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
    sessionId.value = null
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

  async function clearLocalSessionAfterRevoke(snapshot?: {
    loginEpoch?: number
    sessionId?: string | null
  }): Promise<boolean> {
    return withMobileSessionLock(async () => {
      if (snapshot) {
        if (snapshot.loginEpoch !== undefined && loginEpoch.value !== snapshot.loginEpoch) {
          return false
        }
        if (snapshot.sessionId && sessionId.value !== snapshot.sessionId) {
          return false
        }
      }
      const tokenToClear = accessToken.value
      const activeSessionId = sessionId.value ?? undefined
      const wasPreview = sessionKind.value === 'dev-preview'
      loginEpoch.value += 1
      clearSession(wasPreview)
      if (tokenToClear) {
        emitSyncMessage({
          type: 'SESSION_LOGGED_OUT',
          accessToken: tokenToClear,
          sessionId: activeSessionId,
        })
      }
      return true
    })
  }

  async function clearSessionAfterPasswordChange(snapshot?: {
    loginEpoch?: number
    sessionId?: string | null
  }): Promise<boolean> {
    return clearLocalSessionAfterRevoke(snapshot)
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

    const attemptId = ++latestLoginAttemptId
    return withMobileSessionLock(async () => {
      if (attemptId !== latestLoginAttemptId) {
        throw new Error('登录状态已变更，请重试')
      }
      const startVersion = sessionVersion.value
      activeLoginOps += 1
      try {
        const res = await loginMobileApi({ username, password })
        if (attemptId !== latestLoginAttemptId || sessionVersion.value !== startVersion) {
          throw new Error('登录状态已变更，请重试')
        }
        if (res.loginState === 'PASSWORD_CHANGE_REQUIRED') {
          if (!res.changePasswordToken) {
            throw new Error('响应缺少受限改密凭据')
          }
          pendingPasswordChangeToken.value = res.changePasswordToken
          pendingPasswordChangeExpiresIn.value = res.expiresIn
          throw new Error('首次登录或密码已重置，请先修改密码')
        }
        if (!res.accessToken) {
          throw new Error('登录响应缺少访问令牌')
        }

        const token = res.accessToken
        const me = await fetchMobileMeApi(token)
        if (attemptId !== latestLoginAttemptId || sessionVersion.value !== startVersion) {
          throw new Error('登录状态已变更，请重试')
        }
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
          roles: [...me.roles],
          permissions: [...me.permissions],
        }
        pendingPasswordChangeToken.value = ''
        pendingPasswordChangeExpiresIn.value = 0
        loginEpoch.value += 1
        setSession(token, student, 'standard', res.sessionExpiresAt ?? null, res.sessionId ?? null)
        emitSyncMessage({
          type: 'SESSION_LOGGED_IN',
          accessToken: token,
          user: {
            ...student,
            ...(student.roles ? { roles: [...student.roles] } : {}),
            ...(student.permissions ? { permissions: [...student.permissions] } : {}),
          },
          expiresIn: res.expiresIn,
          sessionExpiresAt: res.sessionExpiresAt,
          sessionId: res.sessionId,
        })
        return student
      }
      finally {
        activeLoginOps = Math.max(0, activeLoginOps - 1)
      }
    })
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
    if (refreshPromise) {
      return refreshPromise
    }
    // 防止 login 持锁期间 /me 意外触发递归续期导致死锁
    if (activeLoginOps > 0) {
      return { status: 'invalid' }
    }
    const startToken = accessToken.value
    const startVersion = sessionVersion.value
    const startLoginEpoch = loginEpoch.value
    const startSessionId = sessionId.value
    const startUser = user.value
    const resolveChangedSession = (): MobileRefreshResult => {
      if (
        loginEpoch.value === startLoginEpoch
        && (!startSessionId || sessionId.value === startSessionId)
        && accessToken.value
        && isAuthenticated.value
      ) {
        return { status: 'ok', accessToken: accessToken.value }
      }
      return { status: 'invalid' }
    }
    refreshPromise = withMobileSessionLock(async (): Promise<MobileRefreshResult> => {
      // 获取锁后复检：若等待期间另一标签页已完成轮换/登录/登出，直接复用结果避免重复刷新
      if (isDevPreviewSession.value) {
        return { status: 'invalid' }
      }
      if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
        return resolveChangedSession()
      }
      try {
        const res = await refreshMobileApi()
        if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
          return resolveChangedSession()
        }
        if (!res.accessToken) {
          return { status: 'invalid' }
        }
        const me = await fetchMobileMeApi(res.accessToken)
        if (
          isDevPreviewSession.value
          || sessionVersion.value !== startVersion
          || accessToken.value !== startToken
        ) {
          return resolveChangedSession()
        }
        if (me.userType !== 'student') {
          return { status: 'invalid' }
        }
        const student: StudentUser = {
          id: me.id,
          username: me.username,
          realName: me.realName,
          displayName: me.realName,
          role: 'student',
          userType: 'student',
          avatarUrl: me.avatarUrl,
          roles: [...me.roles],
          permissions: [...me.permissions],
        }
        const ownershipChanged = Boolean(startToken)
          && !isSameLoginSession(startSessionId, startUser, res.sessionId, student)
        if (ownershipChanged) {
          loginEpoch.value += 1
          setSession(res.accessToken, student, 'standard', res.sessionExpiresAt ?? null, res.sessionId ?? null)
          // 发送方切换会话 ≠ 所有接收方均发生新登录：广播 SESSION_REFRESHED，由各接收方按自身 sessionId 独立判定归属
          emitSyncMessage({
            type: 'SESSION_REFRESHED',
            accessToken: res.accessToken,
            user: {
              ...student,
              ...(student.roles ? { roles: [...student.roles] } : {}),
              ...(student.permissions ? { permissions: [...student.permissions] } : {}),
            },
            expiresIn: res.expiresIn,
            sessionExpiresAt: res.sessionExpiresAt,
            sessionId: res.sessionId,
          })
          return { status: 'invalid' }
        }
        if (!startToken) {
          loginEpoch.value += 1
          setSession(res.accessToken, student, 'standard', res.sessionExpiresAt ?? null, res.sessionId ?? null)
          emitSyncMessage({
            type: 'SESSION_REFRESHED',
            accessToken: res.accessToken,
            user: {
              ...student,
              ...(student.roles ? { roles: [...student.roles] } : {}),
              ...(student.permissions ? { permissions: [...student.permissions] } : {}),
            },
            expiresIn: res.expiresIn,
            sessionExpiresAt: res.sessionExpiresAt,
            sessionId: res.sessionId,
          })
          return { status: 'ok', accessToken: res.accessToken }
        }
        const resolvedSessionId = res.sessionId ?? startSessionId
        applyRefreshedSession(res.accessToken, student, res.sessionExpiresAt ?? null, resolvedSessionId)
        emitSyncMessage({
          type: 'SESSION_REFRESHED',
          accessToken: res.accessToken,
          user: {
            ...student,
            ...(student.roles ? { roles: [...student.roles] } : {}),
            ...(student.permissions ? { permissions: [...student.permissions] } : {}),
          },
          expiresIn: res.expiresIn,
          sessionExpiresAt: res.sessionExpiresAt,
          sessionId: resolvedSessionId ?? undefined,
        })
        return { status: 'ok', accessToken: res.accessToken }
      }
      catch (err) {
        if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
          return resolveChangedSession()
        }
        return classifyRefreshError(err)
      }
    }).finally(() => {
      refreshPromise = null
    })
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

  async function logout(): Promise<boolean> {
    const startToken = accessToken.value
    const startVersion = sessionVersion.value
    const startLoginEpoch = loginEpoch.value
    const startSessionId = sessionId.value
    const isSameLogoutTarget = (): boolean =>
      loginEpoch.value === startLoginEpoch
      && (startSessionId ? sessionId.value === startSessionId : !sessionId.value)
    const wasPreview = sessionKind.value === 'dev-preview'
    if (wasPreview) {
      if (accessToken.value === startToken && sessionVersion.value === startVersion) {
        clearSession(true)
        return true
      }
      return false
    }
    if (!startToken) {
      return true
    }
    if (logoutPromise && logoutPromiseEpoch === startLoginEpoch) {
      return logoutPromise
    }

    logoutPromiseEpoch = startLoginEpoch
    logoutPromise = withMobileSessionLock(async (): Promise<boolean> => {
      // 新登录 / 账号切换 / 同账号重新登录（含丢广播后刷新发现新 sessionId）都会使旧退出失效
      if (loginEpoch.value !== startLoginEpoch) {
        return false
      }
      const currentToken = accessToken.value
      // 同一次登录已被另一标签页退出或失效（loginEpoch 未推进），按幂等退出完成返回 true 以跳转登录页
      if (!currentToken) {
        return true
      }
      if (!isSameLogoutTarget()) {
        return false
      }
      if (sessionKind.value === 'dev-preview') {
        return false
      }
      try {
        await logoutMobileApi(currentToken)
      }
      catch (err) {
        if (loginEpoch.value !== startLoginEpoch) {
          return false
        }
        if (!accessToken.value) {
          return true
        }
        if (!isSameLogoutTarget()) {
          return false
        }
        // 仅在服务端已判定认证失效时视作退出完成；网络/500/503 等错误保留本地会话并上抛
        if (!(isMobileApiError(err) && err.type === 'auth')) {
          throw err
        }
      }
      if (loginEpoch.value !== startLoginEpoch) {
        return false
      }
      if (!accessToken.value) {
        return true
      }
      if (!isSameLogoutTarget()) {
        return false
      }
      const tokenToClear = accessToken.value || currentToken
      const activeSessionId = sessionId.value ?? undefined
      clearSession(false)
      emitSyncMessage({
        type: 'SESSION_LOGGED_OUT',
        accessToken: tokenToClear,
        sessionId: activeSessionId,
      })
      return true
    }).finally(() => {
      if (logoutPromiseEpoch === startLoginEpoch) {
        logoutPromise = null
        logoutPromiseEpoch = -1
      }
    })
    return logoutPromise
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
    sessionId,
    sessionVersion,
    loginEpoch,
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
    clearLocalSessionAfterRevoke,
    clearSessionAfterPasswordChange,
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

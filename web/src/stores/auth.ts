import { computed, onScopeDispose, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  cancelPasswordChangeWebApi,
  changeRequiredPasswordWebApi,
  fetchMeApi,
  loginWebApi,
  logoutWebApi,
  refreshWebApi,
} from '@/api/auth'
import { ApiError, isApiError, type RefreshResult } from '@/utils/request'
import {
  createAuthSyncChannel,
  createSyncSenderId,
  nextSyncOrder,
  withSessionLock,
  type AuthSyncMessage,
} from '@/utils/sessionSync'
import {
  clearStoredSession,
  createDevPlaceholderToken,
  isDevAuthEnabled as checkDevAuthEnabled,
  isValidUserInfo,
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

const PASSWORD_CHANGE_TOKEN_INVALID_CODE = 100005

function clonePlainUser(info: UserInfo): UserInfo {
  return {
    ...info,
    ...(info.roles ? { roles: [...info.roles] } : {}),
    ...(info.permissions ? { permissions: [...info.permissions] } : {}),
  }
}

function isSameLoginSession(
  prevSessionId: string | undefined,
  prevUser: UserInfo | null,
  nextSessionId: string | undefined,
  nextUser: UserInfo,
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
  const isDevAuthEnabled = computed(() => checkDevAuthEnabled())
  // 真实会话仅存内存；仅开发预览模式读取本地占位会话，禁用时顺带清理历史 dev-local-* 残留
  const storedSession = readStoredSession({ allowDevPreview: isDevAuthEnabled.value })
  const initialSession = isDevAuthEnabled.value ? storedSession : null

  const accessToken = ref<string>(initialSession?.accessToken ?? '')
  const user = ref<UserInfo | null>(initialSession?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialSession?.kind ?? null)
  const sessionExpiresAt = ref<string | undefined>(undefined)
  const sessionId = ref<string | undefined>(undefined)
  const sessionVersion = ref<number>(initialSession ? 1 : 0)
  const loginEpoch = ref<number>(0)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  const syncSenderId = createSyncSenderId()
  let lastAppliedSyncOrder = 0
  let lastAppliedSenderId = ''
  let latestLoginAttemptId = 0
  let activeLoginOps = 0
  let lastInvalidatedVersion = -1
  let refreshPromise: Promise<RefreshResult> | null = null
  let logoutPromise: Promise<boolean> | null = null
  let logoutPromiseEpoch = -1
  let sessionRestoreAttempted = false

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  function isStaleSyncMessage(msg: AuthSyncMessage): boolean {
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
    } else if (
      order === lastAppliedSyncOrder &&
      senderId &&
      (!lastAppliedSenderId || senderId > lastAppliedSenderId)
    ) {
      lastAppliedSenderId = senderId
    }
  }

  function emitSyncMessage(msg: AuthSyncMessage) {
    const syncOrder = nextSyncOrder(lastAppliedSyncOrder)
    recordSyncOrder(syncOrder, syncSenderId)
    syncChannel.post({
      ...msg,
      syncOrder,
      senderId: syncSenderId,
    })
  }

  const syncChannel = createAuthSyncChannel((msg) => {
    if (isStaleSyncMessage(msg)) {
      return
    }
    if (msg.type === 'SESSION_REFRESHED' || msg.type === 'SESSION_LOGGED_IN') {
      if (sessionKind.value === 'dev-preview') {
        return
      }
      if (!msg.accessToken || !isValidUserInfo(msg.user)) {
        return
      }
      recordSyncOrder(msg.syncOrder, msg.senderId)
      const nextUser = clonePlainUser(msg.user)
      pendingPasswordChangeToken.value = ''
      pendingPasswordChangeExpiresIn.value = 0
      if (accessToken.value === msg.accessToken && sessionKind.value === 'standard') {
        user.value = nextUser
        sessionExpiresAt.value = msg.sessionExpiresAt
        if (msg.sessionId) {
          sessionId.value = msg.sessionId
        }
        return
      }
      if (msg.type === 'SESSION_LOGGED_IN') {
        loginEpoch.value += 1
        setSession(msg.accessToken, nextUser, 'standard', msg.sessionExpiresAt, msg.sessionId)
        return
      }
      const sameSession =
        Boolean(accessToken.value) &&
        isSameLoginSession(sessionId.value, user.value, msg.sessionId, nextUser)
      if (sameSession) {
        applyRefreshedSession(
          msg.accessToken,
          nextUser,
          msg.sessionExpiresAt,
          msg.sessionId ?? sessionId.value,
        )
        return
      }
      loginEpoch.value += 1
      setSession(msg.accessToken, nextUser, 'standard', msg.sessionExpiresAt, msg.sessionId)
    } else if (msg.type === 'SESSION_LOGGED_OUT') {
      const sameToken =
        typeof msg.accessToken === 'string' &&
        Boolean(msg.accessToken) &&
        accessToken.value === msg.accessToken
      const sameSessionId = !msg.sessionId || !sessionId.value || msg.sessionId === sessionId.value
      if (sameToken && sameSessionId) {
        recordSyncOrder(msg.syncOrder, msg.senderId)
        clearSession(accessToken.value, false)
      }
    }
  })

  onScopeDispose(() => {
    syncChannel.close()
  })

  function applyRefreshedSession(
    token: string,
    info: UserInfo,
    expiresAt?: string,
    nextSessionId?: string,
  ) {
    accessToken.value = token
    user.value = info
    sessionKind.value = 'standard'
    sessionExpiresAt.value = expiresAt
    if (nextSessionId !== undefined) {
      sessionId.value = nextSessionId
    }
    sessionVersion.value += 1
  }

  function setSession(
    token: string,
    info: UserInfo,
    kind: AuthSessionKind,
    expiresAt?: string,
    nextSessionId?: string,
  ) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionExpiresAt.value = expiresAt
    sessionId.value = nextSessionId
    sessionVersion.value += 1
    if (kind === 'dev-preview') {
      writeStoredSession(token, info)
    }
  }

  function resetMemoryState() {
    accessToken.value = ''
    user.value = null
    sessionKind.value = null
    sessionExpiresAt.value = undefined
    sessionId.value = undefined
    sessionVersion.value += 1
  }

  function clearSession(expectedAccessToken?: string, clearStorage = false) {
    resetMemoryState()
    if (clearStorage && expectedAccessToken) {
      clearStoredSession(expectedAccessToken)
    }
  }

  async function fetchUserInfo(token: string): Promise<UserInfo> {
    const me = await fetchMeApi(token)
    const primaryRole: UserRole =
      me.userType === 'admin' || me.roles.includes('admin') ? 'admin' : 'teacher'
    return {
      id: me.id,
      username: me.username,
      displayName: me.realName,
      realName: me.realName,
      role: primaryRole,
      userType: me.userType,
      avatarUrl: me.avatarUrl,
      roles: [...me.roles],
      permissions: [...me.permissions],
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

    const attemptId = ++latestLoginAttemptId
    return withSessionLock(async () => {
      if (attemptId !== latestLoginAttemptId) {
        throw new Error('登录状态已变更，请重试')
      }
      const startVersion = sessionVersion.value
      activeLoginOps += 1
      try {
        const result = await loginWebApi({ username, password })
        if (attemptId !== latestLoginAttemptId || sessionVersion.value !== startVersion) {
          throw new Error('登录状态已变更，请重试')
        }
        if (result.loginState === 'PASSWORD_CHANGE_REQUIRED') {
          if (!result.changePasswordToken) {
            throw new Error('响应缺少受限改密凭据')
          }
          pendingPasswordChangeToken.value = result.changePasswordToken
          pendingPasswordChangeExpiresIn.value = result.expiresIn
          throw new Error('首次登录或密码已重置，请先修改密码')
        }
        if (!result.accessToken) {
          throw new Error('登录响应缺少访问令牌')
        }

        const token = result.accessToken
        const resolvedUser = await fetchUserInfo(token)
        if (attemptId !== latestLoginAttemptId || sessionVersion.value !== startVersion) {
          throw new Error('登录状态已变更，请重试')
        }
        pendingPasswordChangeToken.value = ''
        pendingPasswordChangeExpiresIn.value = 0
        loginEpoch.value += 1
        setSession(token, resolvedUser, 'standard', result.sessionExpiresAt, result.sessionId)
        emitSyncMessage({
          type: 'SESSION_LOGGED_IN',
          accessToken: token,
          user: clonePlainUser(resolvedUser),
          expiresIn: result.expiresIn,
          sessionExpiresAt: result.sessionExpiresAt,
          sessionId: result.sessionId,
        })
        return resolvedUser
      } finally {
        activeLoginOps = Math.max(0, activeLoginOps - 1)
      }
    })
  }

  async function completeRequiredPasswordChange(newPassword: string): Promise<void> {
    const token = pendingPasswordChangeToken.value
    if (!token) {
      throw new ApiError({
        kind: 'unauthorized',
        code: PASSWORD_CHANGE_TOKEN_INVALID_CODE,
        businessCode: PASSWORD_CHANGE_TOKEN_INVALID_CODE,
        message: '受限凭据已过期或失效，请重新登录',
      })
    }
    try {
      await changeRequiredPasswordWebApi(token, newPassword)
    } catch (error) {
      if (isApiError(error) && error.code === PASSWORD_CHANGE_TOKEN_INVALID_CODE) {
        pendingPasswordChangeToken.value = ''
        pendingPasswordChangeExpiresIn.value = 0
        throw new ApiError({
          kind: 'unauthorized',
          code: PASSWORD_CHANGE_TOKEN_INVALID_CODE,
          httpStatus: error.httpStatus,
          businessCode: PASSWORD_CHANGE_TOKEN_INVALID_CODE,
          message: '受限凭据已过期或失效，请重新登录',
        })
      }
      throw error
    }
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

  async function refreshSession(): Promise<RefreshResult> {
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
    const resolveChangedSession = (): RefreshResult => {
      if (
        loginEpoch.value === startLoginEpoch &&
        (!startSessionId || sessionId.value === startSessionId) &&
        accessToken.value &&
        isAuthenticated.value
      ) {
        return { status: 'ok', accessToken: accessToken.value }
      }
      return { status: 'invalid' }
    }
    refreshPromise = withSessionLock(async (): Promise<RefreshResult> => {
      // 获取跨标签锁后二次校验：若等待期间其他标签已完成续期/登录/登出，绝不重复消耗 refresh cookie
      if (isDevPreviewSession.value) {
        return { status: 'invalid' }
      }
      if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
        return resolveChangedSession()
      }

      try {
        const result = await refreshWebApi()
        if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
          return resolveChangedSession()
        }
        if (!result.accessToken) {
          return { status: 'invalid' }
        }
        const resolvedUser = await fetchUserInfo(result.accessToken)
        if (
          isDevPreviewSession.value ||
          sessionVersion.value !== startVersion ||
          accessToken.value !== startToken
        ) {
          return resolveChangedSession()
        }
        const ownershipChanged =
          Boolean(startToken) &&
          !isSameLoginSession(startSessionId, startUser, result.sessionId, resolvedUser)
        if (ownershipChanged) {
          loginEpoch.value += 1
          setSession(
            result.accessToken,
            resolvedUser,
            'standard',
            result.sessionExpiresAt,
            result.sessionId,
          )
          // 发送方切换会话 ≠ 所有接收方均发生新登录：广播 SESSION_REFRESHED，由各接收方按自身 sessionId 独立判定归属
          emitSyncMessage({
            type: 'SESSION_REFRESHED',
            accessToken: result.accessToken,
            user: clonePlainUser(resolvedUser),
            expiresIn: result.expiresIn,
            sessionExpiresAt: result.sessionExpiresAt,
            sessionId: result.sessionId,
          })
          return { status: 'invalid' }
        }
        if (!startToken) {
          loginEpoch.value += 1
          setSession(
            result.accessToken,
            resolvedUser,
            'standard',
            result.sessionExpiresAt,
            result.sessionId,
          )
          emitSyncMessage({
            type: 'SESSION_REFRESHED',
            accessToken: result.accessToken,
            user: clonePlainUser(resolvedUser),
            expiresIn: result.expiresIn,
            sessionExpiresAt: result.sessionExpiresAt,
            sessionId: result.sessionId,
          })
          return { status: 'ok', accessToken: result.accessToken }
        }
        const resolvedSessionId = result.sessionId ?? startSessionId
        applyRefreshedSession(
          result.accessToken,
          resolvedUser,
          result.sessionExpiresAt,
          resolvedSessionId,
        )
        emitSyncMessage({
          type: 'SESSION_REFRESHED',
          accessToken: result.accessToken,
          user: clonePlainUser(resolvedUser),
          expiresIn: result.expiresIn,
          sessionExpiresAt: result.sessionExpiresAt,
          sessionId: resolvedSessionId,
        })
        return { status: 'ok', accessToken: result.accessToken }
      } catch (error) {
        if (sessionVersion.value !== startVersion || accessToken.value !== startToken) {
          return resolveChangedSession()
        }
        if (isApiError(error) && error.kind === 'unauthorized') {
          return { status: 'invalid' }
        }
        return { status: 'transient', error }
      }
    }).finally(() => {
      refreshPromise = null
    })
    return refreshPromise
  }

  async function restoreSession(): Promise<boolean> {
    if (isAuthenticated.value) {
      sessionRestoreAttempted = true
      return true
    }
    if (sessionRestoreAttempted || isDevAuthEnabled.value) {
      return isAuthenticated.value
    }
    sessionRestoreAttempted = true
    await refreshSession()
    return isAuthenticated.value
  }

  async function logout(): Promise<boolean> {
    const startToken = accessToken.value
    const startVersion = sessionVersion.value
    const startLoginEpoch = loginEpoch.value
    const startSessionId = sessionId.value
    const isSameLogoutTarget = (): boolean =>
      loginEpoch.value === startLoginEpoch &&
      (startSessionId ? sessionId.value === startSessionId : !sessionId.value)
    const wasPreview = sessionKind.value === 'dev-preview'
    if (wasPreview) {
      if (accessToken.value === startToken && sessionVersion.value === startVersion) {
        clearSession(startToken, true)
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
    logoutPromise = withSessionLock(async (): Promise<boolean> => {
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
        await logoutWebApi(currentToken)
      } catch (error) {
        if (loginEpoch.value !== startLoginEpoch) {
          return false
        }
        if (!accessToken.value) {
          return true
        }
        if (!isSameLogoutTarget()) {
          return false
        }
        // 后端确认会话已失效/撤销时幂等清理本地态；临时故障保留会话并向上抛错
        if (!isApiError(error) || error.kind !== 'unauthorized') {
          throw error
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
      const activeUserId = user.value?.id
      const activeSessionId = sessionId.value
      clearSession(tokenToClear, false)
      emitSyncMessage({
        type: 'SESSION_LOGGED_OUT',
        accessToken: tokenToClear,
        userId: activeUserId,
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

  async function clearLocalSessionAfterRevoke(snapshot?: {
    loginEpoch?: number
    sessionId?: string
  }): Promise<boolean> {
    return withSessionLock(async () => {
      if (snapshot) {
        if (snapshot.loginEpoch !== undefined && loginEpoch.value !== snapshot.loginEpoch) {
          return false
        }
        if (snapshot.sessionId && sessionId.value !== snapshot.sessionId) {
          return false
        }
      }
      const tokenToClear = accessToken.value
      const activeUserId = user.value?.id
      const activeSessionId = sessionId.value
      const wasPreview = sessionKind.value === 'dev-preview'
      loginEpoch.value += 1
      clearSession(tokenToClear, wasPreview)
      if (tokenToClear) {
        emitSyncMessage({
          type: 'SESSION_LOGGED_OUT',
          accessToken: tokenToClear,
          userId: activeUserId,
          sessionId: activeSessionId,
        })
      }
      return true
    })
  }

  async function clearSessionAfterPasswordChange(snapshot?: {
    loginEpoch?: number
    sessionId?: string
  }): Promise<boolean> {
    return clearLocalSessionAfterRevoke(snapshot)
  }

  return {
    accessToken,
    user,
    sessionKind,
    sessionExpiresAt,
    sessionId,
    sessionVersion,
    loginEpoch,
    isAuthenticated,
    isDevAuthEnabled,
    isDevPreviewSession,
    pendingPasswordChangeToken,
    pendingPasswordChangeExpiresIn,
    requiresPasswordChange,
    login,
    logout,
    invalidateSession,
    clearLocalSessionAfterRevoke,
    clearSessionAfterPasswordChange,
    setSession,
    refreshSession,
    restoreSession,
    completeRequiredPasswordChange,
    cancelRequiredPasswordChange,
  }
})

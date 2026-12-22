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
import { createAuthSyncChannel, withCrossTabRefreshLock } from '@/utils/sessionSync'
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

export const useAuthStore = defineStore('auth', () => {
  const isDevAuthEnabled = computed(() => checkDevAuthEnabled())
  // 真实会话仅存内存；仅开发预览模式读取本地占位会话，禁用时顺带清理历史 dev-local-* 残留
  const storedSession = readStoredSession({ allowDevPreview: isDevAuthEnabled.value })
  const initialSession = isDevAuthEnabled.value ? storedSession : null

  const accessToken = ref<string>(initialSession?.accessToken ?? '')
  const user = ref<UserInfo | null>(initialSession?.user ?? null)
  const sessionKind = ref<AuthSessionKind | null>(initialSession?.kind ?? null)
  const sessionExpiresAt = ref<string | undefined>(undefined)
  const sessionVersion = ref<number>(initialSession ? 1 : 0)
  const pendingPasswordChangeToken = ref<string>('')
  const pendingPasswordChangeExpiresIn = ref<number>(0)
  let lastInvalidatedVersion = -1
  let refreshPromise: Promise<RefreshResult> | null = null
  let sessionRestoreAttempted = false

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevPreviewSession = computed(() => sessionKind.value === 'dev-preview')
  const requiresPasswordChange = computed(() => Boolean(pendingPasswordChangeToken.value))

  const syncChannel = createAuthSyncChannel((msg) => {
    if (msg.type === 'SESSION_REFRESHED' || msg.type === 'SESSION_LOGGED_IN') {
      if (sessionKind.value === 'dev-preview') {
        return
      }
      if (!msg.accessToken || !isValidUserInfo(msg.user)) {
        return
      }
      const nextUser = clonePlainUser(msg.user)
      if (accessToken.value === msg.accessToken && sessionKind.value === 'standard') {
        user.value = nextUser
        sessionExpiresAt.value = msg.sessionExpiresAt
        return
      }
      setSession(msg.accessToken, nextUser, 'standard', msg.sessionExpiresAt)
    } else if (msg.type === 'SESSION_LOGGED_OUT') {
      if (
        typeof msg.accessToken === 'string' &&
        msg.accessToken &&
        accessToken.value === msg.accessToken
      ) {
        clearSession(accessToken.value, false)
      }
    }
  })

  onScopeDispose(() => {
    syncChannel.close()
  })

  function setSession(token: string, info: UserInfo, kind: AuthSessionKind, expiresAt?: string) {
    accessToken.value = token
    user.value = info
    sessionKind.value = kind
    sessionExpiresAt.value = expiresAt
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
    const resolvedUser = await fetchUserInfo(token)
    setSession(token, resolvedUser, 'standard', result.sessionExpiresAt)
    syncChannel.post({
      type: 'SESSION_LOGGED_IN',
      accessToken: token,
      user: clonePlainUser(resolvedUser),
      expiresIn: result.expiresIn,
      sessionExpiresAt: result.sessionExpiresAt,
    })
    return resolvedUser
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
    if (!refreshPromise) {
      const startToken = accessToken.value
      const startVersion = sessionVersion.value
      refreshPromise = withCrossTabRefreshLock(async (): Promise<RefreshResult> => {
        // 获取跨标签锁后二次校验：若等待期间其他标签已完成续期/登录/登出，绝不重复消耗 refresh cookie
        if (isDevPreviewSession.value) {
          return { status: 'invalid' }
        }
        if (accessToken.value !== startToken) {
          if (accessToken.value && isAuthenticated.value) {
            return { status: 'ok', accessToken: accessToken.value }
          }
          return { status: 'invalid' }
        }

        try {
          const result = await refreshWebApi()
          if (!result.accessToken) {
            return { status: 'invalid' }
          }
          // 若刷新期间已发生新登录或登出，旧刷新结果不得覆盖新会话（包括 startToken === '' 后经历登录再登出的场景）
          if (sessionVersion.value !== startVersion) {
            if (accessToken.value && isAuthenticated.value) {
              return { status: 'ok', accessToken: accessToken.value }
            }
            return { status: 'invalid' }
          }
          const resolvedUser = await fetchUserInfo(result.accessToken)
          if (sessionVersion.value !== startVersion) {
            if (accessToken.value && isAuthenticated.value) {
              return { status: 'ok', accessToken: accessToken.value }
            }
            return { status: 'invalid' }
          }
          setSession(result.accessToken, resolvedUser, 'standard', result.sessionExpiresAt)
          syncChannel.post({
            type: 'SESSION_REFRESHED',
            accessToken: result.accessToken,
            user: clonePlainUser(resolvedUser),
            expiresIn: result.expiresIn,
            sessionExpiresAt: result.sessionExpiresAt,
          })
          return { status: 'ok', accessToken: result.accessToken }
        } catch (error) {
          if (isApiError(error) && error.kind === 'unauthorized') {
            return { status: 'invalid' }
          }
          return { status: 'transient', error }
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
    const result = await refreshSession()
    return result.status === 'ok' && isAuthenticated.value
  }

  async function logout(): Promise<void> {
    const activeToken = accessToken.value
    const wasPreview = sessionKind.value === 'dev-preview'
    if (activeToken && !wasPreview) {
      try {
        await logoutWebApi(activeToken)
      } catch (error) {
        // 后端确认会话已失效/撤销时幂等清理本地态；临时故障保留会话并向上抛错
        if (!isApiError(error) || error.kind !== 'unauthorized') {
          throw error
        }
      }
    }
    if (accessToken.value === activeToken) {
      const activeUserId = user.value?.id
      clearSession(activeToken, wasPreview)
      if (!wasPreview && activeToken) {
        syncChannel.post({
          type: 'SESSION_LOGGED_OUT',
          accessToken: activeToken,
          userId: activeUserId,
        })
      }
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
    sessionExpiresAt,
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
    refreshSession,
    restoreSession,
    completeRequiredPasswordChange,
    cancelRequiredPasswordChange,
  }
})

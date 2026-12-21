import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { ACCESS_TOKEN_STORAGE_KEY, USER_STORAGE_KEY } from '@/utils/request'

export type UserRole = 'teacher' | 'admin'

export interface UserInfo {
  username: string
  displayName: string
  role: UserRole
}

export interface LoginPayload {
  username: string
  password: string
  role: UserRole
}

function readStoredUser(): UserInfo | null {
  const raw = localStorage.getItem(USER_STORAGE_KEY)
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw) as Partial<UserInfo>
    if (
      typeof parsed.username === 'string' &&
      typeof parsed.displayName === 'string' &&
      (parsed.role === 'teacher' || parsed.role === 'admin')
    ) {
      return {
        username: parsed.username,
        displayName: parsed.displayName,
        role: parsed.role,
      }
    }
  } catch {
    localStorage.removeItem(USER_STORAGE_KEY)
  }
  return null
}

export const useAuthStore = defineStore('auth', () => {
  const accessToken = ref<string>(localStorage.getItem(ACCESS_TOKEN_STORAGE_KEY) || '')
  const user = ref<UserInfo | null>(readStoredUser())

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevAuthEnabled = computed(() => import.meta.env.VITE_ENABLE_DEV_AUTH !== 'false')

  function setSession(token: string, info: UserInfo) {
    accessToken.value = token
    user.value = info
    localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, token)
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(info))
  }

  /**
   * TODO: 对接 POST /api/web/auth/login
   * 当前后端仅完成工程化底座（无业务登录接口）。
   * 开发态通过 VITE_ENABLE_DEV_AUTH 控制本地占位登录，用于预览完整登录 -> 工作台 -> 退出流程。
   */
  async function login(payload: LoginPayload): Promise<UserInfo> {
    const username = payload.username.trim()
    const password = payload.password

    if (!username || !password) {
      throw new Error('请输入账号和密码')
    }

    if (!isDevAuthEnabled.value) {
      throw new Error('当前环境已关闭本地占位登录，请先完成 POST /api/web/auth/login 对接')
    }

    await new Promise((resolve) => setTimeout(resolve, 260))

    const roleLabel = payload.role === 'admin' ? '管理员预览' : '教师预览'
    const mockUser: UserInfo = {
      username,
      displayName: `${username}（${roleLabel}）`,
      role: payload.role,
    }
    const devPlaceholderToken = `dev-local-${payload.role}-${Date.now()}`

    setSession(devPlaceholderToken, mockUser)
    return mockUser
  }

  function logout() {
    accessToken.value = ''
    user.value = null
    localStorage.removeItem(ACCESS_TOKEN_STORAGE_KEY)
    localStorage.removeItem(USER_STORAGE_KEY)
  }

  return {
    accessToken,
    user,
    isAuthenticated,
    isDevAuthEnabled,
    login,
    logout,
  }
})

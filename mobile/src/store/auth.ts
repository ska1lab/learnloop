import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

export type StudentRole = 'student'

export interface StudentUser {
  username: string
  displayName: string
  role: StudentRole
}

export interface LoginPayload {
  username: string
  password: string
}

export const ACCESS_TOKEN_STORAGE_KEY = 'learnloop_mobile_access_token'
export const USER_STORAGE_KEY = 'learnloop_mobile_user'

function readStoredUser(): StudentUser | null {
  const raw = uni.getStorageSync(USER_STORAGE_KEY)
  if (!raw) {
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
        username: parsed.username,
        displayName: parsed.displayName,
        role: parsed.role,
      }
    }
  }
  catch {
    uni.removeStorageSync(USER_STORAGE_KEY)
  }
  return null
}

export const useAuthStore = defineStore('auth', () => {
  const accessToken = ref<string>(uni.getStorageSync(ACCESS_TOKEN_STORAGE_KEY) || '')
  const user = ref<StudentUser | null>(readStoredUser())

  const isAuthenticated = computed(() => Boolean(accessToken.value && user.value))
  const isDevAuthEnabled = computed(() => import.meta.env.VITE_ENABLE_DEV_AUTH === 'true')

  function setSession(token: string, info: StudentUser) {
    accessToken.value = token
    user.value = info
    uni.setStorageSync(ACCESS_TOKEN_STORAGE_KEY, token)
    uni.setStorageSync(USER_STORAGE_KEY, JSON.stringify(info))
  }

  function clearSession() {
    accessToken.value = ''
    user.value = null
    uni.removeStorageSync(ACCESS_TOKEN_STORAGE_KEY)
    uni.removeStorageSync(USER_STORAGE_KEY)
  }

  /**
   * TODO: 对接 POST /api/mobile/auth/login
   * 当前后端仅完成工程化底座（尚无学生登录业务接口）。
   * 开发态通过 VITE_ENABLE_DEV_AUTH 控制本地占位登录，用于预览登录 -> Tab -> 退出流程。
   */
  async function login(payload: LoginPayload): Promise<StudentUser> {
    const username = payload.username.trim()
    const password = payload.password

    if (!username || !password) {
      throw new Error('请输入学号/账号和密码')
    }

    if (!isDevAuthEnabled.value) {
      throw new Error('当前环境已关闭本地占位登录，请先完成 POST /api/mobile/auth/login 对接')
    }

    await new Promise(resolve => setTimeout(resolve, 260))

    const mockUser: StudentUser = {
      username,
      displayName: `${username}（学生预览）`,
      role: 'student',
    }
    const devPlaceholderToken = `dev-mobile-student-${Date.now()}`

    setSession(devPlaceholderToken, mockUser)
    return mockUser
  }

  function logout() {
    clearSession()
  }

  return {
    accessToken,
    user,
    isAuthenticated,
    isDevAuthEnabled,
    setSession,
    clearSession,
    login,
    logout,
  }
})

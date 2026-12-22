// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as authApi from '@/api/auth'
import {
  ACCESS_TOKEN_STORAGE_KEY,
  USER_STORAGE_KEY,
  useAuthStore,
} from '@/store/auth'

describe('mobile student auth store', () => {
  beforeEach(() => {
    uni.removeStorageSync(ACCESS_TOKEN_STORAGE_KEY)
    uni.removeStorageSync(USER_STORAGE_KEY)
    setActivePinia(createPinia())
    vi.stubEnv('VITE_ENABLE_DEV_AUTH', 'false')
  })

  afterEach(() => {
    vi.unstubAllEnvs()
    vi.restoreAllMocks()
  })

  it('logs in with leading-zero student ID into memory only and logs out bound session', async () => {
    const loginSpy = vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'mob-opaque-token-1',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-05T08:00:00Z',
    })
    const meSpy = vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '2001',
      username: '002023001001',
      realName: '王同学',
      userType: 'student',
      avatarUrl: null,
      roles: ['student'],
      permissions: [],
    })
    const logoutSpy = vi.spyOn(authApi, 'logoutMobileApi').mockResolvedValue()

    const authStore = useAuthStore()
    const user = await authStore.login({
      username: ' 002023001001 ',
      password: 'StudentPassword-2026!',
    })

    expect(loginSpy).toHaveBeenCalledWith({
      username: '002023001001',
      password: 'StudentPassword-2026!',
    })
    expect(meSpy).toHaveBeenCalledWith('mob-opaque-token-1')
    expect(user.username).toBe('002023001001')
    expect(user.realName).toBe('王同学')
    expect(authStore.isAuthenticated).toBe(true)
    // 真实访问令牌与用户信息仅存内存
    expect(uni.getStorageSync(ACCESS_TOKEN_STORAGE_KEY)).toBe('')
    expect(uni.getStorageSync(USER_STORAGE_KEY)).toBe('')

    await authStore.logout()
    expect(logoutSpy).toHaveBeenCalledWith('mob-opaque-token-1')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
  })

  it('rejects non-student /auth/me payload without creating session', async () => {
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'AUTHENTICATED',
      accessToken: 'bad-role-token',
      expiresIn: 1800,
    })
    vi.spyOn(authApi, 'fetchMobileMeApi').mockResolvedValue({
      id: '99',
      username: 'T10001',
      realName: '张老师',
      userType: 'teacher',
      avatarUrl: null,
      roles: ['teacher'],
      permissions: [],
    })

    const authStore = useAuthStore()
    await expect(
      authStore.login({ username: 'T10001', password: 'Password-2026!' }),
    ).rejects.toThrow('账号或密码错误')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.accessToken).toBe('')
  })

  it('does not invalidate newer session on stale token 401', () => {
    const authStore = useAuthStore()
    authStore.setSession('new-mob-token', {
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })

    expect(authStore.invalidateSession('old-mob-token')).toBe(false)
    expect(authStore.isAuthenticated).toBe(true)
    expect(authStore.accessToken).toBe('new-mob-token')

    expect(authStore.invalidateSession('new-mob-token')).toBe(true)
    expect(authStore.isAuthenticated).toBe(false)
  })

  it('tracks restricted password-change token in memory and supports change/cancel', async () => {
    vi.spyOn(authApi, 'loginMobileApi').mockResolvedValue({
      loginState: 'PASSWORD_CHANGE_REQUIRED',
      changePasswordToken: 'mob-pwchg-token',
      expiresIn: 600,
    })
    const changeSpy = vi.spyOn(authApi, 'changeRequiredPasswordMobileApi').mockResolvedValue()
    const cancelSpy = vi.spyOn(authApi, 'cancelPasswordChangeMobileApi').mockResolvedValue()

    const authStore = useAuthStore()
    await expect(
      authStore.login({ username: '002023001001', password: 'temp-password' }),
    ).rejects.toThrow('修改密码')
    expect(authStore.isAuthenticated).toBe(false)
    expect(authStore.requiresPasswordChange).toBe(true)
    expect(uni.getStorageSync(ACCESS_TOKEN_STORAGE_KEY)).toBe('')

    await authStore.completeRequiredPasswordChange('my new student passphrase 2026')
    expect(changeSpy).toHaveBeenCalledWith('mob-pwchg-token', 'my new student passphrase 2026')
    expect(authStore.requiresPasswordChange).toBe(false)

    await expect(
      authStore.login({ username: '002023001001', password: 'temp-password' }),
    ).rejects.toThrow('修改密码')
    await authStore.cancelRequiredPasswordChange()
    expect(cancelSpy).toHaveBeenCalledWith('mob-pwchg-token')
    expect(authStore.requiresPasswordChange).toBe(false)
  })
})

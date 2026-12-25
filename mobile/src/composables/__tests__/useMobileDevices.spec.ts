import type { MobileMySession } from '@/api/profile'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { logoutAllMobileApi } from '@/api/auth'
import { fetchMobileMySessionsApi, revokeMobileMySessionApi } from '@/api/profile'
import { useMobileDevices } from '@/composables/useMobileDevices'
import { useAuthStore } from '@/store/auth'

vi.mock('@/api/profile', () => ({
  fetchMobileMySessionsApi: vi.fn(),
  revokeMobileMySessionApi: vi.fn(),
}))

vi.mock('@/api/auth', () => ({
  loginMobileApi: vi.fn(),
  refreshMobileApi: vi.fn(),
  logoutMobileApi: vi.fn(),
  logoutAllMobileApi: vi.fn(),
  fetchMobileMeApi: vi.fn(),
  changeRequiredPasswordMobileApi: vi.fn(),
  cancelPasswordChangeMobileApi: vi.fn(),
}))

const mockedFetchSessions = vi.mocked(fetchMobileMySessionsApi)
const mockedRevokeSession = vi.mocked(revokeMobileMySessionApi)
const mockedLogoutAll = vi.mocked(logoutAllMobileApi)

const studentSessions: MobileMySession[] = [
  {
    id: '2001',
    clientType: 'Mobile',
    deviceInfo: 'Safari · iOS',
    maskedIp: '192.168.*.*',
    loginAt: '2026-12-25T02:00:00Z',
    lastActiveAt: '2026-12-25T02:10:00Z',
    expiresAt: '2027-01-08T02:00:00Z',
    current: true,
  },
  {
    id: '2002',
    clientType: 'Mobile',
    deviceInfo: 'Chrome · Android',
    maskedIp: '10.20.*.*',
    loginAt: '2026-12-24T08:00:00Z',
    lastActiveAt: '2026-12-24T09:00:00Z',
    expiresAt: '2027-01-07T08:00:00Z',
    current: false,
  },
]

describe('useMobileDevices', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    mockedFetchSessions.mockReset()
    mockedRevokeSession.mockReset()
    mockedLogoutAll.mockReset()
    vi.restoreAllMocks()

    const auth = useAuthStore()
    auth.setSession(
      'mobile-active-token',
      {
        id: '101',
        username: '2026001001',
        realName: '李同学',
        displayName: '李同学',
        role: 'student',
        userType: 'student',
        roles: ['student'],
        permissions: [],
      },
      'standard',
      null,
      '2001',
    )
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('loads own sessions and skips loading in dev preview mode', async () => {
    mockedFetchSessions.mockResolvedValueOnce(studentSessions)
    const devices = useMobileDevices()
    await devices.loadSessions()

    expect(devices.sessions.value).toHaveLength(2)
    expect(devices.sessions.value[0]!.current).toBe(true)
    expect(devices.sessions.value[1]!.maskedIp).toBe('10.20.*.*')

    const auth = useAuthStore()
    auth.setSession('dev-local-student', auth.user!, 'dev-preview')
    mockedFetchSessions.mockClear()
    await devices.loadSessions()
    expect(mockedFetchSessions).not.toHaveBeenCalled()
    expect(devices.sessions.value).toHaveLength(0)
  })

  it('revokes non-current session, reloads list, and keeps current session active', async () => {
    const auth = useAuthStore()
    const toastSpy = vi.spyOn(uni, 'showToast').mockImplementation(() => {})
    const relaunchSpy = vi.spyOn(uni, 'reLaunch').mockImplementation(() => {})
    mockedRevokeSession.mockResolvedValueOnce(undefined)
    mockedFetchSessions.mockResolvedValueOnce([studentSessions[0]!])

    const devices = useMobileDevices()
    const ok = await devices.revokeSession(studentSessions[1]!)

    expect(ok).toBe(true)
    expect(mockedRevokeSession).toHaveBeenCalledWith('2002')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('mobile-active-token')
    expect(relaunchSpy).not.toHaveBeenCalled()
    expect(toastSpy).toHaveBeenCalled()
    expect(devices.sessions.value).toHaveLength(1)
  })

  it('revokes current session, clears local auth state, and relaunches login', async () => {
    const auth = useAuthStore()
    const relaunchSpy = vi.spyOn(uni, 'reLaunch').mockImplementation(() => {})
    mockedRevokeSession.mockResolvedValueOnce(undefined)

    const devices = useMobileDevices()
    const ok = await devices.revokeSession(studentSessions[0]!)

    expect(ok).toBe(true)
    expect(auth.isAuthenticated).toBe(false)
    expect(auth.accessToken).toBe('')
    expect(relaunchSpy).toHaveBeenCalledWith({
      url: '/pages/login/index?reason=session-revoked',
    })
  })

  it('logs out all devices, clears local auth state, and relaunches login', async () => {
    const auth = useAuthStore()
    const relaunchSpy = vi.spyOn(uni, 'reLaunch').mockImplementation(() => {})
    vi.spyOn(uni, 'showToast').mockImplementation(() => {})
    mockedLogoutAll.mockResolvedValueOnce(undefined)

    const devices = useMobileDevices()
    const ok = await devices.logoutAll()

    expect(ok).toBe(true)
    expect(mockedLogoutAll).toHaveBeenCalledTimes(1)
    expect(auth.isAuthenticated).toBe(false)
    expect(relaunchSpy).toHaveBeenCalledWith({
      url: '/pages/login/index?reason=logout-all',
    })
  })

  it('preserves session when revoke or logout-all fails', async () => {
    const auth = useAuthStore()
    mockedRevokeSession.mockRejectedValueOnce(new Error('网络异常'))
    const devices = useMobileDevices()

    const revokeOk = await devices.revokeSession(studentSessions[1]!)
    expect(revokeOk).toBe(false)
    expect(devices.actionError.value).toContain('网络异常')
    expect(auth.isAuthenticated).toBe(true)

    mockedLogoutAll.mockRejectedValueOnce(new Error('服务暂不可用'))
    const logoutAllOk = await devices.logoutAll()
    expect(logoutAllOk).toBe(false)
    expect(devices.actionError.value).toContain('服务暂不可用')
    expect(auth.isAuthenticated).toBe(true)
  })
})

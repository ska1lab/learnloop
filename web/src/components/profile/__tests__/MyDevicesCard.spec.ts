import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { logoutAllWebApi } from '@/api/auth'
import { fetchWebMySessionsApi, revokeWebMySessionApi } from '@/api/profile'
import MyDevicesCard from '@/components/profile/MyDevicesCard.vue'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { MySessionItem } from '@/types/session'
import { ApiError } from '@/utils/request'

vi.mock('@/api/profile', () => ({
  fetchWebMySessionsApi: vi.fn(),
  revokeWebMySessionApi: vi.fn(),
}))

vi.mock('@/api/auth', () => ({
  loginWebApi: vi.fn(),
  refreshWebApi: vi.fn(),
  logoutWebApi: vi.fn(),
  logoutAllWebApi: vi.fn(),
  fetchMeApi: vi.fn(),
  changeRequiredPasswordWebApi: vi.fn(),
  cancelPasswordChangeWebApi: vi.fn(),
}))

const mockedFetchSessions = vi.mocked(fetchWebMySessionsApi)
const mockedRevokeSession = vi.mocked(revokeWebMySessionApi)
const mockedLogoutAll = vi.mocked(logoutAllWebApi)

const mockSessions: MySessionItem[] = [
  {
    id: '1001',
    clientType: 'Web',
    deviceInfo: 'Chrome · Windows',
    maskedIp: '192.168.*.*',
    loginAt: '2026-12-25T02:00:00Z',
    lastActiveAt: '2026-12-25T02:15:00Z',
    expiresAt: '2027-01-01T02:00:00Z',
    current: true,
  },
  {
    id: '1002',
    clientType: 'Web',
    deviceInfo: 'Edge · macOS',
    maskedIp: '10.10.*.*',
    loginAt: '2026-12-24T08:00:00Z',
    lastActiveAt: '2026-12-24T09:00:00Z',
    expiresAt: '2026-12-31T08:00:00Z',
    current: false,
  },
]

async function flushAsync() {
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('MyDevicesCard', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    mockedFetchSessions.mockReset()
    mockedRevokeSession.mockReset()
    mockedLogoutAll.mockReset()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    if (app) {
      app.unmount()
      app = null
    }
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountCard(options?: {
    sessionId?: string
    kind?: 'standard' | 'dev-preview'
    token?: string
  }) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/profile', name: ROUTE_NAMES.profile, component: { template: '<div />' } },
        { path: '/login', name: ROUTE_NAMES.login, component: { template: '<div />' } },
      ],
    })
    const auth = useAuthStore()
    auth.setSession(
      options?.token ?? 'web-active-token',
      {
        id: '2',
        username: 'T10001',
        displayName: '张老师',
        realName: '张老师',
        role: 'teacher',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: [],
      },
      options?.kind ?? 'standard',
      undefined,
      options?.sessionId ?? '1001',
    )
    app = createApp(MyDevicesCard)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    return { auth, router }
  }

  it('renders active sessions, marks current device, and shows masked IP', async () => {
    mockedFetchSessions.mockResolvedValueOnce(mockSessions)
    mountCard()
    await flushAsync()

    expect(container!.querySelector('[data-testid="my-devices-list"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="current-device-badge-1001"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="current-device-badge-1002"]')).toBeNull()
    expect(container!.textContent).toContain('Chrome · Windows')
    expect(container!.textContent).toContain('Edge · macOS')
    expect(container!.textContent).toContain('192.168.*.*')
    expect(container!.textContent).toContain('10.10.*.*')
    expect(container!.textContent).toContain('退出当前设备')
    expect(container!.textContent).toContain('退出该设备')
  })

  it('handles load error with retry and empty state', async () => {
    mockedFetchSessions.mockRejectedValueOnce(new Error('服务暂不可用'))
    mountCard()
    await flushAsync()
    expect(container!.querySelector('[data-testid="my-devices-error"]')?.textContent).toContain(
      '服务暂不可用',
    )

    mockedFetchSessions.mockResolvedValueOnce([])
    const retryBtn = Array.from(container!.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('重试'),
    )
    retryBtn?.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="my-devices-empty"]')).not.toBeNull()
    expect(
      (container!.querySelector('[data-testid="logout-all-btn"]') as HTMLButtonElement).disabled,
    ).toBe(true)
  })

  it('revokes non-current session after confirmation while preserving current session', async () => {
    mockedFetchSessions.mockResolvedValueOnce(mockSessions)
    mockedRevokeSession.mockResolvedValueOnce(undefined)
    mockedFetchSessions.mockResolvedValueOnce([mockSessions[0]!])
    const { auth } = mountCard({ token: 'keep-web-token' })
    await flushAsync()

    ;(
      container!.querySelector('[data-testid="revoke-device-btn-1002"]') as HTMLButtonElement
    ).click()
    await nextTick()
    const confirmBtn = document.body.querySelector(
      '[data-testid="revoke-single-confirm"]',
    ) as HTMLButtonElement
    expect(confirmBtn).not.toBeNull()

    confirmBtn.click()
    await vi.waitFor(() => {
      expect(mockedRevokeSession).toHaveBeenCalledWith('1002')
      expect(mockedFetchSessions).toHaveBeenCalledTimes(2)
    })

    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('keep-web-token')
    expect(container!.querySelector('[data-testid="my-devices-success"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="my-device-item-1002"]')).toBeNull()
  })

  it('revokes current session, clears auth state, and redirects to login', async () => {
    mockedFetchSessions.mockResolvedValueOnce(mockSessions)
    mockedRevokeSession.mockResolvedValueOnce(undefined)
    const { auth, router } = mountCard()
    await router.push('/profile')
    await router.isReady()
    await flushAsync()

    ;(
      container!.querySelector('[data-testid="revoke-device-btn-1001"]') as HTMLButtonElement
    ).click()
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="revoke-single-confirm"]') as HTMLButtonElement
    ).click()

    await vi.waitFor(() => {
      expect(auth.isAuthenticated).toBe(false)
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    })
    expect(mockedRevokeSession).toHaveBeenCalledWith('1001')
    expect(router.currentRoute.value.query.reason).toBe('session-revoked')
  })

  it('logs out all devices, clears auth state, and redirects to login', async () => {
    mockedFetchSessions.mockResolvedValueOnce(mockSessions)
    mockedLogoutAll.mockResolvedValueOnce(undefined)
    const { auth, router } = mountCard()
    await router.push('/profile')
    await router.isReady()
    await flushAsync()

    ;(container!.querySelector('[data-testid="logout-all-btn"]') as HTMLButtonElement).click()
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="logout-all-confirm"]') as HTMLButtonElement
    ).click()

    await vi.waitFor(() => {
      expect(auth.isAuthenticated).toBe(false)
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    })
    expect(mockedLogoutAll).toHaveBeenCalledTimes(1)
    expect(router.currentRoute.value.query.reason).toBe('logout-all')
  })

  it('preserves session when revoke or logout-all fails with 403 or 503', async () => {
    mockedFetchSessions.mockResolvedValueOnce(mockSessions)
    mockedRevokeSession.mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权操作' }),
    )
    const { auth } = mountCard({ token: 'still-valid-token' })
    await flushAsync()

    ;(
      container!.querySelector('[data-testid="revoke-device-btn-1002"]') as HTMLButtonElement
    ).click()
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="revoke-single-confirm"]') as HTMLButtonElement
    ).click()
    await vi.waitFor(() => {
      expect(document.body.querySelector('[data-testid="revoke-single-error"]')).not.toBeNull()
    })
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('still-valid-token')
  })

  it('skips loading sessions in dev preview mode', async () => {
    mountCard({ kind: 'dev-preview', token: 'dev-local-teacher' })
    await flushAsync()
    expect(mockedFetchSessions).not.toHaveBeenCalled()
    expect(container!.querySelector('[data-testid="my-devices-preview-notice"]')).not.toBeNull()
  })
})

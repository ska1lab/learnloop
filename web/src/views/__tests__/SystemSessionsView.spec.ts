import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  fetchSystemSessionsApi,
  revokeSystemSessionApi,
  revokeSystemUserSessionsApi,
} from '@/api/sessions'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { SystemSessionItem } from '@/types/session'
import { ApiError } from '@/utils/request'
import SystemSessionsView from '@/views/SystemSessionsView.vue'

vi.mock('@/api/sessions', () => ({
  fetchSystemSessionsApi: vi.fn(),
  revokeSystemSessionApi: vi.fn(),
  revokeSystemUserSessionsApi: vi.fn(),
}))

const mockedFetch = vi.mocked(fetchSystemSessionsApi)
const mockedRevokeSingle = vi.mocked(revokeSystemSessionApi)
const mockedRevokeAll = vi.mocked(revokeSystemUserSessionsApi)

const adminSession: SystemSessionItem = {
  id: '10',
  userId: '1',
  username: 'demo_admin',
  realName: '平台管理员',
  userType: 'admin',
  roles: ['admin'],
  clientType: 'Web',
  deviceInfo: 'Chrome · Windows',
  maskedIp: '127.0.*.*',
  loginAt: '2026-12-25T02:00:00Z',
  lastActiveAt: '2026-12-25T02:10:00Z',
  expiresAt: '2027-01-01T02:00:00Z',
  current: true,
}

const studentSession: SystemSessionItem = {
  id: '501',
  userId: '101',
  username: '2026001001',
  realName: '张同学',
  userType: 'student',
  roles: ['student'],
  clientType: 'Mobile',
  deviceInfo: 'Safari · iOS',
  maskedIp: '192.168.*.*',
  loginAt: '2026-12-25T01:00:00Z',
  lastActiveAt: '2026-12-25T01:30:00Z',
  expiresAt: '2027-01-08T01:00:00Z',
  current: false,
}

async function flushAsync() {
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('SystemSessionsView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    mockedFetch.mockReset()
    mockedRevokeSingle.mockReset()
    mockedRevokeAll.mockReset()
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

  async function mountView(options?: {
    permissions?: string[]
    initialPath?: string
    userId?: string
  }) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/system/sessions',
          name: ROUTE_NAMES.systemSessions,
          component: { template: '<div />' },
        },
      ],
    })
    await router.push(options?.initialPath ?? '/system/sessions')
    await router.isReady()

    const auth = useAuthStore()
    auth.setSession(
      'admin-active-token',
      {
        id: options?.userId ?? '1',
        username: 'demo_admin',
        displayName: '平台管理员',
        realName: '平台管理员',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: options?.permissions ?? ['system:session:list', 'system:session:revoke'],
      },
      'standard',
      undefined,
      '10',
    )

    app = createApp(SystemSessionsView)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    return { auth, router }
  }

  it('loads scoped sessions with ?userId= prefill, hides force-logout for self, and masks IP', async () => {
    mockedFetch.mockResolvedValueOnce({ list: [adminSession, studentSession], total: 2 })
    await mountView({ initialPath: '/system/sessions?userId=101' })
    await flushAsync()

    expect(mockedFetch).toHaveBeenCalledWith(
      expect.objectContaining({ pageNo: 1, pageSize: 10, userId: '101' }),
    )
    expect(container!.querySelector('[data-testid="session-self-note-10"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="force-logout-single-10"]')).toBeNull()
    expect(container!.querySelector('[data-testid="force-logout-single-501"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="force-logout-all-501"]')).not.toBeNull()
    expect(container!.textContent).toContain('192.168.*.*')
  })

  it('separates list-only permission from revoke actions', async () => {
    mockedFetch.mockResolvedValueOnce({ list: [studentSession], total: 1 })
    await mountView({ permissions: ['system:session:list'] })
    await flushAsync()

    expect(container!.querySelector('[data-testid="sessions-readonly-badge"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="force-logout-single-501"]')).toBeNull()
    expect(container!.querySelector('[data-testid="force-logout-all-501"]')).toBeNull()
  })

  it('shows forbidden state when missing list permission without clearing session', async () => {
    const { auth } = await mountView({ permissions: [] })
    await flushAsync()

    expect(mockedFetch).not.toHaveBeenCalled()
    expect(container!.querySelector('[data-testid="sessions-forbidden"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
  })

  it('validates inverted login time range and supports pagination', async () => {
    mockedFetch.mockResolvedValueOnce({ list: [studentSession], total: 15 })
    await mountView()
    await flushAsync()

    const fromInput = container!.querySelector(
      '[data-testid="session-filter-from"]',
    ) as HTMLInputElement
    const toInput = container!.querySelector(
      '[data-testid="session-filter-to"]',
    ) as HTMLInputElement
    fromInput.value = '2026-12-25T10:00'
    fromInput.dispatchEvent(new Event('input'))
    toInput.value = '2026-12-24T10:00'
    toInput.dispatchEvent(new Event('input'))
    const form = container!.querySelector('[data-testid="sessions-filter-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedFetch).toHaveBeenCalledTimes(1)
    expect(container!.querySelector('[data-testid="session-filter-error"]')?.textContent).toContain(
      '不能晚于',
    )

    mockedFetch.mockResolvedValueOnce({ list: [studentSession], total: 15 })
    ;(container!.querySelector('[data-testid="session-filter-reset"]') as HTMLButtonElement).click()
    await flushAsync()
    mockedFetch.mockResolvedValueOnce({ list: [], total: 15 })
    ;(container!.querySelector('[data-testid="sessions-next-page"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetch).toHaveBeenLastCalledWith(expect.objectContaining({ pageNo: 2 }))
  })

  it('confirms single and all-user force logout, refreshes list, and preserves admin session on 403', async () => {
    mockedFetch.mockResolvedValueOnce({ list: [studentSession], total: 1 })
    mockedRevokeSingle.mockResolvedValueOnce(undefined)
    mockedFetch.mockResolvedValueOnce({ list: [], total: 0 })
    const { auth } = await mountView()
    await flushAsync()

    // Single session revoke
    ;(
      container!.querySelector('[data-testid="force-logout-single-501"]') as HTMLButtonElement
    ).click()
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="force-logout-confirm"]') as HTMLButtonElement
    ).click()
    await vi.waitFor(() => {
      expect(mockedRevokeSingle).toHaveBeenCalledWith('501')
      expect(mockedFetch).toHaveBeenCalledTimes(2)
    })
    expect(container!.querySelector('[data-testid="sessions-action-success"]')).not.toBeNull()

    // All-user revoke returns 403 -> shows error & keeps admin session
    mockedFetch.mockResolvedValueOnce({ list: [studentSession], total: 1 })
    ;(container!.querySelector('[data-testid="sessions-refresh-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    mockedRevokeAll.mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '超范围' }),
    )
    ;(container!.querySelector('[data-testid="force-logout-all-501"]') as HTMLButtonElement).click()
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="force-logout-confirm"]') as HTMLButtonElement
    ).click()
    await vi.waitFor(() => {
      expect(mockedRevokeAll).toHaveBeenCalledWith('101')
      expect(
        document.body.querySelector('[data-testid="force-logout-error"]')?.textContent,
      ).toContain('超出当前管理范围')
    })
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('admin-active-token')
  })

  it('handles load error retry and empty state', async () => {
    mockedFetch.mockRejectedValueOnce(new Error('服务不可用'))
    await mountView()
    await flushAsync()
    expect(container!.querySelector('[data-testid="sessions-error"]')).not.toBeNull()

    mockedFetch.mockResolvedValueOnce({ list: [], total: 0 })
    const retryBtn = Array.from(container!.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('重试'),
    )
    retryBtn?.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="sessions-empty"]')).not.toBeNull()
  })
})

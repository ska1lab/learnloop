import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchSystemAuditLogDetailApi, fetchSystemAuditLogsApi } from '@/api/audit'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { AuditLogDetail, AuditLogSummary } from '@/types/audit'
import { ApiError } from '@/utils/request'
import SystemAuditView from '@/views/SystemAuditView.vue'

vi.mock('@/api/audit', () => ({
  fetchSystemAuditLogsApi: vi.fn(),
  fetchSystemAuditLogDetailApi: vi.fn(),
}))

const mockedList = vi.mocked(fetchSystemAuditLogsApi)
const mockedDetail = vi.mocked(fetchSystemAuditLogDetailApi)

const sampleRow: AuditLogSummary = {
  id: '101',
  eventId: 'evt-101',
  eventType: 'USER_UPDATED',
  actorUserId: '2',
  actorUsername: 'T10002',
  actorRealName: '李老师',
  actorUserType: 'teacher',
  targetUserId: '10',
  targetUsername: '2026001001',
  targetRealName: '张同学',
  targetUserType: 'student',
  sessionId: '20',
  clientType: 'Web',
  maskedIp: '10.20.*.*',
  result: 'SUCCESS',
  reasonCode: 'ADMIN_USER_UPDATED',
  occurredAt: '2026-12-25T03:00:00Z',
}

const sampleDetail: AuditLogDetail = {
  ...sampleRow,
  detail: {
    reason: 'ADMIN_USER_UPDATED',
    clientType: 'Web',
  },
}

async function flushAsync() {
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('SystemAuditView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    mockedList.mockReset()
    mockedDetail.mockReset()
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
    userType?: 'admin' | 'teacher'
    roles?: string[]
    permissions?: string[]
  }) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession(
      'tok-audit-test',
      {
        id: options?.userType === 'teacher' ? '2' : '1',
        username: options?.userType === 'teacher' ? 'T10002' : 'sys_admin',
        realName: options?.userType === 'teacher' ? '李老师' : '独立管理员',
        displayName: options?.userType === 'teacher' ? '李老师' : '独立管理员',
        role: 'admin',
        userType: options?.userType ?? 'admin',
        roles: options?.roles ?? ['admin'],
        permissions: options?.permissions ?? ['system:audit:list', 'system:audit:query'],
      },
      'standard',
      undefined,
      '10',
    )

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/system/audit', name: ROUTE_NAMES.systemAudit, component: SystemAuditView },
      ],
    })
    await router.push('/system/audit')
    await router.isReady()

    app = createApp(SystemAuditView)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()
    return { auth }
  }

  it('shows full event options for independent admin and no edit/delete/export buttons', async () => {
    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 1 })
    await mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:audit:list', 'system:audit:query'],
    })

    expect(container!.querySelector('[data-testid="audit-scope-badge"]')?.textContent).toContain(
      '全平台账号',
    )
    const options = Array.from(
      container!.querySelectorAll<HTMLOptionElement>(
        '[data-testid="audit-filter-event-type"] option',
      ),
    ).map((el) => el.value)
    expect(options).toContain('ROLE_GRANTED')
    expect(options).toContain('LOGIN_SUCCESS')
    expect(options).toContain('SESSION_REVOKED')

    const interactiveLabels = Array.from(container!.querySelectorAll('button, a')).map((el) =>
      (el.textContent ?? '').trim(),
    )
    for (const label of interactiveLabels) {
      expect(label).not.toContain('导出')
      expect(label).not.toContain('删除')
      expect(label).not.toContain('编辑')
    }
    expect(container!.querySelector('[data-testid="audit-view-detail-101"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="audit-list-only-badge"]')).toBeNull()
  })

  it('restricts event type options for dual-role teacher', async () => {
    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 1 })
    await mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:audit:list', 'system:audit:query'],
    })

    expect(container!.querySelector('[data-testid="audit-scope-badge"]')?.textContent).toContain(
      '普通师生账号',
    )
    const options = Array.from(
      container!.querySelectorAll<HTMLOptionElement>(
        '[data-testid="audit-filter-event-type"] option',
      ),
    ).map((el) => el.value)
    expect(options).toContain('USER_CREATED')
    expect(options).toContain('PASSWORD_RESET')
    expect(options).not.toContain('ROLE_GRANTED')
    expect(options).not.toContain('ROLE_REVOKED')
    expect(options).not.toContain('LOGIN_SUCCESS')
    expect(options).not.toContain('SESSION_REVOKED')
    expect(options).not.toContain('ACCESS_DENIED')
  })

  it('renders forbidden when missing system:audit:list and separates list/query permissions', async () => {
    await mountView({ permissions: [] })
    expect(container!.querySelector('[data-testid="audit-forbidden"]')).not.toBeNull()
    expect(mockedList).not.toHaveBeenCalled()

    app?.unmount()
    app = null

    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 1 })
    await mountView({ permissions: ['system:audit:list'] })
    expect(container!.querySelector('[data-testid="audit-table"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="audit-list-only-badge"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="audit-view-detail-101"]')).toBeNull()
  })

  it('validates filters, handles reset, empty, error retry, pagination, and preserves session on 403', async () => {
    mockedList.mockResolvedValueOnce({ list: [], total: 0 })
    const { auth } = await mountView()
    expect(container!.querySelector('[data-testid="audit-empty"]')).not.toBeNull()

    // Invalid actor ID
    const actorIdInput = container!.querySelector<HTMLInputElement>(
      '[data-testid="audit-filter-actor-id"]',
    )!
    actorIdInput.value = 'abc'
    actorIdInput.dispatchEvent(new Event('input'))
    container!
      .querySelector<HTMLFormElement>('[data-testid="audit-filter-form"]')!
      .dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="audit-filter-error"]')?.textContent).toContain(
      '操作者用户 ID',
    )
    expect(mockedList).toHaveBeenCalledTimes(1)

    // Inverted time range
    actorIdInput.value = '2'
    actorIdInput.dispatchEvent(new Event('input'))
    const fromInput = container!.querySelector<HTMLInputElement>(
      '[data-testid="audit-filter-from"]',
    )!
    const toInput = container!.querySelector<HTMLInputElement>('[data-testid="audit-filter-to"]')!
    fromInput.value = '2026-12-25T12:00'
    fromInput.dispatchEvent(new Event('input'))
    toInput.value = '2026-12-24T12:00'
    toInput.dispatchEvent(new Event('input'))
    container!
      .querySelector<HTMLFormElement>('[data-testid="audit-filter-form"]')!
      .dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="audit-filter-error"]')?.textContent).toContain(
      '不能晚于结束时间',
    )

    // Valid search with pagination
    fromInput.value = '2026-12-24T10:00'
    fromInput.dispatchEvent(new Event('input'))
    toInput.value = '2026-12-25T10:00'
    toInput.dispatchEvent(new Event('input'))
    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 15 })
    container!
      .querySelector<HTMLFormElement>('[data-testid="audit-filter-form"]')!
      .dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedList).toHaveBeenLastCalledWith(
      expect.objectContaining({
        pageNo: 1,
        pageSize: 10,
        occurredTo: expect.stringMatching(/:59\.999Z$/),
      }),
    )
    expect(container!.querySelector('[data-testid="audit-total"]')?.textContent).toContain(
      '共 15 条 · 第 1 / 2 页',
    )

    // Next page
    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 15 })
    container!.querySelector<HTMLButtonElement>('[data-testid="audit-next-page"]')!.click()
    await flushAsync()
    expect(mockedList).toHaveBeenLastCalledWith(
      expect.objectContaining({ pageNo: 2, pageSize: 10 }),
    )

    // Error state and retry
    mockedList.mockRejectedValueOnce(new Error('网络错误'))
    container!.querySelector<HTMLButtonElement>('[data-testid="audit-refresh-btn"]')!.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="audit-error"]')).not.toBeNull()

    // 403 preserves session
    mockedList.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        message: '无权查询',
        httpStatus: 403,
        businessCode: 403,
      }),
    )
    container!.querySelector<HTMLButtonElement>('[data-testid="audit-refresh-btn"]')!.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="audit-forbidden"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
  })

  it('opens detail sheet, displays sanitized detail, keeps session on detail 403, and closes on session change', async () => {
    mockedList.mockResolvedValueOnce({ list: [sampleRow], total: 1 })
    mockedDetail.mockResolvedValueOnce(sampleDetail)
    const { auth } = await mountView()

    container!.querySelector<HTMLButtonElement>('[data-testid="audit-view-detail-101"]')!.click()
    await flushAsync()
    expect(mockedDetail).toHaveBeenCalledWith('101')
    const sheet = document.body.querySelector('[data-testid="audit-detail-sheet"]')
    expect(sheet).not.toBeNull()
    expect(sheet?.textContent).toContain('evt-101')
    expect(sheet?.textContent).toContain('10.20.*.*')
    expect(sheet?.textContent).toContain('ADMIN_USER_UPDATED')
    expect(sheet?.textContent).not.toContain('导出')
    expect(sheet?.textContent).not.toContain('删除')

    // Detail 403 preserves session (tested while row 101 is still in the active session's list)
    document.body.querySelector<HTMLButtonElement>('[data-testid="audit-detail-close"]')!.click()
    await flushAsync()
    mockedDetail.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        message: '目标记录超出可见范围',
        httpStatus: 403,
        businessCode: 403,
      }),
    )
    container!.querySelector<HTMLButtonElement>('[data-testid="audit-view-detail-101"]')!.click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="audit-detail-forbidden"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)

    // Session switch closes sheet AND clears stale list rows from previous session
    auth.setSession(
      'tok-other',
      {
        id: '99',
        username: 'other_admin',
        realName: '其他管理员',
        displayName: '其他管理员',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:audit:list', 'system:audit:query'],
      },
      'standard',
      undefined,
      '99',
    )
    await flushAsync()
    expect(document.body.querySelector('[data-testid="audit-detail-sheet"]')).toBeNull()
    expect(container!.querySelector('[data-testid="audit-row-101"]')).toBeNull()
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchSystemUserDetailApi, fetchSystemUsersApi } from '@/api/users'
import { useAuthStore } from '@/stores/auth'
import type { UserDetail, UserSummary } from '@/types/user'
import { ApiError } from '@/utils/request'
import SystemUsersView from '@/views/SystemUsersView.vue'

vi.mock('@/api/users', () => ({
  fetchSystemUsersApi: vi.fn(),
  fetchSystemUserDetailApi: vi.fn(),
}))

const mockedFetchList = vi.mocked(fetchSystemUsersApi)
const mockedFetchDetail = vi.mocked(fetchSystemUserDetailApi)

const sampleStudent: UserSummary = {
  id: '101',
  username: '2023001001',
  realName: '张三',
  userType: 'student',
  avatarUrl: null,
  mobile: '13800138000',
  email: 'zhangsan@example.edu.cn',
  college: '计算机学院',
  status: 'ENABLED',
  roles: ['student'],
  studentProfile: {
    major: '软件工程',
    grade: '2023',
    className: '一班',
  },
  teacherProfile: null,
  lastLoginAt: '2026-12-24T08:00:00Z',
  createTime: '2026-12-20T08:00:00Z',
}

const sampleDetail: UserDetail = {
  ...sampleStudent,
  mustChangePassword: false,
  passwordChangedAt: '2026-12-21T08:00:00Z',
  updateTime: '2026-12-22T08:00:00Z',
  remark: '教务备注信息',
}

async function flushAsync() {
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('SystemUsersView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
    mockedFetchList.mockReset()
    mockedFetchDetail.mockReset()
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

  function mountView(options: {
    userType: 'admin' | 'teacher'
    roles: string[]
    permissions: string[]
    token?: string
  }) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const seededAuth = useAuthStore()
    seededAuth.setSession(
      options.token ?? 'active-token',
      {
        id: '1',
        username: options.userType === 'admin' ? 'demo_admin' : 'T10002',
        displayName: options.userType === 'admin' ? '独立管理员' : '兼管教师',
        realName: options.userType === 'admin' ? '独立管理员' : '兼管教师',
        role: 'admin',
        userType: options.userType,
        roles: options.roles,
        permissions: options.permissions,
      },
      'standard',
    )
    app = createApp(SystemUsersView)
    app.use(pinia)
    app.mount(container!)
    return seededAuth
  }

  it('shows scoped admin options for independent admin vs omits admin for dual-role teacher', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
    })
    await flushAsync()

    const adminUserTypeSelect = container!.querySelector('[data-testid="filter-user-type"]')!
    expect(adminUserTypeSelect.textContent).toContain('管理人员')
    expect(container!.querySelector('[data-testid="users-total"]')?.textContent).toContain('1')
    expect(container!.querySelector('[data-testid="view-detail-101"]')).not.toBeNull()

    app?.unmount()
    app = null
    container!.innerHTML = ''

    mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list'],
    })
    await flushAsync()

    const dualUserTypeSelect = container!.querySelector('[data-testid="filter-user-type"]')!
    expect(dualUserTypeSelect.textContent).not.toContain('管理人员')
    const dualRoleSelect = container!.querySelector('[data-testid="filter-role-code"]')!
    expect(dualRoleSelect.textContent).not.toContain('管理员')
    // Without system:user:query button is hidden
    expect(container!.querySelector('[data-testid="view-detail-101"]')).toBeNull()
    expect(container!.textContent).toContain('无详情权限')
  })

  it('renders loading, empty, and error retry states cleanly', async () => {
    let resolveList!: (val: { list: UserSummary[]; total: number }) => void
    mockedFetchList.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveList = resolve
        }),
    )

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
    })
    await nextTick()
    expect(container!.querySelector('[data-testid="users-loading-state"]')).not.toBeNull()

    resolveList({ list: [], total: 0 })
    await flushAsync()
    expect(container!.querySelector('[data-testid="users-empty-state"]')).not.toBeNull()

    mockedFetchList.mockRejectedValueOnce(new Error('网络错误'))
    const refreshBtn = Array.from(container!.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('刷新列表'),
    )
    refreshBtn?.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="users-error-state"]')).not.toBeNull()
    expect(container!.textContent).toContain('网络错误')
  })

  it('shows 403 state and preserves active session on forbidden list response (C09)', async () => {
    mockedFetchList.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '没有该操作权限',
      }),
    )

    const auth = mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list'],
      token: 'keep-alive-token',
    })
    await flushAsync()

    expect(container!.querySelector('[data-testid="users-forbidden-state"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('keep-alive-token')
  })

  it('opens detail drawer showing remark and handles detail 403 without losing session', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail.mockResolvedValueOnce(sampleDetail)

    const auth = mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
      token: 'detail-session-token',
    })
    await flushAsync()

    const detailBtn = container!.querySelector(
      '[data-testid="view-detail-101"]',
    ) as HTMLButtonElement
    detailBtn.click()
    await flushAsync()

    expect(mockedFetchDetail).toHaveBeenCalledWith('101')
    expect(document.body.querySelector('[data-testid="detail-remark"]')?.textContent).toContain(
      '教务备注信息',
    )

    mockedFetchDetail.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    detailBtn.click()
    await flushAsync()

    expect(document.body.querySelector('[data-testid="detail-forbidden-state"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('detail-session-token')
  })
})

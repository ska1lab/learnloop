import { strFromU8, unzipSync } from 'fflate'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  downloadUserTemplateApi,
  importSystemUsersApi,
  createSystemUserApi,
  fetchSystemRolesApi,
  fetchSystemUserDetailApi,
  fetchSystemUsersApi,
  resetSystemUserPasswordApi,
  updateSystemUserApi,
  updateSystemUserRolesApi,
  updateSystemUserStatusApi,
} from '@/api/users'
import { useAuthStore } from '@/stores/auth'
import type { UserDetail, UserSummary } from '@/types/user'
import { ApiError } from '@/utils/request'
import SystemUsersView from '@/views/SystemUsersView.vue'

vi.mock('@/api/users', () => ({
  downloadUserTemplateApi: vi.fn(),
  importSystemUsersApi: vi.fn(),
  fetchSystemUsersApi: vi.fn(),
  fetchSystemUserDetailApi: vi.fn(),
  createSystemUserApi: vi.fn(),
  resetSystemUserPasswordApi: vi.fn(),
  updateSystemUserApi: vi.fn(),
  updateSystemUserStatusApi: vi.fn(),
  fetchSystemRolesApi: vi.fn(),
  updateSystemUserRolesApi: vi.fn(),
}))

const mockedFetchList = vi.mocked(fetchSystemUsersApi)
const mockedFetchDetail = vi.mocked(fetchSystemUserDetailApi)
const mockedCreateUser = vi.mocked(createSystemUserApi)
const mockedUpdateUser = vi.mocked(updateSystemUserApi)
const mockedUpdateStatus = vi.mocked(updateSystemUserStatusApi)
const mockedFetchRoles = vi.mocked(fetchSystemRolesApi)
const mockedUpdateRoles = vi.mocked(updateSystemUserRolesApi)

const sampleStudent: UserSummary = {
  id: '101',
  username: '2023001001',
  realName: '张三',
  userType: 'student',
  avatarUrl: null,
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
  mobile: '13800138000',
  email: 'zhangsan@example.edu.cn',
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
    mockedCreateUser.mockReset()
    vi.mocked(resetSystemUserPasswordApi).mockReset()
    mockedUpdateUser.mockReset()
    mockedUpdateStatus.mockReset()
    mockedFetchRoles.mockReset()
    mockedUpdateRoles.mockReset()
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
    userId?: string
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
        id: options.userId ?? '1',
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

  function button(id: string) {
    return document.querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!
  }

  it('downloads an authenticated template, validates selection and displays row errors', async () => {
    mockedFetchList.mockResolvedValue({ total: 0, list: [] })
    vi.mocked(downloadUserTemplateApi).mockResolvedValue(new Blob(['xlsx']))
    vi.mocked(importSystemUsersApi).mockResolvedValue({
      imported: false,
      total: 2,
      successCount: 0,
      errors: [{ row: 5, field: 'username', message: '登录名已存在' }],
    })
    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:import'],
    })
    await flushAsync()
    button('open-import').click()
    await flushAsync()
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    const revoke = vi.fn()
    vi.stubGlobal(
      'URL',
      class extends URL {
        static override createObjectURL = () => 'blob:test'
        static override revokeObjectURL = revoke
      },
    )
    try {
      button('download-template').click()
      await flushAsync()
      expect(downloadUserTemplateApi).toHaveBeenCalledOnce()
      expect(click).toHaveBeenCalledOnce()
      const input = document.querySelector<HTMLInputElement>('input[type=file]')!
      for (const filename of ['bad.xls', 'valid.xlsx']) {
        Object.defineProperty(input, 'files', {
          configurable: true,
          value: [new File(['abc'], filename)],
        })
        input.dispatchEvent(new Event('change'))
        await flushAsync()
        if (filename === 'bad.xls') expect(button('submit-import').disabled).toBe(true)
      }
      const reset = vi.spyOn(input, 'value', 'set')
      button('submit-import').click()
      await vi.waitFor(() => expect(document.body.textContent).toContain('登录名已存在'))
      expect(document.body.textContent).toContain('第 5 行')
      expect(document.body.textContent).toContain('登录名')
      expect(button('download-credentials')).toBeNull()
      expect(reset).toHaveBeenCalledWith('')
      reset.mockRestore()
      expect(button('submit-import').disabled).toBe(true)
      Object.defineProperty(input, 'files', { value: [new File(['corrected'], 'valid.xlsx')] })
      input.dispatchEvent(new Event('change'))
      await flushAsync()
      expect(button('submit-import').disabled).toBe(false)
      expect(document.body.textContent).not.toContain('登录名已存在')
    } finally {
      click.mockRestore()
      vi.unstubAllGlobals()
    }
  })

  it('downloads one real XLSX with literal text cells and discards credentials', async () => {
    mockedFetchList.mockResolvedValue({ total: 0, list: [] })
    const password = 'ExampleOnlyTest9876X'
    vi.mocked(importSystemUsersApi).mockResolvedValue({
      imported: true,
      total: 1,
      successCount: 1,
      errors: [],
      credentials: [
        {
          row: 2,
          username: '001234',
          realName: '=1+2',
          userType: 'student',
          temporaryPassword: password,
        },
      ],
    })
    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:import'],
    })
    await flushAsync()
    button('open-import').click()
    await flushAsync()
    const input = document.querySelector<HTMLInputElement>('input[type=file]')!
    Object.defineProperty(input, 'files', { value: [new File(['data'], 'users.xlsx')] })
    input.dispatchEvent(new Event('change'))
    await flushAsync()
    button('submit-import').click()
    await vi.waitFor(() => expect(button('download-credentials')).toBeTruthy())
    expect(document.body.textContent).not.toContain(password)
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    let blob: Blob | undefined
    const revoke = vi.fn()
    vi.stubGlobal(
      'URL',
      class extends URL {
        static override createObjectURL = (value: Blob | MediaSource) => {
          blob = value as Blob
          return 'blob:credentials'
        }
        static override revokeObjectURL = revoke
      },
    )
    try {
      const download = button('download-credentials')
      download.click()
      download.click()
      await vi.waitFor(() => expect(revoke).toHaveBeenCalledWith('blob:credentials'))
      expect(click).toHaveBeenCalledOnce()
      expect(button('download-credentials')).toBeNull()
      const bytes = await new Promise<ArrayBuffer>((resolve, reject) => {
        const reader = new FileReader()
        reader.onload = () => resolve(reader.result as ArrayBuffer)
        reader.onerror = () => reject(reader.error)
        reader.readAsArrayBuffer(blob!)
      })
      const parts = unzipSync(new Uint8Array(bytes))
      const sheet = strFromU8(parts['xl/worksheets/sheet1.xml'])
      const content =
        sheet + (parts['xl/sharedStrings.xml'] ? strFromU8(parts['xl/sharedStrings.xml']) : '')
      for (const text of ['001234', '=1+2', 'student', password]) expect(content).toContain(text)
      expect(sheet).not.toContain('<f>')
      expect(JSON.stringify(localStorage) + JSON.stringify(sessionStorage)).not.toContain(password)
      button('close-import').click()
      await flushAsync()
      button('open-import').click()
      await flushAsync()
      expect(button('download-credentials')).toBeNull()
    } finally {
      click.mockRestore()
      vi.unstubAllGlobals()
    }
  })

  it('requires confirmation, prevents repeat submission and clears the one-time password on close', async () => {
    const password = 'AbcDefGhjKmnPqrs2345'
    mockedFetchList.mockResolvedValue({
      list: [sampleStudent, { ...sampleStudent, id: '1', userType: 'admin', roles: ['admin'] }],
      total: 2,
    })
    let finish!: () => void
    vi.mocked(resetSystemUserPasswordApi).mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () =>
            resolve({ id: '101', username: sampleStudent.username, temporaryPassword: password })
        }),
    )
    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:reset-password'],
    })
    await flushAsync()
    expect(button('reset-password-1')).toBeNull()
    button('reset-password-101').click()
    await flushAsync()
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain(sampleStudent.username)
    button('reset-cancel').click()
    await flushAsync()
    expect(resetSystemUserPasswordApi).not.toHaveBeenCalled()
    button('reset-password-101').click()
    await flushAsync()
    button('reset-confirm').click()
    button('reset-confirm').click()
    await flushAsync()
    expect(resetSystemUserPasswordApi).toHaveBeenCalledExactlyOnceWith('101')
    expect(button('reset-cancel').disabled).toBe(true)
    finish()
    await flushAsync()
    const input = document.querySelector<HTMLInputElement>('[data-testid="reset-temp-password"]')!
    expect(input.value).toBe(password)
    expect(button('reset-confirm')).toBeNull()
    button('reset-close').click()
    await flushAsync()
    expect(input.value).toBe('')
    expect(document.querySelector('[data-testid="reset-temp-password"]')).toBeNull()
    expect(JSON.stringify([localStorage, sessionStorage])).not.toContain(password)
    button('reset-password-101').click()
    await flushAsync()
    expect(document.body.innerHTML).not.toContain(password)
    expect(document.querySelector('[data-testid="reset-temp-password"]')).toBeNull()
  })

  it.each([
    [
      new ApiError({ kind: 'forbidden', code: 403, businessCode: 403, message: '拒绝访问' }),
      '无权重置',
    ],
    [
      new ApiError({ kind: 'business', code: 101003, businessCode: 101003, message: '不存在' }),
      '用户不存在',
    ],
    [new Error('network'), '未取得临时密码'],
  ] as const)('keeps the operator signed in on reset failure %s', async (failure, message) => {
    mockedFetchList.mockResolvedValue({
      list: [
        sampleStudent,
        { ...sampleStudent, id: '202', userType: 'teacher', roles: ['teacher', 'admin'] },
      ],
      total: 2,
    })
    vi.mocked(resetSystemUserPasswordApi).mockRejectedValueOnce(failure)
    const auth = mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:reset-password'],
    })
    await flushAsync()
    expect(button('reset-password-202')).toBeNull()
    button('reset-password-101').click()
    await flushAsync()
    button('reset-confirm').click()
    await flushAsync()
    expect(document.body.textContent).toContain(message)
    expect(button('reset-confirm')).toBeNull()
    expect(document.querySelector('[data-testid="reset-temp-password"]')).toBeNull()
    expect(auth.accessToken).toBe('active-token')
  })

  it('refreshes disabled user details only after the one-time password is dismissed', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail
      .mockResolvedValueOnce({ ...sampleDetail, status: 'DISABLED' })
      .mockResolvedValueOnce({ ...sampleDetail, status: 'DISABLED', mustChangePassword: true })
    vi.mocked(resetSystemUserPasswordApi).mockResolvedValueOnce({
      id: '101',
      username: sampleStudent.username,
      temporaryPassword: 'AbcDefGhjKmnPqrs2345',
    })
    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:reset-password'],
    })
    await flushAsync()
    button('view-detail-101').click()
    await flushAsync()
    button('detail-reset-password').click()
    await flushAsync()
    expect(document.body.textContent).toContain('重置后仍保持禁用')
    button('reset-confirm').click()
    await flushAsync()
    expect(mockedFetchDetail).toHaveBeenCalledTimes(1)
    button('reset-close').click()
    await flushAsync()
    expect(mockedFetchDetail).toHaveBeenCalledTimes(2)
    expect(document.body.textContent).toContain('是（首次/重置后）')
  })

  it('discards a delayed reset result when the operator session changes', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    const auth = mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:reset-password'],
    })
    let finish!: () => void
    vi.mocked(resetSystemUserPasswordApi).mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () =>
            resolve({
              id: '101',
              username: sampleStudent.username,
              temporaryPassword: 'AbcDefGhjKmnPqrs2345',
            })
        }),
    )
    await flushAsync()
    button('reset-password-101').click()
    await flushAsync()
    button('reset-confirm').click()
    await flushAsync()
    auth.setSession('another-session', { ...auth.user!, id: '2' }, 'standard')
    await flushAsync()
    finish()
    await flushAsync()
    expect(document.querySelector('[data-testid="reset-temp-password"]')).toBeNull()
    expect(button('reset-confirm')).toBeNull()
  })

  it('shows scoped admin options for independent admin vs omits admin for dual-role teacher', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
    })
    await flushAsync()

    expect(button('reset-password-101')).toBeNull()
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

  it('renders loading, empty, and error states cleanly without showing empty table card on error', async () => {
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
    expect(container!.querySelector('[data-testid="users-table-card"]')).toBeNull()
    expect(container!.textContent).toContain('网络错误')
  })

  it('applies filters only on search, preserves applied filters on refresh, and paginates', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 25 })

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
    })
    await flushAsync()

    const keywordInput = container!.querySelector('#filter-keyword') as HTMLInputElement
    keywordInput.value = '未提交关键词'
    keywordInput.dispatchEvent(new Event('input'))
    await nextTick()

    const refreshBtn = Array.from(container!.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('刷新列表'),
    )
    refreshBtn?.click()
    await flushAsync()

    expect(mockedFetchList).toHaveBeenLastCalledWith(
      expect.objectContaining({ pageNo: 1, pageSize: 10, keyword: '' }),
    )

    keywordInput.value = '张三'
    keywordInput.dispatchEvent(new Event('input'))
    const form = container!.querySelector('form')!
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()

    expect(mockedFetchList).toHaveBeenLastCalledWith(
      expect.objectContaining({ pageNo: 1, pageSize: 10, keyword: '张三' }),
    )

    const nextBtn = container!.querySelector('button[aria-label="下一页"]') as HTMLButtonElement
    nextBtn.click()
    await flushAsync()
    expect(mockedFetchList).toHaveBeenLastCalledWith(
      expect.objectContaining({ pageNo: 2, pageSize: 10, keyword: '张三' }),
    )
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

  it('opens detail drawer showing remark, handles 101003 not found, and preserves session on 403', async () => {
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
        kind: 'business',
        code: 101003,
        httpStatus: 200,
        businessCode: 101003,
        message: '用户不存在',
      }),
    )
    detailBtn.click()
    await flushAsync()
    expect(document.body.textContent).toContain('用户不存在')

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

  it('guards create user button and admin option by permission and identity scope', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })

    mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list'],
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="open-create-user-btn"]')).toBeNull()

    app?.unmount()
    app = null
    container!.innerHTML = ''

    mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:create'],
    })
    await flushAsync()
    const dualBtn = container!.querySelector(
      '[data-testid="open-create-user-btn"]',
    ) as HTMLButtonElement
    expect(dualBtn).not.toBeNull()
    dualBtn.click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="create-type-student"]')).not.toBeNull()
    expect(document.body.querySelector('[data-testid="create-type-teacher"]')).not.toBeNull()
    expect(document.body.querySelector('[data-testid="create-type-admin"]')).toBeNull()
  })

  it('clears mismatched profile fields on switch, preserves leading zeros, shows one-time password, and wipes it on close', async () => {
    const tempPass = 'AbcDefGhjKmnPqrs2345'
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedCreateUser.mockResolvedValueOnce({
      id: '201',
      username: '00T20261',
      temporaryPassword: tempPass,
    })

    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    })

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:create'],
    })
    await flushAsync()

    const openBtn = container!.querySelector(
      '[data-testid="open-create-user-btn"]',
    ) as HTMLButtonElement
    openBtn.click()
    await flushAsync()

    expect(document.body.querySelector('[data-testid="create-type-admin"]')).not.toBeNull()

    // Fill student major then switch to teacher to ensure mismatched profile is cleared
    const majorInput = document.body.querySelector(
      '[data-testid="create-major-input"]',
    ) as HTMLInputElement
    majorInput.value = '软件工程'
    majorInput.dispatchEvent(new Event('input'))
    await nextTick()

    const teacherTab = document.body.querySelector(
      '[data-testid="create-type-teacher"]',
    ) as HTMLButtonElement
    teacherTab.click()
    await nextTick()
    expect(document.body.querySelector('[data-testid="create-student-section"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="create-teacher-section"]')).not.toBeNull()

    const usernameInput = document.body.querySelector(
      '[data-testid="create-username-input"]',
    ) as HTMLInputElement
    usernameInput.value = '  00T20261  '
    usernameInput.dispatchEvent(new Event('input'))

    const nameInput = document.body.querySelector(
      '[data-testid="create-real-name-input"]',
    ) as HTMLInputElement
    nameInput.value = '王老师'
    nameInput.dispatchEvent(new Event('input'))

    const titleInput = document.body.querySelector(
      '[data-testid="create-title-input"]',
    ) as HTMLInputElement
    titleInput.value = '讲师'
    titleInput.dispatchEvent(new Event('input'))
    await nextTick()

    const form = document.body.querySelector('[data-testid="create-user-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()

    expect(mockedCreateUser).toHaveBeenCalledWith({
      username: '00T20261',
      realName: '王老师',
      userType: 'teacher',
      teacherProfile: { professionalTitle: '讲师' },
    })
    expect(mockedFetchList).toHaveBeenCalledTimes(2)

    const pwdInput = document.body.querySelector(
      '[data-testid="created-temp-password"]',
    ) as HTMLInputElement
    expect(pwdInput.value).toBe(tempPass)

    const copyBtn = document.body.querySelector(
      '[data-testid="copy-temp-password-btn"]',
    ) as HTMLButtonElement
    copyBtn.click()
    await flushAsync()
    expect(writeText).toHaveBeenCalledWith(tempPass)

    const closeBtn = document.body.querySelector(
      '[data-testid="close-created-result-btn"]',
    ) as HTMLButtonElement
    closeBtn.click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="created-temp-password"]')).toBeNull()
    expect(document.body.textContent).not.toContain(tempPass)

    // Reopen drawer: must show empty form, never previous password
    openBtn.click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="create-user-form"]')).not.toBeNull()
    expect(document.body.textContent).not.toContain(tempPass)
  })

  it('surfaces 101001 duplicate username and preserves session on 403 create error', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedCreateUser.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 101001,
        httpStatus: 200,
        businessCode: 101001,
        message: '登录名已存在',
      }),
    )

    const auth = mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:create'],
      token: 'create-keep-alive',
    })
    await flushAsync()

    const openBtn = container!.querySelector(
      '[data-testid="open-create-user-btn"]',
    ) as HTMLButtonElement
    openBtn.click()
    await flushAsync()

    const usernameInput = document.body.querySelector(
      '[data-testid="create-username-input"]',
    ) as HTMLInputElement
    usernameInput.value = '2023001001'
    usernameInput.dispatchEvent(new Event('input'))

    const nameInput = document.body.querySelector(
      '[data-testid="create-real-name-input"]',
    ) as HTMLInputElement
    nameInput.value = '重复学生'
    nameInput.dispatchEvent(new Event('input'))
    await nextTick()

    const form = document.body.querySelector('[data-testid="create-user-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="create-user-error"]')?.textContent).toContain(
      '登录名已存在',
    )

    mockedCreateUser.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="create-user-error"]')?.textContent).toContain(
      '目标账号超出当前管理范围',
    )
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('create-keep-alive')
  })

  it('prevents closing create drawer while submit is in flight so temp password is not lost or leaked', async () => {
    let resolveCreate!: (val: { id: string; username: string; temporaryPassword: string }) => void
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedCreateUser.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveCreate = resolve
        }),
    )

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:create'],
    })
    await flushAsync()

    const openBtn = container!.querySelector(
      '[data-testid="open-create-user-btn"]',
    ) as HTMLButtonElement
    openBtn.click()
    await flushAsync()

    const usernameInput = document.body.querySelector(
      '[data-testid="create-username-input"]',
    ) as HTMLInputElement
    usernameInput.value = '00inflight'
    usernameInput.dispatchEvent(new Event('input'))

    const nameInput = document.body.querySelector(
      '[data-testid="create-real-name-input"]',
    ) as HTMLInputElement
    nameInput.value = '在途测试'
    nameInput.dispatchEvent(new Event('input'))
    await nextTick()

    const form = document.body.querySelector('[data-testid="create-user-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await nextTick()

    const closeBtn = document.body.querySelector(
      'button[aria-label="关闭创建面板"]',
    ) as HTMLButtonElement | null
    closeBtn?.click()
    await nextTick()
    expect(document.body.querySelector('[data-testid="create-user-form"]')).not.toBeNull()

    resolveCreate({
      id: '301',
      username: '00inflight',
      temporaryPassword: 'InFlightTempPass2345',
    })
    await flushAsync()
    expect(
      (document.body.querySelector('[data-testid="created-temp-password"]') as HTMLInputElement)
        ?.value,
    ).toBe('InFlightTempPass2345')
  })

  it('allows avatar editing for a student but hides it for a dual-role target', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail.mockResolvedValueOnce(sampleDetail).mockResolvedValueOnce({
      ...sampleDetail,
      userType: 'teacher',
      roles: ['teacher', 'admin'],
    })
    mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:update'],
    })
    await flushAsync()
    button('view-detail-101').click()
    await flushAsync()
    expect(document.querySelector('[data-testid="avatar-file"]')).not.toBeNull()
    button('view-detail-101').click()
    await flushAsync()
    expect(document.querySelector('[data-testid="avatar-file"]')).toBeNull()
  })

  it('gates edit buttons by system:user:update permission', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query'],
    })
    await flushAsync()

    expect(container!.querySelector('[data-testid="edit-user-101"]')).toBeNull()
    mockedFetchDetail.mockResolvedValueOnce(sampleDetail)
    ;(container!.querySelector('[data-testid="view-detail-101"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="avatar-file"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="detail-edit-user-btn"]')).toBeNull()
  })

  it('loads detail from row, submits diff PATCH with explicit null clears, and refreshes list', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail.mockResolvedValueOnce(sampleDetail)
    mockedUpdateUser.mockResolvedValueOnce(undefined)

    mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:update'],
    })
    await flushAsync()

    ;(container!.querySelector('[data-testid="edit-user-101"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(mockedFetchDetail).toHaveBeenCalledWith('101')
    const mobileInput = document.body.querySelector(
      '[data-testid="edit-mobile-input"]',
    ) as HTMLInputElement
    const majorInput = document.body.querySelector(
      '[data-testid="edit-major-input"]',
    ) as HTMLInputElement
    const remarkInput = document.body.querySelector(
      '[data-testid="edit-remark-input"]',
    ) as HTMLTextAreaElement
    expect(mobileInput.value).toBe('13800138000')
    expect(remarkInput.value).toBe('教务备注信息')

    // Clear mobile and studentProfile.major; omit unchanged fields
    mobileInput.value = ''
    mobileInput.dispatchEvent(new Event('input'))
    majorInput.value = '   '
    majorInput.dispatchEvent(new Event('input'))
    await nextTick()

    const form = document.body.querySelector('[data-testid="edit-user-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()

    expect(mockedUpdateUser).toHaveBeenCalledTimes(1)
    expect(mockedUpdateUser).toHaveBeenCalledWith('101', {
      mobile: null,
      studentProfile: { major: null },
    })
    expect(mockedFetchList).toHaveBeenCalledTimes(2)
  })

  it('validates required fields, requires confirmation for username change, and handles 101001/403', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail.mockResolvedValue(sampleDetail)

    const auth = mountView({
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:update'],
      token: 'edit-keep-alive',
    })
    await flushAsync()

    ;(container!.querySelector('[data-testid="view-detail-101"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="detail-edit-user-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    const realNameInput = document.body.querySelector(
      '[data-testid="edit-real-name-input"]',
    ) as HTMLInputElement
    realNameInput.value = '   '
    realNameInput.dispatchEvent(new Event('input'))
    await nextTick()

    const form = document.body.querySelector('[data-testid="edit-user-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdateUser).not.toHaveBeenCalled()
    expect(document.body.querySelector('[data-testid="edit-user-error"]')?.textContent).toContain(
      '请输入真实姓名',
    )

    realNameInput.value = sampleDetail.realName
    realNameInput.dispatchEvent(new Event('input'))
    const usernameInput = document.body.querySelector(
      '[data-testid="edit-username-input"]',
    ) as HTMLInputElement
    usernameInput.value = '0020260088'
    usernameInput.dispatchEvent(new Event('input'))
    await nextTick()

    expect(document.body.querySelector('[data-testid="username-change-warning"]')).not.toBeNull()
    const submitBtn = document.body.querySelector(
      '[data-testid="submit-edit-user-btn"]',
    ) as HTMLButtonElement
    expect(submitBtn.disabled).toBe(true)
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdateUser).not.toHaveBeenCalled()

    const confirmBox = document.body.querySelector(
      '[data-testid="confirm-username-change-checkbox"]',
    ) as HTMLInputElement
    confirmBox.checked = true
    confirmBox.dispatchEvent(new Event('change'))
    await nextTick()
    expect(submitBtn.disabled).toBe(false)

    // 101001 duplicate username error
    mockedUpdateUser.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 101001,
        httpStatus: 200,
        businessCode: 101001,
        message: '登录名已存在',
      }),
    )
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="edit-user-error"]')?.textContent).toContain(
      '登录名已存在',
    )

    // 403 forbidden error preserves current session (C09)
    mockedUpdateUser.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="edit-user-error"]')?.textContent).toContain(
      '目标账号超出当前管理范围',
    )
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('edit-keep-alive')

    // Success refreshes list and open detail drawer
    mockedUpdateUser.mockResolvedValueOnce(undefined)
    mockedFetchDetail.mockResolvedValueOnce({ ...sampleDetail, username: '0020260088' })
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdateUser).toHaveBeenLastCalledWith('101', { username: '0020260088' })
    expect(mockedFetchList).toHaveBeenCalledTimes(2)
    expect(mockedFetchDetail).toHaveBeenCalledTimes(2)
  })

  it('supports editing teacher title and displays 403 error on initial detail load without clearing session', async () => {
    const teacherRow: UserSummary = {
      id: '202',
      username: 'T10001',
      realName: '王老师',
      userType: 'teacher',
      avatarUrl: null,
      college: '计算机学院',
      status: 'ENABLED',
      roles: ['teacher'],
      studentProfile: null,
      teacherProfile: { professionalTitle: '教授' },
      lastLoginAt: null,
      createTime: '2026-12-20T08:00:00Z',
    }
    const teacherDetail: UserDetail = {
      ...teacherRow,
      mobile: null,
      email: null,
      mustChangePassword: false,
      passwordChangedAt: null,
      updateTime: null,
      remark: null,
    }
    mockedFetchList.mockResolvedValue({ list: [teacherRow], total: 1 })
    const auth = mountView({
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:update'],
      token: 'dual-load-keep-alive',
    })
    await flushAsync()

    // Initial load 403 preserves session
    mockedFetchDetail.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    ;(container!.querySelector('[data-testid="edit-user-202"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="edit-user-load-forbidden"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('dual-load-keep-alive')

    // Reopen with valid teacher detail and clear professionalTitle
    ;(document.body.querySelector('button[aria-label="关闭编辑面板"]') as HTMLButtonElement).click()
    await flushAsync()
    mockedFetchDetail.mockResolvedValueOnce(teacherDetail)
    mockedUpdateUser.mockResolvedValueOnce(undefined)
    ;(container!.querySelector('[data-testid="edit-user-202"]') as HTMLButtonElement).click()
    await flushAsync()

    const titleInput = document.body.querySelector(
      '[data-testid="edit-title-input"]',
    ) as HTMLInputElement
    expect(titleInput.value).toBe('教授')
    titleInput.value = ''
    titleInput.dispatchEvent(new Event('input'))
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="edit-user-form"]') as HTMLFormElement
    ).dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdateUser).toHaveBeenCalledWith('202', {
      teacherProfile: { professionalTitle: null },
    })
  })

  it('controls status button visibility by permission, management scope, and self', async () => {
    const adminRow: UserSummary = {
      id: '1',
      username: 'admin_self',
      realName: '自己',
      userType: 'admin',
      avatarUrl: null,
      college: null,
      status: 'ENABLED',
      roles: ['admin'],
      studentProfile: null,
      teacherProfile: null,
      lastLoginAt: null,
      createTime: '2026-12-20T08:00:00Z',
    }
    const otherAdminRow: UserSummary = {
      ...adminRow,
      id: '2',
      username: 'admin_other',
      realName: '他管',
    }
    const teacherRow: UserSummary = {
      ...sampleStudent,
      id: '3',
      username: 'T10003',
      realName: '李老师',
      userType: 'teacher',
      roles: ['teacher'],
      studentProfile: null,
      teacherProfile: { professionalTitle: '讲师' },
    }
    mockedFetchList.mockResolvedValue({ list: [adminRow, otherAdminRow, teacherRow], total: 3 })

    // Dual-role teacher with change-status permission: only sees button on non-admin teacher
    mountView({
      userId: '99',
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:change-status'],
      token: 'dual-status-token',
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="toggle-status-1"]')).toBeNull()
    expect(container!.querySelector('[data-testid="toggle-status-2"]')).toBeNull()
    expect(container!.querySelector('[data-testid="toggle-status-3"]')).not.toBeNull()

    // Independent admin cannot toggle self, can toggle other admin and teacher
    app!.unmount()
    mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:change-status'],
      token: 'indep-status-token',
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="toggle-status-1"]')).toBeNull()
    expect(container!.querySelector('[data-testid="toggle-status-2"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="toggle-status-3"]')).not.toBeNull()

    // Missing system:user:change-status hides all status buttons
    app!.unmount()
    mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list'],
      token: 'no-status-perm-token',
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="toggle-status-2"]')).toBeNull()
    expect(container!.querySelector('[data-testid="toggle-status-3"]')).toBeNull()
  })

  it('requires secondary confirmation, refreshes list and detail, prevents duplicate submit, and preserves session on errors', async () => {
    mockedFetchList.mockResolvedValue({ list: [sampleStudent], total: 1 })
    mockedFetchDetail.mockResolvedValue(sampleDetail)
    const auth = mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:change-status'],
      token: 'status-keep-alive',
    })
    await flushAsync()

    // Open detail drawer first
    ;(container!.querySelector('[data-testid="view-detail-101"]') as HTMLButtonElement).click()
    await flushAsync()

    // Cancel confirmation dialog does not call API
    ;(
      document.body.querySelector('[data-testid="detail-toggle-status"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="toggle-status-dialog"]')?.textContent,
    ).toContain('确认禁用账号？')
    ;(
      document.body.querySelector('[data-testid="toggle-status-cancel"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedUpdateStatus).not.toHaveBeenCalled()

    // Confirm disable with in-flight deduplication and refresh on success
    let resolveDisable!: () => void
    mockedUpdateStatus.mockImplementationOnce(
      () =>
        new Promise<void>((resolve) => {
          resolveDisable = resolve
        }),
    )
    mockedFetchList.mockResolvedValueOnce({
      list: [{ ...sampleStudent, status: 'DISABLED' }],
      total: 1,
    })
    mockedFetchDetail.mockResolvedValueOnce({ ...sampleDetail, status: 'DISABLED' })

    ;(container!.querySelector('[data-testid="toggle-status-101"]') as HTMLButtonElement).click()
    await flushAsync()
    const confirmBtn = document.body.querySelector(
      '[data-testid="toggle-status-confirm"]',
    ) as HTMLButtonElement
    confirmBtn.click()
    await nextTick()
    confirmBtn.click()
    await nextTick()
    expect(mockedUpdateStatus).toHaveBeenCalledTimes(1)
    expect(mockedUpdateStatus).toHaveBeenCalledWith('101', { status: 'DISABLED' })
    expect(confirmBtn.disabled).toBe(true)

    resolveDisable()
    await flushAsync()
    expect(mockedFetchList).toHaveBeenCalledTimes(2)
    expect(mockedFetchDetail).toHaveBeenCalledTimes(2)

    // 400 last independent admin / business error shown cleanly
    mockedUpdateStatus.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 400,
        httpStatus: 200,
        businessCode: 400,
        message: '系统至少须保留一名启用的独立管理员',
      }),
    )
    ;(container!.querySelector('[data-testid="toggle-status-101"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="toggle-status-dialog"]')?.textContent,
    ).toContain('确认启用账号？')
    ;(
      document.body.querySelector('[data-testid="toggle-status-confirm"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="toggle-status-error"]')?.textContent,
    ).toContain('系统至少须保留一名启用的独立管理员')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('status-keep-alive')
    ;(
      document.body.querySelector('[data-testid="toggle-status-cancel"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    // 403 error preserves session (C09)
    mockedUpdateStatus.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    ;(container!.querySelector('[data-testid="toggle-status-101"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="toggle-status-confirm"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="toggle-status-error"]')?.textContent,
    ).toContain('无权修改此账号的状态')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('status-keep-alive')
    ;(
      document.body.querySelector('[data-testid="toggle-status-cancel"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    // 101003 user not found error shown cleanly
    mockedUpdateStatus.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 101003,
        httpStatus: 200,
        businessCode: 101003,
        message: '用户不存在',
      }),
    )
    ;(container!.querySelector('[data-testid="toggle-status-101"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="toggle-status-confirm"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="toggle-status-error"]')?.textContent,
    ).toContain('用户不存在，请刷新列表。')
  })

  it('shows assign-role entry only to independent admin on non-self teachers', async () => {
    const adminRow: UserSummary = {
      id: '1',
      username: 'admin_self',
      realName: '独立管理员',
      userType: 'admin',
      avatarUrl: null,
      college: null,
      status: 'ENABLED',
      roles: ['admin'],
      studentProfile: null,
      teacherProfile: null,
      lastLoginAt: null,
      createTime: '2026-12-20T08:00:00Z',
    }
    const teacherRow: UserSummary = {
      ...sampleStudent,
      id: '202',
      username: 'T10002',
      realName: '李老师',
      userType: 'teacher',
      roles: ['teacher'],
      studentProfile: null,
      teacherProfile: { professionalTitle: '副教授' },
    }
    mockedFetchList.mockResolvedValue({ list: [adminRow, sampleStudent, teacherRow], total: 3 })

    mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:assign-role'],
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="assign-role-1"]')).toBeNull()
    expect(container!.querySelector('[data-testid="assign-role-101"]')).toBeNull()
    expect(container!.querySelector('[data-testid="assign-role-202"]')).not.toBeNull()

    app!.unmount()
    mountView({
      userId: '99',
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:user:list', 'system:user:assign-role'],
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="assign-role-202"]')).toBeNull()

    app!.unmount()
    mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list'],
    })
    await flushAsync()
    expect(container!.querySelector('[data-testid="assign-role-202"]')).toBeNull()
  })

  it('loads roles, keeps base role locked, submits complete role set, refreshes views, and preserves session on errors', async () => {
    const teacherRow: UserSummary = {
      ...sampleStudent,
      id: '202',
      username: 'T10002',
      realName: '李老师',
      userType: 'teacher',
      roles: ['teacher'],
      studentProfile: null,
      teacherProfile: { professionalTitle: '副教授' },
    }
    const teacherDetail: UserDetail = {
      ...teacherRow,
      mobile: null,
      email: null,
      mustChangePassword: false,
      passwordChangedAt: null,
      updateTime: null,
      remark: null,
    }
    mockedFetchList.mockResolvedValue({ list: [teacherRow], total: 1 })
    mockedFetchDetail.mockResolvedValue(teacherDetail)
    mockedFetchRoles.mockResolvedValue([
      { id: '1', roleCode: 'student', roleName: '学生', description: '学生基础角色' },
      { id: '2', roleCode: 'teacher', roleName: '教师', description: '教师基础角色' },
      { id: '3', roleCode: 'admin', roleName: '管理员', description: '平台管理角色' },
    ])

    const auth = mountView({
      userId: '1',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:user:query', 'system:user:assign-role'],
      token: 'role-keep-alive',
    })
    await flushAsync()

    // Open detail drawer and launch dialog
    ;(container!.querySelector('[data-testid="view-detail-202"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="detail-assign-role"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(mockedFetchRoles).toHaveBeenCalledTimes(1)
    const teacherCb = document.body.querySelector(
      '[data-testid="role-checkbox-teacher"]',
    ) as HTMLInputElement
    const adminCb = document.body.querySelector(
      '[data-testid="role-checkbox-admin"]',
    ) as HTMLInputElement
    const saveBtn = document.body.querySelector(
      '[data-testid="assign-role-confirm"]',
    ) as HTMLButtonElement
    expect(teacherCb.checked).toBe(true)
    expect(teacherCb.disabled).toBe(true)
    expect(adminCb.checked).toBe(false)
    expect(saveBtn.disabled).toBe(true)
    expect(
      document.body.querySelector('[data-testid="assign-role-notice"]')?.textContent,
    ).toContain('重新登录')

    // Toggle admin on and submit with in-flight deduplication
    adminCb.checked = true
    adminCb.dispatchEvent(new Event('change'))
    await nextTick()
    expect(saveBtn.disabled).toBe(false)

    let resolveSave!: () => void
    mockedUpdateRoles.mockImplementationOnce(
      () =>
        new Promise<void>((resolve) => {
          resolveSave = resolve
        }),
    )
    mockedFetchList.mockResolvedValueOnce({
      list: [{ ...teacherRow, roles: ['teacher', 'admin'] }],
      total: 1,
    })
    mockedFetchDetail.mockResolvedValueOnce({ ...teacherDetail, roles: ['teacher', 'admin'] })

    saveBtn.click()
    await nextTick()
    saveBtn.click()
    await nextTick()
    expect(mockedUpdateRoles).toHaveBeenCalledTimes(1)
    expect(mockedUpdateRoles).toHaveBeenCalledWith('202', { roles: ['teacher', 'admin'] })
    expect(saveBtn.disabled).toBe(true)

    resolveSave()
    await flushAsync()
    expect(mockedFetchList).toHaveBeenCalledTimes(2)
    expect(mockedFetchDetail).toHaveBeenCalledTimes(2)

    // 403 error preserves session (C09) — row now has ['teacher', 'admin'], so uncheck admin to revoke
    mockedUpdateRoles.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '目标账号超出当前管理范围',
      }),
    )
    ;(container!.querySelector('[data-testid="assign-role-202"]') as HTMLButtonElement).click()
    await flushAsync()
    const nextAdminCb = document.body.querySelector(
      '[data-testid="role-checkbox-admin"]',
    ) as HTMLInputElement
    expect(nextAdminCb.checked).toBe(true)
    nextAdminCb.checked = false
    nextAdminCb.dispatchEvent(new Event('change'))
    await nextTick()
    ;(
      document.body.querySelector('[data-testid="assign-role-confirm"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="assign-role-error"]')?.textContent).toContain(
      '无权修改该账号的系统角色',
    )
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('role-keep-alive')
  })
})

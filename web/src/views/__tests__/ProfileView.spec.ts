import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  changeWebPasswordApi,
  fetchWebMySessionsApi,
  fetchWebProfileApi,
  revokeWebMySessionApi,
  updateWebProfileApi,
} from '@/api/profile'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { UserProfile } from '@/types/user'
import * as transport from '@/utils/request'
import { ApiError } from '@/utils/request'
import ProfileView from '@/views/ProfileView.vue'

vi.mock('@/api/profile', () => ({
  fetchWebProfileApi: vi.fn(),
  updateWebProfileApi: vi.fn(),
  changeWebPasswordApi: vi.fn(),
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

const mockedFetch = vi.mocked(fetchWebProfileApi)
const mockedUpdate = vi.mocked(updateWebProfileApi)
const mockedChangePassword = vi.mocked(changeWebPasswordApi)
const mockedFetchSessions = vi.mocked(fetchWebMySessionsApi)
const mockedRevokeSession = vi.mocked(revokeWebMySessionApi)

const teacherProfile: UserProfile = {
  id: '2',
  username: 'T10001',
  realName: '张老师',
  userType: 'teacher',
  avatarUrl: null,
  mobile: '13800138000',
  email: 'teacher@example.edu.cn',
  college: '计算机学院',
  roles: ['teacher'],
  studentProfile: null,
  teacherProfile: { professionalTitle: '副教授' },
  lastLoginAt: '2026-12-24T08:00:00Z',
  passwordChangedAt: '2026-12-21T08:00:00Z',
  createTime: '2026-12-20T08:00:00Z',
}

const dualTeacherProfile: UserProfile = {
  ...teacherProfile,
  id: '3',
  username: 'T10002',
  realName: '李老师',
  roles: ['teacher', 'admin'],
  teacherProfile: { professionalTitle: '教授' },
}

const adminProfile: UserProfile = {
  id: '1',
  username: 'demo_admin',
  realName: '平台管理员',
  userType: 'admin',
  avatarUrl: null,
  mobile: null,
  email: null,
  college: '信息中心',
  roles: ['admin'],
  studentProfile: null,
  teacherProfile: null,
  lastLoginAt: '2026-12-24T08:00:00Z',
  passwordChangedAt: null,
  createTime: '2026-12-20T08:00:00Z',
}

async function flushAsync() {
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('ProfileView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    mockedFetch.mockReset()
    mockedUpdate.mockReset()
    mockedChangePassword.mockReset()
    mockedFetchSessions.mockReset()
    mockedRevokeSession.mockReset()
    mockedFetchSessions.mockResolvedValue([
      {
        id: '1001',
        clientType: 'Web',
        deviceInfo: 'Chrome · Windows',
        maskedIp: '127.0.*.*',
        loginAt: '2026-12-25T02:00:00Z',
        lastActiveAt: '2026-12-25T02:10:00Z',
        expiresAt: '2027-01-01T02:00:00Z',
        current: true,
      },
    ])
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
  })

  function createTestRouter() {
    return createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/', redirect: '/profile' },
        { path: '/profile', name: ROUTE_NAMES.profile, component: { template: '<div />' } },
        { path: '/login', name: ROUTE_NAMES.login, component: { template: '<div />' } },
      ],
    })
  }

  function mountView(token = 'profile-active-token') {
    const pinia = createPinia()
    setActivePinia(pinia)
    const testRouter = createTestRouter()
    const auth = useAuthStore()
    auth.setSession(
      token,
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
      'standard',
    )
    app = createApp(ProfileView)
    app.use(pinia)
    app.use(testRouter)
    app.mount(container!)
    return { auth, router: testRouter }
  }

  function unmountView() {
    if (app) {
      app.unmount()
      app = null
    }
    if (container) {
      container.innerHTML = ''
    }
  }

  it('validates, uploads and reloads the authenticated avatar with an initial fallback', async () => {
    const avatarUrl = '/api/web/profile/avatar?v=5c2b8197-cf13-48c6-a59a-6ceac8021171'
    const send = vi.spyOn(transport, 'request').mockResolvedValue({ avatarUrl })
    const read = vi.spyOn(transport, 'downloadAvatar').mockResolvedValue(new Blob())
    const revoke = vi.fn()
    vi.stubGlobal(
      'URL',
      class extends URL {
        static createObjectURL = () => 'blob:preview'
        static revokeObjectURL = revoke
      },
    )
    try {
      mockedFetch.mockResolvedValueOnce({ ...teacherProfile })
      const { auth } = mountView()
      await flushAsync()
      expect(container!.querySelector('[data-testid="avatar-fallback"]')?.textContent).toBe('张')
      const input = container!.querySelector<HTMLInputElement>('[data-testid="avatar-file"]')!
      for (const file of [
        new File(['x'], 'a.jpg', { type: 'image/png' }),
        new File([new ArrayBuffer(2097153)], 'a.png', { type: 'image/png' }),
        new File(['x'], 'a.png', { type: 'image/png' }),
      ]) {
        Object.defineProperty(input, 'files', { value: [file], configurable: true })
        input.dispatchEvent(new Event('change'))
        await flushAsync()
        if (file.size > 2097152 || file.name === 'a.jpg') expect(send).not.toHaveBeenCalled()
      }
      expect(send).toHaveBeenCalledTimes(1)
      expect(auth.user?.avatarUrl).toBe(avatarUrl)
      expect(container!.querySelector('img')?.src).toBe('blob:preview')
      unmountView()
      expect(revoke).toHaveBeenCalledWith('blob:preview')
      mockedFetch.mockResolvedValueOnce({ ...teacherProfile, avatarUrl })
      const reloaded = mountView()
      await flushAsync()
      expect(reloaded.auth.user?.avatarUrl).toBe(avatarUrl)
      expect(read).toHaveBeenCalledTimes(2)
      expect(container!.querySelector('img')?.src).toBe('blob:preview')
      unmountView()
    } finally {
      vi.restoreAllMocks()
      vi.unstubAllGlobals()
    }
  })

  it('displays teacher, dual-role teacher, and independent admin profiles without remark', async () => {
    mockedFetch.mockResolvedValueOnce(teacherProfile)
    mountView()
    await flushAsync()

    expect(container!.querySelector('[data-testid="profile-teacher-section"]')).not.toBeNull()
    expect(container!.textContent).toContain('副教授')
    expect(container!.textContent).not.toContain('管理员备注')

    unmountView()

    mockedFetch.mockResolvedValueOnce(dualTeacherProfile)
    mountView()
    await flushAsync()

    expect(container!.querySelector('[data-testid="profile-teacher-section"]')).not.toBeNull()
    expect(container!.textContent).toContain('教师 · 兼任管理员')
    expect(container!.textContent).toContain('教授')

    unmountView()

    mockedFetch.mockResolvedValueOnce(adminProfile)
    mountView()
    await flushAsync()

    expect(container!.querySelector('[data-testid="profile-teacher-section"]')).toBeNull()
    expect(container!.textContent).toContain('独立管理员')
  })

  it('submits partial update, clears mobile/email with explicit null, re-reads, and keeps session', async () => {
    mockedFetch.mockResolvedValueOnce(teacherProfile)
    mockedUpdate.mockResolvedValueOnce(undefined)
    mockedFetch.mockResolvedValueOnce({ ...teacherProfile, mobile: '13911112222', email: null })

    const { auth } = mountView('keep-session-token')
    await flushAsync()

    const mobileInput = container!.querySelector(
      '[data-testid="profile-mobile-input"]',
    ) as HTMLInputElement
    mobileInput.value = '13911112222'
    mobileInput.dispatchEvent(new Event('input'))

    const clearEmailBtn = container!.querySelector(
      '[data-testid="clear-email-btn"]',
    ) as HTMLButtonElement
    clearEmailBtn.click()
    await nextTick()

    const form = container!.querySelector('form')!
    expect(form.hasAttribute('novalidate')).toBe(true)
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()

    expect(mockedUpdate).toHaveBeenCalledWith({ mobile: '13911112222', email: null })
    expect(mockedFetch).toHaveBeenCalledTimes(2)
    expect(container!.querySelector('[data-testid="profile-save-success"]')).not.toBeNull()
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('keep-session-token')
  })

  it('validates invalid mobile/email client-side and surfaces server 400 error', async () => {
    mockedFetch.mockResolvedValueOnce(teacherProfile)
    mountView()
    await flushAsync()

    const mobileInput = container!.querySelector(
      '[data-testid="profile-mobile-input"]',
    ) as HTMLInputElement
    mobileInput.value = '12345'
    mobileInput.dispatchEvent(new Event('input'))
    const form = container!.querySelector('form')!
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdate).not.toHaveBeenCalled()
    expect(container!.querySelector('[data-testid="profile-form-error"]')?.textContent).toContain(
      '手机号格式不正确',
    )

    mobileInput.value = '13800138000'
    mobileInput.dispatchEvent(new Event('input'))
    const emailInput = container!.querySelector(
      '[data-testid="profile-email-input"]',
    ) as HTMLInputElement
    emailInput.value = 'a..b@example.com'
    emailInput.dispatchEvent(new Event('input'))
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedUpdate).not.toHaveBeenCalled()
    expect(container!.querySelector('[data-testid="profile-form-error"]')?.textContent).toContain(
      '邮箱格式不正确',
    )

    emailInput.value = 'valid@example.edu.cn'
    emailInput.dispatchEvent(new Event('input'))
    mockedUpdate.mockRejectedValueOnce(
      new ApiError({ kind: 'business', code: 400, businessCode: 400, message: '参数校验失败' }),
    )
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="profile-form-error"]')?.textContent).toContain(
      '参数校验失败',
    )
  })

  it('handles load error retry and reports follow-up GET failure separately from PATCH save', async () => {
    mockedFetch.mockRejectedValueOnce(new Error('网络断开'))
    mountView()
    await flushAsync()
    expect(container!.querySelector('[data-testid="profile-error-state"]')).not.toBeNull()

    mockedFetch.mockResolvedValueOnce(teacherProfile)
    const retryBtn = Array.from(container!.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('重试'),
    )
    retryBtn?.click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="profile-readonly-card"]')).not.toBeNull()

    const clearBtn = container!.querySelector(
      '[data-testid="clear-mobile-btn"]',
    ) as HTMLButtonElement
    clearBtn.click()
    await nextTick()
    mockedUpdate.mockResolvedValueOnce(undefined)
    mockedFetch.mockRejectedValueOnce(new Error('回读超时'))
    const form = container!.querySelector('form')!
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="profile-save-success"]')?.textContent).toContain(
      '已保存，但重新读取最新资料失败',
    )
  })

  it('validates change-password inputs, preserves session on 101002/100012/429, and redirects to login on success', async () => {
    mockedFetch.mockResolvedValueOnce(teacherProfile)
    const { auth, router } = mountView('pwd-session-token')
    await router.push('/profile')
    await router.isReady()
    await flushAsync()

    const oldInput = container!.querySelector(
      '[data-testid="old-password-input"]',
    ) as HTMLInputElement
    const newInput = container!.querySelector(
      '[data-testid="new-password-input"]',
    ) as HTMLInputElement
    const confirmInput = container!.querySelector(
      '[data-testid="confirm-password-input"]',
    ) as HTMLInputElement
    const form = container!.querySelector('[data-testid="change-password-form"]') as HTMLFormElement

    // Short password rejected client-side
    oldInput.value = 'OldStrongPass-2026!'
    oldInput.dispatchEvent(new Event('input'))
    newInput.value = 'short-14-chars'
    newInput.dispatchEvent(new Event('input'))
    confirmInput.value = 'short-14-chars'
    confirmInput.dispatchEvent(new Event('input'))
    await nextTick()
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedChangePassword).not.toHaveBeenCalled()
    expect(
      container!.querySelector('[data-testid="change-password-error"]')?.textContent,
    ).toContain('15 个字符')

    // Same as old rejected client-side
    newInput.value = 'OldStrongPass-2026!'
    newInput.dispatchEvent(new Event('input'))
    confirmInput.value = 'OldStrongPass-2026!'
    confirmInput.dispatchEvent(new Event('input'))
    await nextTick()
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushAsync()
    expect(mockedChangePassword).not.toHaveBeenCalled()
    expect(
      container!.querySelector('[data-testid="change-password-error"]')?.textContent,
    ).toContain('不能与当前密码相同')

    // Server errors 101002 / 100012 / 429 preserve session
    newInput.value = 'BrandNewStrongPass-2026!'
    newInput.dispatchEvent(new Event('input'))
    confirmInput.value = 'BrandNewStrongPass-2026!'
    confirmInput.dispatchEvent(new Event('input'))
    await nextTick()

    for (const err of [
      new ApiError({ kind: 'business', code: 101002, businessCode: 101002, message: '原密码错误' }),
      new ApiError({
        kind: 'business',
        code: 100012,
        businessCode: 100012,
        message: '新密码过于常见',
      }),
      new ApiError({
        kind: 'rate_limited',
        code: 429,
        httpStatus: 429,
        message: '修改密码尝试次数过多',
      }),
    ]) {
      mockedChangePassword.mockRejectedValueOnce(err)
      form.dispatchEvent(new Event('submit', { cancelable: true }))
      await flushAsync()
      expect(
        container!.querySelector('[data-testid="change-password-error"]')?.textContent,
      ).toContain(err.message)
      expect(auth.isAuthenticated).toBe(true)
      expect(auth.accessToken).toBe('pwd-session-token')
    }

    // Success clears session and redirects to /login?reason=password-changed
    mockedChangePassword.mockResolvedValueOnce(undefined)
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => {
      expect(auth.isAuthenticated).toBe(false)
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    })

    expect(mockedChangePassword).toHaveBeenLastCalledWith({
      oldPassword: 'OldStrongPass-2026!',
      newPassword: 'BrandNewStrongPass-2026!',
    })
    expect(auth.accessToken).toBe('')
    expect(router.currentRoute.value.query.reason).toBe('password-changed')
  })
})

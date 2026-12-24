import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchWebProfileApi, updateWebProfileApi } from '@/api/profile'
import { useAuthStore } from '@/stores/auth'
import type { UserProfile } from '@/types/user'
import { ApiError } from '@/utils/request'
import ProfileView from '@/views/ProfileView.vue'

vi.mock('@/api/profile', () => ({
  fetchWebProfileApi: vi.fn(),
  updateWebProfileApi: vi.fn(),
}))

const mockedFetch = vi.mocked(fetchWebProfileApi)
const mockedUpdate = vi.mocked(updateWebProfileApi)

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

  function mountView(token = 'profile-active-token') {
    const pinia = createPinia()
    setActivePinia(pinia)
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
    app.mount(container!)
    return auth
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

    const auth = mountView('keep-session-token')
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
})

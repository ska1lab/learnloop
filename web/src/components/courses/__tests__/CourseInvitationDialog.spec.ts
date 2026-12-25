import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref, type App } from 'vue'
import {
  closeCourseInvitationApi,
  fetchCourseInvitationApi,
  openCourseInvitationApi,
  resetCourseInvitationApi,
} from '@/api/courseInvitation'
import CourseInvitationDialog from '@/components/courses/CourseInvitationDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courseInvitation', () => ({
  fetchCourseInvitationApi: vi.fn(),
  openCourseInvitationApi: vi.fn(),
  resetCourseInvitationApi: vi.fn(),
  closeCourseInvitationApi: vi.fn(),
}))

const mockedFetch = vi.mocked(fetchCourseInvitationApi)
const mockedOpen = vi.mocked(openCourseInvitationApi)
const mockedReset = vi.mocked(resetCourseInvitationApi)
const mockedClose = vi.mocked(closeCourseInvitationApi)

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseInvitationDialog', () => {
  let host: HTMLDivElement
  let app: App<Element> | null = null

  beforeEach(() => {
    setActivePinia(createPinia())
    host = document.createElement('div')
    document.body.appendChild(host)
    vi.clearAllMocks()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    host.remove()
  })

  it('shows mask only on query, reveals plaintext once on open, and wipes input value on close/unmount', async () => {
    mockedFetch.mockResolvedValue({
      courseId: '101',
      state: 'CLOSED',
      codeHint: null,
      expiresAt: null,
      issuedAt: null,
      version: null,
      canManage: true,
    })
    mockedOpen.mockResolvedValue({
      courseId: '101',
      state: 'OPEN',
      code: 'AB23CD89',
      codeHint: 'AB****89',
      expiresAt: '2026-09-17T08:00:00Z',
      issuedAt: '2026-09-10T08:00:00Z',
      version: 1,
      canManage: true,
    })

    const open = ref(true)
    app = createApp({
      setup() {
        return () =>
          h(CourseInvitationDialog, {
            open: open.value,
            'onUpdate:open': (v: boolean) => {
              open.value = v
            },
            courseId: '101',
            courseName: '数据库原理',
            className: '软件1班',
            courseStatus: 'ONGOING',
          })
      },
    })
    app.mount(host)
    await flushAsync()

    expect(document.body.querySelector('[data-testid="invitation-plain-code-input"]')).toBeNull()

    const openBtn = document.body.querySelector(
      '[data-testid="invitation-open-btn"]',
    ) as HTMLButtonElement
    openBtn.click()
    await flushAsync()

    expect(mockedOpen).toHaveBeenCalledWith('101', { validForSeconds: 604800, version: null })
    const input = document.body.querySelector(
      '[data-testid="invitation-plain-code-input"]',
    ) as HTMLInputElement
    expect(input.value).toBe('AB23CD89')

    // Retain DOM node reference and close dialog: value & attribute must be wiped
    open.value = false
    await flushAsync()
    expect(input.value).toBe('')
    expect(input.getAttribute('value')).toBeNull()
  })

  it('wipes plaintext code when switching course or auth session', async () => {
    mockedFetch.mockResolvedValue({
      courseId: '101',
      state: 'OPEN',
      codeHint: 'AB****89',
      expiresAt: '2026-09-17T08:00:00Z',
      issuedAt: '2026-09-10T08:00:00Z',
      version: 1,
      canManage: true,
    })
    mockedReset.mockResolvedValue({
      courseId: '101',
      state: 'OPEN',
      code: 'ZX98CV76',
      codeHint: 'ZX****76',
      expiresAt: '2026-09-17T08:00:00Z',
      issuedAt: '2026-09-10T08:00:00Z',
      version: 2,
      canManage: true,
    })

    const cid = ref('101')
    const open = ref(true)
    app = createApp({
      setup() {
        return () =>
          h(CourseInvitationDialog, {
            open: open.value,
            'onUpdate:open': (v: boolean) => {
              open.value = v
            },
            courseId: cid.value,
            courseName: '数据库原理',
            className: '软件1班',
            courseStatus: 'ONGOING',
          })
      },
    })
    app.mount(host)
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="invitation-reset-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    const input = document.body.querySelector(
      '[data-testid="invitation-plain-code-input"]',
    ) as HTMLInputElement
    expect(input.value).toBe('ZX98CV76')

    cid.value = '202'
    await flushAsync()
    expect(input.value).toBe('')

    // Also test loginEpoch change clears dialog open state
    const authStore = useAuthStore()
    authStore.loginEpoch += 1
    await flushAsync()
    expect(open.value).toBe(false)
  })

  it('does not treat an unavailable invitation status as a closed code', async () => {
    mockedFetch.mockRejectedValueOnce(new Error('查询失败'))
    app = createApp(CourseInvitationDialog, {
      open: true,
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
    })
    app.mount(host)
    await flushAsync()
    expect(document.body.textContent).toContain('查询失败')
    expect(document.body.querySelector('[data-testid="invitation-open-btn"]')).toBeNull()
    expect(document.body.textContent).not.toContain('未开启')
  })

  it('requires confirm before closing and emits forbidden on 403', async () => {
    const onForbidden = vi.fn()
    mockedFetch.mockResolvedValue({
      courseId: '101',
      state: 'OPEN',
      codeHint: 'AB****89',
      expiresAt: '2026-09-17T08:00:00Z',
      issuedAt: '2026-09-10T08:00:00Z',
      version: 3,
      canManage: true,
    })
    mockedClose.mockRejectedValue(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权管理邀请码' }),
    )

    app = createApp(CourseInvitationDialog, {
      open: true,
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
      onForbidden,
    })
    app.mount(host)
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="invitation-close-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedClose).not.toHaveBeenCalled()
    ;(
      document.body.querySelector(
        '[data-testid="invitation-close-confirm-btn"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(mockedClose).toHaveBeenCalledWith('101', 3)
    expect(onForbidden).toHaveBeenCalledWith('无权管理邀请码')
  })
})

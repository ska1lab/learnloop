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

  function mountDialog(onForbidden?: (message: string) => void) {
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
            onForbidden,
            courseName: '数据库原理',
            className: '软件1班',
            courseStatus: 'ONGOING',
          })
      },
    })
    app.mount(host)
    return { open, cid }
  }

  beforeEach(() => {
    setActivePinia(createPinia())
    host = document.createElement('div')
    document.body.appendChild(host)
    vi.resetAllMocks()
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

    const { open } = mountDialog()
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

    const { open, cid } = mountDialog()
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
    mountDialog()
    await flushAsync()
    expect(document.body.textContent).toContain('查询失败')
    expect(document.body.querySelector('[data-testid="invitation-open-btn"]')).toBeNull()
    expect(document.body.textContent).not.toContain('未开启')
  })

  it.each([
    new ApiError({ kind: 'business', code: 200901, businessCode: 200901, message: '版本冲突' }),
    new ApiError({ kind: 'timeout', code: null, message: '请求超时' }),
  ])(
    'rechecks uncertain writes and keeps the error visible after refresh ($kind)',
    async (error) => {
      const original = {
        courseId: '101',
        state: 'OPEN' as const,
        codeHint: 'AB****89',
        expiresAt: '2026-09-17T08:00:00Z',
        issuedAt: '2026-09-10T08:00:00Z',
        version: 1,
        canManage: true,
      }
      mockedFetch.mockResolvedValueOnce(original).mockResolvedValueOnce({
        ...original,
        codeHint: 'CD****23',
        version: 2,
      })
      mockedReset.mockRejectedValueOnce(error)
      mountDialog()
      await flushAsync()
      document.body
        .querySelector<HTMLButtonElement>('[data-testid="invitation-reset-btn"]')!
        .click()
      await flushAsync()
      expect(mockedReset).toHaveBeenCalledTimes(1)
      expect(document.body.textContent).toContain(error.message)
      expect(document.body.textContent).toContain('CD****23')
    },
  )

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

    mountDialog(onForbidden)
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

// @vitest-environment jsdom
import type { MobileQaCitation, MobileQaCitationDetail } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import type { Pinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, reactive } from 'vue'
import type { App } from 'vue'
import * as qaApi from '@/api/qa'
import QaCitationSheet from '@/components/QaCitationSheet.vue'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'

vi.mock('@/api/qa', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/qa')>()
  return { ...actual, fetchMobileQaCitationApi: vi.fn() }
})

const mockedFetchCitation = vi.mocked(qaApi.fetchMobileQaCitationApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeDetail(overrides: Partial<MobileQaCitationDetail> = {}): MobileQaCitationDetail {
  return {
    id: 'cit1',
    number: 1,
    materialId: 'm1',
    materialName: '第一章 课件',
    versionId: 'v1',
    versionNo: 1,
    displayLocation: '第 1 页',
    snippet: '原文片段',
    currentVersion: true,
    oldVersion: false,
    expand: null,
    previous: null,
    next: null,
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('mobile QaCitationSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: Pinia
  let closeHandler: ReturnType<typeof vi.fn>
  let forbiddenHandler: ReturnType<typeof vi.fn>
  let restrictedHandler: ReturnType<typeof vi.fn>

  beforeEach(() => {
    vi.resetAllMocks()
    document.body.style.overflow = 'auto'
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
      navigateTo: vi.fn(),
    })
    pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('token', {
      id: 'S001',
      username: 'S001',
      displayName: '学生A',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:query', 'course:material:query'],
    })
    closeHandler = vi.fn()
    forbiddenHandler = vi.fn()
    restrictedHandler = vi.fn()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.style.overflow = ''
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  function mountSheet(initial: {
    open?: boolean
    citation?: MobileQaCitation | null
    canPreviewMaterial?: boolean
  } = {}) {
    const state = reactive({
      open: initial.open ?? true,
      courseId: '10',
      conversationId: 'c1',
      turnId: 't1',
      citation: initial.citation === undefined
        ? { id: 'cit1', number: 1, masked: false } as MobileQaCitation
        : initial.citation,
      canPreviewMaterial: initial.canPreviewMaterial ?? true,
    })
    closeHandler.mockImplementation(() => {
      state.open = false
    })
    app = createApp({
      render: () => h(QaCitationSheet, {
        open: state.open,
        courseId: state.courseId,
        conversationId: state.conversationId,
        turnId: state.turnId,
        citation: state.citation,
        canPreviewMaterial: state.canPreviewMaterial,
        onClose: closeHandler,
        onForbidden: forbiddenHandler,
        onRestricted: restrictedHandler,
      }),
    })
    app.use(pinia)
    app.mount(container)
    return state
  }

  it('locks body overflow while open, restores it on close and unmount, and keeps detail clear after close', async () => {
    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    const state = mountSheet()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    expect(container.textContent).toContain('原文片段')
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeTruthy()

    ;(container.querySelector('[data-testid="qa-citation-close"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(closeHandler).toHaveBeenCalledTimes(1)
    expect(state.open).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()

    state.open = true
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    app!.unmount()
    app = null
    expect(document.body.style.overflow).toBe('auto')
  })

  it('clears detail and emits restricted on 300408; parent-driven close releases scroll lock', async () => {
    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    const state = mountSheet()
    await flushAsync()
    expect(container.textContent).toContain('第一章 课件')

    mockedFetchCitation.mockRejectedValueOnce(
      createHttpError({
        type: HttpErrorType.Business,
        code: 300408,
        statusCode: 200,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    ;(container.querySelector('[data-testid="qa-citation-expand-next"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(restrictedHandler).toHaveBeenCalledTimes(1)
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()
    expect(container.textContent).not.toContain('原文片段')
    expect(container.querySelector('[data-testid="qa-citation-error"]')).toBeNull()
    state.open = false
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')

    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    state.open = true
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    mockedFetchCitation.mockRejectedValueOnce(
      createHttpError({
        type: HttpErrorType.Business,
        code: 403,
        statusCode: 403,
        message: '无权访问',
      }),
    )
    ;(container.querySelector('[data-testid="qa-citation-expand-next"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(forbiddenHandler).toHaveBeenCalledTimes(1)
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()
    // 403/300408 的滚动锁释放与关闭由父组件真实事件链完成；父组件关闭后滚动锁必须释放。
    state.open = false
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
  })

  it('rejects citation detail whose id or number belongs to another citation', async () => {
    mockedFetchCitation
      .mockResolvedValueOnce(makeDetail({ id: 'cit-other', materialName: '外部课件', snippet: '外部原文' }))
      .mockResolvedValueOnce(makeDetail({ id: 'cit1', number: 2, materialName: '外部编号课件', snippet: '外部编号原文' }))
      .mockResolvedValueOnce(makeDetail({ materialName: '正确课件', snippet: '正确原文' }))
    const state = mountSheet()
    await flushAsync()
    expect(container.textContent).not.toContain('外部课件')
    expect(container.textContent).not.toContain('外部原文')
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()

    state.open = false
    await flushAsync()
    state.open = true
    await flushAsync()
    expect(container.textContent).not.toContain('外部编号课件')
    expect(container.textContent).not.toContain('外部编号原文')

    state.open = false
    await flushAsync()
    state.open = true
    await flushAsync()
    expect(container.textContent).toContain('正确课件')
    expect(container.textContent).toContain('正确原文')
  })

  it('invalidates an in-flight detail when closed and reopened with the same ids and shows only the new response', async () => {
    const first = deferred<MobileQaCitationDetail>()
    const second = deferred<MobileQaCitationDetail>()
    mockedFetchCitation
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
    const state = mountSheet()
    await flushAsync()
    expect(mockedFetchCitation).toHaveBeenCalledTimes(1)
    state.open = false
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
    state.open = true
    await flushAsync()
    expect(mockedFetchCitation).toHaveBeenCalledTimes(2)
    second.resolve(makeDetail({ materialName: '新课件', snippet: '新原文' }))
    await flushAsync()
    expect(container.textContent).toContain('新课件')
    expect(container.textContent).toContain('新原文')
    first.resolve(makeDetail({ materialName: '旧课件', snippet: '旧原文' }))
    await flushAsync()
    expect(container.textContent).toContain('新课件')
    expect(container.textContent).not.toContain('旧课件')
    expect(container.textContent).not.toContain('旧原文')
  })

  it('closes, clears in-flight citation detail and releases scroll on auth switch/logout, but keeps detail on token renewal', async () => {
    const pending = deferred<MobileQaCitationDetail>()
    mockedFetchCitation
      .mockResolvedValueOnce(makeDetail())
      .mockReturnValueOnce(pending.promise)
    const state = mountSheet()
    await flushAsync()
    expect(container.textContent).toContain('原文片段')
    const auth = useAuthStore()
    auth.accessToken = 'token-renewed'
    await flushAsync()
    expect(closeHandler).not.toHaveBeenCalled()
    expect(container.textContent).toContain('第一章 课件')
    expect(document.body.style.overflow).toBe('hidden')

    // 同一账号续期后 begin 的展开请求在切号时仍应失效，且清空详情、释放滚动锁。
    ;(container.querySelector('[data-testid="qa-citation-expand-next"]') as HTMLButtonElement).click()
    // 切到另一账号：关闭、清空、释放滚动锁，迟到响应不得回填。
    auth.user = {
      id: 'S002',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:query', 'course:material:query'],
    }
    auth.loginEpoch += 1
    auth.accessToken = 'token-b'
    await flushAsync()
    expect(closeHandler).toHaveBeenCalledTimes(1)
    expect(state.open).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    expect(container.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    pending.resolve(makeDetail({ snippet: 'OLD_ACCOUNT_SECRET' }))
    await flushAsync()
    expect(container.textContent).not.toContain('OLD_ACCOUNT_SECRET')
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()

    // 重新打开后登出同样关闭并释放滚动锁。
    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    state.open = true
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    auth.accessToken = ''
    auth.user = null
    await flushAsync()
    expect(closeHandler).toHaveBeenCalledTimes(2)
    expect(state.open).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    expect(container.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
  })

  it('closes on same-account permission loss and keeps detail when a permission is only added', async () => {
    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    const state = mountSheet()
    await flushAsync()
    expect(container.textContent).toContain('原文片段')
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: ['course:qa:query', 'course:material:query', 'course:qa:list'],
    }
    await flushAsync()
    expect(closeHandler).not.toHaveBeenCalled()
    expect(container.textContent).toContain('原文片段')

    auth.user = {
      ...auth.user!,
      permissions: ['course:qa:query'],
    }
    await flushAsync()
    expect(closeHandler).toHaveBeenCalledTimes(1)
    expect(state.open).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    expect(container.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
  })

  it('ignores a stale citation error after the course/conversation target changed', async () => {
    const oldPending = deferred<MobileQaCitationDetail>()
    mockedFetchCitation
      .mockReturnValueOnce(oldPending.promise)
      .mockResolvedValueOnce(makeDetail({ materialName: '新课程课件' }))
    const state = mountSheet()
    await flushAsync()
    state.courseId = '11'
    state.conversationId = 'c2'
    await flushAsync()
    oldPending.reject(
      createHttpError({
        type: HttpErrorType.Business,
        code: 300408,
        statusCode: 200,
        message: '旧目标引用受限',
      }),
    )
    await flushAsync()
    expect(restrictedHandler).not.toHaveBeenCalled()
    expect(forbiddenHandler).not.toHaveBeenCalled()
    expect(container.textContent).toContain('新课程课件')
  })

  it('gates current-version material preview by course:material:query and old-version rules', async () => {
    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    const state = mountSheet({ canPreviewMaterial: false })
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-citation-open-material"]')).toBeNull()
    state.open = false
    await flushAsync()

    mockedFetchCitation.mockResolvedValueOnce(makeDetail())
    state.canPreviewMaterial = true
    state.open = true
    await flushAsync()
    const button = container.querySelector('[data-testid="qa-citation-open-material"]') as HTMLButtonElement
    expect(button).toBeTruthy()
    button.click()
    await flushAsync()
    const uniMock = (globalThis as unknown as { uni: { navigateTo: ReturnType<typeof vi.fn> } }).uni
    expect(uniMock.navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/material-detail?courseId=10&materialId=m1',
    })
    expect(closeHandler).toHaveBeenCalled()
    state.open = false
    await flushAsync()

    mockedFetchCitation.mockResolvedValueOnce(
      makeDetail({ currentVersion: false, oldVersion: true }),
    )
    state.open = true
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-citation-open-material"]')).toBeNull()
  })
})

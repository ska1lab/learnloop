// @vitest-environment jsdom
import type { MobileQaConversationSummary, MobileQaTurn } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import type { Pinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import type { App } from 'vue'
import * as qaApi from '@/api/qa'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import QaChatPage from '@/pages/qa/chat.vue'
import { useAuthStore } from '@/store/auth'

const hooks = vi.hoisted(() => ({
  onLoad: vi.fn(),
  onShow: vi.fn(),
  onHide: vi.fn(),
  onUnload: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

const route = vi.hoisted(() => ({
  path: '/pages/qa/chat',
  query: {} as Record<string, unknown>,
}))
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const routeState = reactive(route)
  return {
    useRoute: () => routeState,
    useRouter: () => ({ replace: vi.fn(async () => {}) }),
    __route: routeState,
  }
})

vi.mock('@/api/qa', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/qa')>()
  return {
    ...actual,
    fetchMobileQaConversationApi: vi.fn(),
    createMobileQaConversationApi: vi.fn(),
    submitMobileQaTurnApi: vi.fn(),
    fetchMobileQaTurnApi: vi.fn(),
    cancelMobileQaTurnApi: vi.fn(),
    fetchMobileQaCitationApi: vi.fn(),
  }
})

const mockedConversation = vi.mocked(qaApi.fetchMobileQaConversationApi)
const mockedCitation = vi.mocked(qaApi.fetchMobileQaCitationApi)
const mockedRefresh = vi.mocked(qaApi.fetchMobileQaTurnApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeCitationDetail(overrides: Partial<Awaited<ReturnType<typeof qaApi.fetchMobileQaCitationApi>>> = {}) {
  return {
    id: 'cit1',
    number: 1,
    materialId: 'm1',
    materialName: '第一章 课件',
    versionId: 'v1',
    versionNo: 1,
    displayLocation: '第 1 页',
    snippet: '引用原文唯一值',
    currentVersion: true,
    oldVersion: false,
    expand: null,
    previous: null,
    next: null,
    ...overrides,
  }
}

function makeConversation(): MobileQaConversationSummary {
  return {
    id: 'c1',
    title: '历史会话',
    scopeType: 'ALL_COURSE',
    scopeKnowledgePointId: null,
    materialIds: [],
    turnCount: 1,
    lastTurnAt: null,
    createTime: null,
    updateTime: null,
  }
}

function makeTurn(overrides: Partial<MobileQaTurn> = {}): MobileQaTurn {
  return {
    id: 't1',
    conversationId: 'c1',
    courseId: '10',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '索引加速查询[1]',
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: null,
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [
      {
        id: 'cit1',
        number: 1,
        masked: false,
        materialId: 'm1',
        materialName: '第一章 课件',
        displayLocation: '第 1 页',
        versionNo: 1,
      },
    ],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 10; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('qa chat page DOM permissions and scrolling', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: Pinia

  beforeEach(async () => {
    vi.resetAllMocks()
    vi.stubGlobal('definePage', vi.fn())
    document.body.style.overflow = 'auto'
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { path: string, query: Record<string, unknown> }
    }
    routerMock.__route.path = '/pages/qa/chat'
    route.query = { courseId: '10', conversationId: 'c1' }
    Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
      switchTab: vi.fn(),
      navigateBack: vi.fn(),
      navigateTo: vi.fn(),
      pageScrollTo: vi.fn(),
      setClipboardData: vi.fn((options?: { success?: () => void }) => options?.success?.()),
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
      permissions: ['course:qa:list', 'course:qa:query', 'course:qa:ask'],
    })
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.style.overflow = ''
    document.body.innerHTML = ''
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  async function mountChat(
    query: Record<string, unknown> = { courseId: '10', conversationId: 'c1' },
    turns: MobileQaTurn[] = [makeTurn()],
  ) {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns,
    })
    app = createApp(QaChatPage)
    app.use(pinia)
    app.mount(container)
    const hooksCalls = hooks
    hooksCalls.onLoad.mock.calls.at(-1)![0](query)
    hooksCalls.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
  }

  it('hides stop buttons without cancel permission and shows them once permission is present', async () => {
    await mountChat(undefined, [makeTurn({
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })])
    expect(document.body.querySelector('[data-testid="qa-chat-stop-btn"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="qa-chat-stop-btn-bottom"]')).toBeNull()
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:query', 'course:qa:ask', 'course:qa:cancel'],
    })
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-chat-stop-btn"]')).toBeTruthy()
    expect(document.body.querySelector('[data-testid="qa-chat-stop-btn-bottom"]')).toBeTruthy()
  })

  it('gates the citation current-version material entry by course:material:query', async () => {
    mockedCitation.mockResolvedValue({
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
    })
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeTruthy()
    expect(document.body.querySelector('[data-testid="qa-citation-open-material"]')).toBeNull()
    ;(document.body.querySelector('[data-testid="qa-citation-close"]') as HTMLButtonElement).click()
    await flushAsync()

    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: [
        'course:qa:list',
        'course:qa:query',
        'course:qa:ask',
        'course:material:query',
      ],
    })
    await flushAsync()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-open-material"]')).toBeTruthy()
  })

  it('restores body overflow and page scroll position on close and clears the sheet on account switch', async () => {
    Object.defineProperty(window, 'scrollY', { value: 240, configurable: true })
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    mockedCitation.mockResolvedValue({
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
    })
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    ;(document.body.querySelector('[data-testid="qa-citation-close"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
    expect(scrollTo).toHaveBeenCalledWith(0, 240)
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()

    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    const auth = useAuthStore()
    auth.user = {
      id: 'S002',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:list', 'course:qa:query', 'course:qa:ask'],
    }
    auth.loginEpoch += 1
    auth.accessToken = 'token-b'
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.textContent).not.toContain('原文片段')
    expect(document.body.textContent).not.toContain('索引加速查询')
  })

  it('clears citation sheet content and scroll lock on 300408 restricted', async () => {
    mockedCitation.mockResolvedValueOnce(makeCitationDetail())
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    expect(document.body.textContent).toContain('引用原文唯一值')
    mockedCitation.mockRejectedValueOnce(
      createHttpError({
        type: HttpErrorType.Business,
        code: 300408,
        statusCode: 200,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '部分依据不可访问',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      })],
    })
    ;(document.body.querySelector('[data-testid="qa-citation-expand-next"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="qa-chat-protected-banner"]')).toBeTruthy()
    expect(document.body.textContent).not.toContain('索引加速查询')
    expect(document.body.textContent).not.toContain('第一章 课件')
    expect(document.body.textContent).not.toContain('引用原文唯一值')
  })

  it('clears citation sheet content and scroll lock through the real parent chain on 403', async () => {
    mockedCitation.mockResolvedValueOnce(makeCitationDetail())
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    expect(document.body.textContent).toContain('引用原文唯一值')
    mockedCitation.mockRejectedValueOnce(
      createHttpError({
        type: HttpErrorType.Business,
        code: 403,
        statusCode: 403,
        message: '无权访问',
      }),
    )
    ;(document.body.querySelector('[data-testid="qa-citation-expand-next"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="qa-chat-forbidden"]')).toBeTruthy()
    expect(document.body.textContent).not.toContain('索引加速查询')
    expect(document.body.textContent).not.toContain('第一章 课件')
    expect(document.body.textContent).not.toContain('引用原文唯一值')
  })

  it('closes an open citation on onHide and never shows old detail when protected history returns after onShow', async () => {
    mockedCitation.mockResolvedValueOnce(makeCitationDetail())
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeTruthy()
    expect(document.body.textContent).toContain('第一章 课件')
    expect(document.body.textContent).toContain('引用原文唯一值')
    expect(document.body.style.overflow).toBe('hidden')

    hooks.onHide.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.textContent).not.toContain('引用原文唯一值')

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '部分依据不可访问',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      })],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.querySelector('[data-testid="qa-chat-protected-banner"]')).toBeTruthy()
    expect(document.body.textContent).not.toContain('第一章 课件')
    expect(document.body.textContent).not.toContain('引用原文唯一值')
    expect(document.body.textContent).not.toContain('索引加速查询')
  })

  it('invalidates an in-flight citation detail across onHide/onShow and re-requests on next click', async () => {
    const pendingFirst = deferred<Awaited<ReturnType<typeof qaApi.fetchMobileQaCitationApi>>>()
    mockedCitation
      .mockReturnValueOnce(pendingFirst.promise)
      .mockResolvedValueOnce(makeCitationDetail({ materialName: '新课件', snippet: '新原文片段' }))
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-loading"]')).toBeTruthy()
    expect(document.body.style.overflow).toBe('hidden')

    hooks.onHide.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    pendingFirst.resolve(makeCitationDetail({ materialName: '旧课件', snippet: '旧延迟原文' }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.textContent).not.toContain('旧课件')
    expect(document.body.textContent).not.toContain('旧延迟原文')
    expect(mockedCitation).toHaveBeenCalledTimes(1)

    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCitation).toHaveBeenCalledTimes(2)
    expect(mockedCitation.mock.calls[1]?.slice(0, 4)).toEqual(['10', 'c1', 't1', 'cit1'])
    expect(document.body.textContent).toContain('新课件')
    expect(document.body.textContent).toContain('新原文片段')
    expect(document.body.textContent).not.toContain('旧课件')
    expect(document.body.style.overflow).toBe('hidden')
  })

  it('closes the citation sheet when a visible history refresh returns protected turns', async () => {
    mockedCitation.mockResolvedValueOnce(makeCitationDetail())
    await mountChat()
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeTruthy()
    expect(document.body.textContent).toContain('引用原文唯一值')

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '部分依据不可访问',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      })],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.textContent).not.toContain('第一章 课件')
    expect(document.body.textContent).not.toContain('引用原文唯一值')
    expect(document.body.querySelector('[data-testid="qa-chat-protected-banner"]')).toBeTruthy()
  })

  it('closes an open or loading citation and never exposes old content when copy recheck returns protectedContent=true', async () => {
    const pendingCitation = deferred<Awaited<ReturnType<typeof qaApi.fetchMobileQaCitationApi>>>()
    mockedCitation.mockReturnValueOnce(pendingCitation.promise)
    const revalidation = deferred<{
      conversation: MobileQaConversationSummary
      turns: MobileQaTurn[]
    }>()
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      protectionMessage: '受限',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    await mountChat()
    mockedConversation.mockReturnValueOnce(revalidation.promise)
    ;(document.body.querySelector('[data-testid="qa-chat-citation-1"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(document.body.style.overflow).toBe('hidden')
    ;(document.body.querySelector('[data-testid="qa-chat-copy-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    const uniMock = (globalThis as unknown as { uni: { setClipboardData: ReturnType<typeof vi.fn> } }).uni
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.style.overflow).toBe('auto')
    expect(document.body.querySelector('[data-testid="qa-chat-protected-banner"]')).toBeTruthy()
    expect(document.body.textContent).not.toContain('索引加速查询')
    expect(document.body.textContent).not.toContain('第一章 课件')
    expect(document.body.textContent).not.toContain('引用原文唯一值')

    pendingCitation.resolve(makeCitationDetail({ materialName: '旧课件', snippet: '旧延迟原文' }))
    await flushAsync()
    expect(document.body.querySelector('[data-testid="qa-citation-sheet"]')).toBeNull()
    expect(document.body.textContent).not.toContain('旧课件')
    expect(document.body.textContent).not.toContain('旧延迟原文')
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '受限',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      })],
    })
    await flushAsync()
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
    expect(document.body.textContent).not.toContain('索引加速查询')
    expect(document.body.querySelector('[data-testid="qa-chat-protected-banner"]')).toBeTruthy()
  })
})

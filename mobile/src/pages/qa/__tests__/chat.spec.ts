// @vitest-environment node
import type { MobileQaConversationSummary, MobileQaTurn } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, nextTick, ssrContextKey, unref } from 'vue'
import * as qaApi from '@/api/qa'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import QaChatPage from '@/pages/qa/chat.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'
import { mobileQaPollDelayMs } from '@/utils/qaFormat'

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
  const replace = vi.fn(async (to: { path: string, query?: Record<string, unknown> }) => {
    routeState.path = to.path
    routeState.query = to.query ?? {}
  })
  return {
    useRoute: () => routeState,
    useRouter: () => ({ replace }),
    __route: routeState,
    __replace: replace,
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
const mockedCreate = vi.mocked(qaApi.createMobileQaConversationApi)
const mockedSubmit = vi.mocked(qaApi.submitMobileQaTurnApi)
const mockedRefresh = vi.mocked(qaApi.fetchMobileQaTurnApi)
const mockedStop = vi.mocked(qaApi.cancelMobileQaTurnApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeConversation(overrides: Partial<MobileQaConversationSummary> = {}): MobileQaConversationSummary {
  return {
    id: 'c1',
    title: '历史会话',
    scopeType: 'MATERIALS',
    scopeKnowledgePointId: null,
    materialIds: ['m1'],
    turnCount: 0,
    lastTurnAt: null,
    createTime: null,
    updateTime: null,
    ...overrides,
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
    answerText: '真实回答[1]',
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
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

const defaultPermissions = [
  'course:qa:list',
  'course:qa:query',
  'course:qa:ask',
  'course:qa:cancel',
]

describe('qa chat page', () => {
  let scope: ReturnType<typeof effectScope>

  beforeEach(async () => {
    vi.resetAllMocks()
    vi.stubGlobal('definePage', vi.fn())
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { path: string, query: Record<string, unknown> }
      __replace: ReturnType<typeof vi.fn>
    }
    routerMock.__route.path = '/pages/qa/chat'
    routerMock.__route.query = { courseId: '10', conversationId: 'c1' }
    routerMock.__replace.mockClear()
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('token', {
      username: 'S001',
      displayName: '学生',
      role: 'student',
      userType: 'student',
      permissions: [...defaultPermissions],
    })
    Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
      switchTab: vi.fn(),
      navigateBack: vi.fn(),
      navigateTo: vi.fn(),
      pageScrollTo: vi.fn(),
      setClipboardData: vi.fn((options?: { success?: () => void }) => options?.success?.()),
    })
    scope = effectScope()
  })

  afterEach(() => {
    hooks.onUnload.mock.calls.at(-1)?.[0]?.()
    scope.stop()
    vi.useRealTimers()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  async function setRouteQuery(query: Record<string, unknown>) {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
    }
    routerMock.__route.query = query
  }

  function setupPage(query: Record<string, unknown> = { courseId: '10', conversationId: 'c1' }) {
    route.query = query
    const app = createSSRApp(QaChatPage).provide(ssrContextKey, {})
    const page = scope.run(() => app.runWithContext(() => (QaChatPage as any).setup(
      {},
      { attrs: {}, slots: {}, emit: vi.fn(), expose: vi.fn() },
    ))) as any
    hooks.onLoad.mock.calls.at(-1)![0](query)
    hooks.onShow.mock.calls.at(-1)![0]()
    return page
  }

  it('removes a legacy material name from the URL and keeps the material scope through a protected history restore', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
    }
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [] })],
    })
    const page = setupPage({
      courseId: '10',
      conversationId: 'c1',
      scopeType: 'MATERIALS',
      materialIds: 'm1',
      materialName: '原范围机密名称',
    })
    await flushAsync()
    expect(unref(page.displayScopeLabel)).toContain('1 份')
    expect(unref(page.displayScopeLabel)).not.toContain('原范围机密名称')
    expect(routerMock.__route.query).not.toHaveProperty('materialName')
    expect(routerMock.__route.query).toMatchObject({ courseId: '10', conversationId: 'c1', materialIds: 'm1' })
    expect(mockedConversation).toHaveBeenCalledTimes(1)
  })

  it.each([false, true])('reuses an unconfirmed follow-up key on return only while history does not confirm it (%s)', async (confirmed) => {
    const initial = { conversation: makeConversation(), turns: [makeTurn({ question: '继续追问' })] }
    const accepted = makeTurn({ id: 't2', question: '继续追问' })
    mockedConversation.mockResolvedValueOnce(initial).mockResolvedValueOnce({
      ...initial,
      turns: confirmed ? [...initial.turns, accepted] : initial.turns,
    })
    const pending = deferred<MobileQaTurn>()
    mockedSubmit.mockReturnValueOnce(pending.promise)
      .mockResolvedValueOnce(confirmed ? makeTurn({ id: 't3' }) : accepted)
    const page = setupPage()
    await flushAsync()
    page.question.value = '继续追问'
    const first = page.sendQuestion()
    const key = mockedSubmit.mock.calls[0]?.[3]
    expect(key).toBeTruthy()

    hooks.onHide.mock.calls.at(-1)![0]()
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    pending.resolve(accepted)
    await first
    expect(unref(page.turns)).toHaveLength(confirmed ? 2 : 1)
    expect(unref(page.question)).toBe(confirmed ? '' : '继续追问')

    page.question.value = '继续追问'
    await page.sendQuestion()
    if (confirmed)
      expect(mockedSubmit.mock.calls[1]?.[3]).not.toBe(key)
    else
      expect(mockedSubmit.mock.calls[1]?.[3]).toBe(key)
  })

  it.each(['active', 'terminal', 'hidden', 'failed', 'forbidden'] as const)('handles a %s recheck after a protected copy of an older turn', async (outcome) => {
    vi.useFakeTimers()
    const generating = makeTurn({ id: 't2', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] })
    const restricted = makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [] })
    mockedConversation.mockResolvedValueOnce({ conversation: makeConversation(), turns: [makeTurn(), generating] })
    const page = setupPage()
    await flushAsync()

    const revalidation = deferred<qaApi.MobileQaConversationDetail>()
    mockedConversation.mockReturnValueOnce(revalidation.promise)
    mockedRefresh.mockResolvedValueOnce(restricted)
    await page.copyTurn(unref(page.turns)[0], false)
    expect(uni.setClipboardData).not.toHaveBeenCalled()
    expect(useMobileQaStore().restrictionRevalidating).toBe(true)
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    expect(mockedRefresh).toHaveBeenCalledTimes(1)

    if (outcome === 'hidden')
      hooks.onHide.mock.calls.at(-1)![0]()
    if (outcome === 'failed' || outcome === 'forbidden') {
      const error = outcome === 'failed'
        ? createHttpError({ type: HttpErrorType.Network, message: '网络异常' })
        : createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '课程访问已撤销' })
      revalidation.reject(error)
    }
    else {
      revalidation.resolve({
        conversation: makeConversation(),
        turns: [restricted, outcome === 'terminal' ? makeTurn({ id: 't2' }) : generating],
      })
    }
    await flushAsync()
    mockedRefresh.mockResolvedValueOnce(makeTurn({ id: 't2' }))
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    if (outcome === 'active')
      expect(mockedRefresh).toHaveBeenLastCalledWith('10', 'c1', 't2')
    else
      expect(mockedRefresh).toHaveBeenCalledTimes(1)
    expect(useMobileQaStore().forbidden).toBe(outcome === 'forbidden')
  })

  it('does not create a new all-course conversation when MATERIALS history load fails and recovers original scope', async () => {
    mockedConversation
      .mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '网络异常' }))
      .mockResolvedValueOnce({
        conversation: makeConversation(),
        turns: [],
      })
    mockedSubmit.mockResolvedValueOnce(makeTurn())
    const page = setupPage()
    await flushAsync()
    const store = useMobileQaStore()
    expect(mockedConversation).toHaveBeenCalledTimes(1)
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(store.activeConversation).toBeNull()
    expect(unref(page.historyFailed)).toBe(true)
    expect(unref(page.historyLoaded)).toBe(false)

    ;(page.question as { value: string }).value = '追问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(false)
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()

    await page.refresh()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    expect(store.activeConversation?.scopeType).toBe('MATERIALS')
    ;(page.question as { value: string }).value = '追问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(true)
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '追问', expect.stringContaining('qa-turn'))
  })

  it('keeps KNOWLEDGE_POINT history scope, blocks failed sends with zero creates, and follows up after recovery', async () => {
    mockedConversation
      .mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Timeout, message: '超时' }))
      .mockResolvedValueOnce({
        conversation: makeConversation({
          scopeType: 'KNOWLEDGE_POINT',
          materialIds: [],
          scopeKnowledgePointId: 'kp-9',
        }),
        turns: [],
      })
    mockedSubmit.mockResolvedValueOnce(makeTurn())
    const page = setupPage()
    await flushAsync()
    ;(page.question as { value: string }).value = '恢复后追问'
    await nextTick()
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()

    await page.refresh()
    await flushAsync()
    const store = useMobileQaStore()
    expect(store.activeConversation?.scopeType).toBe('KNOWLEDGE_POINT')
    expect(store.activeConversation?.scopeKnowledgePointId).toBe('kp-9')
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '恢复后追问', expect.stringContaining('qa-turn'))
    expect(mockedRefresh).not.toHaveBeenCalled()
  })

  it.each([
    ['ALL_COURSE', { courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' }, { scopeType: 'ALL_COURSE' as const, materialIds: [], scopeKnowledgePointId: null }],
    ['MATERIALS', { courseId: '10', scopeType: 'MATERIALS', materialIds: 'm1', fresh: '1' }, { scopeType: 'MATERIALS' as const, materialIds: ['m1'], scopeKnowledgePointId: null }],
    ['KNOWLEDGE_POINT', { courseId: '10', scopeType: 'KNOWLEDGE_POINT', knowledgePointId: 'kp-1', fresh: '1' }, { scopeType: 'KNOWLEDGE_POINT' as const, materialIds: [], scopeKnowledgePointId: 'kp-1' }],
  ])('allows immediate follow-up after creating a %s conversation without refresh or re-entry', async (_label, query, conversationOverrides) => {
    const routerMock = (await import('vue-router')) as unknown as {
      __replace: ReturnType<typeof vi.fn>
    }
    const createdConversation = makeConversation(conversationOverrides)
    mockedCreate.mockResolvedValueOnce({
      conversation: createdConversation,
      turn: makeTurn({ executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't2', question: '继续追问' }))
    const page = setupPage(query)
    await flushAsync()
    expect(mockedConversation).not.toHaveBeenCalled()
    ;(page.question as { value: string }).value = '首问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(true)
    await page.sendQuestion()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    const createKey = mockedCreate.mock.calls[0]?.[2]
    expect(createKey).toMatch(/^qa-create/)
    expect(unref(page.conversationId)).toBe('c1')
    expect(unref(page.historyLoaded)).toBe(true)
    expect(unref(page.historyFailed)).toBe(false)
    expect(unref(page.activeConversation)?.id).toBe('c1')
    expect(routerMock.__replace).toHaveBeenCalledWith(expect.objectContaining({
      query: expect.objectContaining({ conversationId: 'c1' }),
    }))
    ;(page.question as { value: string }).value = '继续追问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(true)
    await page.sendQuestion()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '继续追问', expect.stringContaining('qa-turn'))
    expect(mockedSubmit.mock.calls[0]?.[3]).not.toBe(createKey)
    expect(mockedConversation).not.toHaveBeenCalled()
  })

  it('allows follow-up after a pending first turn completes via polling', async () => {
    vi.useFakeTimers()
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    mockedRefresh.mockResolvedValueOnce(makeTurn({ id: 't1', question: '首问' }))
    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't2', question: '轮询完成后追问' }))
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '首问'
    await nextTick()
    await page.sendQuestion()
    expect(mockedRefresh).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
    expect(unref(page.activeTurn)).toBeNull()
    ;(page.question as { value: string }).value = '轮询完成后追问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(true)
    await page.sendQuestion()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '轮询完成后追问', expect.stringContaining('qa-turn'))
  })

  it('retries a failed first turn in the same conversation with a new turn idempotency key', async () => {
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({
        id: 't1',
        question: '会失败的问题',
        executionStatus: 'FAILED',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    })
    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't2', question: '会失败的问题', answerText: '重试成功[1]' }))
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '会失败的问题'
    await nextTick()
    await page.sendQuestion()
    await flushAsync()
    const createKey = mockedCreate.mock.calls[0]?.[2]
    expect(unref(page.canSubmit)).toBe(false)
    await page.retryLastTurn()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '会失败的问题', expect.stringContaining('qa-turn'))
    expect(mockedSubmit.mock.calls[0]?.[3]).not.toBe(createKey)
    expect(unref(page.turns).map((turn: MobileQaTurn) => turn.id)).toEqual(['t1', 't2'])
  })

  it('loads the newest route while the old conversation request is pending and never shows old course content', async () => {
    const oldRequest = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    const newRequest = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation
      .mockReturnValueOnce(oldRequest.promise)
      .mockReturnValueOnce(newRequest.promise)
    const page = setupPage({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledWith('10', 'c1')
    await setRouteQuery({ courseId: '11', conversationId: 'c2' })
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    expect(mockedConversation.mock.calls[1]?.slice(0, 2)).toEqual(['11', 'c2'])
    expect(unref(page.courseId)).toBe('11')
    expect(unref(page.conversationId)).toBe('c2')
    expect(unref(page.turns)).toEqual([])

    // 旧课程在切换后迟到成功，不得出现在新课程页面。
    oldRequest.resolve({
      conversation: makeConversation({ id: 'c1' }),
      turns: [makeTurn({ courseId: '10', conversationId: 'c1', answerText: '旧课程正文' })],
    })
    await flushAsync()
    expect(unref(page.turns)).toEqual([])

    newRequest.resolve({
      conversation: makeConversation({ id: 'c2' }),
      turns: [makeTurn({ id: 't2', courseId: '11', conversationId: 'c2', answerText: '新课程回答[1]' })],
    })
    await flushAsync()
    expect(unref(page.turns).map((turn: MobileQaTurn) => turn.answerText)).toEqual(['新课程回答[1]'])
    expect(unref(page.activeConversation)?.id).toBe('c2')
  })

  it('switches between conversations of the same course and keeps the latest request only', async () => {
    const first = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    const second = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
    const page = setupPage({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    await setRouteQuery({ courseId: '10', conversationId: 'c2' })
    await flushAsync()
    expect(mockedConversation.mock.calls[1]?.slice(0, 2)).toEqual(['10', 'c2'])
    second.resolve({
      conversation: makeConversation({ id: 'c2' }),
      turns: [makeTurn({ id: 't2', conversationId: 'c2', answerText: '会话二回答[1]' })],
    })
    await flushAsync()
    first.resolve({
      conversation: makeConversation({ id: 'c1' }),
      turns: [makeTurn({ id: 't1', conversationId: 'c1', answerText: '会话一旧回答[1]' })],
    })
    await flushAsync()
    expect(unref(page.turns).map((turn: MobileQaTurn) => turn.id)).toEqual(['t2'])
    expect(unref(page.turns)[0]?.answerText).toBe('会话二回答[1]')
  })

  it('switches A1 -> B1 -> A1 and ignores the stale first A1 response', async () => {
    const firstA1 = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    const b1 = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    const secondA1 = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation
      .mockReturnValueOnce(firstA1.promise)
      .mockReturnValueOnce(b1.promise)
      .mockReturnValueOnce(secondA1.promise)
    const page = setupPage({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    await setRouteQuery({ courseId: '11', conversationId: 'c2' })
    await flushAsync()
    await setRouteQuery({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(3)
    expect(mockedConversation.mock.calls[2]?.slice(0, 2)).toEqual(['10', 'c1'])
    firstA1.resolve({
      conversation: makeConversation({ id: 'c1' }),
      turns: [makeTurn({ id: 't-old', conversationId: 'c1', answerText: '第一次旧 A1 回答[1]' })],
    })
    await flushAsync()
    expect(unref(page.turns)).toEqual([])
    secondA1.resolve({
      conversation: makeConversation({ id: 'c1' }),
      turns: [makeTurn({ id: 't-new', conversationId: 'c1', answerText: '重新进入的新 A1 回答[1]' })],
    })
    await flushAsync()
    expect(unref(page.turns).map((turn: MobileQaTurn) => turn.answerText)).toEqual(['重新进入的新 A1 回答[1]'])
    expect(b1.promise).toBeTruthy()
  })

  it.each([
    ['network failure', createHttpError({ type: HttpErrorType.Network, message: '旧请求网络失败' })],
    ['forbidden 403', createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '旧请求无权访问' })],
    ['business 300408', createHttpError({ type: HttpErrorType.Business, code: 300408, statusCode: 200, message: '旧请求引用受限' })],
  ])('ignores late old-course error: %s', async (_label, oldError) => {
    const oldRequest = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation
      .mockReturnValueOnce(oldRequest.promise)
      .mockResolvedValueOnce({
        conversation: makeConversation({ id: 'c2' }),
        turns: [makeTurn({ id: 't2', courseId: '11', conversationId: 'c2', answerText: '新课程回答[1]' })],
      })
    const page = setupPage({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    await setRouteQuery({ courseId: '11', conversationId: 'c2' })
    await flushAsync()
    oldRequest.reject(oldError)
    await flushAsync()
    expect(unref(page.turns).map((turn: MobileQaTurn) => turn.answerText)).toEqual(['新课程回答[1]'])
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(unref(page.courseId)).toBe('11')
  })

  it('invalidates page actions for turns that do not belong to the current course/session view', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation({ id: 'c1' }),
      turns: [makeTurn({ id: 't1', courseId: '10', conversationId: 'c1' })],
    })
    const page = setupPage({ courseId: '10', conversationId: 'c1' })
    await flushAsync()
    const oldTurn = unref(page.turns)[0] as MobileQaTurn
    await setRouteQuery({ courseId: '11', conversationId: 'c2' })
    await flushAsync()
    expect(unref(page.turns)).toEqual([])
    page.openCitation(oldTurn, oldTurn.citations[0])
    expect(unref(page.selectedCitation)).toBeNull()
    await page.copyTurn(oldTurn, false)
    await page.stopTurn(oldTurn)
    expect(mockedRefresh).not.toHaveBeenCalled()
    expect(mockedStop).not.toHaveBeenCalled()
  })

  it('masks real content synchronously on 300408, restores allowed content, and fails closed on network or 403', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    const page = setupPage()
    await flushAsync()
    const turn = unref(page.turns)[0] as MobileQaTurn
    page.openCitation(turn, turn.citations[0])
    expect(unref(page.selectedCitation)).toBeTruthy()

    const revalidate = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidate.promise)
    const restrictedPromise = page.handleCitationRestricted()
    // 复核仍 pending，敏感内容必须立即消失。
    expect(unref(page.selectedCitation)).toBeNull()
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()
    expect(unref(page.turns)[0]?.citations[0]?.masked).toBe(true)
    expect(unref(page.turns)[0]?.citations[0]?.materialName).toBeUndefined()
    expect(unref(page.turns)[0]?.citations[0]?.displayLocation).toBeUndefined()
    revalidate.resolve({ conversation: makeConversation(), turns: [makeTurn()] })
    await restrictedPromise
    expect(unref(page.turns)[0]?.protectedContent).toBe(false)
    expect(unref(page.turns)[0]?.answerText).toBe('真实回答[1]')

    mockedConversation.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Network, message: '网络异常' }),
    )
    await page.handleCitationRestricted()
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    useMobileQaStore().setCourse('10')
    await page.refresh()
    await flushAsync()
    const store = useMobileQaStore()
    store.conversations = [makeConversation()]
    mockedConversation.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '无权访问' }),
    )
    await page.handleCitationRestricted()
    expect(store.forbidden).toBe(true)
    expect(store.conversations).toHaveLength(0)
    expect(store.turns).toHaveLength(0)
    expect(unref(page.selectedCitation)).toBeNull()
  })

  it('keeps restricted content hidden when stop, old refresh and copy return during revalidation', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn(),
        makeTurn({
          id: 't2',
          question: '第二轮',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const [firstTurn, activeTurn] = unref(page.turns) as MobileQaTurn[]
    const oldRefresh = deferred<MobileQaTurn>()
    mockedRefresh.mockReturnValueOnce(oldRefresh.promise)
    const oldCopy = page.copyTurn(firstTurn, false)
    const revalidate = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidate.promise)
    const restrictedPromise = page.handleCitationRestricted()
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    mockedStop.mockResolvedValueOnce(
      makeTurn({
        id: 't2',
        question: '第二轮',
        executionStatus: 'CANCELLED',
        businessResult: null,
        answerText: 'STALE_STOP_SECRET',
        citations: [],
      }),
    )
    await page.stopTurn(activeTurn!)
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()
    expect(unref(page.turns)[1]?.executionStatus).toBe('CANCELLED')
    oldRefresh.resolve(makeTurn())
    await oldCopy
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()
    revalidate.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't2', executionStatus: 'CANCELLED', businessResult: null, answerText: null, citations: [] }),
      ],
    })
    await restrictedPromise
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()
  })

  it.each([
    ['protected', 'stop first'],
    ['forbidden', 'stop first'],
    ['protected', 'copy first'],
    ['forbidden', 'copy first'],
    ['allowed', 'stop first'],
  ] as const)('handles a %s copy recheck when %s', async (result, order) => {
    const original = makeTurn()
    const generating = makeTurn({
      id: 't2',
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })
    const refresh = deferred<MobileQaTurn>()
    const stop = deferred<MobileQaTurn>()
    const recheck = deferred<qaApi.MobileQaConversationDetail>()
    mockedConversation
      .mockResolvedValueOnce({ conversation: makeConversation(), turns: [original, generating] })
      .mockReturnValueOnce(recheck.promise)
    mockedRefresh.mockReturnValueOnce(refresh.promise)
    mockedStop.mockReturnValueOnce(stop.promise)
    const page = setupPage()
    await flushAsync()
    const store = useMobileQaStore()
    const copyAction = page.copyTurn(original, true)
    const stopAction = page.stopTurn(generating)
    const finishStop = async () => {
      stop.resolve({ ...generating, executionStatus: 'CANCELLED' })
      await stopAction
    }
    if (order === 'stop first')
      await finishStop()
    const protectedTurn = makeTurn({ protectedContent: true, answerText: null, citations: [] })
    if (result === 'forbidden')
      refresh.reject(createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '课程已失权' }))
    else
      refresh.resolve(result === 'protected' ? protectedTurn : makeTurn({ answerText: '旧复核结果[1]' }))
    await copyAction
    if (result === 'forbidden') {
      expect(store.forbidden).toBe(true)
      expect(store.turns).toEqual([])
    }
    else if (result === 'protected') {
      expect(mockedConversation).toHaveBeenCalledTimes(2)
      expect(store.turns[0]?.answerText).toBeNull()
      expect(store.turns[0]?.citations.every(citation => !citation.materialName)).toBe(true)
    }
    else {
      expect(store.turns[0]?.answerText).toBe(original.answerText)
    }
    if (order === 'copy first')
      await finishStop()
    if (result === 'protected') {
      recheck.resolve({ conversation: makeConversation(), turns: [protectedTurn, generating] })
      await flushAsync()
    }
    if (result !== 'forbidden')
      expect(store.turns[1]?.executionStatus).toBe('CANCELLED')
    else
      expect(store.turns).toEqual([])
    expect(uni.setClipboardData).not.toHaveBeenCalled()
  })

  it('honors a 403 from the current in-flight poll after stopping', async () => {
    vi.useFakeTimers()
    const generating = makeTurn({
      id: 't2',
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })
    const poll = deferred<MobileQaTurn>()
    mockedConversation.mockResolvedValueOnce({ conversation: makeConversation(), turns: [makeTurn(), generating] })
    mockedRefresh.mockReturnValueOnce(poll.promise)
    mockedStop.mockResolvedValueOnce({ ...generating, executionStatus: 'CANCELLED' })
    const page = setupPage()
    await flushAsync()
    await vi.advanceTimersByTimeAsync(1500)
    expect(mockedRefresh).toHaveBeenCalledExactlyOnceWith('10', 'c1', 't2')
    await page.stopTurn(generating)
    poll.reject(createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '轮询发现已失权' }))
    await flushAsync()
    expect(useMobileQaStore().forbidden).toBe(true)
    expect(useMobileQaStore().turns).toEqual([])
  })

  it('uses a new key for an explicit retry following an unconfirmed same-question submit', async () => {
    const original = makeTurn({ executionStatus: 'FAILED', businessResult: null, answerText: null, citations: [] })
    mockedConversation.mockResolvedValueOnce({ conversation: makeConversation(), turns: [original] })
    mockedSubmit
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(makeTurn({ id: 'new-turn' }))
    const page = setupPage()
    await flushAsync()
    page.question.value = original.question
    await page.sendQuestion()
    await page.retryLastTurn()
    expect(mockedSubmit).toHaveBeenCalledTimes(2)
    expect(mockedSubmit.mock.calls[0]?.[3]).not.toBe(mockedSubmit.mock.calls[1]?.[3])
  })

  it('clears page-local citation/draft/errors on auth switch and ignores old responses, but keeps content on renewal', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    const page = setupPage()
    await flushAsync()
    const turn = unref(page.turns)[0] as MobileQaTurn
    page.openCitation(turn, turn.citations[0])
    ;(page.question as { value: string }).value = '旧账号草稿'
    ;(page.copyError as { value: string }).value = '旧账号错误'
    ;(page.localActionError as { value: string }).value = '旧账号本地错误'
    const auth = useAuthStore()
    auth.accessToken = 'token-renewed'
    await nextTick()
    expect(unref(page.selectedCitation)).toBeTruthy()
    expect(unref(page.turns)).toHaveLength(1)
    expect(unref(page.question)).toBe('旧账号草稿')
    expect(unref(page.copyError)).toBe('旧账号错误')

    auth.user = {
      id: 's2',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: [...defaultPermissions],
    }
    auth.loginEpoch += 1
    auth.accessToken = 'token-b'
    await nextTick()
    expect(unref(page.selectedCitation)).toBeNull()
    expect(unref(page.question)).toBe('')
    expect(unref(page.copyError)).toBe('')
    expect(unref(page.localActionError)).toBe('')
    expect(unref(page.turns)).toEqual([])
    expect(unref(page.courseId)).toBe('')
    expect(unref(page.conversationId)).toBe('')
    expect(useMobileQaStore().turns).toEqual([])
  })

  it('masks all turns when the second turn inherits the first but only cites the restricted material', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          question: '第一轮使用资料 A',
          answerText: '第一轮正文[1]',
          citations: [{ id: 'cit-a', number: 1, masked: false, materialName: '资料A', displayLocation: '第 1 页', versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          question: '第二轮继承第一轮且只引用资料 B',
          answerText: '第二轮正文[1]',
          citations: [{ id: 'cit-b', number: 1, masked: false, materialName: '资料B', displayLocation: '第 2 页', versionNo: 1 }],
        }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const secondTurn = unref(page.turns)[1] as MobileQaTurn
    page.openCitation(secondTurn, secondTurn.citations[0])
    const revalidate = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidate.promise)
    const restrictedPromise = page.handleCitationRestricted()
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.protectedContent)).toBe(true)
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.answerText === null)).toBe(true)
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.citations.every(citation => citation.masked && !citation.materialName))).toBe(true)
    revalidate.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't2', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
      ],
    })
    await restrictedPromise
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.protectedContent)).toBe(true)
  })

  it('rejects a create response for another course without enabling follow-up', async () => {
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ courseId: '99' }),
    })
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '首问'
    await nextTick()
    await page.sendQuestion()
    expect(unref(page.conversationId)).toBe('')
    expect(unref(page.historyLoaded)).toBe(false)
    expect(unref(page.turns)).toEqual([])
    expect(useMobileQaStore().activeConversation).toBeNull()
  })

  it('clears the chat page when same-account permissions are revoked but keeps state on renewal', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    const page = setupPage()
    await flushAsync()
    expect(unref(page.turns)).toHaveLength(1)
    const auth = useAuthStore()
    auth.accessToken = 'token-renewed'
    auth.user = { ...auth.user! }
    await nextTick()
    expect(unref(page.turns)).toHaveLength(1)
    expect(unref(page.courseId)).toBe('10')

    auth.user = {
      ...auth.user!,
      permissions: ['course:qa:list'],
    }
    await nextTick()
    expect(unref(page.courseId)).toBe('')
    expect(unref(page.conversationId)).toBe('')
    expect(unref(page.turns)).toEqual([])
    expect(useMobileQaStore().courseId).toBe('')
  })

  it('polls with backoff, recovers from transient errors, stops on success/failure, and cleans up on hide with resume on show', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] })],
    })
    const page = setupPage()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(1)
    expect(mockedRefresh).not.toHaveBeenCalled()
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
    )
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)

    mockedRefresh.mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '网络异常' }))
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(1))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(2)
    expect(unref(page.activeTurn)).toBeTruthy()

    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
    )
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(2))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(3)

    // 离开页面立即停止轮询；重新进入后恢复刷新与继续轮询。
    hooks.onHide.mock.calls.at(-1)![0]()
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(3)

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] })],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ executionStatus: 'COMPLETED', answerText: '完成[1]' }),
    )
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(4)
    expect(unref(page.turns)[0]?.executionStatus).toBe('COMPLETED')
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(4)
  })

  it('stops polling on stop success and resumes polling on stop failure', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] })],
    })
    const page = setupPage()
    await flushAsync()
    const active = unref(page.turns)[0] as MobileQaTurn
    mockedStop.mockResolvedValueOnce(
      makeTurn({ id: 't1', executionStatus: 'CANCELLED', businessResult: null, answerText: null, citations: [] }),
    )
    await page.stopTurn(active)
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedStop).toHaveBeenCalledTimes(1)
    expect(mockedRefresh).not.toHaveBeenCalled()

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't3', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] })],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    const failedStopTurn = unref(page.turns)[0] as MobileQaTurn
    expect(failedStopTurn.id).toBe('t3')
    mockedStop.mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '停止失败' }))
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ id: 't3', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
    )
    await page.stopTurn(failedStopTurn)
    expect(mockedStop).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(1))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
  })

  it('masks all turns and revalidates when copy recheck returns protectedContent=true, without writing clipboard', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          question: '使用资料 A',
          answerText: 'A-ACTIVE-OLD[1]',
          citations: [{ id: 'cit-a', number: 1, masked: false, materialName: '资料A', displayLocation: '第 1 页', versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          question: '间接依赖 A',
          answerText: 'B-ACTIVE-OLD[1]',
          citations: [{ id: 'cit-b', number: 1, masked: false, materialName: '资料B', displayLocation: '第 2 页', versionNo: 1 }],
        }),
        makeTurn({
          id: 't3',
          question: '独立轮次 C',
          answerText: 'C-OLD[1]',
          citations: [{ id: 'cit-c', number: 1, masked: false, materialName: '资料C', displayLocation: '第 3 页', versionNo: 1 }],
        }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const [turnA] = unref(page.turns) as MobileQaTurn[]
    page.openCitation(turnA, turnA.citations[0])
    expect(unref(page.selectedCitation)).toBeTruthy()
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidation.promise)
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      protectionMessage: '部分依据受限',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    const uniMock = (globalThis as unknown as { uni: { setClipboardData: ReturnType<typeof vi.fn> } }).uni

    await page.copyTurn(turnA, false)
    await flushAsync()
    expect(unref(page.selectedCitation)).toBeNull()
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.protectedContent && turn.answerText === null)).toBe(true)
    expect(unref(page.turns).every((turn: MobileQaTurn) => turn.citations.every(citation => citation.masked && !citation.materialName))).toBe(true)
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
    expect(unref(page.copyError)).toContain('受保护')

    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't2', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't3', question: '独立轮次 C', answerText: 'C-CONFIRMED[1]' }),
      ],
    })
    await flushAsync()
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[1]?.protectedContent).toBe(true)
    expect(unref(page.turns)[2]?.answerText).toBe('C-CONFIRMED[1]')
    expect(JSON.stringify(unref(page.turns))).not.toContain('ACTIVE-OLD')
    expect(JSON.stringify(unref(page.turns))).not.toContain('C-OLD')
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
  })

  it('does not restart polling when an old GENERATING snapshot returns after stop', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', answerText: '第一轮[1]' }),
        makeTurn({
          id: 't2',
          question: '第二轮',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const active = unref(page.turns)[1] as MobileQaTurn
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidation.promise)
    const restricted = page.handleCitationRestricted()
    mockedStop.mockResolvedValueOnce(
      makeTurn({ id: 't2', executionStatus: 'CANCELLED', businessResult: null, answerText: null, citations: [] }),
    )
    await page.stopTurn(active)
    await flushAsync()
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't2', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
      ],
    })
    await restricted
    await flushAsync()
    expect(unref(page.turns)[1]?.executionStatus).toBe('CANCELLED')
    expect(unref(page.activeTurn)).toBeNull()
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).not.toHaveBeenCalled()
  })

  it('rejects external copy, poll and stop responses without polluting page state or clipboard', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', answerText: '当前回答[1]' }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const turn = unref(page.turns)[0] as MobileQaTurn
    const uniMock = (globalThis as unknown as { uni: { setClipboardData: ReturnType<typeof vi.fn> } }).uni
    mockedRefresh.mockResolvedValueOnce(makeTurn({ id: 't-other', answerText: 'EXTERNAL_COPY' }))
    await page.copyTurn(turn, false)
    await flushAsync()
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
    expect(unref(page.turns)).toHaveLength(1)
    expect(JSON.stringify(unref(page.turns))).not.toContain('EXTERNAL_COPY')
    expect(unref(page.copyError)).toBeTruthy()

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] })],
    })
    await page.refresh()
    await flushAsync()
    mockedRefresh.mockResolvedValueOnce(makeTurn({ id: 't-other', answerText: 'EXTERNAL_POLL' }))
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(2)
    expect(unref(page.turns)).toHaveLength(1)
    expect(unref(page.turns)[0]?.id).toBe('t1')
    expect(unref(page.turns)[0]?.executionStatus).toBe('PENDING')
    expect(JSON.stringify(unref(page.turns))).not.toContain('EXTERNAL_POLL')

    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] })],
    })
    await page.refresh()
    await flushAsync()
    mockedStop.mockResolvedValueOnce(makeTurn({ id: 't-other', answerText: 'EXTERNAL_STOP' }))
    await page.stopTurn(unref(page.turns)[0] as MobileQaTurn)
    await flushAsync()
    expect(unref(page.turns)[0]?.executionStatus).toBe('GENERATING')
    expect(JSON.stringify(unref(page.turns))).not.toContain('EXTERNAL_STOP')
    expect(useMobileQaStore().actionError).toBeTruthy()
  })

  it('allows ask-without-query creation and follow-up without unauthorized polling or detail requests', async () => {
    vi.useFakeTimers()
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:ask'],
    })
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: 't2', conversationId: 'c1', answerText: '追问回答[1]' }),
    )
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '首问'
    await nextTick()
    await page.sendQuestion()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(mockedRefresh).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(unref(page.historyLoaded)).toBe(true)
    expect(unref(page.turns)).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)

    ;(page.question as { value: string }).value = '继续追问'
    await nextTick()
    expect(unref(page.canSubmit)).toBe(true)
    await page.sendQuestion()
    await flushAsync()
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '继续追问', expect.stringContaining('qa-turn'))
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(mockedRefresh).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(unref(page.turns).map((item: MobileQaTurn) => item.id)).toEqual(['t1', 't2'])

    // 仅有 ask 权限时重新显示同页面，不发起无权限的详情/轮询请求，也不丢失刚创建的合法状态。
    hooks.onHide.mock.calls.at(-1)![0]()
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(mockedRefresh).not.toHaveBeenCalled()
    expect(unref(page.turns)).toHaveLength(2)
    expect(unref(page.historyFailed)).toBe(false)
    expect(useMobileQaStore().forbidden).toBe(false)
  })

  it('allows query-without-ask read and copy without enabling send or unauthorized writes', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:query'],
    })
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ answerText: '只读回答[1]' })],
    })
    const page = setupPage()
    await flushAsync()
    expect(unref(page.turns)).toHaveLength(1)
    expect(unref(page.canSubmit)).toBe(false)
    mockedRefresh.mockResolvedValueOnce(makeTurn({ answerText: '复核后的只读回答[1]' }))
    await page.copyTurn(unref(page.turns)[0], true)
    expect(mockedRefresh).toHaveBeenCalledExactlyOnceWith('10', 'c1', 't1')
    expect(uni.setClipboardData).toHaveBeenCalledWith(expect.objectContaining({
      data: expect.stringContaining('复核后的只读回答[1]'),
    }))
    expect(uni.setClipboardData).toHaveBeenCalledWith(expect.objectContaining({
      data: expect.stringContaining('第一章 课件'),
    }))
    ;(page.question as { value: string }).value = '不应提交'
    await nextTick()
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
  })

  it('does not let a hidden create response replace route or apply state, and replays the same idempotency key on return', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __replace: ReturnType<typeof vi.fn>
    }
    const createResponse = deferred<{ conversation: MobileQaConversationSummary, turn: MobileQaTurn }>()
    mockedCreate.mockReturnValueOnce(createResponse.promise)
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '隐藏前的问题'
    await nextTick()
    const sending = page.sendQuestion()
    await vi.waitFor(() => expect(mockedCreate).toHaveBeenCalledTimes(1))
    hooks.onHide.mock.calls.at(-1)![0]()
    createResponse.resolve({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    await sending
    await flushAsync()
    expect(routerMock.__replace).not.toHaveBeenCalled()
    expect(unref(page.conversationId)).toBe('')
    expect(useMobileQaStore().activeConversation).toBeNull()
    expect(mockedStop).not.toHaveBeenCalled()

    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    ;(page.question as { value: string }).value = '隐藏前的问题'
    await nextTick()
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    await page.sendQuestion()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(2)
    expect(mockedCreate.mock.calls[1]?.[2]).toBe(mockedCreate.mock.calls[0]?.[2])
    expect(unref(page.conversationId)).toBe('c1')
    expect(mockedStop).not.toHaveBeenCalled()
  })

  it('does not write clipboard when copy recheck finishes after onHide', async () => {
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    const page = setupPage()
    await flushAsync()
    const turn = unref(page.turns)[0] as MobileQaTurn
    const copyResponse = deferred<MobileQaTurn>()
    mockedRefresh.mockReturnValueOnce(copyResponse.promise)
    const copying = page.copyTurn(turn, false)
    await vi.waitFor(() => expect(mockedRefresh).toHaveBeenCalledTimes(1))
    hooks.onHide.mock.calls.at(-1)![0]()
    copyResponse.resolve(makeTurn({ answerText: 'LATE_COPY_SECRET[1]' }))
    await copying
    await flushAsync()
    const uniMock = (globalThis as unknown as { uni: { setClipboardData: ReturnType<typeof vi.fn> } }).uni
    expect(uniMock.setClipboardData).not.toHaveBeenCalled()
    expect(unref(page.copyError)).toBe('')
    expect(useMobileQaStore().notice).toBe('')
  })

  it('invalidates a hidden page refresh, restores only the returned authorized state, and does not cancel generation', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ answerText: '初始回答[1]' })],
    })
    const page = setupPage()
    await flushAsync()
    const staleLoad = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(staleLoad.promise)
    const staleRefresh = page.refresh()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    hooks.onHide.mock.calls.at(-1)![0]()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] })],
    })
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(3)
    expect(unref(page.turns)[0]?.executionStatus).toBe('PENDING')
    staleLoad.resolve({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', answerText: 'STALE_HIDDEN_SECRET[1]' })],
    })
    await staleRefresh
    await flushAsync()
    expect(unref(page.turns)[0]?.executionStatus).toBe('PENDING')
    expect(JSON.stringify(unref(page.turns))).not.toContain('STALE_HIDDEN_SECRET')
    expect(mockedStop).not.toHaveBeenCalled()
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ id: 't1', executionStatus: 'COMPLETED', answerText: '恢复完成[1]' }),
    )
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
    expect(unref(page.turns)[0]?.executionStatus).toBe('COMPLETED')
    expect(unref(page.turns)[0]?.answerText).toBe('恢复完成[1]')
    expect(mockedStop).not.toHaveBeenCalled()
  })

  it('does not let a hidden create failure or 403 pollute the newly shown page context', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { path: string, query: Record<string, unknown> }
    }
    const errors = [
      createHttpError({ type: HttpErrorType.Network, message: '隐藏请求网络失败' }),
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '隐藏请求无权访问' }),
    ]
    for (let index = 0; index < errors.length; index += 1) {
      const error = errors[index]
      vi.clearAllMocks()
      vi.stubGlobal('definePage', vi.fn())
      routerMock.__route.path = '/pages/qa/chat'
      routerMock.__route.query = { courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' }
      setActivePinia(createPinia())
      const auth = useAuthStore()
      auth.setSession('token', {
        username: 'S001',
        displayName: '学生',
        role: 'student',
        userType: 'student',
        permissions: [...defaultPermissions],
      })
      Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
        switchTab: vi.fn(),
        navigateBack: vi.fn(),
        navigateTo: vi.fn(),
        pageScrollTo: vi.fn(),
        setClipboardData: vi.fn((options?: { success?: () => void }) => options?.success?.()),
      })
      scope.stop()
      scope = effectScope()
      const createResponse = deferred<{ conversation: MobileQaConversationSummary, turn: MobileQaTurn }>()
      mockedCreate.mockReturnValueOnce(createResponse.promise)
      const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
      await flushAsync()
      ;(page.question as { value: string }).value = `隐藏问题${index}`
      await nextTick()
      const sending = page.sendQuestion()
      await vi.waitFor(() => expect(mockedCreate).toHaveBeenCalledTimes(1))
      hooks.onHide.mock.calls.at(-1)![0]()
      createResponse.reject(error)
      await sending
      await flushAsync()
      hooks.onShow.mock.calls.at(-1)![0]()
      await flushAsync()
      expect(unref(page.localActionError)).toBe('')
      expect(useMobileQaStore().actionError).toBe('')
      expect(useMobileQaStore().forbidden).toBe(false)
      expect(unref(page.turns)).toEqual([])
    }
  })

  it('stops polling when a protected turn triggers session revalidation', async () => {
    vi.useFakeTimers()
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'PENDING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const page = setupPage()
    await flushAsync()
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedConversation.mockReturnValueOnce(revalidation.promise)
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      executionStatus: 'PENDING',
      businessResult: null,
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    await vi.advanceTimersByTimeAsync(mobileQaPollDelayMs(0))
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
    expect(useMobileQaStore().restrictionRevalidating).toBe(true)
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'CANCELLED',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(useMobileQaStore().restrictionRevalidating).toBe(false)
    expect(unref(page.turns)[0]?.executionStatus).toBe('CANCELLED')
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedRefresh).toHaveBeenCalledTimes(1)
  })

  it('preserves create idempotency across onUnload and re-entry without unauthorized detail requests for ask-only', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __replace: ReturnType<typeof vi.fn>
    }
    const createResponse = deferred<{ conversation: MobileQaConversationSummary, turn: MobileQaTurn }>()
    mockedCreate.mockReturnValueOnce(createResponse.promise)
    const firstPage = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(firstPage.question as { value: string }).value = '卸载前问题'
    await nextTick()
    const firstSend = firstPage.sendQuestion()
    await vi.waitFor(() => expect(mockedCreate).toHaveBeenCalledTimes(1))
    hooks.onUnload.mock.calls.at(-1)![0]()
    createResponse.resolve({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    await firstSend
    await flushAsync()
    expect(routerMock.__replace).not.toHaveBeenCalled()
    expect(useMobileQaStore().activeConversation).toBeNull()

    const secondPage = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(secondPage.question as { value: string }).value = '卸载前问题'
    await nextTick()
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({ id: 't1', executionStatus: 'PENDING', businessResult: null, answerText: null, citations: [] }),
    })
    await secondPage.sendQuestion()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(2)
    expect(mockedCreate.mock.calls[1]?.[2]).toBe(mockedCreate.mock.calls[0]?.[2])
    expect(unref(secondPage.conversationId)).toBe('c1')
  })

  it('masks protected ask-only create results without calling query-only revalidation detail', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:ask'],
    })
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation({ scopeType: 'ALL_COURSE' }),
      turn: makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        answerText: 'OLD_PROTECTED',
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    })
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '仅提问权限问题'
    await nextTick()
    await page.sendQuestion()
    await flushAsync()
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(unref(page.turns)[0]?.protectedContent).toBe(true)
    expect(unref(page.turns)[0]?.answerText).toBeNull()
    expect(JSON.stringify(unref(page.turns))).not.toContain('OLD_PROTECTED')
  })

  it('keeps page B route and content when page A create resolves late', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
      __replace: ReturnType<typeof vi.fn>
    }
    const createResponse = deferred<{ conversation: MobileQaConversationSummary, turn: MobileQaTurn }>()
    mockedCreate.mockReturnValueOnce(createResponse.promise)
    const page = setupPage({ courseId: '10', scopeType: 'ALL_COURSE', fresh: '1' })
    await flushAsync()
    ;(page.question as { value: string }).value = '页面 A 问题'
    await nextTick()
    const sending = page.sendQuestion()
    await vi.waitFor(() => expect(mockedCreate).toHaveBeenCalledTimes(1))
    mockedConversation.mockResolvedValueOnce({
      conversation: makeConversation({ id: 'c2' }),
      turns: [makeTurn({ id: 't2', courseId: '11', conversationId: 'c2', answerText: '页面B回答[1]' })],
    })
    await setRouteQuery({ courseId: '11', conversationId: 'c2' })
    await flushAsync()
    const replaceCountBefore = routerMock.__replace.mock.calls.length
    createResponse.resolve({
      conversation: makeConversation({ id: 'c-old' }),
      turn: makeTurn({ id: 't-old', conversationId: 'c-old' }),
    })
    await sending
    await flushAsync()
    expect(routerMock.__route.query).toEqual({ courseId: '11', conversationId: 'c2' })
    expect(unref(page.courseId)).toBe('11')
    expect(unref(page.conversationId)).toBe('c2')
    expect(unref(page.turns).map((item: MobileQaTurn) => item.id)).toEqual(['t2'])
    expect(JSON.stringify(unref(page.turns))).not.toContain('c-old')
    expect(routerMock.__replace.mock.calls.length).toBe(replaceCountBefore)
  })
})

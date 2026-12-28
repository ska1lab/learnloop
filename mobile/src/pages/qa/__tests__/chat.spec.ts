// @vitest-environment node
import type { MobileQaConversationSummary, MobileQaTurn } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, nextTick, reactive, ssrContextKey } from 'vue'
import * as qaApi from '@/api/qa'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import QaChatPage from '@/pages/qa/chat.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'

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
vi.mock('vue-router', () => ({
  useRoute: () => reactive(route),
  useRouter: () => ({ replace: vi.fn(async () => {}) }),
}))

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
    question: '追问',
    executionStatus: 'PENDING',
    businessResult: null,
    answerText: null,
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: null,
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [],
    ...overrides,
  }
}
async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('qa chat history load guard', () => {
  let scope: ReturnType<typeof effectScope>

  beforeEach(() => {
    vi.clearAllMocks()
    vi.stubGlobal('definePage', vi.fn())
    route.query = { courseId: '10', conversationId: 'c1' }
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('token', {
      username: 'S001',
      displayName: '学生',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:list', 'course:qa:query', 'course:qa:ask', 'course:qa:cancel'],
    })
    scope = effectScope()
  })

  afterEach(() => {
    scope.stop()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  function setupPage() {
    const app = createSSRApp(QaChatPage).provide(ssrContextKey, {})
    const page = scope.run(() => app.runWithContext(() => (QaChatPage as any).setup(
      {},
      { attrs: {}, slots: {}, emit: vi.fn(), expose: vi.fn() },
    ))) as any
    hooks.onLoad.mock.calls.at(-1)![0](route.query)
    hooks.onShow.mock.calls.at(-1)![0]()
    return page
  }

  it('does not create a new all-course conversation when history load fails and recovers original scope', async () => {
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

    ;(page.question as { value: string }).value = '追问'
    await nextTick()
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()

    await page.refresh()
    await flushAsync()
    expect(mockedConversation).toHaveBeenCalledTimes(2)
    expect(store.activeConversation?.scopeType).toBe('MATERIALS')
    ;(page.question as { value: string }).value = '追问'
    await nextTick()
    await page.sendQuestion()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).toHaveBeenCalledWith('10', 'c1', '追问', expect.stringContaining('qa-turn'))
  })

  it('keeps KNOWLEDGE_POINT history scope after failed load and recovery', async () => {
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
    const page = setupPage()
    await flushAsync()
    expect(mockedCreate).not.toHaveBeenCalled()
    await page.refresh()
    await flushAsync()
    const store = useMobileQaStore()
    expect(store.activeConversation?.scopeType).toBe('KNOWLEDGE_POINT')
    expect(store.activeConversation?.scopeKnowledgePointId).toBe('kp-9')
    expect(mockedCreate).not.toHaveBeenCalled()
  })
})

// @vitest-environment node
import type { MobileQaConversationSummary, MobileQaTurn } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import * as qaApi from '@/api/qa'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import { useMobileQaStore } from '@/store/mobileQa'

vi.mock('@/api/qa', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/qa')>()
  return {
    ...actual,
    listMobileQaConversationsApi: vi.fn(),
    fetchMobileQaConversationApi: vi.fn(),
    createMobileQaConversationApi: vi.fn(),
    submitMobileQaTurnApi: vi.fn(),
    fetchMobileQaTurnApi: vi.fn(),
    cancelMobileQaTurnApi: vi.fn(),
    deleteMobileQaConversationApi: vi.fn(),
    renameMobileQaConversationApi: vi.fn(),
  }
})

const mockedList = vi.mocked(qaApi.listMobileQaConversationsApi)
const mockedFetchConversation = vi.mocked(qaApi.fetchMobileQaConversationApi)
const mockedCreate = vi.mocked(qaApi.createMobileQaConversationApi)
const mockedSubmit = vi.mocked(qaApi.submitMobileQaTurnApi)
const mockedRefresh = vi.mocked(qaApi.fetchMobileQaTurnApi)
const mockedStop = vi.mocked(qaApi.cancelMobileQaTurnApi)
const mockedDelete = vi.mocked(qaApi.deleteMobileQaConversationApi)
const mockedRename = vi.mocked(qaApi.renameMobileQaConversationApi)

function makeConversation(overrides: Partial<MobileQaConversationSummary> = {}): MobileQaConversationSummary {
  return {
    id: 'c1',
    title: '索引是什么',
    scopeType: 'ALL_COURSE',
    scopeKnowledgePointId: null,
    materialIds: [],
    turnCount: 1,
    lastTurnAt: null,
    createTime: null,
    updateTime: null,
    ...overrides,
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeTurn(overrides: Partial<MobileQaTurn> = {}): MobileQaTurn {
  return {
    id: 't1',
    conversationId: 'c1',
    courseId: '10',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '答案[1]',
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: null,
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [{ id: 'cit1', number: 1, masked: false, materialName: '课件', displayLocation: '第 1 页' }],
    ...overrides,
  }
}

describe('useMobileQaStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('loads conversations and clears course cache on 403', async () => {
    mockedList.mockResolvedValueOnce({ list: [makeConversation()], total: 1 })
    const store = useMobileQaStore()
    const list = await store.loadConversations('10')
    expect(list).toHaveLength(1)
    expect(mockedList).toHaveBeenCalledWith('10', { keyword: undefined, pageNo: 1, pageSize: 20 })
    expect(store.courseId).toBe('10')

    mockedList.mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '无权访问该课程问答' }))
    const failed = await store.loadConversations('11')
    expect(failed).toBeNull()
    expect(store.forbidden).toBe(true)
    expect(store.forbiddenCourseId).toBe('11')
    expect(store.conversations).toHaveLength(0)
  })

  it('reuses the same idempotency key after failure and asks follow-up in active conversation', async () => {
    mockedCreate
      .mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '网络异常' }))
      .mockResolvedValueOnce({ conversation: makeConversation({ scopeType: 'MATERIALS', materialIds: ['m1'] }), turn: makeTurn() })
    const store = useMobileQaStore()
    store.setCourse('10')
    expect(await store.createConversation('10', ' 什么是索引？ ', { type: 'MATERIALS', materialIds: ['m1'] })).toBeNull()
    expect(store.actionError).toContain('网络')
    const firstKey = mockedCreate.mock.calls[0][2]

    const created = await store.createConversation('10', '什么是索引？', { type: 'MATERIALS', materialIds: ['m1'] })
    expect(created?.id).toBe('t1')
    expect(mockedCreate.mock.calls[1][2]).toBe(firstKey)
    expect(store.activeConversation?.id).toBe('c1')
    expect(store.turns).toHaveLength(1)

    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't2', question: '继续追问' }))
    const next = await store.submitFollowUp('10', '继续追问')
    expect(next?.id).toBe('t2')
    expect(store.turns.map(t => t.id)).toEqual(['t1', 't2'])
  })

  it('opens protected history, refreshes turn, stops and deletes', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', answerText: null })],
    })
    const store = useMobileQaStore()
    expect(await store.openConversation('10', 'c1')).toBe(true)
    expect(store.turns[0].protectedContent).toBe(true)

    mockedRefresh.mockResolvedValueOnce(makeTurn({ id: 't1', executionStatus: 'CANCELLED' }))
    const refreshed = await store.refreshTurn('10', 'c1', 't1')
    expect(refreshed?.executionStatus).toBe('CANCELLED')

    mockedStop.mockResolvedValueOnce(makeTurn({ executionStatus: 'CANCELLED', businessResult: null }))
    const stopped = await store.stopTurn('10', 't1')
    expect(stopped?.executionStatus).toBe('CANCELLED')

    store.conversations = [makeConversation()]
    mockedDelete.mockResolvedValueOnce()
    expect(await store.deleteConversation('10', 'c1')).toBe(true)
    expect(store.conversations).toHaveLength(0)
    expect(store.activeConversation).toBeNull()
  })

  it('validates and applies conversation rename to list and active conversation', async () => {
    const store = useMobileQaStore()
    store.setCourse('10')
    store.conversations = [makeConversation()]
    expect(await store.renameConversation('10', 'c1', 'x'.repeat(51))).toBe(false)
    expect(store.actionError).toContain('1–50')
    expect(mockedRename).not.toHaveBeenCalled()

    mockedRename.mockResolvedValueOnce(makeConversation({ title: '新标题' }))
    expect(await store.renameConversation('10', 'c1', '  新标题  ')).toBe(true)
    expect(mockedRename).toHaveBeenCalledWith('10', 'c1', '新标题')
    expect(store.conversations[0]?.title).toBe('新标题')
    expect(store.notice).toContain('重命名')
  })

  it('resets cached QA state when auth identity changes', async () => {
    const store = useMobileQaStore()
    const { useAuthStore } = await import('@/store/auth')
    const auth = useAuthStore()
    store.setCourse('10')
    store.conversations = [makeConversation()]
    auth.loginEpoch += 1
    await nextTick()
    expect(store.courseId).toBe('')
    expect(store.conversations).toHaveLength(0)
  })

  it('keeps QA cache and preference on normal token renewal, clears on logout and identity switch', async () => {
    const store = useMobileQaStore()
    const { useAuthStore } = await import('@/store/auth')
    const auth = useAuthStore()
    auth.user = {
      id: 's1',
      username: 'S001',
      displayName: '学生A',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:list', 'course:qa:query'],
    }
    auth.accessToken = 'token-a'
    await nextTick()
    store.setCourse('10')
    store.conversations = [makeConversation()]
    const before = auth.user
    auth.accessToken = 'token-b'
    auth.user = { ...before! }
    await nextTick()
    expect(store.courseId).toBe('10')
    expect(store.conversations).toHaveLength(1)

    auth.accessToken = ''
    auth.user = null
    await nextTick()
    expect(store.courseId).toBe('')
    expect(store.conversations).toHaveLength(0)

    auth.user = {
      id: 's2',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:list'],
    }
    auth.accessToken = 'token-b'
    await nextTick()
    store.setCourse('10')
    store.conversations = [makeConversation()]
    auth.loginEpoch += 1
    await nextTick()
    expect(store.courseId).toBe('')
    expect(store.conversations).toHaveLength(0)
  })

  it('ignores stale refresh after stop, masks immediately on restriction and fails closed from real content', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const stale = deferred<MobileQaTurn>()
    mockedRefresh.mockReturnValueOnce(stale.promise)
    const refreshPromise = store.refreshTurn('10', 'c1', 't1')
    mockedStop.mockResolvedValueOnce(
      makeTurn({ executionStatus: 'CANCELLED', businessResult: null, answerText: null, citations: [] }),
    )
    await store.stopTurn('10', 't1')
    stale.resolve(
      makeTurn({ executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
    )
    await refreshPromise
    expect(store.turns[0]?.executionStatus).toBe('CANCELLED')

    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    await store.openConversation('10', 'c1')
    expect(store.turns[0]?.answerText).toBe('答案[1]')
    expect(store.turns[0]?.citations[0]?.materialName).toBe('课件')
    const pendingRevalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(pendingRevalidation.promise)
    const revalidation = store.revalidateAfterRestriction('10', 'c1')
    // 300408 后必须先立即遮罩，而不是等复核返回。
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
    expect(store.turns[0]?.citations[0]?.masked).toBe(true)
    expect(store.turns[0]?.citations[0]?.materialName).toBeUndefined()
    pendingRevalidation.resolve({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    expect(await revalidation).toBe(true)
    expect(store.turns[0]?.protectedContent).toBe(false)
    expect(store.turns[0]?.answerText).toBe('答案[1]')

    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Network, message: '网络异常' }),
    )
    expect(await store.revalidateAfterRestriction('10', 'c1')).toBe(false)
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
    expect(store.turns[0]?.citations[0]?.masked).toBe(true)
  })

  it('keeps restricted content masked when stop, old refresh or copy returns during revalidation', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn(),
        makeTurn({ id: 't2', question: '停止这一轮', executionStatus: 'GENERATING', answerText: null, citations: [] }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    // 旧轮询/复制复核在 300408 前已经发出，受限复核期间才返回。
    const staleTurn = deferred<MobileQaTurn>()
    mockedRefresh.mockReturnValueOnce(staleTurn.promise)
    const staleCopy = store.refreshTurn('10', 'c1', 't1')
    const pendingRevalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(pendingRevalidation.promise)
    const revalidation = store.revalidateAfterRestriction('10', 'c1')
    expect(store.turns[0]?.protectedContent).toBe(true)

    // 复核期间另一轮停止成功，返回未保护内容也不能让旧正文重新出现。
    mockedStop.mockResolvedValueOnce(
      makeTurn({
        id: 't2',
        executionStatus: 'CANCELLED',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    )
    await store.stopTurn('10', 't2')
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
    expect(store.turns[1]?.executionStatus).toBe('CANCELLED')

    staleTurn.resolve(makeTurn())
    expect(await staleCopy).toBeNull()
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()

    pendingRevalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', protectionMessage: '部分依据受限', answerText: null, citations: [{ number: 1, masked: true, versionNo: 1 }] }),
        makeTurn({ id: 't2', executionStatus: 'CANCELLED', businessResult: null, answerText: null, citations: [] }),
      ],
    })
    expect(await revalidation).toBe(true)
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
    expect(store.turns[0]?.citations[0]?.materialName).toBeUndefined()
  })

  it('rejects mismatched course/conversation payloads and clears cache on permission loss', async () => {
    const store = useMobileQaStore()
    const { useAuthStore } = await import('@/store/auth')
    const auth = useAuthStore()
    auth.user = {
      id: 's1',
      username: 'S001',
      displayName: '学生A',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:list', 'course:qa:query', 'course:qa:ask'],
    }
    auth.accessToken = 'token-a'
    await nextTick()
    store.setCourse('10')
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({ courseId: '99' }),
    })
    expect(await store.createConversation('10', '问题', { type: 'ALL_COURSE' })).toBeNull()
    expect(store.activeConversation).toBeNull()
    expect(store.turns).toHaveLength(0)
    expect(store.actionError).toContain('不一致')

    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({ conversationId: 'other' }),
    })
    expect(await store.createConversation('10', '问题', { type: 'ALL_COURSE' })).toBeNull()
    expect(store.activeConversation).toBeNull()

    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation({ id: 'c2' }),
      turns: [],
    })
    expect(await store.openConversation('10', 'c1')).toBe(false)
    expect(store.activeConversation).toBeNull()
    expect(store.turns).toHaveLength(0)
    expect(store.activeError).toContain('不一致')

    store.conversations = [makeConversation()]
    auth.accessToken = 'token-renewed'
    auth.user = { ...auth.user! }
    await nextTick()
    expect(store.courseId).toBe('10')
    expect(store.conversations).toHaveLength(1)
    auth.user = { ...auth.user!, permissions: ['course:qa:list'] }
    await nextTick()
    expect(store.courseId).toBe('')
    expect(store.conversations).toHaveLength(0)
  })

  it('keeps newer turns during revalidation, preserves PURGED and clears all course data on 403', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    store.conversations = [makeConversation()]
    const pendingRevalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(pendingRevalidation.promise)
    const revalidation = store.revalidateAfterRestriction('10', 'c1')
    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't-new', question: '复核期间的新问题' }))
    await store.submitFollowUp('10', '复核期间的新问题')
    expect(store.turns.map(t => t.id)).toEqual(['t1', 't-new'])
    pendingRevalidation.resolve({
      conversation: makeConversation(),
      turns: [makeTurn({ protectedContent: true, protectionReason: 'RESTRICTED', answerText: null })],
    })
    expect(await revalidation).toBe(true)
    expect(store.turns.map(t => t.id)).toEqual(['t1', 't-new'])
    expect(store.turns[1]?.answerText).toBe('答案[1]')

    // 永久清理轮次即使服务端响应异常也不得因本地重载解除保护。
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'PURGED',
          protectionMessage: '资料已永久清理',
          answerText: null,
        }),
      ],
    })
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ answerText: 'SHOULD_NOT_SHOW' })],
    })
    await store.revalidateAfterRestriction('10', 'c1')
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.protectionReason).toBe('PURGED')
    expect(store.turns[0]?.answerText).toBeNull()

    // 已加载同课历史和正文后收到 403，必须整体清空。
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn()],
    })
    await store.openConversation('10', 'c1')
    store.conversations = [makeConversation()]
    mockedFetchConversation.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '无权访问该课程问答' }),
    )
    await store.revalidateAfterRestriction('10', 'c1')
    expect(store.forbidden).toBe(true)
    expect(store.conversations).toHaveLength(0)
    expect(store.turns).toHaveLength(0)
    expect(store.activeConversation).toBeNull()
  })
})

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
    submitMobileQaFeedbackApi: vi.fn(),
    withdrawMobileQaFeedbackApi: vi.fn(),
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
const mockedSubmitFeedback = vi.mocked(qaApi.submitMobileQaFeedbackApi)
const mockedWithdrawFeedback = vi.mocked(qaApi.withdrawMobileQaFeedbackApi)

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

async function flushPromises() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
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
    vi.resetAllMocks()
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

  it.each(['reset', 'reopen', 'switch'] as const)('clears old restriction state on %s without clearing a new recheck', async (change) => {
    const store = useMobileQaStore()
    mockedFetchConversation.mockResolvedValueOnce({ conversation: makeConversation(), turns: [makeTurn()] })
    await store.openConversation('10', 'c1')
    const old = deferred<qaApi.MobileQaConversationDetail>()
    mockedFetchConversation.mockReturnValueOnce(old.promise)
    const pendingOld = store.revalidateAfterRestriction('10', 'c1')
    expect(store.restrictionRevalidating).toBe(true)

    if (change === 'reset')
      store.reset()
    const nextId = change === 'switch' ? 'c2' : 'c1'
    const nextDetail = { conversation: makeConversation({ id: nextId }), turns: [makeTurn({ conversationId: nextId })] }
    mockedFetchConversation.mockResolvedValueOnce(nextDetail)
    expect(await store.openConversation('10', nextId)).toBe(true)
    expect(store.restrictionRevalidating).toBe(false)

    const next = deferred<qaApi.MobileQaConversationDetail>()
    mockedFetchConversation.mockReturnValueOnce(next.promise)
    const pendingNext = store.revalidateAfterRestriction('10', nextId)
    old.reject(createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '旧会话已失权' }))
    expect(await pendingOld).toBe(false)
    expect(store.restrictionRevalidating).toBe(true)
    expect(store.forbidden).toBe(false)
    next.resolve(nextDetail)
    expect(await pendingNext).toBe(true)
    expect(store.restrictionRevalidating).toBe(false)
  })

  it('uses a new follow-up key after a different conversation or a confirmed submit', async () => {
    const store = useMobileQaStore()
    const pending = deferred<MobileQaTurn>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation: makeConversation(), turns: [] })
      .mockResolvedValueOnce({ conversation: makeConversation({ id: 'c2' }), turns: [] })
    await store.openConversation('10', 'c1')
    mockedSubmit.mockReturnValueOnce(pending.promise)
      .mockResolvedValueOnce(makeTurn({ id: 't2', conversationId: 'c2' }))
      .mockResolvedValueOnce(makeTurn({ id: 't3', conversationId: 'c2' }))
    const old = store.submitFollowUp('10', '同一问题')
    await store.openConversation('10', 'c2')
    expect(await store.submitFollowUp('10', '同一问题')).toMatchObject({ id: 't2' })
    pending.resolve(makeTurn())
    expect(await old).toBeNull()
    expect(await store.submitFollowUp('10', '同一问题')).toMatchObject({ id: 't3' })
    expect(new Set(mockedSubmit.mock.calls.map(call => call[3])).size).toBe(3)
  })

  it.each(['same course', 'other course'] as const)('keeps unconfirmed keys across A→B→A in the %s', async (scope) => {
    const courseB = scope === 'same course' ? '10' : '20'
    const conversationB = scope === 'same course' ? 'c2' : 'c1'
    const store = useMobileQaStore()
    mockedFetchConversation.mockImplementation(async (_course, id) => ({
      conversation: makeConversation({ id }),
      turns: [],
    }))
    mockedSubmit
      .mockRejectedValueOnce(new Error('network A'))
      .mockRejectedValueOnce(new Error('network B'))
      .mockResolvedValueOnce(makeTurn({ id: 'confirmed-a' }))
      .mockResolvedValueOnce(makeTurn({ id: 'asked-again-a' }))
    await store.openConversation('10', 'c1')
    await store.submitFollowUp('10', '同一问题')
    await store.openConversation(courseB, conversationB)
    await store.submitFollowUp(courseB, '同一问题')
    await store.openConversation('10', 'c1')
    await store.submitFollowUp('10', '同一问题')
    await store.submitFollowUp('10', '同一问题')
    const [keyA, keyB, replayA, askedAgainA] = mockedSubmit.mock.calls.map(call => call[3])
    expect(keyA).not.toBe(keyB)
    expect(replayA).toBe(keyA)
    expect(askedAgainA).not.toBe(keyA)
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

  it('masks all turns and revalidates the conversation when getTurn returns protectedContent=true', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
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
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      protectionMessage: '部分依据受限',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))

    const checked = await store.refreshTurn('10', 'c1', 't1')
    expect(checked?.protectedContent).toBe(true)
    // 会话复核仍 pending 时，所有可能依赖的旧回答、材料名与片段都已不可见。
    expect(mockedFetchConversation).toHaveBeenCalledTimes(2)
    expect(store.turns.every(turn => turn.protectedContent && turn.answerText === null)).toBe(true)
    expect(store.turns.every(turn => turn.citations.every(citation => citation.masked && !citation.materialName && !citation.displayLocation))).toBe(true)
    expect(JSON.stringify(store.turns)).not.toContain('ACTIVE-OLD')
    expect(JSON.stringify(store.turns)).not.toContain('资料A')

    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          protectionMessage: '部分依据受限',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          protectionMessage: '部分依据受限',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({ id: 't3', question: '独立轮次 C', answerText: 'C-CONFIRMED[1]' }),
      ],
    })
    await flushPromises()
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[1]?.protectedContent).toBe(true)
    expect(store.turns[2]?.protectedContent).toBe(false)
    expect(store.turns[2]?.answerText).toBe('C-CONFIRMED[1]')
    expect(JSON.stringify(store.turns)).not.toContain('C-OLD')
  })

  it('stays closed when protectedContent getTurn revalidation fails or returns 403', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({ id: 't1', answerText: 'A-OLD[1]' }),
        makeTurn({ id: 't2', answerText: 'B-OLD[1]' }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '网络异常' }))
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    await store.refreshTurn('10', 'c1', 't1')
    await flushPromises()
    expect(store.forbidden).toBe(false)
    expect(store.turns.every(turn => turn.protectedContent && turn.answerText === null)).toBe(true)
    expect(JSON.stringify(store.turns)).not.toContain('OLD')

    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', answerText: 'A-REOPEN[1]' })],
    })
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '无权访问该课程问答' }),
    )
    mockedRefresh.mockResolvedValueOnce(makeTurn({
      id: 't1',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      answerText: null,
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    await store.refreshTurn('10', 'c1', 't1')
    await flushPromises()
    expect(store.forbidden).toBe(true)
    expect(store.turns).toHaveLength(0)
    expect(store.activeConversation).toBeNull()
  })

  it('does not roll back a stopped turn when an older GENERATING revalidation snapshot returns last', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    const pending = store.revalidateAfterRestriction('10', 'c1')
    expect(store.turns[0]?.protectedContent).toBe(true)
    mockedStop.mockResolvedValueOnce(makeTurn({
      id: 't1',
      executionStatus: 'CANCELLED',
      businessResult: null,
      answerText: null,
      citations: [],
    }))
    await store.stopTurn('10', 't1')
    expect(store.turns[0]?.executionStatus).toBe('CANCELLED')
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: 'STALE_ACTIVE_SECRET',
          citations: [],
        }),
      ],
    })
    await pending
    expect(store.turns[0]?.executionStatus).toBe('CANCELLED')
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
    expect(store.activeTurn).toBeNull()
  })

  it('keeps the stopped final state when revalidation resolves before the stop response', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    const pending = store.revalidateAfterRestriction('10', 'c1')
    const stopResponse = deferred<MobileQaTurn>()
    mockedStop.mockReturnValueOnce(stopResponse.promise)
    const stopping = store.stopTurn('10', 't1')
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await pending
    stopResponse.resolve(makeTurn({
      id: 't1',
      executionStatus: 'CANCELLED',
      businessResult: null,
      answerText: null,
      citations: [],
    }))
    await stopping
    expect(store.turns[0]?.executionStatus).toBe('CANCELLED')
    expect(store.turns[0]?.answerText).toBeNull()
  })

  it('restores server-allowed completed content after an active revalidation response', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    const pending = store.revalidateAfterRestriction('10', 'c1')
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await pending
    expect(store.turns[0]?.protectedContent).toBe(false)
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ id: 't1', executionStatus: 'COMPLETED', answerText: '恢复允许[1]' }),
    )
    const refreshed = await store.refreshTurn('10', 'c1', 't1')
    expect(refreshed?.protectedContent).toBe(false)
    expect(store.turns[0]?.answerText).toBe('恢复允许[1]')
  })

  it('ignores a poll started during revalidation after the revalidation completes', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    const pending = store.revalidateAfterRestriction('10', 'c1')
    expect(store.restrictionRevalidating).toBe(true)
    mockedRefresh.mockResolvedValueOnce(
      makeTurn({ id: 't1', executionStatus: 'GENERATING', businessResult: null, answerText: null, citations: [] }),
    )
    expect(await store.refreshTurn('10', 'c1', 't1')).toBeNull()
    expect(mockedRefresh).not.toHaveBeenCalled()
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
    await pending
    expect(store.turns[0]?.executionStatus).toBe('CANCELLED')
    expect(store.restrictionRevalidating).toBe(false)
  })

  it('does not request conversation detail revalidation when the account lacks query permission', async () => {
    const { useAuthStore } = await import('@/store/auth')
    const auth = useAuthStore()
    auth.user = {
      id: 's-ask',
      username: 'S-ASK',
      displayName: '仅提问学生',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:ask'],
    }
    auth.accessToken = 'token-ask'
    await nextTick()
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '受限',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    })
    const store = useMobileQaStore()
    store.setCourse('10')
    await store.createConversation('10', '问题', { type: 'ALL_COURSE' })
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(store.forbidden).toBe(false)
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.answerText).toBeNull()
  })

  it('uses server PURGED message when revalidation newly confirms permanent purge', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', answerText: 'OLD[1]' })],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          protectedContent: true,
          protectionReason: 'PURGED',
          protectionMessage: '部分依据已永久删除',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
      ],
    })
    await store.revalidateAfterRestriction('10', 'c1')
    expect(store.turns[0]?.protectionReason).toBe('PURGED')
    expect(store.turns[0]?.protectionMessage).toBe('部分依据已永久删除')
    expect(store.turns[0]?.answerText).toBeNull()
  })

  it('keeps COMPLETED/FAILED terminals, PURGED flags and newer turns while merging stale revalidation snapshots', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't0',
          question: '永久清理轮次',
          protectedContent: true,
          protectionReason: 'PURGED',
          protectionMessage: '资料已永久清理',
          answerText: null,
          citations: [{ number: 2, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't1',
          question: '已完成轮次',
          answerText: 'COMPLETED_OLD[1]',
        }),
        makeTurn({
          id: 't2',
          question: '失败轮次',
          executionStatus: 'FAILED',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    const revalidation = deferred<{ conversation: MobileQaConversationSummary, turns: MobileQaTurn[] }>()
    mockedFetchConversation.mockReturnValueOnce(revalidation.promise)
    const pending = store.revalidateAfterRestriction('10', 'c1')
    mockedSubmit.mockResolvedValueOnce(makeTurn({ id: 't-new', question: '复核期间的新问题', answerText: 'NEW_SAFE[1]' }))
    await store.submitFollowUp('10', '复核期间的新问题')
    revalidation.resolve({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't0',
          protectedContent: false,
          protectionReason: null,
          answerText: 'PURGED_LEAK',
        }),
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
        makeTurn({
          id: 't2',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await pending
    const byId = Object.fromEntries(store.turns.map(turn => [turn.id, turn]))
    expect(byId.t0?.protectedContent).toBe(true)
    expect(byId.t0?.protectionReason).toBe('PURGED')
    expect(byId.t0?.answerText).toBeNull()
    expect(byId.t1?.executionStatus).toBe('COMPLETED')
    expect(byId.t1?.protectedContent).toBe(true)
    expect(byId.t2?.executionStatus).toBe('FAILED')
    expect(byId.t2?.protectedContent).toBe(true)
    expect(byId['t-new']?.answerText).toBe('NEW_SAFE[1]')
    expect(JSON.stringify(store.turns)).not.toContain('PURGED_LEAK')
    expect(JSON.stringify(store.turns)).not.toContain('COMPLETED_OLD')
    expect(store.turns.some(turn => ['PENDING', 'RETRIEVING', 'GENERATING', 'VALIDATING'].includes(turn.executionStatus))).toBe(false)
  })

  it.each([
    ['missing courseId', { courseId: undefined }],
    ['missing conversationId', { conversationId: undefined }],
    ['wrong courseId', { courseId: '99' }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing id', { id: '' }],
  ] as const)('rejects conversation detail turn with %s', async (_label, override) => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ ...override } as unknown as MobileQaTurn)],
    })
    const store = useMobileQaStore()
    expect(await store.openConversation('10', 'c1')).toBe(false)
    expect(store.activeConversation).toBeNull()
    expect(store.turns).toHaveLength(0)
    expect(store.activeError).toContain('不一致')
  })

  it.each([
    ['missing courseId', { courseId: undefined }],
    ['missing conversationId', { conversationId: undefined }],
    ['wrong courseId', { courseId: '99' }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing id', { id: '' }],
  ] as const)('fails closed when revalidation detail has %s', async (_label, override) => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ answerText: 'ORIGINAL[1]' })],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ ...override, answerText: 'EXTERNAL_SNAPSHOT' } as unknown as MobileQaTurn)],
    })
    expect(await store.revalidateAfterRestriction('10', 'c1')).toBe(false)
    expect(store.turns).toHaveLength(1)
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(JSON.stringify(store.turns)).not.toContain('EXTERNAL_SNAPSHOT')
    expect(store.activeError).toContain('不一致')
  })

  it.each([
    ['wrong id', { id: 't-other' }],
    ['missing id', { id: '' }],
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
  ] as const)('rejects refreshTurn response with %s and keeps current state', async (_label, override) => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ answerText: 'CURRENT[1]' })],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    mockedRefresh.mockResolvedValueOnce(makeTurn({ ...override, answerText: 'EXTERNAL_ANSWER' } as unknown as MobileQaTurn))
    expect(await store.refreshTurn('10', 'c1', 't1')).toBeNull()
    expect(store.turns).toHaveLength(1)
    expect(store.turns[0]?.id).toBe('t1')
    expect(store.turns[0]?.answerText).toBe('CURRENT[1]')
    expect(JSON.stringify(store.turns)).not.toContain('EXTERNAL_ANSWER')
    expect(store.activeError).toContain('不一致')
  })

  it.each([
    ['wrong id', { id: 't-other' }],
    ['missing id', { id: '' }],
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
  ] as const)('rejects stopTurn response with %s and keeps current state', async (_label, override) => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    const store = useMobileQaStore()
    await store.openConversation('10', 'c1')
    mockedStop.mockResolvedValueOnce(makeTurn({ ...override, answerText: 'EXTERNAL_STOP' } as unknown as MobileQaTurn))
    expect(await store.stopTurn('10', 't1')).toBeNull()
    expect(store.turns).toHaveLength(1)
    expect(store.turns[0]?.id).toBe('t1')
    expect(store.turns[0]?.executionStatus).toBe('GENERATING')
    expect(JSON.stringify(store.turns)).not.toContain('EXTERNAL_STOP')
    expect(store.busyTurnId).toBe('')
    expect(store.actionError).toContain('不一致')
  })

  it('rejects malformed create, follow-up and rename payloads without writing state', async () => {
    const store = useMobileQaStore()
    store.setCourse('10')
    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({ courseId: undefined } as unknown as MobileQaTurn),
    })
    expect(await store.createConversation('10', '首问一', { type: 'ALL_COURSE' })).toBeNull()
    expect(store.activeConversation).toBeNull()
    expect(store.turns).toHaveLength(0)
    expect(store.actionError).toContain('不一致')

    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({ conversationId: '' }),
    })
    expect(await store.createConversation('10', '首问二', { type: 'ALL_COURSE' })).toBeNull()
    expect(store.activeConversation).toBeNull()
    expect(store.turns).toHaveLength(0)
    expect(store.actionError).toContain('不一致')

    mockedCreate.mockResolvedValueOnce({
      conversation: makeConversation(),
      turn: makeTurn({ id: 't1' }),
    })
    expect(await store.createConversation('10', '首问三', { type: 'ALL_COURSE' })).not.toBeNull()
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: 't2', conversationId: 'c9', answerText: 'EXTERNAL_SUBMIT' }),
    )
    expect(await store.submitFollowUp('10', '追问')).toBeNull()
    expect(store.turns).toHaveLength(1)
    expect(JSON.stringify(store.turns)).not.toContain('EXTERNAL_SUBMIT')
    expect(store.actionError).toContain('不一致')

    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: '', courseId: '99', answerText: 'EXTERNAL_SUBMIT' }),
    )
    expect(await store.submitFollowUp('10', '追问')).toBeNull()
    expect(store.turns).toHaveLength(1)
    expect(store.actionError).toContain('不一致')

    store.conversations = [makeConversation()]
    mockedRename.mockResolvedValueOnce({ ...makeConversation(), id: 'c-other', title: '错误会话' })
    expect(await store.renameConversation('10', 'c1', '新标题')).toBe(false)
    expect(store.conversations[0]?.id).toBe('c1')
    expect(store.conversations[0]?.title).not.toBe('错误会话')
    expect(store.actionError).toContain('不一致')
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

  it('guards feedback submit/withdraw against 300501, late responses, and stale refresh after withdraw', async () => {
    const store = useMobileQaStore()
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [makeTurn({ id: 't1', feedback: null })],
    })
    await store.openConversation('10', 'c1')

    // 1. Late PUT response after turn gets masked must NOT restore feedback
    const latePut = deferred<{
      rating: 'HELPFUL'
      reasonCode: null
      comment: null
      updatedAt: string
      version: number
    }>()
    mockedSubmitFeedback.mockReturnValueOnce(latePut.promise)
    const putPromise = store.submitFeedback('10', 'c1', 't1', { rating: 'HELPFUL' })
    store.turns = [
      makeTurn({ id: 't1', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, feedback: null }),
    ]
    latePut.resolve({
      rating: 'HELPFUL',
      reasonCode: null,
      comment: null,
      updatedAt: '2026-12-29T00:00:00Z',
      version: 1,
    })
    expect(await putPromise).toBe(false)
    expect(store.turns[0]?.feedback).toBeNull()
    expect(store.turns[0]?.protectedContent).toBe(true)

    // 2. DELETE returns 300501 -> immediately masks turn & triggers revalidation
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation: makeConversation(),
        turns: [
          makeTurn({
            id: 't1',
            feedback: { rating: 'HELPFUL', reasonCode: null, comment: null, updatedAt: '2026-12-29T00:00:00Z', version: 1 },
          }),
        ],
      })
      .mockResolvedValueOnce({
        conversation: makeConversation(),
        turns: [makeTurn({ id: 't1', protectedContent: true, protectionReason: 'RESTRICTED', answerText: null, feedback: null })],
      })
    await store.openConversation('10', 'c1')
    mockedWithdrawFeedback.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Business, code: 300501, statusCode: 200, message: '轮次受限' }),
    )
    expect(await store.withdrawFeedback('10', 'c1', 't1')).toBe(false)
    await flushPromises()
    expect(store.turns[0]?.protectedContent).toBe(true)
    expect(store.turns[0]?.feedback).toBeNull()

    // 3. Withdraw bumps turnEpoch so a stale turn refresh started before withdraw cannot restore feedback
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation(),
      turns: [
        makeTurn({
          id: 't1',
          feedback: { rating: 'HELPFUL', reasonCode: null, comment: null, updatedAt: '2026-12-29T00:00:00Z', version: 1 },
        }),
      ],
    })
    await store.openConversation('10', 'c1')
    const staleRefresh = deferred<MobileQaTurn>()
    mockedRefresh.mockReturnValueOnce(staleRefresh.promise)
    mockedWithdrawFeedback.mockResolvedValueOnce(undefined)
    const refreshPromise = store.refreshTurn('10', 'c1', 't1')
    expect(await store.withdrawFeedback('10', 'c1', 't1')).toBe(true)
    expect(store.turns[0]?.feedback).toBeNull()
    staleRefresh.resolve(
      makeTurn({
        id: 't1',
        feedback: { rating: 'HELPFUL', reasonCode: null, comment: null, updatedAt: '2026-12-29T00:00:00Z', version: 1 },
      }),
    )
    await refreshPromise
    expect(store.turns[0]?.feedback).toBeNull()

    // 4. Lifecycle isActive=false prevents stale feedback request from mutating new state or clearing newer busyTurnId
    let active = true
    const oldLifePut = deferred<{
      rating: 'HELPFUL'
      reasonCode: null
      comment: null
      updatedAt: string
      version: number
    }>()
    mockedSubmitFeedback.mockReturnValueOnce(oldLifePut.promise)
    const oldLifePromise = store.submitFeedback('10', 'c1', 't1', { rating: 'HELPFUL' }, () => active)
    active = false
    // Simulate switching to conversation c2 where a newer stopTurn holds busyTurnId on matching turnId 't1'
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: makeConversation({ id: 'c2' }),
      turns: [makeTurn({ id: 't1', conversationId: 'c2', feedback: null })],
    })
    await store.openConversation('10', 'c2')
    store.busyTurnId = 't1'
    oldLifePut.resolve({
      rating: 'HELPFUL',
      reasonCode: null,
      comment: null,
      updatedAt: '2026-12-29T00:00:00Z',
      version: 1,
    })
    expect(await oldLifePromise).toBe(false)
    expect(store.turns[0]?.feedback).toBeNull()
    expect(store.busyTurnId).toBe('t1')
  })
})

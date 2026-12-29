import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMaterialsApi } from '@/api/materials'
import {
  cancelQaTurnApi,
  createQaConversationApi,
  deleteQaConversationApi,
  fetchQaCitationApi,
  fetchQaConversationApi,
  fetchQaTurnApi,
  listQaConversationsApi,
  renameQaConversationApi,
  runQaRetrievalTestApi,
  submitQaFeedbackApi,
  submitQaTurnApi,
  withdrawQaFeedbackApi,
} from '@/api/qa'
import { useAuthStore } from '@/stores/auth'
import type { KnowledgeTree } from '@/types/courseKnowledge'
import type { PageResult } from '@/types/api'
import type { MaterialListItem } from '@/types/material'
import type {
  QaCitationDetail,
  QaConversationSummary,
  QaRetrievalTestResult,
  QaTurnVO,
} from '@/types/qa'
import { ApiError } from '@/utils/request'
import CourseQaView from '@/views/courses/CourseQaView.vue'

const routeState = vi.hoisted(() => ({ courseId: '10' }))
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route: {
    path: string
    params: { courseId: string }
    query: Record<string, unknown>
  } = reactive({ path: '/courses/10/qa', params: { courseId: '10' }, query: {} })
  return {
    useRoute: () => route,
    useRouter: () => ({
      replace: async (to: { path: string; query?: Record<string, unknown> }) => {
        route.path = to.path
        route.query = to.query ?? {}
      },
    }),
    __route: route,
    __resetRoute: () => {
      route.path = '/courses/10/qa'
      route.params.courseId = '10'
      route.query = {}
    },
    __setCourse: (id: string) => {
      routeState.courseId = id
      route.params.courseId = id
    },
  }
})

vi.mock('@/api/courseKnowledge', () => ({ fetchKnowledgeTreeApi: vi.fn() }))
vi.mock('@/api/materials', () => ({ fetchMaterialsApi: vi.fn() }))
vi.mock('@/api/qa', () => ({
  listQaConversationsApi: vi.fn(),
  createQaConversationApi: vi.fn(),
  fetchQaConversationApi: vi.fn(),
  renameQaConversationApi: vi.fn(),
  deleteQaConversationApi: vi.fn(),
  submitQaTurnApi: vi.fn(),
  fetchQaTurnApi: vi.fn(),
  cancelQaTurnApi: vi.fn(),
  fetchQaCitationApi: vi.fn(),
  runQaRetrievalTestApi: vi.fn(),
  submitQaFeedbackApi: vi.fn(),
  withdrawQaFeedbackApi: vi.fn(),
}))

const mockedList = vi.mocked(listQaConversationsApi)
const mockedCreate = vi.mocked(createQaConversationApi)
const mockedFetchConversation = vi.mocked(fetchQaConversationApi)
const mockedFetchTurn = vi.mocked(fetchQaTurnApi)
const mockedSubmit = vi.mocked(submitQaTurnApi)
const mockedSubmitFeedback = vi.mocked(submitQaFeedbackApi)
const mockedWithdrawFeedback = vi.mocked(withdrawQaFeedbackApi)
const mockedCitation = vi.mocked(fetchQaCitationApi)
const mockedCancel = vi.mocked(cancelQaTurnApi)
const mockedFetchMaterials = vi.mocked(fetchMaterialsApi)
const mockedFetchTree = vi.mocked(fetchKnowledgeTreeApi)
const mockedRename = vi.mocked(renameQaConversationApi)
const mockedDelete = vi.mocked(deleteQaConversationApi)
const mockedRunDiagnostic = vi.mocked(runQaRetrievalTestApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

const material: MaterialListItem = {
  id: 'm1',
  name: '第一章 课件',
  description: null,
  category: 'COURSEWARE',
  visibility: 'ALL_COURSE',
  version: 1,
  deleted: false,
  deletedAt: null,
  updateTime: null,
  currentVersion: {
    id: 'v1',
    versionNo: 1,
    originalFileName: 'a.pdf',
    fileFormat: 'PDF',
    sizeBytes: 10,
    indexStatus: 'READY',
    hiddenContentStatus: 'CLEAR',
    hiddenConfirmed: true,
    hiddenConfirmedAt: null,
    failureCode: null,
  },
}
const conversation: QaConversationSummary = {
  id: 'c1',
  title: '索引是什么',
  scopeType: 'ALL_COURSE',
  scopeKnowledgePointId: null,
  materialIds: [],
  turnCount: 1,
  lastTurnAt: null,
  createTime: null,
  updateTime: null,
}
function makeTurn(overrides: Partial<QaTurnVO> = {}): QaTurnVO {
  return {
    id: 't1',
    conversationId: 'c1',
    courseId: '10',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '索引加速查询[1]。',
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

async function flushRounds(rounds: number) {
  for (let i = 0; i < rounds; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function makeDiagnosticResult(question: string, content: string): QaRetrievalTestResult {
  return {
    question,
    retrievalText: question,
    scopeType: 'ALL_COURSE',
    materialIds: [],
    knowledgePointId: null,
    threshold: 0.5,
    topSimilarity: 0.9,
    durationMs: 12,
    status: 'READY',
    refusalReason: null,
    generationSkipped: true,
    candidates: [
      {
        rank: 1,
        materialId: 'm1',
        materialName: '诊断资料',
        versionId: 'v1',
        versionNo: 1,
        chunkIndex: 0,
        unitIndex: 0,
        displayLocation: '第 1 页',
        content,
        score: 0.9,
        threshold: 0.5,
        aboveThreshold: true,
        selected: true,
        selectionReason: 'SELECTED',
      },
    ],
  }
}

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

describe('CourseQaView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(async () => {
    vi.resetAllMocks()
    window.history.replaceState({}, '', '/')
    const routerMock = (await import('vue-router')) as unknown as {
      __resetRoute: () => void
    }
    routerMock.__resetRoute()
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('token', {
      id: '2',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [
        'course:course:query',
        'course:material:list',
        'course:material:query',
        'course:knowledge:list',
        'course:qa:list',
        'course:qa:query',
        'course:qa:ask',
        'course:qa:update',
        'course:qa:delete',
        'course:qa:cancel',
      ],
    })
    mockedList.mockResolvedValue({
      list: [conversation],
      total: 1,
    } as PageResult<QaConversationSummary>)
    mockedFetchMaterials.mockResolvedValue({
      list: [material],
      total: 1,
    } as PageResult<MaterialListItem>)
    mockedFetchTree.mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 0,
      chapterCount: 0,
      pointCount: 0,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    } as KnowledgeTree)
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  function mount() {
    app = createApp(CourseQaView)
    app.mount(container)
  }

  it('loads history, creates scoped conversation with idempotency key and renders answered turn', async () => {
    mockedCreate.mockResolvedValueOnce({
      conversation: { ...conversation, scopeType: 'MATERIALS', materialIds: ['m1'] },
      turn: makeTurn(),
    })
    mount()
    await flushAsync()
    expect(query('qa-history-item-c1')?.textContent).toContain('索引是什么')

    ;(query('qa-scope-materials') as HTMLButtonElement).click()
    await flushAsync()
    const checkbox = query('qa-material-option-m1')?.querySelector('input') as HTMLInputElement
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await flushAsync()

    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '  什么是索引？  '
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()

    expect(mockedCreate).toHaveBeenCalledWith(
      '10',
      { question: '什么是索引？', scope: { type: 'MATERIALS', materialIds: ['m1'] } },
      expect.stringContaining('qa-create'),
    )
    expect(query('qa-turn-t1')?.textContent).toContain('索引加速查询')
    expect(query('qa-citation-chip-1')).toBeTruthy()
  })

  it('protects restricted history turns and hides answer, failureCode and copy controls', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          protectionMessage: '部分依据当前不可访问',
          answerText: 'SECRET_CONTENT',
          failureCode: 'INTERNAL_CODE',
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
      ],
    })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetchConversation).toHaveBeenCalledWith('10', 'c1', expect.any(AbortSignal))
    expect(query('qa-protected-banner')?.textContent).toContain('部分依据当前不可访问')
    expect(container.textContent).not.toContain('SECRET_CONTENT')
    expect(container.textContent).not.toContain('INTERNAL_CODE')
    expect(query('qa-copy-answer-btn')).toBeNull()
  })

  it('clears cached conversations and shows forbidden state on 403', async () => {
    mockedList.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        message: '无权访问该课程问答',
      }),
    )
    mount()
    await flushAsync()
    expect(query('qa-forbidden-alert')?.textContent).toContain('无权访问课程问答')
    expect(query('qa-history-item-c1')).toBeNull()
  })

  it('re-checks the turn before copying and refuses protected content', async () => {
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '受限',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledWith('10', 'c1', 't1')
    expect(query('qa-action-error')?.textContent).toContain('受保护')
    expect(query('qa-protected-banner')).toBeTruthy()
  })

  it.each(['send', 'retry', 'confirmed'] as const)(
    'distinguishes resending from a new follow-up: %s',
    async (action) => {
      mockedFetchConversation.mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({
            executionStatus: 'FAILED',
            businessResult: null,
            answerText: null,
            citations: [],
          }),
        ],
      })
      mockedSubmit
        .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
        .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
      mount()
      await flushAsync()
      ;(query('qa-history-open') as HTMLButtonElement).click()
      await flushAsync()
      const send = async () => {
        const input = query('qa-question-input') as HTMLTextAreaElement
        input.value = makeTurn().question
        input.dispatchEvent(new Event('input'))
        await flushAsync()
        ;(query('qa-send-btn') as HTMLButtonElement).click()
        await flushAsync()
      }
      await send()
      if (action === 'retry') {
        ;(query('qa-retry-btn') as HTMLButtonElement).click()
        await flushAsync()
      } else {
        mockedFetchConversation.mockResolvedValueOnce({
          conversation,
          turns: action === 'confirmed' ? [makeTurn(), makeTurn({ id: 't2' })] : [makeTurn()],
        })
        ;(query('qa-history-open') as HTMLButtonElement).click()
        await flushAsync()
        expect(mockedFetchConversation).toHaveBeenCalledTimes(2)
        await send()
      }
      expect(mockedSubmit).toHaveBeenCalledTimes(2)
      const [first, next] = mockedSubmit.mock.calls.map((call) => call[3])
      if (action === 'send') expect(next).toBe(first)
      else expect(next).not.toBe(first)
      expect(mockedSubmit.mock.calls[0]?.[3]).toMatch(/^qa-turn-/)
    },
  )

  it('keeps pending follow-ups separate when returning from another conversation', async () => {
    const other = { ...conversation, id: 'c2' }
    mockedList.mockResolvedValue({ list: [conversation, other], total: 2 })
    mockedFetchConversation.mockImplementation(async (_, id) => ({
      conversation: { ...conversation, id },
      turns: [],
    }))
    mockedSubmit.mockRejectedValue(new ApiError({ kind: 'network', code: null, message: '断网' }))
    mount()
    await flushAsync()
    for (const id of ['c1', 'c2', 'c1']) {
      const item = query(`qa-history-item-${id}`)
      ;(item?.querySelector('[data-testid="qa-history-open"]') as HTMLButtonElement).click()
      await flushAsync()
      const input = query('qa-question-input') as HTMLTextAreaElement
      input.value = '同一个问题'
      input.dispatchEvent(new Event('input'))
      await flushAsync()
      ;(query('qa-send-btn') as HTMLButtonElement).click()
      await flushAsync()
    }
    const [first, otherKey, replay] = mockedSubmit.mock.calls.map((call) => call[3])
    expect(mockedSubmit).toHaveBeenCalledTimes(3)
    expect(first).not.toBe(otherKey)
    expect(replay).toBe(first)
  })

  it('masks real content immediately on citation 300408 and restores only after allowed revalidation', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    expect(query('qa-citation-chip-1')?.textContent).toContain('第一章 课件')
    expect(query('qa-copy-answer-btn')).toBeTruthy()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCitation).toHaveBeenCalledWith(
      '10',
      'c1',
      't1',
      'cit1',
      undefined,
      expect.any(AbortSignal),
    )
    // 复核请求保持 pending 时正文、资料名、片段与复制入口已经消失。
    expect(query('qa-protected-banner')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
    expect(query('qa-citation-list')).toBeNull()
    expect(query('qa-citation-drawer')).toBeNull()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(container.textContent).not.toContain('第一章 课件')

    revalidate.resolve({ conversation, turns: [makeTurn()] })
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    expect(query('qa-copy-answer-btn')).toBeTruthy()
  })

  it('fails closed when 300408 revalidation itself fails', async () => {
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
    mockedCitation.mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-protected-banner')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
  })

  it('keeps restricted content hidden when stop returns during revalidation and preserves PURGED turns', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    const activeTurn = makeTurn({
      id: 't2',
      question: '第二轮',
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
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
          makeTurn(),
          activeTurn,
        ],
      })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mockedCancel.mockResolvedValueOnce(
      makeTurn({
        id: 't2',
        question: '第二轮',
        executionStatus: 'CANCELLED',
        businessResult: null,
        answerText: 'STALE_CANCEL_SECRET',
        citations: [],
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-protected-banner')).toBeTruthy()
    const stop = query('qa-stop-btn') as HTMLButtonElement | null
    expect(stop).toBeTruthy()
    stop!.click()
    await flushAsync()
    expect(container.textContent).not.toContain('STALE_CANCEL_SECRET')
    expect(container.textContent).not.toContain('索引加速查询')
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          id: 't0',
          question: '永久清理轮次',
          protectedContent: false,
          answerText: 'PURGED_LEAK',
          citations: [],
        }),
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          question: '第二轮',
          executionStatus: 'CANCELLED',
          answerText: null,
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(container.textContent).not.toContain('PURGED_LEAK')
    expect(container.textContent).not.toContain('索引加速查询')
  })

  it('keeps newer turns added during 300408 revalidation', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({
        id: 't-new',
        conversationId: 'c1',
        question: '复核期间的新问题',
        answerText: '新回答[1]',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '复核期间的新问题'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedSubmit).toHaveBeenCalledTimes(1)
    expect(container.textContent).toContain('新回答')
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
      ],
    })
    await flushAsync()
    expect(container.textContent).toContain('新回答')
    expect(query('qa-copy-answer-btn')).toBeTruthy()
  })

  it('blocks send and shortcut during history load, then retries the same conversation and resumes follow-up', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
    }
    routerMock.__route.query = { conversationId: 'c1' }
    const firstLoad = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockReturnValueOnce(firstLoad.promise)
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: 't2', conversationId: 'c1', question: '追问', answerText: '继续回答[1]' }),
    )
    mount()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '追问'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    expect((query('qa-send-btn') as HTMLButtonElement).disabled).toBe(true)
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }),
    )
    await flushAsync()
    expect(mockedSubmit).not.toHaveBeenCalled()
    expect(mockedCreate).not.toHaveBeenCalled()

    firstLoad.reject(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
    await flushAsync()
    expect(query('qa-active-error')).toBeTruthy()
    expect(mockedCreate).not.toHaveBeenCalled()
    const retry = query('qa-active-error-retry') as HTMLButtonElement | null
    expect(retry).toBeTruthy()
    retry!.click()
    await flushAsync()
    expect(mockedFetchConversation).toHaveBeenCalledTimes(2)
    expect(mockedFetchConversation.mock.calls[1]?.[0]).toBe('10')
    expect(mockedFetchConversation.mock.calls[1]?.[1]).toBe('c1')
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    input.value = '追问'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedSubmit).toHaveBeenCalledWith(
      '10',
      'c1',
      '追问',
      expect.stringContaining('qa-turn'),
    )
  })

  it('allows explicitly leaving a failed history load with 新建会话', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
    }
    routerMock.__route.query = { conversationId: 'c1' }
    mockedFetchConversation.mockRejectedValueOnce(
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
    )
    mockedCreate.mockResolvedValueOnce({ conversation, turn: makeTurn() })
    mount()
    await flushAsync()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '新问题'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledWith(
      '10',
      { question: '新问题', scope: { type: 'ALL_COURSE' } },
      expect.stringContaining('qa-create'),
    )
  })

  it('still handles a 403 after an ordinary option network error finished first', async () => {
    const pendingTree = deferred<KnowledgeTree>()
    mockedFetchMaterials.mockRejectedValueOnce(
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
    )
    mockedFetchTree.mockReturnValueOnce(pendingTree.promise)
    mount()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeNull()
    pendingTree.reject(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权访问' }),
    )
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-history-item-c1')).toBeNull()
  })

  it('handles a 403 immediately while another option request is pending and stops paging', async () => {
    const pendingMaterials = deferred<PageResult<MaterialListItem>>()
    mockedFetchMaterials.mockReturnValueOnce(pendingMaterials.promise)
    mockedFetchTree.mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权访问' }),
    )
    mount()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-history-item-c1')).toBeNull()
    pendingMaterials.resolve({
      list: Array.from({ length: 100 }, (_, index) => ({ ...material, id: `m-${index + 1}` })),
      total: 200,
    })
    await flushAsync()
    expect(mockedFetchMaterials).toHaveBeenCalledTimes(1)
    expect(query('qa-forbidden-alert')).toBeTruthy()
  })

  it('ignores a late 403 for the previous course after switching courses', async () => {
    const oldMaterials = deferred<PageResult<MaterialListItem>>()
    mockedFetchMaterials.mockImplementation((course: string) => {
      if (course === '10') return oldMaterials.promise
      return Promise.resolve({ list: [material], total: 1 } as PageResult<MaterialListItem>)
    })
    mockedFetchTree.mockResolvedValue({
      courseId: '10',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 0,
      chapterCount: 0,
      pointCount: 0,
      archivedCount: 0,
      matchedCount: 0,
      nodes: [],
    } as KnowledgeTree)
    mount()
    await flushAsync()
    const routerMock = (await import('vue-router')) as unknown as {
      __setCourse: (id: string) => void
    }
    routerMock.__setCourse('11')
    await flushAsync()
    oldMaterials.reject(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '旧课程无权访问' }),
    )
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(query('qa-history-item-c1')).toBeTruthy()
  })

  it('loads 101 material options across two pages', async () => {
    mockedFetchMaterials.mockImplementation((_course: string, query?: { pageNo?: number }) => {
      if (query?.pageNo === 1) {
        return Promise.resolve({
          list: Array.from({ length: 100 }, (_, index) => ({
            ...material,
            id: `m-${index + 1}`,
          })),
          total: 101,
        } as PageResult<MaterialListItem>)
      }
      return Promise.resolve({
        list: [{ ...material, id: 'm-101', name: '第 101 份资料' }],
        total: 101,
      } as PageResult<MaterialListItem>)
    })
    mount()
    await flushAsync()
    expect(mockedFetchMaterials).toHaveBeenCalledTimes(2)
    expect(mockedFetchMaterials.mock.calls[0]?.[1]).toMatchObject({ pageNo: 1, pageSize: 100 })
    expect(mockedFetchMaterials.mock.calls[1]?.[1]).toMatchObject({ pageNo: 2, pageSize: 100 })
    ;(query('qa-scope-materials') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-material-option-m-101')).toBeTruthy()
  })

  it('skips auxiliary option requests when list permissions are missing even with ask permission', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:ask'],
    })
    mount()
    await flushAsync()
    expect(query('qa-new-btn')).toBeTruthy()
    expect(query('qa-scope-picker')).toBeTruthy()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(mockedFetchMaterials).not.toHaveBeenCalled()
    expect(mockedFetchTree).not.toHaveBeenCalled()
  })

  it('hides stop controls without cancel permission while retaining query actions', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: [
        'course:course:query',
        'course:material:list',
        'course:knowledge:list',
        'course:qa:list',
        'course:qa:query',
        'course:qa:ask',
      ],
    })
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
      turns: [
        makeTurn(),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '进行中',
          executionStatus: 'GENERATING',
          answerText: null,
          citations: [],
        }),
      ],
    })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-stop-btn')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeTruthy()
  })

  it('keeps update and delete controls independent from missing query permission', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:update', 'course:qa:delete'],
    })
    mount()
    await flushAsync()
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-history-open')).toBeNull()
    expect(query('qa-history-rename')).toBeTruthy()
    expect(query('qa-history-delete-c1')).toBeTruthy()
    expect(query('qa-new-btn')).toBeNull()
    expect(mockedFetchConversation).not.toHaveBeenCalled()
  })

  it('clears all loaded QA data when 300408 revalidation itself returns 403', async () => {
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'forbidden',
          code: 403,
          httpStatus: 403,
          businessCode: 403,
          message: '无权访问该课程问答',
        }),
      )
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-history-item-c1')).toBeNull()
    expect(query('qa-citation-drawer')).toBeNull()
  })

  it('drops a stale copy recheck response that returns during 300408 restriction', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    })
    const copyTurnRequest = deferred<QaTurnVO>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
    mockedFetchTurn.mockReturnValueOnce(copyTurnRequest.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-protected-banner')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    copyTurnRequest.resolve(makeTurn())
    await flushAsync()
    expect(writeText).not.toHaveBeenCalled()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-protected-banner')).toBeTruthy()
  })

  it('hides query-dependent history actions and respects missing auxiliary permissions', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      id: '2',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:qa:list'],
    })
    mount()
    await flushAsync()
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-history-open')).toBeNull()
    expect(query('qa-history-rename')).toBeNull()
    expect(query('qa-history-delete-c1')).toBeNull()
    expect(query('qa-new-btn')).toBeNull()
    expect((query('qa-send-btn') as HTMLButtonElement).disabled).toBe(true)
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(mockedFetchMaterials).not.toHaveBeenCalled()
    expect(mockedFetchTree).not.toHaveBeenCalled()
  })

  it('clears loaded history and answer body when citation check returns 403', async () => {
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '无权访问该引用',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    expect(query('qa-history-item-c1')).toBeTruthy()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-history-item-c1')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
    expect(query('qa-citation-drawer')).toBeNull()
  })

  it('masks inherited turns when the second turn only cites the restricted material', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({
            id: 't1',
            question: '第一轮使用资料 A',
            answerText: '第一轮正文[1]',
            citations: [
              {
                id: 'cit-a',
                number: 1,
                masked: false,
                materialName: '资料A',
                displayLocation: '第 1 页',
                versionNo: 1,
              },
            ],
          }),
          makeTurn({
            id: 't2',
            question: '第二轮继承第一轮且只引用资料 B',
            answerText: '第二轮正文[1]',
            citations: [
              {
                id: 'cit-b',
                number: 1,
                masked: false,
                materialName: '资料B',
                displayLocation: '第 2 页',
                versionNo: 1,
              },
            ],
          }),
        ],
      })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.textContent).toContain('第一轮正文')
    expect(container.textContent).toContain('第二轮正文')
    const secondChip = container.querySelector<HTMLButtonElement>(
      '[data-testid="qa-turn-t2"] [data-testid="qa-citation-chip-1"]',
    )
    expect(secondChip).toBeTruthy()
    secondChip!.click()
    await flushAsync()
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(2)
    expect(query('qa-answer-body')).toBeNull()
    expect(container.textContent).not.toContain('第一轮正文')
    expect(container.textContent).not.toContain('第二轮正文')
    expect(container.textContent).not.toContain('资料A')
    expect(container.textContent).not.toContain('资料B')
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          id: 't1',
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
      ],
    })
    await flushAsync()
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(2)
  })

  it('ignores a late old-course conversation response and 403 after switching courses', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { params: { courseId: string }; query: Record<string, unknown> }
      __setCourse: (id: string) => void
    }
    routerMock.__route.query = { conversationId: 'c1' }
    const oldRequest = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    const newRequest = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockReturnValueOnce(oldRequest.promise)
      .mockReturnValueOnce(newRequest.promise)
    mount()
    await flushAsync()
    expect(mockedFetchConversation.mock.calls[0]?.[0]).toBe('10')
    routerMock.__setCourse('11')
    await flushAsync()
    expect(mockedFetchConversation.mock.calls[1]?.[0]).toBe('11')
    expect(mockedFetchConversation.mock.calls[1]?.[1]).toBe('c1')
    newRequest.resolve({
      conversation: { ...conversation, id: 'c1' },
      turns: [
        makeTurn({
          id: 't-new',
          courseId: '11',
          conversationId: 'c1',
          answerText: '新课程正文[1]',
        }),
      ],
    })
    await flushAsync()
    expect(container.textContent).toContain('新课程正文')
    oldRequest.resolve({
      conversation,
      turns: [
        makeTurn({
          id: 't-old',
          courseId: '10',
          conversationId: 'c1',
          answerText: '旧课程正文[1]',
        }),
      ],
    })
    await flushAsync()
    expect(container.textContent).toContain('新课程正文')
    expect(container.textContent).not.toContain('旧课程正文')

    // 旧课程迟到 403 不得让新课程进入失权状态。
    const oldSecond = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation.mockReturnValueOnce(oldSecond.promise).mockResolvedValueOnce({
      conversation,
      turns: [makeTurn({ id: 't-newest', answerText: '新课程保持[1]' })],
    })
    routerMock.__setCourse('10')
    await flushAsync()
    routerMock.__setCourse('11')
    await flushAsync()
    oldSecond.reject(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '旧课程无权访问',
      }),
    )
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeNull()
  })

  it.each(['success', 'failed', 'forbidden'] as const)(
    'ignores old stop %s after reopening the same conversation with a new active turn',
    async (outcome) => {
      vi.useFakeTimers()
      const nextConversation = { ...conversation, id: 'c2', title: '第二个会话' }
      mockedList.mockResolvedValue({ list: [conversation, nextConversation], total: 2 })
      const running = makeTurn({
        executionStatus: 'GENERATING',
        businessResult: null,
        answerText: null,
        citations: [],
      })
      mockedFetchConversation
        .mockResolvedValueOnce({ conversation, turns: [running] })
        .mockResolvedValueOnce({ conversation: nextConversation, turns: [] })
        .mockResolvedValueOnce({
          conversation,
          turns: [makeTurn({ executionStatus: 'CANCELLED' }), { ...running, id: 't2' }],
        })
      const pending = deferred<QaTurnVO>()
      mockedCancel.mockReturnValueOnce(pending.promise)
      mount()
      await flushAsync()
      const open = async (id: string) => {
        const item = query(`qa-history-item-${id}`)
        ;(item?.querySelector('[data-testid="qa-history-open"]') as HTMLButtonElement).click()
        await flushAsync()
      }
      await open('c1')
      ;(query('qa-stop-btn') as HTMLButtonElement).click()
      await flushAsync()
      expect(mockedCancel).toHaveBeenCalledWith('10', 'c1', 't1')
      await open('c2')
      await open('c1')

      if (outcome === 'success') pending.resolve(makeTurn({ executionStatus: 'CANCELLED' }))
      else if (outcome === 'failed')
        pending.reject(new ApiError({ kind: 'network', code: null, message: '旧停止请求失败' }))
      else pending.reject(new ApiError({ kind: 'forbidden', code: 403, message: '旧停止请求失权' }))
      await flushAsync()

      expect(query('qa-forbidden-alert')).toBeNull()
      expect(container.textContent).not.toContain('旧停止请求失败')
      mockedFetchTurn.mockResolvedValueOnce(makeTurn({ id: 't2' }))
      await vi.advanceTimersByTimeAsync(1500)
      await flushAsync()
      expect(mockedFetchTurn).toHaveBeenCalledTimes(1)
      expect(mockedFetchTurn.mock.calls[0]?.slice(0, 3)).toEqual(['10', 'c1', 't2'])
    },
  )

  it('uses a count for a protected Web material scope even when stale option names are cached', async () => {
    const scoped: QaConversationSummary = {
      ...conversation,
      scopeType: 'MATERIALS',
      materialIds: ['m1'],
    }
    mockedList.mockResolvedValueOnce({ list: [scoped], total: 1 })
    mockedFetchConversation.mockResolvedValueOnce({
      conversation: scoped,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [],
        }),
      ],
    })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-history-item-c1')?.textContent).toContain('1 份')
    expect(query('qa-history-item-c1')?.textContent).not.toContain(material.name)
    expect(container.textContent).not.toContain(material.name)
  })

  it('polls active turns with backoff, recovers from transient errors and stops at terminal state', async () => {
    vi.useFakeTimers()
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
      turns: [
        makeTurn({
          executionStatus: 'PENDING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetchTurn).not.toHaveBeenCalled()
    mockedFetchTurn.mockRejectedValueOnce(
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
    )
    await vi.advanceTimersByTimeAsync(1500)
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1499)
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledTimes(1)
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({ executionStatus: 'COMPLETED', answerText: '完成[1]' }),
    )
    await vi.advanceTimersByTimeAsync(1)
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledTimes(2)
    expect(query('qa-answer-body')?.textContent).toContain('完成')
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledTimes(2)
  })

  it('clears local QA content and drawer on auth switch, but keeps state on normal token renewal', async () => {
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
      turns: [
        makeTurn(),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '正在停止',
          executionStatus: 'GENERATING',
          answerText: null,
          citations: [],
        }),
      ],
    })
    const citationDetail = {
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
    }
    const pendingCitation = deferred<typeof citationDetail>()
    mockedCitation.mockReturnValueOnce(pendingCitation.promise)
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeTruthy()
    const auth = useAuthStore()
    auth.setSession('token-renewed', { ...auth.user! })
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeTruthy()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')

    auth.setSession('token-b', {
      ...auth.user!,
      id: '3',
      username: 'T10002',
    })
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeNull()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
    pendingCitation.resolve(citationDetail)
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeNull()
    expect(container.textContent).not.toContain('第一章 课件')
  })

  it('allows list-only history browsing without query/ask and emits no unauthorized requests', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:qa:list'] })
    mount()
    await flushAsync()
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-history-open')).toBeNull()
    expect(query('qa-history-rename')).toBeNull()
    expect(query('qa-history-delete-c1')).toBeNull()
    expect(query('qa-new-btn')).toBeNull()
    expect((query('qa-send-btn') as HTMLButtonElement).disabled).toBe(true)
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(mockedFetchMaterials).not.toHaveBeenCalled()
    expect(mockedFetchTree).not.toHaveBeenCalled()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '不应提交'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }),
    )
    await flushAsync()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
  })

  it('allows list+update/delete without query to rename and delete through real actions', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:update', 'course:qa:delete'],
    })
    vi.spyOn(window, 'prompt').mockReturnValue('新标题')
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    mockedRename.mockResolvedValueOnce({ ...conversation, title: '新标题' })
    mockedDelete.mockResolvedValueOnce(undefined)
    mockedList
      .mockResolvedValueOnce({
        list: [conversation],
        total: 1,
      } as PageResult<QaConversationSummary>)
      .mockResolvedValueOnce({
        list: [{ ...conversation, title: '新标题' }],
        total: 1,
      } as PageResult<QaConversationSummary>)
      .mockResolvedValueOnce({ list: [], total: 0 } as PageResult<QaConversationSummary>)
    mount()
    await flushAsync()
    ;(query('qa-history-rename') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedRename).toHaveBeenCalledWith('10', 'c1', '新标题')
    expect(container.textContent).toContain('新标题')
    ;(query('qa-history-delete-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedDelete).toHaveBeenCalledWith('10', 'c1')
    expect(query('qa-history-item-c1')).toBeNull()
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(mockedFetchMaterials).not.toHaveBeenCalled()
    expect(mockedFetchTree).not.toHaveBeenCalled()
    expect(query('qa-forbidden-alert')).toBeNull()
  })

  it('allows ask without query to create and follow up without polling or detail requests', async () => {
    vi.useFakeTimers()
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:ask'],
    })
    mockedCreate.mockResolvedValueOnce({
      conversation,
      turn: makeTurn({
        id: 't1',
        executionStatus: 'PENDING',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    })
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: 't2', question: '继续追问', answerText: '追问完成[1]' }),
    )
    mockedFetchTurn.mockResolvedValue(
      makeTurn({
        id: 't1',
        executionStatus: 'PENDING',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    )
    mount()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '首问'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(query('qa-turn-t1')).toBeTruthy()
    expect(mockedFetchTurn).not.toHaveBeenCalled()
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(query('qa-forbidden-alert')).toBeNull()
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedFetchTurn).not.toHaveBeenCalled()
    expect(query('qa-forbidden-alert')).toBeNull()

    input.value = '继续追问'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedSubmit).toHaveBeenCalledWith(
      '10',
      'c1',
      '继续追问',
      expect.stringContaining('qa-turn'),
    )
    expect(mockedFetchTurn).not.toHaveBeenCalled()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(container.textContent).toContain('追问完成')
  })

  it('allows query-without-ask read/copy without send or unauthorized option requests', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:query'],
    })
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    expect((query('qa-send-btn') as HTMLButtonElement).disabled).toBe(true)
    expect(query('qa-retry-btn')).toBeNull()
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    mockedFetchTurn.mockResolvedValueOnce(makeTurn({ answerText: '复核后的只读回答[1]' }))
    ;(query('qa-copy-with-sources-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedFetchTurn).toHaveBeenCalledExactlyOnceWith('10', 'c1', 't1')
    expect(writeText).toHaveBeenCalledExactlyOnceWith(
      expect.stringContaining('复核后的只读回答[1]'),
    )
    expect(writeText).toHaveBeenCalledWith(expect.stringContaining('第一章 课件'))
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
    expect(mockedFetchMaterials).not.toHaveBeenCalled()
    expect(mockedFetchTree).not.toHaveBeenCalled()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '不应提交'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }),
    )
    await flushAsync()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
  })

  it('clears visible protected content on same-account permission loss and still fails closed on real 403', async () => {
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('索引加速查询')
    const auth = useAuthStore()
    auth.setSession('token-renewed', {
      ...auth.user!,
      permissions: ['course:qa:list'],
    })
    await flushAsync()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
    expect(query('qa-new-btn')).toBeNull()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(container.textContent).not.toContain('索引加速查询')

    app?.unmount()
    app = null
    container.innerHTML = ''
    auth.setSession('token-ask', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:ask'],
    })
    mockedCreate.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        message: '实际提问被拒绝',
      }),
    )
    mount()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '真实 403'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-history-item-c1')).toBeNull()
    expect(query('qa-turn-list')).toBeNull()
  })

  it('masks all turns and revalidates when copy recheck returns protectedContent=true, then restores only confirmed content', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    })
    const pendingCitation = deferred<QaCitationDetail>()
    const revalidation = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({
            id: 't1',
            conversationId: 'c1',
            question: '使用资料 A',
            answerText: 'A-ACTIVE-OLD[1]',
            citations: [
              {
                id: 'cit-a',
                number: 1,
                masked: false,
                materialName: '资料A',
                displayLocation: '第 1 页',
                versionNo: 1,
              },
            ],
          }),
          makeTurn({
            id: 't2',
            conversationId: 'c1',
            question: '间接依赖 A',
            answerText: 'B-ACTIVE-OLD[1]',
            citations: [
              {
                id: 'cit-b',
                number: 1,
                masked: false,
                materialName: '资料B',
                displayLocation: '第 2 页',
                versionNo: 1,
              },
            ],
          }),
          makeTurn({
            id: 't3',
            conversationId: 'c1',
            question: '独立轮次 C',
            answerText: 'C-OLD[1]',
            citations: [
              {
                id: 'cit-c',
                number: 1,
                masked: false,
                materialName: '资料C',
                displayLocation: '第 3 页',
                versionNo: 1,
              },
            ],
          }),
        ],
      })
      .mockReturnValueOnce(revalidation.promise)
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '部分依据受限',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    )
    mockedCitation.mockReturnValueOnce(pendingCitation.promise)
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    const firstChip = container.querySelector<HTMLButtonElement>(
      '[data-testid="qa-turn-t1"] [data-testid="qa-citation-chip-1"]',
    )
    firstChip!.click()
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeTruthy()
    const copyButton = container.querySelector<HTMLButtonElement>(
      '[data-testid="qa-turn-t1"] [data-testid="qa-copy-answer-btn"]',
    )
    copyButton!.click()
    await flushAsync()
    expect(mockedFetchConversation).toHaveBeenCalledTimes(2)
    // 会话重新校验仍 pending 时，A/B/C 的旧正文、资料名与引用均不可见。
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(3)
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
    expect(query('qa-citation-drawer')).toBeNull()
    expect(container.textContent).not.toContain('ACTIVE-OLD')
    expect(container.textContent).not.toContain('C-OLD')
    expect(container.textContent).not.toContain('资料A')
    expect(container.textContent).not.toContain('资料B')
    expect(container.textContent).not.toContain('资料C')
    expect(writeText).not.toHaveBeenCalled()
    pendingCitation.resolve({
      id: 'cit-a',
      number: 1,
      materialId: 'm1',
      materialName: '资料A',
      versionId: 'v1',
      versionNo: 1,
      displayLocation: '第 1 页',
      snippet: '旧资料原文',
      currentVersion: true,
      oldVersion: false,
      expand: null,
      previous: null,
      next: null,
    })
    await flushAsync()
    expect(query('qa-citation-drawer')).toBeNull()
    expect(container.textContent).not.toContain('旧资料原文')
    expect(container.textContent).not.toContain('资料A')

    revalidation.resolve({
      conversation,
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
    await flushAsync()
    expect(query('qa-answer-body')?.textContent).toContain('C-CONFIRMED')
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(2)
    expect(container.textContent).not.toContain('C-OLD')
    expect(writeText).not.toHaveBeenCalled()
  })

  it('keeps all turns hidden when protected copy revalidation fails with a network error', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    })
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({ id: 't1', answerText: 'A-OLD[1]' }),
          makeTurn({ id: 't2', answerText: 'B-OLD[1]' }),
        ],
      })
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络异常' }))
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(2)
    expect(query('qa-answer-body')).toBeNull()
    expect(container.textContent).not.toContain('A-OLD')
    expect(container.textContent).not.toContain('B-OLD')
    expect(writeText).not.toHaveBeenCalled()
  })

  it('keeps all turns hidden when protected copy revalidation returns 403', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    })
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [makeTurn({ id: 't1', answerText: 'A-OLD[1]' })],
      })
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'forbidden',
          code: 403,
          httpStatus: 403,
          businessCode: 403,
          message: '无权访问',
        }),
      )
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        answerText: null,
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-turn-list')).toBeNull()
    expect(container.textContent).not.toContain('A-OLD')
    expect(writeText).not.toHaveBeenCalled()
  })

  it('does not roll back a stopped turn when an older GENERATING snapshot returns last and does not restart polling', async () => {
    vi.useFakeTimers()
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    const activeTurn = makeTurn({
      id: 't2',
      conversationId: 'c1',
      question: '第二轮',
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn(), activeTurn] })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mockedCancel.mockResolvedValueOnce(
      makeTurn({
        id: 't2',
        conversationId: 'c1',
        question: '第二轮',
        executionStatus: 'CANCELLED',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-stop-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('已停止')
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '第二轮',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: 'STALE_ACTIVE_SECRET',
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('已停止')
    expect(container.textContent).not.toContain('STALE_ACTIVE_SECRET')
    expect(query('qa-turn-progress')).toBeNull()
    expect(query('qa-stop-btn')).toBeNull()
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedFetchTurn).not.toHaveBeenCalled()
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
    const copy = deferred<QaTurnVO>()
    const stop = deferred<QaTurnVO>()
    const recheck = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [original, generating] })
      .mockReturnValueOnce(recheck.promise)
    mockedFetchTurn.mockReturnValueOnce(copy.promise)
    mockedCancel.mockReturnValueOnce(stop.promise)
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    mount()
    await flushAsync()
    query('qa-history-open')!.click()
    await flushAsync()
    query('qa-copy-with-sources-btn')!.click()
    query('qa-stop-btn')!.click()
    const finishStop = async () => {
      stop.resolve({ ...generating, executionStatus: 'CANCELLED' })
      await flushAsync()
    }
    if (order === 'stop first') await finishStop()
    const protectedTurn = makeTurn({ protectedContent: true, answerText: null, citations: [] })
    if (result === 'forbidden') {
      copy.reject(new ApiError({ kind: 'forbidden', code: 403, message: '课程已失权' }))
    } else {
      copy.resolve(
        result === 'protected' ? protectedTurn : makeTurn({ answerText: '旧复核结果[1]' }),
      )
    }
    await flushAsync()
    if (result === 'forbidden') {
      expect(container.textContent).toContain('课程已失权')
      expect(container.textContent).not.toContain('索引加速查询')
      expect(container.textContent).not.toContain('第一章 课件')
      expect(query('qa-history-open')).toBeNull()
    } else if (result === 'protected') {
      expect(mockedFetchConversation).toHaveBeenCalledTimes(2)
      expect(container.textContent).not.toContain('索引加速查询')
      expect(container.textContent).not.toContain('第一章 课件')
      expect(query('qa-copy-with-sources-btn')).toBeNull()
    } else {
      expect(container.textContent).toContain('索引加速查询')
      expect(container.textContent).not.toContain('旧复核结果')
    }
    if (order === 'copy first') await finishStop()
    if (result === 'protected') {
      recheck.resolve({ conversation, turns: [protectedTurn, generating] })
      await flushAsync()
    }
    if (result !== 'forbidden') expect(query('qa-turn-t2')?.textContent).toContain('已停止')
    else expect(query('qa-turn-t2')).toBeNull()
    expect(writeText).not.toHaveBeenCalled()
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
    const poll = deferred<QaTurnVO>()
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn(), generating] })
    mockedFetchTurn.mockReturnValueOnce(poll.promise)
    mockedCancel.mockResolvedValueOnce({ ...generating, executionStatus: 'CANCELLED' })
    mount()
    await flushAsync()
    query('qa-history-open')!.click()
    await flushAsync()
    await vi.advanceTimersByTimeAsync(1500)
    expect(mockedFetchTurn).toHaveBeenCalledExactlyOnceWith('10', 'c1', 't2')
    query('qa-stop-btn')!.click()
    await flushAsync()
    poll.reject(new ApiError({ kind: 'forbidden', code: 403, message: '轮询发现已失权' }))
    await flushAsync()
    expect(query('qa-forbidden-alert')?.textContent).toContain('轮询发现已失权')
    expect(container.textContent).not.toContain('第一章 课件')
  })

  it('keeps the stopped final state when revalidation resolves before the stop response', async () => {
    vi.useFakeTimers()
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    const stopResponse = deferred<QaTurnVO>()
    const activeTurn = makeTurn({
      id: 't2',
      conversationId: 'c1',
      question: '第二轮',
      executionStatus: 'GENERATING',
      businessResult: null,
      answerText: null,
      citations: [],
    })
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn(), activeTurn] })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mockedCancel.mockReturnValueOnce(stopResponse.promise)
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-stop-btn') as HTMLButtonElement).click()
    await flushAsync()
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '第二轮',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('正在处理')
    stopResponse.resolve(
      makeTurn({
        id: 't2',
        conversationId: 'c1',
        question: '第二轮',
        executionStatus: 'CANCELLED',
        businessResult: null,
        answerText: null,
        citations: [],
      }),
    )
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('已停止')
    expect(query('qa-turn-progress')).toBeNull()
    await vi.advanceTimersByTimeAsync(20000)
    await flushAsync()
    expect(mockedFetchTurn).not.toHaveBeenCalled()
  })

  it('restores server-allowed completed content after revalidation returns an active unprotected turn', async () => {
    vi.useFakeTimers()
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({ id: 't1' }),
          makeTurn({
            id: 't2',
            conversationId: 'c1',
            question: '第二轮',
            executionStatus: 'GENERATING',
            businessResult: null,
            answerText: null,
            citations: [],
          }),
        ],
      })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'RESTRICTED',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '第二轮',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).not.toContain(
      '受保护',
    )
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({
        id: 't2',
        conversationId: 'c1',
        question: '第二轮',
        executionStatus: 'COMPLETED',
        answerText: '恢复允许[1]',
      }),
    )
    await vi.advanceTimersByTimeAsync(1500)
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('恢复允许')
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).not.toContain(
      '受保护',
    )
  })

  it('hides protected content on ask-only protected create without calling query-only conversation detail', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:qa:list', 'course:qa:ask'],
    })
    mockedCreate.mockResolvedValueOnce({
      conversation,
      turn: makeTurn({
        id: 't1',
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        answerText: 'OLD_PROTECTED',
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    })
    mount()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '仅提问权限问题'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(mockedFetchConversation).not.toHaveBeenCalled()
    expect(query('qa-forbidden-alert')).toBeNull()
    expect(query('qa-protected-banner')).toBeTruthy()
    expect(container.textContent).not.toContain('OLD_PROTECTED')
  })

  it('uses the server PURGED message when revalidation newly confirms permanent purge', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn({ answerText: 'OLD[1]' })] })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          protectedContent: true,
          protectionReason: 'PURGED',
          protectionMessage: '部分依据已永久删除',
          answerText: null,
          citations: [{ number: 1, masked: true, versionNo: 1 }],
        }),
      ],
    })
    await flushAsync()
    const banner = query('qa-protected-banner')
    expect(banner?.textContent).toContain('部分依据已永久删除')
    expect(banner?.textContent).not.toContain('部分依据当前不可访问，已隐藏回答内容')
  })

  it('keeps COMPLETED and FAILED terminal turns while merging a stale active revalidation snapshot', async () => {
    const revalidate = deferred<{ conversation: QaConversationSummary; turns: QaTurnVO[] }>()
    mockedFetchConversation
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({ id: 't1', question: '已完成轮次', answerText: 'COMPLETED_OLD[1]' }),
          makeTurn({
            id: 't2',
            conversationId: 'c1',
            question: '失败轮次',
            executionStatus: 'FAILED',
            businessResult: null,
            answerText: null,
            citations: [],
          }),
        ],
      })
      .mockReturnValueOnce(revalidate.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    revalidate.resolve({
      conversation,
      turns: [
        makeTurn({
          id: 't1',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
        makeTurn({
          id: 't2',
          conversationId: 'c1',
          question: '失败轮次',
          executionStatus: 'GENERATING',
          businessResult: null,
          answerText: null,
          citations: [],
        }),
      ],
    })
    await flushAsync()
    expect(container.querySelector('[data-testid="qa-turn-t1"]')?.textContent).toContain('已完成')
    expect(container.querySelector('[data-testid="qa-turn-t2"]')?.textContent).toContain('执行失败')
    expect(query('qa-turn-progress')).toBeNull()
    expect(container.textContent).not.toContain('COMPLETED_OLD')
    expect(container.querySelectorAll('[data-testid="qa-protected-banner"]')).toHaveLength(2)
  })

  it.each([
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
    ['missing turn id', { id: '' }],
  ] as const)('rejects history detail turn with %s fail-closed', async (_label, override) => {
    const badTurn = makeTurn({
      answerText: 'EXTERNAL_HISTORY',
      ...override,
    } as Partial<QaTurnVO>)
    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [badTurn] })
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.textContent).not.toContain('EXTERNAL_HISTORY')
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-turn-list')).toBeNull()
    expect(query('qa-active-error')?.textContent).toContain('不一致')
  })

  it.each([
    ['wrong turn id', { id: 't-other' }],
    ['missing turn id', { id: '' }],
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
  ] as const)('rejects poll response with %s without polluting state', async (_label, override) => {
    vi.useFakeTimers()
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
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
    mockedFetchTurn.mockResolvedValueOnce(
      makeTurn({ answerText: 'EXTERNAL_POLL', ...override } as Partial<QaTurnVO>),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    await vi.advanceTimersByTimeAsync(1500)
    await flushAsync()
    expect(container.textContent).not.toContain('EXTERNAL_POLL')
    expect(query('qa-answer-body')).toBeNull()
    expect(container.querySelector('[data-testid="qa-turn-t1"]')?.textContent).toContain('排队中')
    expect(query('qa-turn-t-other')).toBeNull()
    expect(query('qa-active-error')?.textContent).toContain('不一致')
  })

  it.each([
    ['wrong turn id', { id: 't-other' }],
    ['missing turn id', { id: '' }],
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
  ] as const)(
    'rejects cancel response with %s without polluting state',
    async (_label, override) => {
      mockedFetchConversation.mockResolvedValueOnce({
        conversation,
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
      mockedCancel.mockResolvedValueOnce(
        makeTurn({
          executionStatus: 'CANCELLED',
          answerText: 'EXTERNAL_STOP',
          ...override,
        } as Partial<QaTurnVO>),
      )
      mount()
      await flushAsync()
      ;(query('qa-history-open') as HTMLButtonElement).click()
      await flushAsync()
      ;(query('qa-stop-btn') as HTMLButtonElement).click()
      await flushAsync()
      expect(container.textContent).not.toContain('EXTERNAL_STOP')
      expect(container.querySelector('[data-testid="qa-turn-t1"]')?.textContent).toContain(
        '正在处理',
      )
      expect(query('qa-turn-t-other')).toBeNull()
      expect(query('qa-action-error')?.textContent).toContain('不一致')
    },
  )

  it.each([
    ['wrong turn id', { id: 't-other' }],
    ['missing turn id', { id: '' }],
    ['wrong courseId', { courseId: '99' }],
    ['missing courseId', { courseId: undefined }],
    ['wrong conversationId', { conversationId: 'c9' }],
    ['missing conversationId', { conversationId: undefined }],
  ] as const)(
    'does not copy external answer when copy response has %s',
    async (_label, override) => {
      const writeText = vi.fn().mockResolvedValue(undefined)
      Object.defineProperty(navigator, 'clipboard', {
        value: { writeText },
        configurable: true,
      })
      mockedFetchConversation.mockResolvedValueOnce({
        conversation,
        turns: [makeTurn({ answerText: '当前回答[1]' })],
      })
      mockedFetchTurn.mockResolvedValueOnce(
        makeTurn({ answerText: 'EXTERNAL_COPY', ...override } as Partial<QaTurnVO>),
      )
      mount()
      await flushAsync()
      ;(query('qa-history-open') as HTMLButtonElement).click()
      await flushAsync()
      ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
      await flushAsync()
      expect(writeText).not.toHaveBeenCalled()
      expect(container.textContent).not.toContain('EXTERNAL_COPY')
      expect(query('qa-answer-body')?.textContent).toContain('当前回答')
      expect(query('qa-action-error')?.textContent).toContain('不一致')
    },
  )

  it('rejects malformed create, follow-up and rename responses fail-closed', async () => {
    mockedCreate.mockResolvedValueOnce({
      conversation,
      turn: makeTurn({ courseId: undefined } as Partial<QaTurnVO>),
    })
    mount()
    await flushAsync()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '坏创建响应'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCreate).toHaveBeenCalledTimes(1)
    expect(query('qa-turn-t1')).toBeNull()
    expect(query('qa-action-error')?.textContent).toContain('不一致')
    expect(mockedFetchTurn).not.toHaveBeenCalled()

    mockedFetchConversation.mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    mockedSubmit.mockResolvedValueOnce(
      makeTurn({ id: 't2', conversationId: 'c9', answerText: 'EXTERNAL_FOLLOWUP' }),
    )
    input.value = '坏追问响应'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-send-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.textContent).not.toContain('EXTERNAL_FOLLOWUP')
    expect(query('qa-turn-t2')).toBeNull()
    expect(query('qa-action-error')?.textContent).toContain('不一致')

    vi.spyOn(window, 'prompt').mockReturnValue('新标题')
    mockedRename.mockResolvedValueOnce({ ...conversation, id: 'c-other', title: '错误会话' })
    ;(query('qa-history-rename') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-history-item-c-other')).toBeNull()
    expect(container.textContent).not.toContain('错误会话')
    expect(query('qa-action-error')?.textContent).toContain('不一致')
  })

  it('rejects revalidation detail with missing ownership fields and shows no external content', async () => {
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn({ answerText: 'CURRENT_OLD[1]' })] })
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({
            id: 't1',
            courseId: undefined,
            answerText: 'EXTERNAL_REVALIDATION',
          } as Partial<QaTurnVO>),
        ],
      })
    mockedCitation.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.textContent).not.toContain('EXTERNAL_REVALIDATION')
    expect(container.textContent).not.toContain('CURRENT_OLD')
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-protected-banner')).toBeTruthy()
    expect(query('qa-active-error')?.textContent).toContain('不一致')
  })

  it('clears a mounted diagnostic child panel on same-course identity switch and ignores stale responses', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: [...auth.user!.permissions!, 'course:rag:test'],
    })
    const stale = deferred<QaRetrievalTestResult>()
    mockedRunDiagnostic.mockReturnValueOnce(stale.promise)
    mount()
    await flushAsync()
    const input = query('qa-diag-question-input') as HTMLTextAreaElement
    input.value = 'A-only-question'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-diag-run-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedRunDiagnostic).toHaveBeenCalledWith('10', {
      question: 'A-only-question',
      scope: { type: 'ALL_COURSE' },
    })

    auth.setSession('token-renewed', { ...auth.user! })
    await flushAsync()
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('A-only-question')

    auth.setSession('token-b', {
      ...auth.user!,
      id: '3',
      username: 'T10002',
      displayName: '教师B',
      realName: '教师B',
    })
    await flushAsync()
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('')
    expect(query('qa-diag-result')).toBeNull()
    expect(container.textContent).not.toContain('A-only-question')

    mockedRunDiagnostic.mockResolvedValueOnce(makeDiagnosticResult('B-question', 'B-only-result'))
    const bInput = query('qa-diag-question-input') as HTMLTextAreaElement
    bInput.value = 'B-question'
    bInput.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-diag-run-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.textContent).toContain('B-only-result')

    stale.resolve(makeDiagnosticResult('A-only-question', 'A-only-result'))
    await flushAsync()
    expect(container.textContent).toContain('B-only-result')
    expect(container.textContent).not.toContain('A-only-result')
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('B-question')
  })

  it('loads all material option pages beyond 50 pages and deduplicates repeated ids', async () => {
    mockedFetchMaterials.mockImplementation((_course: string, query?: { pageNo?: number }) => {
      const pageNo = query?.pageNo ?? 1
      if (pageNo === 2) {
        return Promise.resolve({
          list: [
            { ...material, id: 'm-100' },
            ...Array.from({ length: 99 }, (_, index) => ({
              ...material,
              id: `m-${100 + index + 1}`,
            })),
          ],
          total: 5100,
        } as PageResult<MaterialListItem>)
      }
      return Promise.resolve({
        list: Array.from({ length: 100 }, (_, index) => ({
          ...material,
          id: `m-${(pageNo - 1) * 100 + index + 1}`,
          name: `资料 ${(pageNo - 1) * 100 + index + 1}`,
        })),
        total: 5100,
      } as PageResult<MaterialListItem>)
    })
    mount()
    await flushRounds(140)
    expect(mockedFetchMaterials).toHaveBeenCalledTimes(51)
    expect(mockedFetchMaterials.mock.calls.map((call) => call[1]?.pageNo)).toEqual(
      Array.from({ length: 51 }, (_, index) => index + 1),
    )
    expect(mockedFetchMaterials.mock.calls.every((call) => call[1]?.pageSize === 100)).toBe(true)
    ;(query('qa-scope-materials') as HTMLButtonElement).click()
    await flushAsync()
    const options = container.querySelectorAll('[data-testid^="qa-material-option-"]')
    expect(options).toHaveLength(5099)
    expect(query('qa-material-option-m-5100')).toBeTruthy()
    expect(query('qa-material-option-m-100')).toBeTruthy()
  })

  it('guards feedback PUT/DELETE against late responses, conversation switch, and 300501 on withdraw', async () => {
    const auth = useAuthStore()
    auth.user = {
      ...auth.user!,
      permissions: [...(auth.user?.permissions ?? []), 'course:qa:feedback'],
    }
    const c2 = { ...conversation, id: 'c2', title: '第二个会话' }
    const turnA = makeTurn({
      id: 't1',
      conversationId: 'c1',
      answerText: '会话A答案[1]',
      feedback: null,
    })
    const turnB = makeTurn({
      id: 't1',
      conversationId: 'c2',
      answerText: '会话B答案[1]',
      feedback: null,
    })
    mockedList.mockResolvedValue({ list: [conversation, c2], total: 2 })
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [turnA] })
      .mockResolvedValueOnce({
        conversation,
        turns: [
          {
            ...turnA,
            protectedContent: true,
            protectionReason: 'RESTRICTED',
            answerText: null,
            feedback: null,
          },
        ],
      })
    const latePut = deferred<{
      rating: 'HELPFUL'
      reasonCode: null
      comment: null
      updatedAt: string
      version: number
    }>()
    mockedSubmitFeedback.mockReturnValueOnce(latePut.promise)
    mockedCitation.mockRejectedValueOnce(
      new ApiError({ kind: 'business', code: 300408, businessCode: 300408, message: '受保护' }),
    )
    mount()
    await flushAsync()
    ;(query('qa-history-open') as HTMLButtonElement).click()
    await flushAsync()

    // 1. PUT in flight -> turn gets protected -> late PUT resolves and must NOT write back feedback
    ;(query('qa-feedback-helpful-t1') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-feedback-submit-t1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedSubmitFeedback).toHaveBeenCalledTimes(1)
    ;(query('qa-citation-chip-1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-protected-banner')).not.toBeNull()
    latePut.resolve({
      rating: 'HELPFUL',
      reasonCode: null,
      comment: null,
      updatedAt: '2026-12-29T00:00:00Z',
      version: 1,
    })
    await flushAsync()
    expect(query('qa-feedback-badge-t1')).toBeNull()
    expect(query('qa-protected-banner')).not.toBeNull()

    // 2. Withdraw returns 300501 -> immediately masks turn & revalidates
    const turnWithFb = makeTurn({
      id: 't2',
      conversationId: 'c1',
      answerText: '待撤回答案[1]',
      feedback: {
        rating: 'HELPFUL',
        reasonCode: null,
        comment: null,
        updatedAt: '2026-12-29T00:00:00Z',
        version: 1,
      },
    })
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [turnWithFb] })
      .mockResolvedValueOnce({
        conversation,
        turns: [
          {
            ...turnWithFb,
            protectedContent: true,
            protectionReason: 'RESTRICTED',
            answerText: null,
            feedback: null,
          },
        ],
      })
    ;(
      query('qa-history-item-c1')?.querySelector(
        '[data-testid="qa-history-open"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    mockedWithdrawFeedback.mockRejectedValueOnce(
      new ApiError({ kind: 'business', code: 300501, businessCode: 300501, message: '受限' }),
    )
    ;(query('qa-feedback-withdraw-t2') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-protected-banner')).not.toBeNull()
    expect(query('qa-feedback-badge-t2')).toBeNull()

    // 3. Submit in conv A -> switch to conv B -> A returns 300501 -> conv B MUST stay unmasked
    const staleA = deferred<{
      rating: 'HELPFUL'
      reasonCode: null
      comment: null
      updatedAt: string
      version: number
    }>()
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [turnA] })
      .mockResolvedValueOnce({ conversation: c2, turns: [turnB] })
    ;(
      query('qa-history-item-c1')?.querySelector(
        '[data-testid="qa-history-open"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    mockedSubmitFeedback.mockReturnValueOnce(staleA.promise)
    ;(query('qa-feedback-helpful-t1') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-feedback-submit-t1') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      query('qa-history-item-c2')?.querySelector(
        '[data-testid="qa-history-open"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    staleA.reject(
      new ApiError({ kind: 'business', code: 300501, businessCode: 300501, message: '旧会话受限' }),
    )
    await flushAsync()
    expect(query('qa-protected-banner')).toBeNull()
    expect(container.textContent).toContain('会话B答案')

    // 4. Late copy revalidation started before withdraw completes must NOT restore withdrawn feedback
    const fbBeforeWithdraw = {
      rating: 'HELPFUL' as const,
      reasonCode: null,
      comment: null,
      updatedAt: '2026-12-29T00:00:00Z',
      version: 1,
    }
    const turnWithCopyFb = makeTurn({
      id: 't3',
      conversationId: 'c1',
      answerText: '待复制再撤回[1]',
      feedback: fbBeforeWithdraw,
    })
    const staleCopyTurn = deferred<QaTurnVO>()
    mockedFetchConversation.mockResolvedValueOnce({
      conversation,
      turns: [turnWithCopyFb],
    })
    mockedFetchTurn.mockReturnValueOnce(staleCopyTurn.promise)
    mockedWithdrawFeedback.mockResolvedValueOnce(undefined)
    ;(
      query('qa-history-item-c1')?.querySelector(
        '[data-testid="qa-history-open"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(query('qa-feedback-badge-t3')).not.toBeNull()
    ;(query('qa-copy-answer-btn') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-feedback-withdraw-t3') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-feedback-badge-t3')).toBeNull()
    staleCopyTurn.resolve(turnWithCopyFb)
    await flushAsync()
    expect(query('qa-feedback-badge-t3')).toBeNull()
  })
})

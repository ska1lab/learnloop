import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMaterialsApi } from '@/api/materials'
import {
  cancelQaTurnApi,
  createQaConversationApi,
  fetchQaCitationApi,
  fetchQaConversationApi,
  fetchQaTurnApi,
  listQaConversationsApi,
  submitQaTurnApi,
} from '@/api/qa'
import { useAuthStore } from '@/stores/auth'
import type { KnowledgeTree } from '@/types/courseKnowledge'
import type { PageResult } from '@/types/api'
import type { MaterialListItem } from '@/types/material'
import type { QaConversationSummary, QaTurnVO } from '@/types/qa'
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
}))

const mockedList = vi.mocked(listQaConversationsApi)
const mockedCreate = vi.mocked(createQaConversationApi)
const mockedFetchConversation = vi.mocked(fetchQaConversationApi)
const mockedFetchTurn = vi.mocked(fetchQaTurnApi)
const mockedSubmit = vi.mocked(submitQaTurnApi)
const mockedCitation = vi.mocked(fetchQaCitationApi)
const mockedCancel = vi.mocked(cancelQaTurnApi)
const mockedFetchMaterials = vi.mocked(fetchMaterialsApi)
const mockedFetchTree = vi.mocked(fetchKnowledgeTreeApi)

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

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

describe('CourseQaView', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(async () => {
    vi.clearAllMocks()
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

  it('keeps the same Idempotency-Key when retrying a failed turn twice', async () => {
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
    ;(query('qa-retry-btn') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-retry-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedSubmit).toHaveBeenCalledTimes(2)
    expect(mockedSubmit.mock.calls[0]?.[3]).toBe(mockedSubmit.mock.calls[1]?.[3])
    expect(mockedSubmit.mock.calls[0]?.[3]).toMatch(/^qa-turn-/)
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

  it('loads all material option pages without a 50-page cap', async () => {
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
})

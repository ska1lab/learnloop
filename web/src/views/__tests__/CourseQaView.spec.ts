import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMaterialsApi } from '@/api/materials'
import {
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
const mockedFetchMaterials = vi.mocked(fetchMaterialsApi)
const mockedFetchTree = vi.mocked(fetchKnowledgeTreeApi)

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

  it('revalidates conversation on citation 300408, hides restricted answer and fails closed when recheck fails', async () => {
    mockedFetchConversation
      .mockResolvedValueOnce({ conversation, turns: [makeTurn()] })
      .mockResolvedValueOnce({
        conversation,
        turns: [
          makeTurn({
            protectedContent: true,
            protectionReason: 'RESTRICTED',
            protectionMessage: '部分依据当前不可访问',
            answerText: null,
            citations: [{ number: 1, masked: true, versionNo: 1 }],
          }),
        ],
      })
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
    expect(query('qa-protected-banner')?.textContent).toContain('部分依据当前不可访问')
    expect(query('qa-answer-body')).toBeNull()
    expect(query('qa-copy-answer-btn')).toBeNull()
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

  it('keeps history guard when conversation restore fails and never creates a new conversation', async () => {
    const routerMock = (await import('vue-router')) as unknown as {
      __route: { query: Record<string, unknown> }
    }
    routerMock.__route.query = { conversationId: 'c1' }
    mockedFetchConversation.mockRejectedValueOnce(
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
    )
    mount()
    await flushAsync()
    expect(query('qa-turn-empty')).toBeTruthy()
    const input = query('qa-question-input') as HTMLTextAreaElement
    input.value = '追问'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(mockedSubmit).not.toHaveBeenCalled()
  })

  it('enters forbidden state when concurrent option requests include a 403', async () => {
    mockedFetchMaterials.mockRejectedValueOnce(
      new ApiError({ kind: 'network', code: null, message: '网络异常' }),
    )
    mockedFetchTree.mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权访问' }),
    )
    mount()
    await flushAsync()
    expect(query('qa-forbidden-alert')).toBeTruthy()
  })
})

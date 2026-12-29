import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { runQaRetrievalTestApi } from '@/api/qa'
import QaRetrievalDiagnosticPanel from '@/components/qa/QaRetrievalDiagnosticPanel.vue'
import { useAuthStore } from '@/stores/auth'
import type { QaRetrievalTestResult } from '@/types/qa'
import { ApiError } from '@/utils/request'

vi.mock('@/api/qa', () => ({
  runQaRetrievalTestApi: vi.fn(),
}))

const mockedRun = vi.mocked(runQaRetrievalTestApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeResult(
  question: string,
  content: string,
  materialName = '诊断资料',
): QaRetrievalTestResult {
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
        materialName,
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

async function flush() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

describe('QaRetrievalDiagnosticPanel context guards', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.resetAllMocks()
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    setActivePinia(createPinia())
    useAuthStore().setSession('token', {
      id: '2',
      username: 'T10001',
      displayName: '教师A',
      realName: '教师A',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:rag:test', 'course:material:list', 'course:knowledge:list'],
    })
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('preserves results on added permissions and honors a current forbidden response', async () => {
    const onForbidden = vi.fn()
    mountPanel(onForbidden)
    mockedRun.mockResolvedValueOnce(makeResult('首次检索', '受限结果'))
    await askDiagnostic('首次检索')
    expect(container.textContent).toContain('受限结果')

    const pending = deferred<QaRetrievalTestResult>()
    mockedRun.mockReturnValueOnce(pending.promise)
    await askDiagnostic('再次检索')
    const auth = useAuthStore()
    auth.setSession('renewed-token', {
      ...auth.user!,
      permissions: [...(auth.user?.permissions ?? []), 'course:qa:query'],
    })
    await flush()
    expect(container.textContent).toContain('受限结果')
    pending.reject(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '课程访问已撤销' }),
    )
    await flush()
    expect(container.textContent).not.toContain('受限结果')
    expect(onForbidden).toHaveBeenCalledOnce()
    expect(onForbidden).toHaveBeenCalledWith('课程访问已撤销')
  })

  function mountPanel(onForbidden = vi.fn()) {
    app = createApp(QaRetrievalDiagnosticPanel, {
      courseId: '10',
      materials: [],
      knowledgePoints: [],
      onForbidden,
    })
    app.mount(container)
  }

  async function askDiagnostic(value: string) {
    const input = query('qa-diag-question-input') as HTMLTextAreaElement
    input.value = value
    input.dispatchEvent(new Event('input'))
    await flush()
    ;(query('qa-diag-run-btn') as HTMLButtonElement).click()
    await flush()
  }

  it('clears question/result and ignores stale success when identity changes on the same course', async () => {
    const stale = deferred<QaRetrievalTestResult>()
    mockedRun.mockReturnValueOnce(stale.promise)
    mountPanel()
    await askDiagnostic('A-only-question')
    expect(mockedRun).toHaveBeenCalledWith('10', {
      question: 'A-only-question',
      scope: { type: 'ALL_COURSE' },
    })
    const auth = useAuthStore()
    auth.setSession('token-b', {
      ...auth.user!,
      id: '3',
      username: 'T10002',
      displayName: '教师B',
      realName: '教师B',
    })
    await flush()
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('')
    expect(query('qa-diag-result')).toBeNull()
    expect(container.textContent).not.toContain('A-only-result')

    mockedRun.mockResolvedValueOnce(makeResult('B-question', 'B-only-result', 'B-only-material'))
    await askDiagnostic('B-question')
    expect(container.textContent).toContain('B-only-result')
    expect(container.textContent).toContain('B-only-material')

    stale.resolve(makeResult('A-only-question', 'A-only-result', 'A-only-material'))
    await flush()
    expect(container.textContent).toContain('B-only-result')
    expect(container.textContent).not.toContain('A-only-result')
    expect(container.textContent).not.toContain('A-only-material')
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('B-question')
  })

  it('ignores stale failure and 403 from the previous identity without polluting the new account', async () => {
    const staleFailure = deferred<QaRetrievalTestResult>()
    const onForbidden = vi.fn()
    mockedRun.mockReturnValueOnce(staleFailure.promise)
    mountPanel(onForbidden)
    await askDiagnostic('A-failure-question')
    const auth = useAuthStore()
    auth.setSession('token-b', { ...auth.user!, id: '3', username: 'T10002' })
    await flush()
    staleFailure.reject(new Error('旧身份网络失败'))
    await flush()
    expect(query('qa-diag-error')).toBeNull()
    expect(query('qa-diag-result')).toBeNull()
    expect(onForbidden).not.toHaveBeenCalled()
    mockedRun.mockResolvedValueOnce(makeResult('B-failure-question', 'B-failure-result'))
    await askDiagnostic('B-failure-question')
    expect(container.textContent).toContain('B-failure-result')

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    setActivePinia(createPinia())
    useAuthStore().setSession('token', {
      id: '2',
      username: 'T10001',
      displayName: '教师A',
      realName: '教师A',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:rag:test'],
    })
    const staleForbidden = deferred<QaRetrievalTestResult>()
    const onForbiddenSecond = vi.fn()
    mockedRun.mockReturnValueOnce(staleForbidden.promise)
    mountPanel(onForbiddenSecond)
    await askDiagnostic('A-forbidden-question')
    useAuthStore().setSession('token-b', {
      ...useAuthStore().user!,
      id: '3',
      username: 'T10002',
    })
    await flush()
    staleForbidden.reject(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '旧身份无权访问' }),
    )
    await flush()
    expect(query('qa-diag-error')).toBeNull()
    expect(query('qa-diag-result')).toBeNull()
    expect(onForbiddenSecond).not.toHaveBeenCalled()
    mockedRun.mockResolvedValueOnce(makeResult('B-forbidden-question', 'B-forbidden-result'))
    await askDiagnostic('B-forbidden-question')
    expect(container.textContent).toContain('B-forbidden-result')
  })

  it('clears on same-account permission loss while keeping diagnostic permission, but keeps state on token renewal', async () => {
    mockedRun.mockResolvedValueOnce(makeResult('SAME-question', 'SAME-result', 'SAME-material'))
    mountPanel()
    await askDiagnostic('SAME-question')
    expect(container.textContent).toContain('SAME-result')

    const auth = useAuthStore()
    auth.setSession('token-renewed', { ...auth.user! })
    await flush()
    expect(container.textContent).toContain('SAME-result')
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('SAME-question')

    auth.setSession('token-renewed-2', {
      ...auth.user!,
      permissions: ['course:rag:test', 'course:knowledge:list'],
    })
    await flush()
    expect(query('qa-diag-result')).toBeNull()
    expect(container.textContent).not.toContain('SAME-result')
    expect(container.textContent).not.toContain('SAME-material')
    expect((query('qa-diag-question-input') as HTMLTextAreaElement).value).toBe('')
  })
})

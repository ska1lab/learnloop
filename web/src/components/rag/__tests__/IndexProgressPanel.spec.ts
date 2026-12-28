import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  cancelRagIndexJobApi,
  excludeRagIndexTargetApi,
  fetchRagIndexOverviewApi,
  rebuildRagIndexApi,
  retryRagIndexJobApi,
} from '@/api/ragIndex'
import IndexProgressPanel from '@/components/rag/IndexProgressPanel.vue'
import type { RagIndexOverview, RagIndexVersionProgress } from '@/types/ragIndex'
import { ApiError } from '@/utils/request'

vi.mock('@/api/ragIndex', () => ({
  fetchRagIndexOverviewApi: vi.fn(),
  fetchRagIndexPreviewApi: vi.fn(),
  rebuildRagIndexApi: vi.fn(),
  retryRagIndexJobApi: vi.fn(),
  cancelRagIndexJobApi: vi.fn(),
  excludeRagIndexTargetApi: vi.fn(),
  restoreRagIndexVersionApi: vi.fn(),
}))

const mockedFetchOverview = vi.mocked(fetchRagIndexOverviewApi)
const mockedRebuild = vi.mocked(rebuildRagIndexApi)
const mockedRetry = vi.mocked(retryRagIndexJobApi)
const mockedCancel = vi.mocked(cancelRagIndexJobApi)
const mockedExclude = vi.mocked(excludeRagIndexTargetApi)

function version(overrides: Partial<RagIndexVersionProgress> = {}): RagIndexVersionProgress {
  return {
    materialId: '3',
    materialName: '数据结构讲义',
    visibility: 'ALL_COURSE',
    versionId: '7',
    versionNo: 1,
    versionState: 'CURRENT',
    indexStatus: 'READY',
    hiddenContentStatus: 'HIDDEN_DETECTED',
    hiddenConfirmed: true,
    jobId: '55',
    jobKind: 'INITIAL_INDEX',
    jobStatus: 'SUCCEEDED',
    stage: 'PUBLISH',
    totalChunks: 4,
    completedChunks: 4,
    retryCount: 0,
    maxRetries: 2,
    failureCode: null,
    failureReason: null,
    activeJob: false,
    // 活动任务标记仅在有活动任务时由测试单独覆盖。
    nextAttemptAt: null,
    jobCreatedAt: '2026-12-28T08:00:00Z',
    jobStartedAt: '2026-12-28T08:00:01Z',
    jobUpdatedAt: '2026-12-28T08:00:10Z',
    jobFinishedAt: '2026-12-28T08:00:10Z',
    ...overrides,
  }
}

function overview(overrides: Partial<RagIndexOverview> = {}): RagIndexOverview {
  return {
    state: 'READY',
    requiredSpaceId: null,
    requiredAt: null,
    resumedAt: null,
    targetCounts: { total: 0, pending: 0, ready: 0, failed: 0, excluded: 0 },
    targets: [],
    versions: [],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

describe('IndexProgressPanel', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.useFakeTimers()
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  function mount(courseId = '10') {
    app = createApp(IndexProgressPanel, { courseId })
    app.mount(container)
  }

  it('renders paused banner, target counts, progress and escaped failure text', async () => {
    mockedFetchOverview.mockResolvedValue(
      overview({
        state: 'REBUILD_REQUIRED',
        requiredSpaceId: '9',
        requiredAt: '2026-12-28T09:00:00Z',
        targetCounts: { total: 2, pending: 1, ready: 0, failed: 1, excluded: 0 },
        targets: [
          {
            id: '71',
            materialId: '3',
            versionId: '7',
            state: 'FAILED',
            failureCode: 'CORRUPTED',
            failureReason: '文档损坏或无法解析',
            excludedAt: null,
            createTime: '2026-12-28T09:00:00Z',
            updateTime: '2026-12-28T09:01:00Z',
          },
        ],
        versions: [
          version({
            materialName: '<img src=x onerror="alert(1)">讲义',
            indexStatus: 'PENDING',
            jobStatus: 'FAILED',
            completedChunks: 1,
            totalChunks: 3,
            failureCode: 'CORRUPTED',
            failureReason: '文档损坏或无法解析',
          }),
        ],
      }),
    )

    mount()
    await flushAsync()

    expect(query('rag-index-paused-banner')?.textContent).toContain('课程问答已暂停')
    const counts = query('rag-index-target-counts')?.textContent ?? ''
    expect(counts).toContain('重建目标 2 项')
    expect(counts).toContain('待重建 1')
    expect(counts).toContain('失败 1')
    expect(query('rag-target-failure-71')?.textContent).toContain('文档损坏或无法解析')
    expect(query('rag-version-failure-7')?.textContent).toContain('文档损坏或无法解析')
    const versionRow = query('rag-version-3-7')?.textContent ?? ''
    expect(versionRow).toContain('失败')
    expect(versionRow).toContain('进度 1/3')
    expect(versionRow).toContain('文档损坏或无法解析')
    expect(versionRow).toContain('已确认')

    // 明文渲染：注入的标签必须作为文本出现，而不是生成 img 元素。
    expect(document.body.querySelector('img')).toBeNull()
    expect(versionRow).toContain('<img src=x onerror="alert(1)">讲义')
  })

  it('polls only while an active job exists and stops when jobs finish or on unmount', async () => {
    const active = overview({
      versions: [
        version({
          indexStatus: 'PENDING',
          jobStatus: 'RUNNING',
          stage: 'EMBEDDING',
          completedChunks: 2,
          totalChunks: 4,
          activeJob: true,
        }),
      ],
    })
    mockedFetchOverview.mockResolvedValueOnce(active).mockResolvedValueOnce(active)

    mount()
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(1)

    await vi.advanceTimersByTimeAsync(3000)
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(2)
    expect(query('rag-version-job-status')?.textContent).toContain('执行中')

    // 任务进入终态后不再轮询。
    mockedFetchOverview.mockResolvedValue(
      overview({
        versions: [version({ jobStatus: 'SUCCEEDED', activeJob: false, indexStatus: 'READY' })],
      }),
    )
    await vi.advanceTimersByTimeAsync(3000)
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(3)

    await vi.advanceTimersByTimeAsync(9000)
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(3)

    // 手动刷新进入活动状态后，卸载页面也会停止轮询。
    mockedFetchOverview.mockResolvedValue(active)
    query('rag-index-refresh-btn')?.click()
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(4)

    app?.unmount()
    app = null
    await vi.advanceTimersByTimeAsync(9000)
    expect(mockedFetchOverview).toHaveBeenCalledTimes(4)
  })

  it('requires confirmation and calls rebuild/retry/cancel/exclude APIs with idempotency key', async () => {
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true)
    const activeCandidate = overview({
      versions: [
        version({
          materialId: '4',
          versionId: '8',
          versionNo: 2,
          versionState: 'CANDIDATE',
          indexStatus: 'PENDING',
          jobId: '66',
          jobKind: 'REPLACE_INDEX',
          jobStatus: 'PENDING',
          activeJob: true,
        }),
        version({
          materialId: '5',
          versionId: '9',
          materialName: '旧作业',
          jobId: '67',
          jobStatus: 'FAILED',
          activeJob: false,
          failureCode: 'TIMEOUT',
          failureReason: '向量模型调用超时，将按策略重试',
        }),
      ],
      targets: [
        {
          id: '72',
          materialId: '6',
          versionId: '10',
          state: 'FAILED',
          failureCode: 'DIMENSION_MISMATCH',
          failureReason: '向量维度与模型配置不一致，请检查向量模型配置',
          excludedAt: null,
          createTime: '2026-12-28T09:00:00Z',
          updateTime: '2026-12-28T09:01:00Z',
        },
      ],
    })
    mockedFetchOverview.mockResolvedValue(activeCandidate)
    mockedRebuild.mockResolvedValue({
      scope: 'COURSE',
      state: 'READY',
      jobIds: ['101'],
    })
    mockedRetry.mockResolvedValue({ jobId: '102', status: 'PENDING', versionId: '9' })
    mockedCancel.mockResolvedValue({ jobId: '66', status: 'CANCELLED', versionId: '8' })
    mockedExclude.mockResolvedValue({
      targetId: '72',
      targetState: 'EXCLUDED',
      courseState: 'READY',
    })

    mount()
    await flushAsync()

    query('rag-rebuild-course-btn')?.click()
    await flushAsync()
    expect(mockedRebuild).toHaveBeenCalledWith(
      '10',
      { scope: 'COURSE' },
      expect.stringMatching(/.+/),
    )
    expect(confirmSpy).toHaveBeenCalled()

    query('rag-retry-job-btn-67')?.click()
    await flushAsync()
    expect(mockedRetry).toHaveBeenCalledWith('10', '67')

    query('rag-cancel-job-btn-66')?.click()
    await flushAsync()
    expect(mockedCancel).toHaveBeenCalledWith('10', '66')

    query('rag-exclude-target-btn-72')?.click()
    await flushAsync()
    expect(mockedExclude).toHaveBeenCalledWith('10', '72')
    expect(confirmSpy).toHaveBeenCalledTimes(4)
  })

  it('offers retry for a candidate job cancelled by vector space switch', async () => {
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true)
    mockedFetchOverview.mockResolvedValue(
      overview({
        versions: [
          version({
            materialId: '4',
            versionId: '8',
            versionNo: 2,
            versionState: 'CANDIDATE',
            indexStatus: 'PENDING',
            jobId: '68',
            jobKind: 'REPLACE_INDEX',
            jobStatus: 'CANCELLED',
            activeJob: false,
            failureCode: 'VECTOR_SPACE_SWITCHED',
            failureReason: '向量空间已切换，原索引任务已取消',
          }),
          version({
            materialId: '5',
            versionId: '9',
            versionState: 'CANDIDATE',
            jobId: '69',
            jobKind: 'REPLACE_INDEX',
            jobStatus: 'CANCELLED',
            activeJob: false,
            failureCode: 'TEACHER_CANCELLED',
            failureReason: null,
          }),
        ],
      }),
    )
    mockedRetry.mockResolvedValue({ jobId: '103', status: 'PENDING', versionId: '8' })

    mount()
    await flushAsync()

    expect(query('rag-retry-job-btn-68')).not.toBeNull()
    expect(query('rag-retry-job-btn-69')).toBeNull()
    query('rag-retry-job-btn-68')?.click()
    await flushAsync()
    expect(mockedRetry).toHaveBeenCalledWith('10', '68')
    expect(confirmSpy).toHaveBeenCalledTimes(1)
  })

  it('does not call APIs when confirmation is cancelled and surfaces action errors', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false)
    mockedFetchOverview.mockResolvedValue(
      overview({
        versions: [
          version({
            materialId: '4',
            versionId: '8',
            materialName: '候选版本',
            versionState: 'CANDIDATE',
            jobId: '66',
            jobStatus: 'RUNNING',
            activeJob: true,
          }),
        ],
      }),
    )
    mount()
    await flushAsync()

    query('rag-rebuild-course-btn')?.click()
    query('rag-cancel-job-btn-66')?.click()
    await flushAsync()
    expect(mockedRebuild).not.toHaveBeenCalled()
    expect(mockedCancel).not.toHaveBeenCalled()

    vi.spyOn(window, 'confirm').mockReturnValue(true)
    mockedRebuild.mockRejectedValue(
      new ApiError({ kind: 'business', code: 300205, message: '当前索引任务状态不允许执行该操作' }),
    )
    query('rag-rebuild-course-btn')?.click()
    await flushAsync()
    expect(query('rag-index-action-error')?.textContent).toContain(
      '当前索引任务状态不允许执行该操作',
    )
  })

  it('clears overview and stops polling on 403 or refresh error', async () => {
    const active = overview({
      versions: [version({ jobStatus: 'RUNNING', activeJob: true })],
    })
    mockedFetchOverview
      .mockResolvedValueOnce(active)
      .mockRejectedValueOnce(new ApiError({ kind: 'forbidden', code: 403, message: '无权查看' }))

    mount()
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(1)
    expect(query('rag-version-3-7')).not.toBeNull()

    await vi.advanceTimersByTimeAsync(3000)
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(2)
    expect(query('rag-version-3-7')).toBeNull()

    await vi.advanceTimersByTimeAsync(9000)
    await flushAsync()
    expect(mockedFetchOverview).toHaveBeenCalledTimes(2)
  })

  it('ignores stale action completion and error after switching courseId', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const { ref, defineComponent, h } = await import('vue')
    const courseId = ref('10')
    let rejectRebuild!: (err: unknown) => void
    mockedFetchOverview.mockResolvedValue(
      overview({ versions: [version({ materialName: '课程资料' })] }),
    )
    mockedRebuild.mockReturnValueOnce(
      new Promise((_resolve, reject) => {
        rejectRebuild = reject
      }),
    )

    app = createApp(
      defineComponent({
        setup() {
          return () => h(IndexProgressPanel, { courseId: courseId.value })
        },
      }),
    )
    app.mount(container)
    await flushAsync()

    query('rag-rebuild-course-btn')?.click()
    await flushAsync()
    expect(mockedRebuild).toHaveBeenCalledTimes(1)

    courseId.value = '20'
    await flushAsync()
    rejectRebuild(new Error('旧课程重建失败'))
    await flushAsync()

    expect(query('rag-index-action-error')).toBeNull()
    expect(query('rag-rebuild-course-btn')?.hasAttribute('disabled')).toBe(false)
  })
})

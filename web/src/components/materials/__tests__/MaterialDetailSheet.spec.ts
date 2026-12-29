import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import {
  confirmHiddenContentApi,
  fetchMaterialDetailApi,
  fetchMaterialOriginalApi,
  fetchMaterialOriginalBlobApi,
} from '@/api/materials'
import { triggerBlobDownload } from '@/utils/materialFiles'
import { ApiError } from '@/utils/request'
import type { MaterialDetail, MaterialVersion } from '@/types/material'
import MaterialDetailSheet from '@/components/materials/MaterialDetailSheet.vue'

vi.mock('@/api/materials', () => ({
  confirmHiddenContentApi: vi.fn(),
  fetchMaterialDetailApi: vi.fn(),
  fetchMaterialOriginalBlobApi: vi.fn(),
  fetchMaterialOriginalApi: vi.fn(),
  materialOriginalUrl: vi.fn(() => '/original'),
}))

vi.mock('@/utils/materialFiles', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/utils/materialFiles')>()
  return { ...actual, triggerBlobDownload: vi.fn() }
})

vi.mock('@/components/rag/IndexPreviewPanel.vue', () => ({
  default: { name: 'IndexPreviewPanelStub', render: () => null },
}))

function makeVersion(overrides: Partial<MaterialVersion> = {}): MaterialVersion {
  return {
    id: 'v1',
    versionNo: 1,
    originalFileName: '第一章课件.pptx',
    fileFormat: 'PPTX',
    sizeBytes: 2048,
    state: 'CURRENT',
    indexStatus: 'READY',
    hiddenContentStatus: 'HIDDEN_DETECTED',
    hiddenConfirmed: false,
    hiddenConfirmedAt: null,
    failureCode: null,
    failureReason: null,
    createTime: '2026-12-28T01:00:00Z',
    ...overrides,
  }
}

function makeDetail(overrides: Partial<MaterialDetail> = {}): MaterialDetail {
  return {
    id: 'm1',
    name: '第一章课件',
    description: '课程说明',
    category: 'COURSEWARE',
    visibility: 'TEACHER_ONLY',
    version: 3,
    deleted: false,
    deletedAt: null,
    purgedAt: null,
    createTime: null,
    updateTime: null,
    currentVersionId: 'v1',
    versions: [makeVersion()],
    knowledgePoints: [{ id: 'kp-1', name: '线性方程组', status: 'ACTIVE' }],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 5; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function byTestId<T extends HTMLElement = HTMLElement>(id: string): T {
  const el = document.body.querySelector<T>(`[data-testid="${id}"]`)
  if (!el) throw new Error(`Missing testid ${id}`)
  return el
}

function maybeTestId(id: string) {
  return document.body.querySelector(`[data-testid="${id}"]`)
}

describe('MaterialDetailSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockReset()
    vi.mocked(fetchMaterialOriginalApi).mockReset()
    vi.mocked(fetchMaterialOriginalBlobApi).mockReset()
    vi.mocked(confirmHiddenContentApi).mockReset()
    vi.mocked(triggerBlobDownload).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountSheet(
    props: {
      materialId?: string | null
      canUpdate?: boolean
      canDownload?: boolean
      readOnlyCourse?: boolean
    } = {},
  ) {
    const onChanged = vi.fn()
    const onForbidden = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(MaterialDetailSheet, {
      open: true,
      courseId: '42',
      materialId: props.materialId === undefined ? 'm1' : props.materialId,
      canUpdate: props.canUpdate ?? true,
      canDownload: props.canDownload ?? true,
      readOnlyCourse: props.readOnlyCourse ?? false,
      onChanged,
      onForbidden,
      'onUpdate:open': onUpdateOpen,
    })
    app.mount(container!)
    return { onChanged, onForbidden, onUpdateOpen }
  }

  it('renders detail, knowledge points and versions then confirms hidden content inline after 300901 refresh', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    const confirmed = makeDetail({
      versions: [makeVersion({ hiddenConfirmed: true, hiddenConfirmedAt: '2026-12-28T02:00:00Z' })],
    })
    vi.mocked(confirmHiddenContentApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '冲突',
        }),
      )
      .mockResolvedValueOnce(confirmed)
    const { onChanged } = mountSheet()
    await flushAsync()

    expect(fetchMaterialDetailApi).toHaveBeenCalledWith('42', 'm1', expect.any(AbortSignal))
    expect(byTestId('material-detail-name').textContent).toContain('第一章课件')
    expect(byTestId('material-detail-knowledge-points').textContent).toContain('线性方程组')
    expect(byTestId('material-detail-hidden-badge').textContent).toContain('检测到隐藏内容')
    expect(byTestId('material-version-item-1').textContent).toContain('PPTX')
    expect(maybeTestId('material-detail-retry-hidden')).toBeNull()

    byTestId<HTMLButtonElement>('material-confirm-hidden-btn').click()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-confirm-hidden-submit').click()
    await flushAsync()
    expect(confirmHiddenContentApi).toHaveBeenCalledWith('42', 'm1', 'v1')
    expect(byTestId('material-detail-action-error').textContent).toContain('300901')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(fetchMaterialDetailApi).toHaveBeenCalledTimes(2)

    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(confirmed)
    byTestId<HTMLButtonElement>('material-confirm-hidden-btn').click()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-confirm-hidden-submit').click()
    await flushAsync()
    expect(byTestId('material-detail-notice').textContent).toContain('已确认隐藏内容')
    expect(byTestId('material-detail-hidden-badge').textContent).toContain('教师已确认')
    expect(maybeTestId('material-confirm-hidden-btn')).toBeNull()
  })

  it('withholds hidden-content confirm for read-only archived course or indeterminate detection', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    mountSheet({ readOnlyCourse: true })
    await flushAsync()
    expect(maybeTestId('material-confirm-hidden-btn')).toBeNull()
    expect(document.body.textContent).toContain('课程已归档，仅可查看')

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(
      makeDetail({
        versions: [makeVersion({ hiddenContentStatus: 'INDETERMINATE' })],
      }),
    )
    mountSheet()
    await flushAsync()
    expect(byTestId('material-hidden-indeterminate-hint').textContent).toContain('检测不可靠')
    expect(maybeTestId('material-confirm-hidden-btn')).toBeNull()
  })

  it('downloads original blob with server file name and emits forbidden on 403', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    const blob = new Blob(['pptx'], { type: 'application/octet-stream' })
    vi.mocked(fetchMaterialOriginalBlobApi).mockResolvedValue({
      blob,
      fileName: '服务器文件名.pptx',
    })
    const { onChanged, onForbidden } = mountSheet()
    await flushAsync()

    byTestId<HTMLButtonElement>('material-detail-download-btn').click()
    await flushAsync()
    expect(fetchMaterialOriginalBlobApi).toHaveBeenCalledWith(
      '42',
      'm1',
      'v1',
      '第一章课件.pptx',
      expect.any(AbortSignal),
    )
    expect(triggerBlobDownload).toHaveBeenCalledWith(blob, '服务器文件名.pptx')
    expect(byTestId('material-detail-notice').textContent).toContain('原件已开始下载')
    expect(onChanged).not.toHaveBeenCalled()

    vi.mocked(fetchMaterialOriginalBlobApi).mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '禁下载' }),
    )
    byTestId<HTMLButtonElement>('material-detail-download-btn').click()
    await flushAsync()
    expect(byTestId('material-detail-action-error').textContent).toContain('禁下载')
    expect(triggerBlobDownload).toHaveBeenCalledTimes(1)
    expect(onChanged).not.toHaveBeenCalled()
    expect(onForbidden).toHaveBeenCalledWith('禁下载')
  })

  it('disables download without permission and propagates 403 detail invalidation', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValueOnce(makeDetail())
    mountSheet({ canDownload: false })
    await flushAsync()
    expect(byTestId<HTMLButtonElement>('material-detail-download-btn').disabled).toBe(true)

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权查看' }),
    )
    const { onForbidden, onUpdateOpen } = mountSheet()
    await flushAsync()
    expect(onForbidden).toHaveBeenCalledWith('无权查看')
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
  })

  it('clears restricted detail and closes when preview panel receives 403', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(
      makeDetail({
        versions: [
          makeVersion({
            fileFormat: 'TXT',
            originalFileName: '讲义.txt',
          }),
        ],
      }),
    )
    vi.mocked(fetchMaterialOriginalApi).mockRejectedValue(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '原件禁止预览' }),
    )
    const { onForbidden, onUpdateOpen } = mountSheet()
    await flushAsync()
    expect(onForbidden).toHaveBeenCalledWith('原件禁止预览')
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
    expect(maybeTestId('material-detail-name')).toBeNull()
    expect(maybeTestId('material-preview-panel')).toBeNull()
  })

  it('aborts an in-flight download on unmount without triggering a file save', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    let resolveDownload!: (value: { blob: Blob; fileName: string }) => void
    const pending = new Promise<{ blob: Blob; fileName: string }>((resolve) => {
      resolveDownload = resolve
    })
    const signals: Array<AbortSignal | undefined> = []
    vi.mocked(fetchMaterialOriginalBlobApi).mockImplementation((_c, _m, _v, _f, signal) => {
      signals.push(signal)
      return pending
    })
    mountSheet()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-detail-download-btn').click()
    await flushAsync()
    expect(signals[0]?.aborted).toBe(false)

    app?.unmount()
    app = null
    expect(signals[0]?.aborted).toBe(true)
    resolveDownload({ blob: new Blob(['late']), fileName: 'late.pptx' })
    await flushAsync()
    expect(triggerBlobDownload).not.toHaveBeenCalled()
  })

  it('aborts detail loading and suppresses late confirm-hidden results after unmount', async () => {
    const detailSignals: Array<AbortSignal | undefined> = []
    let resolveDetail!: (value: MaterialDetail) => void
    const detailPending = new Promise<MaterialDetail>((resolve) => {
      resolveDetail = resolve
    })
    vi.mocked(fetchMaterialDetailApi).mockImplementationOnce((_courseId, _materialId, signal) => {
      detailSignals.push(signal)
      return detailPending
    })
    mountSheet()
    await flushAsync()
    expect(detailSignals[0]?.aborted).toBe(false)
    app?.unmount()
    app = null
    expect(detailSignals[0]?.aborted).toBe(true)
    resolveDetail(makeDetail())
    await flushAsync()

    container?.remove()
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockResolvedValueOnce(makeDetail())
    let resolveConfirm!: (value: MaterialDetail) => void
    const confirmPending = new Promise<MaterialDetail>((resolve) => {
      resolveConfirm = resolve
    })
    vi.mocked(confirmHiddenContentApi).mockReturnValueOnce(confirmPending)
    const { onChanged, onForbidden } = mountSheet()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-confirm-hidden-btn').click()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-confirm-hidden-submit').click()
    await flushAsync()
    expect(confirmHiddenContentApi).toHaveBeenCalledTimes(1)

    ;(app as App | null)?.unmount()
    app = null
    resolveConfirm(makeDetail({ versions: [makeVersion({ hiddenConfirmed: true })] }))
    await flushAsync()
    expect(onChanged).not.toHaveBeenCalled()
    expect(onForbidden).not.toHaveBeenCalled()
  })

  it('ignores late confirm-hidden response after switching materialId in the same course', async () => {
    const materialId = ref<string | null>('m1')
    vi.mocked(fetchMaterialDetailApi).mockImplementation(async (_courseId, id) =>
      makeDetail({ id, name: id === 'm1' ? '旧资料' : '新资料' }),
    )
    let resolveConfirm!: (value: MaterialDetail) => void
    vi.mocked(confirmHiddenContentApi).mockReturnValueOnce(
      new Promise<MaterialDetail>((resolve) => {
        resolveConfirm = resolve
      }),
    )
    const onChanged = vi.fn()
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialDetailSheet, {
              open: true,
              courseId: '42',
              materialId: materialId.value,
              readOnlyCourse: false,
              canUpdate: true,
              canDownload: true,
              onChanged,
              onForbidden: vi.fn(),
              'onUpdate:open': vi.fn(),
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()

    byTestId<HTMLButtonElement>('material-confirm-hidden-btn').click()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-confirm-hidden-submit').click()
    await flushAsync()

    materialId.value = 'm2'
    await flushAsync()
    resolveConfirm(
      makeDetail({ id: 'm1', name: '旧资料', versions: [makeVersion({ hiddenConfirmed: true })] }),
    )
    await flushAsync()

    expect(byTestId('material-detail-name').textContent).toContain('新资料')
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('allows confirming hidden content on a restored CANDIDATE PPTX version while blocking INDETERMINATE', async () => {
    const current = makeVersion({
      id: 'v1',
      versionNo: 1,
      state: 'CURRENT',
      hiddenContentStatus: 'CLEAR',
      hiddenConfirmed: false,
    })
    const candidate = makeVersion({
      id: 'v2',
      versionNo: 2,
      state: 'CANDIDATE',
      indexStatus: 'PENDING',
      hiddenContentStatus: 'HIDDEN_DETECTED',
      hiddenConfirmed: false,
    })
    const confirmedCandidate = {
      ...candidate,
      hiddenConfirmed: true,
      hiddenConfirmedAt: '2026-12-29T03:00:00Z',
    }
    vi.mocked(fetchMaterialDetailApi).mockResolvedValueOnce(
      makeDetail({ currentVersionId: 'v1', versions: [candidate, current] }),
    )
    vi.mocked(confirmHiddenContentApi).mockResolvedValueOnce(
      makeDetail({ currentVersionId: 'v1', versions: [confirmedCandidate, current] }),
    )
    const { onChanged } = mountSheet()
    await flushAsync()

    expect(byTestId('material-candidate-hidden-detected-v2').textContent).toContain(
      '未继承历史版本确认',
    )
    byTestId<HTMLButtonElement>('material-candidate-confirm-hidden-btn-v2').click()
    await flushAsync()
    byTestId<HTMLButtonElement>('material-candidate-confirm-hidden-submit-v2').click()
    await flushAsync()

    expect(confirmHiddenContentApi).toHaveBeenCalledWith('42', 'm1', 'v2')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(maybeTestId('material-candidate-hidden-detected-v2')).toBeNull()

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockResolvedValueOnce(
      makeDetail({
        currentVersionId: 'v1',
        versions: [
          makeVersion({
            id: 'v3',
            versionNo: 3,
            state: 'CANDIDATE',
            hiddenContentStatus: 'INDETERMINATE',
          }),
          current,
        ],
      }),
    )
    mountSheet()
    await flushAsync()
    expect(byTestId('material-candidate-hidden-indeterminate-v3').textContent).toContain(
      '不能确认放行',
    )
    expect(maybeTestId('material-candidate-confirm-hidden-btn-v3')).toBeNull()
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMaterialsApi, fetchMaterialQuotaApi, replaceMaterialApi } from '@/api/materials'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseDetail } from '@/types/course'
import type { MaterialListItem, MaterialQuota } from '@/types/material'
import { ApiError } from '@/utils/request'
import CourseMaterialsView from '@/views/courses/CourseMaterialsView.vue'

const routeState = vi.hoisted(() => ({
  route: null as { params: { courseId: string } } | null,
}))

vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route = reactive({ params: { courseId: '42' } })
  routeState.route = route
  return { useRoute: () => route }
})

vi.mock('@/api/courseKnowledge', () => ({
  fetchKnowledgeTreeApi: vi.fn(),
}))

vi.mock('@/api/materials', () => ({
  confirmHiddenContentApi: vi.fn(),
  deleteMaterialApi: vi.fn(),
  fetchMaterialOriginalBlobApi: vi.fn(),
  fetchMaterialsApi: vi.fn(),
  fetchMaterialQuotaApi: vi.fn(),
  restoreMaterialApi: vi.fn(),
  replaceMaterialApi: vi.fn(),
}))

vi.mock('@/components/materials/MaterialUploadSheet.vue', () => ({
  default: { name: 'MaterialUploadSheetStub', render: () => null },
}))
vi.mock('@/components/materials/MaterialDetailSheet.vue', () => ({
  default: { name: 'MaterialDetailSheetStub', render: () => null },
}))
vi.mock('@/components/materials/MaterialEditSheet.vue', () => ({
  default: { name: 'MaterialEditSheetStub', render: () => null },
}))
vi.mock('@/components/rag/IndexProgressPanel.vue', () => ({
  default: { name: 'IndexProgressPanelStub', render: () => null },
}))

const ALL_PERMISSIONS = [
  'course:material:list',
  'course:material:query',
  'course:material:upload',
  'course:material:update',
  'course:material:replace',
  'course:material:delete',
  'course:material:restore',
  'course:material:download',
]

const quota: MaterialQuota = {
  quotaBytes: 1024 * 1024 * 100,
  usedBytes: 1024 * 1024 * 10,
  remainingBytes: 1024 * 1024 * 90,
  nearLimit: false,
}

function makeItem(version: number, overrides: Partial<MaterialListItem> = {}): MaterialListItem {
  return {
    id: 'm1',
    name: '第一章课件',
    description: '线性代数第一章',
    category: 'COURSEWARE',
    visibility: 'ALL_COURSE',
    version,
    deleted: false,
    deletedAt: null,
    updateTime: '2026-12-28T01:00:00Z',
    currentVersion: {
      id: `v${version}`,
      versionNo: 1,
      originalFileName: '第一章.pptx',
      fileFormat: 'PPTX',
      sizeBytes: 2048,
      indexStatus: 'READY',
      hiddenContentStatus: 'HIDDEN_DETECTED',
      hiddenConfirmed: false,
      hiddenConfirmedAt: null,
      failureCode: null,
    },
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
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

function chooseFile(file: File) {
  const input = byTestId<HTMLInputElement>('material-replace-file-input')
  Object.defineProperty(input, 'files', { value: [file], configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
}

describe('CourseMaterialsView replace integration', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    if (routeState.route) {
      ;(routeState.route.params as { courseId: string }).courseId = '42'
    }
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchKnowledgeTreeApi)
      .mockReset()
      .mockResolvedValue({ nodes: [] } as never)
    vi.mocked(fetchMaterialQuotaApi).mockReset().mockResolvedValue(quota)
    vi.mocked(replaceMaterialApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountView() {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('teacher-token', {
      id: '2',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ALL_PERMISSIONS,
    })
    const context = useCourseContextStore()
    context.setCourse({
      id: '42',
      name: '高等数学',
      status: 'ACTIVE',
      className: '计科2301',
      academicYear: '2025-2026',
      term: 1,
    } as unknown as CourseDetail)
    app = createApp(CourseMaterialsView)
    app.use(pinia)
    app.mount(container!)
  }

  it('refreshes expectedVersion after 300901 and blocks file selection and submit until the parent refresh completes', async () => {
    let resolveRefresh!: (value: { list: MaterialListItem[]; total: number }) => void
    const refreshPending = new Promise<{ list: MaterialListItem[]; total: number }>((resolve) => {
      resolveRefresh = resolve
    })
    vi.mocked(fetchMaterialsApi)
      .mockResolvedValueOnce({ list: [makeItem(4)], total: 1 })
      .mockReturnValueOnce(refreshPending)
    vi.mocked(replaceMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '数据已被其他操作修改',
        }),
      )
      .mockResolvedValueOnce({ materialId: 'm1', versionId: 'v6' })
    mountView()
    await flushAsync()

    byTestId('material-replace-btn-m1').click()
    await flushAsync()
    expect(document.body.textContent).toContain('当前版本 v4')

    chooseFile(new File(['%PDF-1.7'], '第一版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()

    expect(replaceMaterialApi).toHaveBeenCalledTimes(1)
    expect(vi.mocked(replaceMaterialApi).mock.calls[0]![2]).toMatchObject({ expectedVersion: 4 })
    const firstKey = vi.mocked(replaceMaterialApi).mock.calls[0]![3]
    expect(byTestId('material-replace-error').textContent).toContain('300901')
    expect(vi.mocked(fetchMaterialsApi).mock.calls.length).toBeGreaterThanOrEqual(2)
    expect(document.body.textContent).toContain('当前版本 v4')
    expect(byTestId('material-replace-refreshing').textContent).toContain('刷新完成前')
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(true)
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)
    expect(maybeTestId('material-replace-file-info')).toBeNull()

    chooseFile(new File(['%PDF-1.7'], '刷新中不可选.pdf', { type: 'application/pdf' }))
    await flushAsync()
    expect(maybeTestId('material-replace-file-info')).toBeNull()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(replaceMaterialApi).toHaveBeenCalledTimes(1)

    resolveRefresh({ list: [makeItem(5)], total: 1 })
    await flushAsync()
    expect(document.body.textContent).toContain('当前版本 v5')
    expect(maybeTestId('material-replace-refreshing')).toBeNull()
    expect(maybeTestId('material-replace-error')).toBeNull()
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(false)
    expect(maybeTestId('material-replace-file-info')).toBeNull()
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)

    chooseFile(new File(['%PDF-1.7'], '第二版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()

    expect(replaceMaterialApi).toHaveBeenCalledTimes(2)
    const secondInput = vi.mocked(replaceMaterialApi).mock.calls[1]![2]
    expect(secondInput).toMatchObject({ expectedVersion: 5 })
    const secondKey = vi.mocked(replaceMaterialApi).mock.calls[1]![3]
    expect(secondKey).not.toBe(firstKey)
    expect(maybeTestId('material-replace-sheet')).toBeNull()
    expect(document.body.textContent).toContain('已提交替换原件')
  })

  it('closes the replace sheet and asks for a manual refresh when the 300901 refresh fails', async () => {
    vi.mocked(fetchMaterialsApi)
      .mockResolvedValueOnce({ list: [makeItem(4)], total: 1 })
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络中断' }))
    vi.mocked(replaceMaterialApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300901,
        businessCode: 300901,
        httpStatus: 409,
        message: '数据已被其他操作修改',
      }),
    )
    mountView()
    await flushAsync()

    byTestId('material-replace-btn-m1').click()
    await flushAsync()
    chooseFile(new File(['%PDF-1.7'], '第一版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()

    expect(replaceMaterialApi).toHaveBeenCalledTimes(1)
    expect(maybeTestId('material-replace-sheet')).toBeNull()
    expect(maybeTestId('material-replace-submit')).toBeNull()
    expect(byTestId('materials-action-error').textContent).toContain('请手动刷新列表后重新打开替换')
  })

  it('ignores a failed previous refresh after closing the panel and opening another material', async () => {
    let rejectRefresh!: (reason?: unknown) => void
    const refreshPending = new Promise<{ list: MaterialListItem[]; total: number }>(
      (_resolve, reject) => {
        rejectRefresh = reject
      },
    )
    vi.mocked(fetchMaterialsApi)
      .mockResolvedValueOnce({
        list: [makeItem(4), makeItem(2, { id: 'm2', name: '第二章课件' })],
        total: 2,
      })
      .mockReturnValueOnce(refreshPending)
    vi.mocked(replaceMaterialApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300901,
        businessCode: 300901,
        httpStatus: 409,
        message: '数据已被其他操作修改',
      }),
    )
    mountView()
    await flushAsync()

    byTestId('material-replace-btn-m1').click()
    await flushAsync()
    chooseFile(new File(['%PDF-1.7'], '第一版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(byTestId('material-replace-refreshing')).toBeTruthy()
    expect(document.body.textContent).toContain('当前版本 v4')

    byTestId('material-replace-cancel').click()
    await flushAsync()
    expect(maybeTestId('material-replace-sheet')).toBeNull()

    byTestId('material-replace-btn-m2').click()
    await flushAsync()
    expect(byTestId('material-replace-sheet')).toBeTruthy()
    expect(document.body.textContent).toContain('当前版本 v2')
    expect(maybeTestId('material-replace-refreshing')).toBeNull()
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(false)

    rejectRefresh(new ApiError({ kind: 'network', code: null, message: '网络中断' }))
    await flushAsync()

    expect(byTestId('material-replace-sheet')).toBeTruthy()
    expect(document.body.textContent).toContain('当前版本 v2')
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(false)
    expect(maybeTestId('material-replace-refreshing')).toBeNull()
    expect(maybeTestId('material-replace-error')).toBeNull()
    expect(maybeTestId('materials-action-error')).toBeNull()
    expect(maybeTestId('materials-error-alert')).toBeNull()
  })

  it('waits for the corrected-page reload after 300901 before syncing the refreshed version', async () => {
    let resolveCorrected!: (value: { list: MaterialListItem[]; total: number }) => void
    const correctedPending = new Promise<{ list: MaterialListItem[]; total: number }>((resolve) => {
      resolveCorrected = resolve
    })
    vi.mocked(fetchMaterialsApi)
      .mockResolvedValueOnce({ list: [makeItem(4)], total: 21 })
      .mockResolvedValueOnce({ list: [makeItem(4)], total: 21 })
      .mockResolvedValueOnce({ list: [], total: 5 })
      .mockReturnValueOnce(correctedPending)
    vi.mocked(replaceMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '数据已被其他操作修改',
        }),
      )
      .mockResolvedValueOnce({ materialId: 'm1', versionId: 'v6' })
    mountView()
    await flushAsync()

    byTestId('material-page-next').click()
    await flushAsync()
    expect(fetchMaterialsApi).toHaveBeenCalledTimes(2)
    expect(byTestId('material-page-info').textContent).toContain('第 2 / 2 页')

    byTestId('material-replace-btn-m1').click()
    await flushAsync()
    chooseFile(new File(['%PDF-1.7'], '第一版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()

    expect(fetchMaterialsApi).toHaveBeenCalledTimes(4)
    expect(vi.mocked(fetchMaterialsApi).mock.calls[3]![1]).toMatchObject({ pageNo: 1 })
    expect(maybeTestId('material-replace-sheet')).toBeTruthy()
    expect(byTestId('material-replace-refreshing')).toBeTruthy()
    expect(document.body.textContent).toContain('当前版本 v4')
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)

    resolveCorrected({ list: [makeItem(5)], total: 5 })
    await flushAsync()
    expect(document.body.textContent).toContain('当前版本 v5')
    expect(byTestId('material-page-info').textContent).toContain('第 1 / 1 页')
    expect(maybeTestId('material-replace-refreshing')).toBeNull()

    chooseFile(new File(['%PDF-1.7'], '第二版.pdf', { type: 'application/pdf' }))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()

    expect(replaceMaterialApi).toHaveBeenCalledTimes(2)
    expect(vi.mocked(replaceMaterialApi).mock.calls[1]![2]).toMatchObject({ expectedVersion: 5 })
    expect(vi.mocked(replaceMaterialApi).mock.calls[1]![3]).not.toBe(
      vi.mocked(replaceMaterialApi).mock.calls[0]![3],
    )
    expect(maybeTestId('material-replace-sheet')).toBeNull()
  })
})

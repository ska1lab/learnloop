import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import {
  confirmHiddenContentApi,
  deleteMaterialApi,
  fetchMaterialOriginalBlobApi,
  fetchMaterialsApi,
  fetchMaterialQuotaApi,
  restoreMaterialApi,
} from '@/api/materials'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseDetail } from '@/types/course'
import type { MaterialDetail, MaterialListItem, MaterialQuota } from '@/types/material'
import { triggerBlobDownload } from '@/utils/materialFiles'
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
}))

vi.mock('@/utils/materialFiles', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/utils/materialFiles')>()
  return { ...actual, triggerBlobDownload: vi.fn() }
})

vi.mock('@/components/materials/MaterialUploadSheet.vue', () => ({
  default: { name: 'MaterialUploadSheetStub', render: () => null },
}))
vi.mock('@/components/materials/MaterialDetailSheet.vue', () => ({
  default: { name: 'MaterialDetailSheetStub', render: () => null },
}))
vi.mock('@/components/materials/MaterialEditSheet.vue', () => ({
  default: { name: 'MaterialEditSheetStub', render: () => null },
}))
vi.mock('@/components/materials/MaterialReplaceSheet.vue', () => ({
  default: { name: 'MaterialReplaceSheetStub', render: () => null },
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
  usedBytes: 1024 * 1024 * 95,
  remainingBytes: 1024 * 1024 * 5,
  nearLimit: true,
}

function makeItem(overrides: Partial<MaterialListItem> = {}): MaterialListItem {
  return {
    id: 'm1',
    name: '第一章课件',
    description: '线性代数第一章',
    category: 'COURSEWARE',
    visibility: 'ALL_COURSE',
    version: 4,
    deleted: false,
    deletedAt: null,
    updateTime: '2026-12-28T01:00:00Z',
    currentVersion: {
      id: 'v1',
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

function apiError(code: number, message = '', kind: 'business' | 'forbidden' = 'business') {
  return new ApiError({
    kind,
    code: kind === 'forbidden' ? 403 : code,
    businessCode: kind === 'forbidden' ? 403 : code,
    httpStatus: kind === 'forbidden' ? 403 : 409,
    message,
  })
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

describe('CourseMaterialsView', () => {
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
      .mockResolvedValue({
        nodes: [
          {
            id: 'kp-1',
            parentId: null,
            name: '第一章',
            fullPath: '第一章',
            nodeType: 'CHAPTER',
            sortOrder: 1,
            status: 'ACTIVE',
            children: [
              {
                id: 'kp-2',
                parentId: 'kp-1',
                name: '线性方程组',
                fullPath: '第一章 / 线性方程组',
                nodeType: 'POINT',
                sortOrder: 1,
                status: 'ACTIVE',
                children: [],
              },
            ],
          },
        ],
      } as never)
    vi.mocked(fetchMaterialsApi)
      .mockReset()
      .mockResolvedValue({ list: [makeItem()], total: 1 })
    vi.mocked(fetchMaterialQuotaApi).mockReset().mockResolvedValue(quota)
    vi.mocked(fetchMaterialOriginalBlobApi).mockReset()
    vi.mocked(confirmHiddenContentApi).mockReset()
    vi.mocked(deleteMaterialApi).mockReset()
    vi.mocked(restoreMaterialApi).mockReset()
    vi.mocked(triggerBlobDownload).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountView(options: { permissions?: string[]; status?: string } = {}) {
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
      permissions: options.permissions ?? ALL_PERMISSIONS,
    })
    const context = useCourseContextStore()
    context.setCourse({
      id: '42',
      name: '高等数学',
      status: options.status ?? 'ACTIVE',
      className: '计科2301',
      academicYear: '2025-2026',
      term: 1,
    } as unknown as CourseDetail)
    app = createApp(CourseMaterialsView)
    app.use(pinia)
    app.mount(container!)
    return { auth, context }
  }

  it('loads quota, knowledge points and list, renders statuses without fake retry/activate entries', async () => {
    mountView()
    await flushAsync()

    expect(fetchMaterialsApi).toHaveBeenCalledWith(
      '42',
      {
        view: 'all',
        keyword: undefined,
        category: undefined,
        visibility: undefined,
        indexStatus: undefined,
        knowledgePointId: undefined,
        pageNo: 1,
        pageSize: 20,
      },
      expect.any(AbortSignal),
    )
    expect(fetchMaterialQuotaApi).toHaveBeenCalledWith('42', expect.any(AbortSignal))
    expect(fetchKnowledgeTreeApi).toHaveBeenCalledWith(
      '42',
      { includeArchived: true },
      expect.any(AbortSignal),
    )
    expect(byTestId('material-quota-text').textContent).toContain('95.00 MiB')
    expect(byTestId('material-quota-near-limit').textContent).toContain('配额接近上限')
    expect(byTestId('material-row-m1').textContent).toContain('第一章课件')
    expect(byTestId('material-hidden-status-m1').textContent).toContain('隐藏内容待教师确认')
    expect(byTestId('material-confirm-hidden-btn-m1')).toBeTruthy()
    expect(byTestId('material-edit-btn-m1')).toBeTruthy()
    expect(byTestId('material-replace-btn-m1')).toBeTruthy()
    expect(byTestId('material-delete-btn-m1')).toBeTruthy()
    expect(byTestId('material-detail-btn-m1')).toBeTruthy()
    expect(byTestId('material-download-btn-m1')).toBeTruthy()
    expect(byTestId('materials-index-hint').textContent).toContain('课程索引进度')
    const buttons = Array.from(document.body.querySelectorAll('button')).map(
      (button) => button.textContent ?? '',
    )
    expect(buttons.some((text) => text.includes('激活'))).toBe(false)
    expect(buttons.some((text) => text.includes('重试索引'))).toBe(false)

    const kpSelect = byTestId<HTMLSelectElement>('material-kp-filter')
    expect(kpSelect.textContent).toContain('线性方程组')
  })

  it('applies filters/view tabs/pagination and rejects keyword over 100 chars locally', async () => {
    mountView()
    await flushAsync()

    byTestId('material-search-btn').click()
    await flushAsync()

    const keywordInput = byTestId<HTMLInputElement>('material-keyword-input')
    keywordInput.value = 'x'.repeat(101)
    keywordInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()
    const callsBefore = vi.mocked(fetchMaterialsApi).mock.calls.length
    byTestId('material-search-btn').click()
    await flushAsync()
    expect(byTestId('materials-action-error').textContent).toContain('100')
    expect(vi.mocked(fetchMaterialsApi).mock.calls.length).toBe(callsBefore)

    keywordInput.value = '  线性  '
    keywordInput.dispatchEvent(new Event('input', { bubbles: true }))
    const categorySelect = byTestId<HTMLSelectElement>('material-category-filter')
    categorySelect.value = 'HANDOUT'
    categorySelect.dispatchEvent(new Event('change', { bubbles: true }))
    await flushAsync()
    byTestId('material-search-btn').click()
    await flushAsync()
    const filteredCall = vi.mocked(fetchMaterialsApi).mock.calls.at(-1)?.[1]
    expect(filteredCall).toMatchObject({
      keyword: '线性',
      category: 'HANDOUT',
      pageNo: 1,
      pageSize: 20,
    })

    vi.mocked(fetchMaterialsApi).mockResolvedValue({
      list: [makeItem({ id: 'm2', name: '待处理资料' })],
      total: 45,
    })
    byTestId('material-view-tab-processing').click()
    await flushAsync()
    const lastCall = vi.mocked(fetchMaterialsApi).mock.calls.at(-1)?.[1]
    expect(lastCall).toMatchObject({ view: 'processing', pageNo: 1 })
    expect(byTestId('material-page-info').textContent).toContain('第 1 / 3 页')

    byTestId('material-page-next').click()
    await flushAsync()
    expect(vi.mocked(fetchMaterialsApi).mock.calls.at(-1)?.[1]).toMatchObject({
      view: 'processing',
      pageNo: 2,
    })
    expect(byTestId('material-page-info').textContent).toContain('第 2 / 3 页')

    byTestId('material-filter-reset-btn').click()
    await flushAsync()
    expect(vi.mocked(fetchMaterialsApi).mock.calls.at(-1)?.[1]).toMatchObject({
      view: 'processing',
      keyword: undefined,
      category: undefined,
      pageNo: 1,
    })

    vi.mocked(fetchMaterialsApi).mockResolvedValueOnce({
      list: [],
      total: 45,
    })
    vi.mocked(fetchMaterialsApi).mockResolvedValueOnce({
      list: [makeItem()],
      total: 45,
    })
    const callsBeforeAutoAdjust = vi.mocked(fetchMaterialsApi).mock.calls.length
    byTestId('material-page-next').click()
    await flushAsync()
    expect(vi.mocked(fetchMaterialsApi).mock.calls.length).toBe(callsBeforeAutoAdjust + 2)
    expect(vi.mocked(fetchMaterialsApi).mock.calls.at(-2)?.[1]).toMatchObject({ pageNo: 2 })
    expect(vi.mocked(fetchMaterialsApi).mock.calls.at(-1)?.[1]).toMatchObject({ pageNo: 3 })
  })

  it('confirms hidden content, deletes/restores with expected version, and refreshes on 300901', async () => {
    vi.mocked(confirmHiddenContentApi).mockResolvedValue({} as never)
    mountView()
    await flushAsync()

    byTestId('material-confirm-hidden-btn-m1').click()
    await flushAsync()
    expect(byTestId('material-confirm-dialog').textContent).toContain('确认隐藏内容')
    byTestId('material-confirm-submit').click()
    await flushAsync()
    expect(confirmHiddenContentApi).toHaveBeenCalledWith('42', 'm1', 'v1')
    expect(byTestId('materials-notice').textContent).toContain('已确认隐藏内容')

    vi.mocked(deleteMaterialApi).mockRejectedValueOnce(apiError(300901, '冲突'))
    byTestId('material-delete-btn-m1').click()
    await flushAsync()
    byTestId('material-confirm-submit').click()
    await flushAsync()
    expect(deleteMaterialApi).toHaveBeenCalledWith('42', 'm1', 4)
    expect(maybeTestId('material-confirm-dialog')).toBeNull()
    expect(byTestId('materials-notice').textContent).toContain('300901')

    vi.mocked(fetchMaterialsApi).mockResolvedValue({
      list: [makeItem({ id: 'm3', deleted: true, deletedAt: '2026-12-27T00:00:00Z' })],
      total: 1,
    })
    vi.mocked(restoreMaterialApi).mockResolvedValue({} as never)
    byTestId('material-view-tab-trash').click()
    await flushAsync()
    expect(maybeTestId('material-edit-btn-m3')).toBeNull()
    expect(maybeTestId('material-delete-btn-m3')).toBeNull()
    byTestId('material-restore-btn-m3').click()
    await flushAsync()
    byTestId('material-confirm-submit').click()
    await flushAsync()
    expect(restoreMaterialApi).toHaveBeenCalledWith('42', 'm3')
    expect(byTestId('materials-notice').textContent).toContain('已恢复')
  })

  it('downloads authenticated blob and shows forbidden state clearing all protected data', async () => {
    const blob = new Blob(['pptx'])
    vi.mocked(fetchMaterialOriginalBlobApi).mockResolvedValueOnce({
      blob,
      fileName: '服务端.pptx',
    })
    mountView()
    await flushAsync()

    byTestId('material-download-btn-m1').click()
    await flushAsync()
    expect(fetchMaterialOriginalBlobApi).toHaveBeenCalledWith(
      '42',
      'm1',
      'v1',
      '第一章.pptx',
      expect.any(AbortSignal),
    )
    expect(triggerBlobDownload).toHaveBeenCalledWith(blob, '服务端.pptx')
    expect(byTestId('materials-notice').textContent).toContain('服务端.pptx')

    vi.mocked(fetchMaterialsApi).mockRejectedValueOnce(
      apiError(403, '已不再具备课程权限', 'forbidden'),
    )
    byTestId('material-search-btn').click()
    await flushAsync()
    expect(byTestId('materials-forbidden-alert').textContent).toContain('已不再具备课程权限')
    expect(byTestId('materials-forbidden-alert').textContent).toContain('会话保持有效')
    expect(maybeTestId('materials-list')).toBeNull()
    expect(maybeTestId('material-quota-bar')).toBeNull()
  })

  it('aborts an in-flight row download when switching course and ignores its late result', async () => {
    let resolveDownload!: (value: { blob: Blob; fileName: string }) => void
    const pending = new Promise<{ blob: Blob; fileName: string }>((resolve) => {
      resolveDownload = resolve
    })
    const signals: Array<AbortSignal | undefined> = []
    vi.mocked(fetchMaterialOriginalBlobApi).mockImplementation((_c, _m, _v, _f, signal) => {
      signals.push(signal)
      return pending
    })
    mountView()
    await flushAsync()
    byTestId('material-download-btn-m1').click()
    await flushAsync()
    expect(signals[0]?.aborted).toBe(false)

    routeState.route!.params.courseId = '43'
    await flushAsync()
    expect(signals[0]?.aborted).toBe(true)
    resolveDownload({ blob: new Blob(['old-course']), fileName: '旧课程.pptx' })
    await flushAsync()
    expect(triggerBlobDownload).not.toHaveBeenCalled()
    expect(document.body.textContent).not.toContain('旧课程.pptx')
  })

  it('renders archived course read-only without upload/edit/replace/delete/restore actions', async () => {
    mountView({ status: 'ARCHIVED' })
    await flushAsync()
    expect(byTestId('material-archived-banner').textContent).toContain('课程已归档')
    expect(byTestId<HTMLButtonElement>('material-upload-open-btn').disabled).toBe(true)
    expect(maybeTestId('material-edit-btn-m1')).toBeNull()
    expect(maybeTestId('material-replace-btn-m1')).toBeNull()
    expect(maybeTestId('material-delete-btn-m1')).toBeNull()
    expect(maybeTestId('material-confirm-hidden-btn-m1')).toBeNull()
    expect(byTestId('material-detail-btn-m1')).toBeTruthy()
    expect(byTestId('material-download-btn-m1')).toBeTruthy()
  })

  it('hides write actions when user lacks permissions and keeps query/download only', async () => {
    mountView({ permissions: ['course:material:query', 'course:material:download'] })
    await flushAsync()
    expect(maybeTestId('material-upload-open-btn')).toBeNull()
    expect(maybeTestId('material-edit-btn-m1')).toBeNull()
    expect(maybeTestId('material-replace-btn-m1')).toBeNull()
    expect(maybeTestId('material-confirm-hidden-btn-m1')).toBeNull()
    expect(maybeTestId('material-delete-btn-m1')).toBeNull()
    expect(byTestId('material-detail-btn-m1')).toBeTruthy()
    expect(byTestId('material-download-btn-m1')).toBeTruthy()
  })

  it('ignores late confirm 403 error after switching to another course', async () => {
    let rejectDelete!: (err: unknown) => void
    const pendingDelete = new Promise<MaterialDetail>((_resolve, reject) => {
      rejectDelete = reject
    })
    vi.mocked(deleteMaterialApi).mockReturnValueOnce(pendingDelete)
    mountView()
    await flushAsync()

    byTestId('material-delete-btn-m1').click()
    await flushAsync()
    byTestId('material-confirm-submit').click()
    await flushAsync()
    expect(deleteMaterialApi).toHaveBeenCalledWith('42', 'm1', 4)

    routeState.route!.params.courseId = '43'
    await flushAsync()
    rejectDelete(apiError(403, '旧课程无权删除', 'forbidden'))
    await flushAsync()

    expect(maybeTestId('material-forbidden-state')).toBeNull()
    expect(document.body.textContent).not.toContain('旧课程无权删除')
  })
})

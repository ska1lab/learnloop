// @vitest-environment node
import type { MobileMaterialListItem } from '@/api/materials'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, nextTick, reactive, ssrContextKey, unref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import * as materialApi from '@/api/materials'
import * as knowledgeApi from '@/api/courseKnowledge'
import MobileMaterialTab from '@/components/MobileMaterialTab.vue'
import { createHttpError } from '@/http/tools/enum'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'

vi.mock('@/api/materials', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/materials')>()
  return {
    ...actual,
    fetchMobileMaterialsApi: vi.fn(),
    fetchMobileMaterialDetailApi: vi.fn(),
  }
})

vi.mock('@/api/courseKnowledge', () => ({
  fetchMobileKnowledgeTreeApi: vi.fn(),
}))

const mockedList = vi.mocked(materialApi.fetchMobileMaterialsApi)
const mockedKnowledgeTree = vi.mocked(knowledgeApi.fetchMobileKnowledgeTreeApi)

function makeKnowledgeTree() {
  return {
    courseId: '101',
    courseStatus: 'ONGOING',
    readOnly: false,
    chapterCount: 1,
    pointCount: 2,
    matchedCount: 2,
    nodes: [
      {
        id: 'ch-1',
        parentId: null,
        nodeType: 'CHAPTER',
        name: '第一章',
        fullPath: '第一章',
        depth: 0,
        sortOrder: 1,
        difficulty: null,
        estimatedMinutes: null,
        isKeyPoint: false,
        prerequisiteCount: 0,
        matched: true,
        children: [
          {
            id: 'kp-1',
            parentId: 'ch-1',
            nodeType: 'POINT',
            name: '索引',
            fullPath: '第一章 / 索引',
            depth: 1,
            sortOrder: 1,
            difficulty: 'BASIC',
            estimatedMinutes: 30,
            isKeyPoint: true,
            prerequisiteCount: 0,
            matched: true,
            children: [],
          },
          {
            id: 'kp-2',
            parentId: 'ch-1',
            nodeType: 'POINT',
            name: 'B+树',
            fullPath: '',
            depth: 1,
            sortOrder: 2,
            difficulty: 'BASIC',
            estimatedMinutes: 30,
            isKeyPoint: true,
            prerequisiteCount: 0,
            matched: true,
            children: [],
          },
        ],
      },
    ],
  } as any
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

function makeItem(overrides: Partial<MobileMaterialListItem> = {}): MobileMaterialListItem {
  return {
    id: 'm1',
    name: '第一章 课件',
    description: '索引概述',
    category: 'COURSEWARE',
    currentVersionId: 'v1',
    versionNo: 1,
    originalFileName: 'ch1.pdf',
    fileFormat: 'PDF',
    sizeBytes: 2048,
    updateTime: '2026-12-28T08:00:00Z',
    ...overrides,
  }
}

async function renderWithStore(pinia: ReturnType<typeof createPinia>, courseId = '101') {
  const app = createSSRApp(MobileMaterialTab, { courseId })
  app.use(pinia)
  return renderToString(app)
}

function setupComponent(courseId = '101') {
  const scope = effectScope()
  const emit = vi.fn()
  const app = createSSRApp(MobileMaterialTab)
  app.provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (MobileMaterialTab as any).setup(
    { courseId },
    { attrs: {}, slots: {}, emit, expose: vi.fn() },
  )))
  return { page: page as any, scope, emit }
}

describe('mobileMaterialTab', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    mockedKnowledgeTree.mockReset().mockResolvedValue(makeKnowledgeTree())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('renders visible material list metadata, pagination affordance and preview hint', async () => {
    mockedList.mockResolvedValueOnce({ list: [makeItem()], total: 2 })
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useMobileMaterialsStore()
    await store.loadList('101')

    const html = await renderWithStore(pinia)

    expect(mockedList).toHaveBeenCalledWith('101', {
      keyword: undefined,
      category: undefined,
      pageNo: 1,
      pageSize: 10,
    })
    expect(html).toContain('data-testid="mobile-material-tab"')
    expect(html).toContain('data-testid="material-item-m1"')
    expect(html).toContain('第一章 课件')
    expect(html).toContain('课件')
    expect(html).toContain('PDF · 2.0 KiB')
    expect(html).toContain('v1')
    expect(html).toContain('2026-12-28 16:00')
    expect(html).toContain('共 2 份资料')
    expect(html).toContain('data-testid="material-load-more-btn"')
    expect(html).toContain('加载更多')
    expect(html).toContain('支持 PDF 在线分页预览与 TXT/Markdown 纯文本预览')
    expect(html).toContain('data-testid="material-category-chip-ALL"')
    expect(html).toContain('data-testid="material-category-chip-HANDOUT"')
    expect(html).not.toContain('material-list-empty')
  })

  it('renders empty and forbidden states distinctly', async () => {
    mockedList.mockResolvedValueOnce({ list: [], total: 0 })
    const emptyPinia = createPinia()
    setActivePinia(emptyPinia)
    await useMobileMaterialsStore().loadList('101')
    const emptyHtml = await renderWithStore(emptyPinia)
    expect(emptyHtml).toContain('data-testid="material-list-empty"')
    expect(emptyHtml).toContain('暂无可查阅的课程资料')
    expect(emptyHtml).not.toContain('material-list-forbidden')

    mockedList.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问该课程资料',
    }))
    const forbiddenPinia = createPinia()
    setActivePinia(forbiddenPinia)
    await useMobileMaterialsStore().loadList('101')
    const forbiddenHtml = await renderWithStore(forbiddenPinia)
    expect(forbiddenHtml).toContain('data-testid="material-list-forbidden"')
    expect(forbiddenHtml).toContain('无权访问课程资料（403）')
    expect(forbiddenHtml).toContain('无权访问该课程资料')
    expect(forbiddenHtml).not.toContain('data-testid="material-list-empty"')
  })

  it('renders retryable 503 service error instead of pretending empty data', async () => {
    mockedList.mockRejectedValueOnce(createHttpError({
      type: 'service_unavailable',
      statusCode: 503,
      code: 503,
      message: '服务暂不可用',
    }))
    const pinia = createPinia()
    setActivePinia(pinia)
    await useMobileMaterialsStore().loadList('101')
    const html = await renderWithStore(pinia)
    expect(html).toContain('data-testid="material-list-error"')
    expect(html).toContain('服务暂不可用')
    expect(html).toContain('data-testid="material-list-retry-btn"')
    expect(html).not.toContain('data-testid="material-list-empty"')
  })

  it('searches, switches category, clears filters, opens detail and emits forbidden from handlers', async () => {
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    const { page, scope, emit } = setupComponent('101')
    try {
      await page.load()
      expect(mockedList).toHaveBeenCalledTimes(1)

      const store = useMobileMaterialsStore()
      store.keyword = '索引'
      page.handleSearch()
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(2))
      expect(mockedList).toHaveBeenLastCalledWith('101', {
        keyword: '索引',
        category: undefined,
        pageNo: 1,
        pageSize: 10,
      })

      page.handleCategorySelect('HANDOUT')
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(3))
      expect(store.category).toBe('HANDOUT')
      expect(mockedList).toHaveBeenLastCalledWith('101', {
        keyword: '索引',
        category: 'HANDOUT',
        pageNo: 1,
        pageSize: 10,
      })

      page.handleClearFilters()
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(4))
      expect(store.keyword).toBe('')
      expect(store.category).toBe('')

      const navigateTo = vi.fn()
      vi.stubGlobal('uni', { ...uni, navigateTo })
      page.openDetail(makeItem({ id: 'm/1' }))
      expect(navigateTo).toHaveBeenCalledWith({
        url: '/pages/course/material-detail?courseId=101&materialId=m%2F1',
      })

      mockedList.mockRejectedValueOnce(createHttpError({
        type: 'http',
        statusCode: 403,
        code: 403,
        message: '无权访问该课程资料',
      }))
      await page.load()
      expect(emit).toHaveBeenCalledWith('forbidden', '无权访问该课程资料')
    }
    finally {
      scope.stop()
    }
  })

  it('loads knowledge point options, filters list by knowledgePointId, clears it and handles 403', async () => {
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    const { page, scope, emit } = setupComponent('101')
    try {
      await page.load()
      await page.loadKnowledgePoints()
      expect(mockedKnowledgeTree).toHaveBeenCalledWith('101')
      expect(unref(page.knowledgeRange)).toEqual(['全部知识点', '第一章 / 索引', 'B+树'])
      expect(unref(page.knowledgeIndex)).toBe(0)
      expect(unref(page.selectedKnowledgeLabel)).toBe('全部知识点')

      page.handleKnowledgeChange({ detail: { value: 1 } })
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(2))
      expect(mockedList).toHaveBeenLastCalledWith('101', {
        keyword: undefined,
        category: undefined,
        knowledgePointId: 'kp-1',
        pageNo: 1,
        pageSize: 10,
      })
      const store = useMobileMaterialsStore()
      expect(store.knowledgePointId).toBe('kp-1')
      expect(unref(page.knowledgeIndex)).toBe(1)
      expect(unref(page.selectedKnowledgeLabel)).toBe('第一章 / 索引')
      expect(unref(page.hasActiveFilters)).toBe(true)
      expect(unref(page.hasDraftFilters)).toBe(true)

      page.handleClearFilters()
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(3))
      expect(store.knowledgePointId).toBe('')
      expect(mockedList).toHaveBeenLastCalledWith('101', {
        keyword: undefined,
        category: undefined,
        pageNo: 1,
        pageSize: 10,
      })

      mockedKnowledgeTree.mockRejectedValueOnce(createHttpError({
        type: 'http',
        statusCode: 403,
        code: 403,
        message: '无权访问该课程知识点',
      }))
      await page.loadKnowledgePoints()
      expect(emit).toHaveBeenCalledWith('forbidden', '无权访问该课程知识点')
    }
    finally {
      scope.stop()
    }
  })

  it('starts a fresh knowledge point request for a new course while the previous course request is still loading', async () => {
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    const oldRequest = deferred<ReturnType<typeof makeKnowledgeTree>>()
    const newRequest = deferred<ReturnType<typeof makeKnowledgeTree>>()
    mockedKnowledgeTree.mockImplementation(courseId =>
      courseId === '101' ? oldRequest.promise : newRequest.promise,
    )
    const props = reactive({ courseId: '101' })
    const scope = effectScope()
    const emit = vi.fn()
    const app = createSSRApp(MobileMaterialTab)
    app.provide(ssrContextKey, {})
    const page = scope.run(() => app.runWithContext(() => (MobileMaterialTab as any).setup(
      props,
      { attrs: {}, slots: {}, emit, expose: vi.fn() },
    ))) as any
    try {
      const oldLoad = page.loadKnowledgePoints()
      expect(mockedKnowledgeTree).toHaveBeenCalledWith('101')
      expect(unref(page.knowledgeLoading)).toBe(true)

      props.courseId = '102'
      await nextTick()
      await vi.waitFor(() => expect(mockedKnowledgeTree).toHaveBeenCalledTimes(2))
      expect(mockedKnowledgeTree).toHaveBeenLastCalledWith('102')
      expect(unref(page.knowledgeLoading)).toBe(true)

      oldRequest.resolve(makeKnowledgeTree())
      await oldLoad
      await nextTick()
      expect(unref(page.knowledgeRange)).toEqual(['全部知识点'])
      expect(unref(page.knowledgeLoading)).toBe(true)

      const nextTree = makeKnowledgeTree()
      nextTree.courseId = '102'
      nextTree.nodes = [{
        ...nextTree.nodes[0],
        id: 'ch-2',
        name: '第二章',
        fullPath: '第二章',
        children: [{
          ...nextTree.nodes[0].children[0],
          id: 'kp-9',
          name: '哈希',
          fullPath: '第二章 / 哈希',
        }],
      }]
      newRequest.resolve(nextTree)
      await vi.waitFor(() =>
        expect(unref(page.knowledgeRange)).toEqual(['全部知识点', '第二章 / 哈希']),
      )
      expect(unref(page.knowledgeLoading)).toBe(false)
      expect(unref(page.knowledgeIndex)).toBe(0)
    }
    finally {
      scope.stop()
    }
  })

  it('loads more pages and reports forbidden on load-more 403', async () => {
    mockedList
      .mockResolvedValueOnce({ list: [makeItem()], total: 2 })
      .mockResolvedValueOnce({ list: [makeItem({ id: 'm2', name: '第二章 讲义' })], total: 2 })
      .mockRejectedValueOnce(createHttpError({
        type: 'http',
        statusCode: 403,
        code: 403,
        message: '无权访问该课程资料',
      }))
    const { page, scope, emit } = setupComponent('101')
    try {
      await page.load()
      await page.handleLoadMore()
      const store = useMobileMaterialsStore()
      expect(store.items.map(item => item.id)).toEqual(['m1', 'm2'])
      expect(mockedList).toHaveBeenLastCalledWith('101', {
        keyword: undefined,
        category: undefined,
        pageNo: 2,
        pageSize: 10,
      })

      mockedList.mockResolvedValueOnce({ list: [makeItem()], total: 3 })
      await page.load()
      mockedList.mockRejectedValueOnce(createHttpError({
        type: 'http',
        statusCode: 403,
        code: 403,
        message: '无权访问该课程资料',
      }))
      await page.handleLoadMore()
      expect(emit).toHaveBeenCalledWith('forbidden', '无权访问该课程资料')
      expect(store.items).toEqual([])
    }
    finally {
      scope.stop()
    }
  })

  it('reloads list when an applied knowledge point filter disappears from the tree', async () => {
    mockedList
      .mockResolvedValueOnce({ list: [makeItem()], total: 1 })
      .mockResolvedValueOnce({ list: [makeItem()], total: 1 })
      .mockResolvedValueOnce({ list: [makeItem(), makeItem({ id: 'm2', name: '全部资料' })], total: 2 })
    const emptyTree = makeKnowledgeTree()
    emptyTree.nodes = []
    mockedKnowledgeTree.mockResolvedValueOnce(emptyTree)

    const { page, scope } = setupComponent('101')
    try {
      const store = useMobileMaterialsStore()
      await page.load()
      store.knowledgePointId = 'kp-1'
      await page.load()
      expect(store.appliedKnowledgePointId).toBe('kp-1')
      await page.loadKnowledgePoints()
      await vi.waitFor(() => expect(mockedList).toHaveBeenCalledTimes(3))
      expect(store.knowledgePointId).toBe('')
      expect(store.appliedKnowledgePointId).toBe('')
    }
    finally {
      scope.stop()
    }
  })
})

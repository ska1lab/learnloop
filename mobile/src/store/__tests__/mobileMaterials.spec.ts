// @vitest-environment node
import type { MobileMaterialDetail, MobileMaterialListItem } from '@/api/materials'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import * as materialApi from '@/api/materials'
import { createHttpError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'

vi.mock('@/api/materials', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/materials')>()
  return {
    ...actual,
    fetchMobileMaterialsApi: vi.fn(),
    fetchMobileMaterialDetailApi: vi.fn(),
  }
})

const mockedList = vi.mocked(materialApi.fetchMobileMaterialsApi)
const mockedDetail = vi.mocked(materialApi.fetchMobileMaterialDetailApi)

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

function makeDetail(overrides: Partial<MobileMaterialDetail> = {}): MobileMaterialDetail {
  return {
    id: 'm1',
    name: '第一章 课件',
    description: '索引概述',
    category: 'COURSEWARE',
    version: 1,
    currentVersionId: 'v1',
    versionNo: 1,
    originalFileName: 'ch1.pdf',
    fileFormat: 'PDF',
    sizeBytes: 2048,
    updateTime: '2026-12-28T08:00:00Z',
    knowledgePoints: [{ id: 'kp1', name: 'B+树索引', status: 'ACTIVE' }],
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

describe('useMobileMaterialsStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('loads visible materials by course with sanitized search filters and pagination', async () => {
    mockedList.mockResolvedValueOnce({ list: [makeItem()], total: 1 })
    const store = useMobileMaterialsStore()

    const result = await store.loadList('101')
    expect(result).toHaveLength(1)
    expect(mockedList).toHaveBeenCalledWith('101', {
      keyword: undefined,
      category: undefined,
      pageNo: 1,
      pageSize: 10,
    })
    expect(store.listCourseId).toBe('101')
    expect(store.items).toHaveLength(1)
    expect(store.total).toBe(1)
    expect(store.hasMore).toBe(false)
    expect(store.loadingList).toBe(false)

    store.keyword = '  索引  '
    store.category = 'HANDOUT'
    await store.search('101')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: '索引',
      category: 'HANDOUT',
      pageNo: 1,
      pageSize: 10,
    })
    expect(store.appliedKeyword).toBe('索引')
    expect(store.appliedCategory).toBe('HANDOUT')

    await store.clearFilters('101')
    expect(store.keyword).toBe('')
    expect(store.category).toBe('')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: undefined,
      category: undefined,
      pageNo: 1,
      pageSize: 10,
    })
  })

  it('rejects overly long keywords locally without calling the API', async () => {
    mockedList.mockResolvedValueOnce({ list: [], total: 0 })
    const store = useMobileMaterialsStore()
    await store.loadList('101')
    store.keyword = 'x'.repeat(101)
    const result = await store.loadList('101')
    expect(result).toBeNull()
    expect(mockedList).toHaveBeenCalledTimes(1)
    expect(store.listErrorType).toBe('other')
    expect(store.listError).toContain('100')
    expect(store.loadingList).toBe(false)
  })

  it('prevents stale list responses from overriding the latest course or search', async () => {
    const first = deferred<{ list: MobileMaterialListItem[], total: number }>()
    const second = deferred<{ list: MobileMaterialListItem[], total: number }>()
    mockedList.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const store = useMobileMaterialsStore()

    store.keyword = '旧关键词'
    const oldRequest = store.loadList('101')
    const newRequest = store.loadList('202')
    expect(store.keyword).toBe('')
    expect(store.listCourseId).toBe('202')

    second.resolve({ list: [makeItem({ id: 'm2', name: '新课程资料' })], total: 1 })
    await newRequest
    expect(store.items.map(item => item.id)).toEqual(['m2'])

    first.resolve({ list: [makeItem({ id: 'm1' })], total: 1 })
    await oldRequest
    expect(store.items.map(item => item.id)).toEqual(['m2'])
    expect(store.listCourseId).toBe('202')
  })

  it('appends pages with applied filters and deduplicates by material id', async () => {
    mockedList
      .mockResolvedValueOnce({ list: [], total: 0 })
      .mockResolvedValueOnce({ list: [makeItem({ id: 'm1' }), makeItem({ id: 'm2' })], total: 3 })
      .mockResolvedValueOnce({ list: [makeItem({ id: 'm2' }), makeItem({ id: 'm3' })], total: 3 })
    const store = useMobileMaterialsStore()
    await store.loadList('101')
    store.keyword = '索引'
    store.category = 'COURSEWARE'

    await store.loadList('101')
    expect(store.hasMore).toBe(true)
    // 草稿筛选变化不影响加载更多使用的已应用条件
    store.keyword = '尚未提交'
    store.category = 'OTHER'
    await store.loadMore('101')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: '索引',
      category: 'COURSEWARE',
      pageNo: 2,
      pageSize: 10,
    })
    expect(store.items.map(item => item.id)).toEqual(['m1', 'm2', 'm3'])
    expect(store.pageNo).toBe(2)
    expect(store.hasMore).toBe(false)
    expect(store.loadingMore).toBe(false)

    const noMore = await store.loadMore('101')
    expect(noMore).toBeNull()
    expect(mockedList).toHaveBeenCalledTimes(3)
  })

  it('discards a stale load-more response after a new search starts', async () => {
    mockedList.mockResolvedValueOnce({ list: [makeItem({ id: 'm1' })], total: 2 })
    const more = deferred<{ list: MobileMaterialListItem[], total: number }>()
    mockedList.mockReturnValueOnce(more.promise)
    const store = useMobileMaterialsStore()
    await store.loadList('101')

    const moreRequest = store.loadMore('101')
    expect(store.loadingMore).toBe(true)
    mockedList.mockResolvedValueOnce({ list: [makeItem({ id: 'm9' })], total: 1 })
    store.keyword = '新搜索'
    await store.loadList('101')
    expect(store.items.map(item => item.id)).toEqual(['m9'])

    more.resolve({ list: [makeItem({ id: 'm2' })], total: 2 })
    await moreRequest
    expect(store.items.map(item => item.id)).toEqual(['m9'])
  })

  it('clears list and course-scoped detail cache on 403 while preserving other courses', async () => {
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm1' }))
    const store = useMobileMaterialsStore()
    await store.loadList('101')
    await store.loadDetail('101', 'm1')
    await store.loadList('202')
    mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm2' }))
    await store.loadDetail('202', 'm2')
    expect(store.getCachedDetail('101', 'm1')).not.toBeNull()
    expect(store.getCachedDetail('202', 'm2')).not.toBeNull()

    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问该资料',
    }))
    await store.loadDetail('202', 'm2')
    expect(store.detailErrorType).toBe('forbidden')
    expect(store.currentDetail).toBeNull()
    expect(store.getCachedDetail('202', 'm2')).toBeNull()
    expect(store.getCachedDetail('101', 'm1')).not.toBeNull()

    await store.loadList('202')
    expect(store.listCourseId).toBe('202')
    mockedList.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问该课程资料',
    }))
    await store.loadList('202')
    expect(store.listErrorType).toBe('forbidden')
    expect(store.items).toEqual([])
    expect(store.total).toBe(0)
    expect(store.listError).toContain('无权')
  })

  it('includes knowledge point in search and load-more queries and clears it with filters', async () => {
    mockedList
      .mockResolvedValueOnce({ list: [makeItem()], total: 2 })
      .mockResolvedValueOnce({ list: [makeItem()], total: 2 })
      .mockResolvedValueOnce({ list: [makeItem({ id: 'm2' })], total: 2 })
      .mockResolvedValueOnce({ list: [], total: 0 })
    const store = useMobileMaterialsStore()
    await store.loadList('101')

    store.keyword = '索引'
    store.knowledgePointId = ' kp-1 '
    await store.search('101')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: '索引',
      category: undefined,
      knowledgePointId: 'kp-1',
      pageNo: 1,
      pageSize: 10,
    })
    expect(store.appliedKnowledgePointId).toBe('kp-1')

    // 草稿变化不应影响加载更多使用的已应用知识点
    store.knowledgePointId = 'kp-draft'
    await store.loadMore('101')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: '索引',
      category: undefined,
      knowledgePointId: 'kp-1',
      pageNo: 2,
      pageSize: 10,
    })
    expect(store.items.map(item => item.id)).toEqual(['m1', 'm2'])

    await store.clearFilters('101')
    expect(store.knowledgePointId).toBe('')
    expect(store.appliedKnowledgePointId).toBe('')
    expect(mockedList).toHaveBeenLastCalledWith('101', {
      keyword: undefined,
      category: undefined,
      pageNo: 1,
      pageSize: 10,
    })
  })

  it('resets cached list, filters and details on logout, account switch and same-account re-login epoch', async () => {
    const auth = useAuthStore()
    const studentA = {
      id: '101',
      username: '002023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student' as const,
    }
    auth.setSession('session-token-a', studentA)
    await nextTick()
    const store = useMobileMaterialsStore()
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    mockedDetail.mockResolvedValue(makeDetail())

    await store.loadList('101')
    await store.loadDetail('101', 'm1')
    store.keyword = '索引'
    store.category = 'HANDOUT'
    store.knowledgePointId = 'kp-1'
    expect(store.items).toHaveLength(1)
    expect(store.getCachedDetail('101', 'm1')).not.toBeNull()

    auth.clearSession()
    await nextTick()
    expect(store.listCourseId).toBe('')
    expect(store.items).toEqual([])
    expect(store.keyword).toBe('')
    expect(store.category).toBe('')
    expect(store.knowledgePointId).toBe('')
    expect(store.appliedCategory).toBe('')
    expect(store.detailCache).toEqual({})
    expect(store.currentDetail).toBeNull()

    auth.setSession('session-token-b', studentA)
    await nextTick()
    await store.loadList('101')
    await store.loadDetail('101', 'm1')
    auth.setSession('session-token-c', {
      ...studentA,
      id: '202',
      username: '002023001002',
      realName: '李同学',
      displayName: '李同学',
    })
    await nextTick()
    expect(store.listCourseId).toBe('')
    expect(store.items).toEqual([])
    expect(store.detailCache).toEqual({})
    expect(store.currentDetail).toBeNull()

    await store.loadList('101')
    await store.loadDetail('101', 'm1')
    auth.loginEpoch += 1
    await nextTick()
    expect(store.listCourseId).toBe('')
    expect(store.items).toEqual([])
    expect(store.detailCache).toEqual({})
  })

  it('maps 503 and network list failures without pretending the list is empty success', async () => {
    mockedList.mockRejectedValueOnce(createHttpError({
      type: 'service_unavailable',
      statusCode: 503,
      code: 503,
      message: '服务暂不可用',
    }))
    const store = useMobileMaterialsStore()
    await store.loadList('101')
    expect(store.listErrorType).toBe('service_unavailable')
    expect(store.listError).toBe('服务暂不可用')

    mockedList.mockRejectedValueOnce(createHttpError({
      type: 'network',
      message: '',
    }))
    await store.loadList('101')
    expect(store.listErrorType).toBe('other')
    expect(store.listError).toContain('无法连接')
  })

  it('caches detail per material and ignores stale detail responses across material switches', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm1', name: '资料一' }))
    const store = useMobileMaterialsStore()
    const first = await store.loadDetail('101', 'm1')
    expect(first?.id).toBe('m1')
    expect(store.getCachedDetail('101', 'm1')?.name).toBe('资料一')

    const pendingSecond = deferred<MobileMaterialDetail>()
    mockedDetail.mockReturnValueOnce(pendingSecond.promise)
    const secondRequest = store.loadDetail('101', 'm1')
    // 已有缓存先展示，后台重新校验
    expect(store.currentDetail?.name).toBe('资料一')
    expect(store.loadingDetail).toBe(true)

    const other = deferred<MobileMaterialDetail>()
    mockedDetail.mockReturnValueOnce(other.promise)
    const otherRequest = store.loadDetail('101', 'm2')
    expect(store.currentDetail).toBeNull()
    other.resolve(makeDetail({ id: 'm2', name: '资料二' }))
    await otherRequest
    expect(store.currentDetail?.id).toBe('m2')

    pendingSecond.resolve(makeDetail({ id: 'm1', name: '旧资料一' }))
    await secondRequest
    expect(store.currentDetail?.id).toBe('m2')
    // 迟到的旧详情响应不得覆盖当前展示或已缓存内容
    expect(store.getCachedDetail('101', 'm1')?.name).toBe('资料一')
  })

  it('treats 300101/300105/300108/300109 as unavailable, removes cached detail and reports explicit codes', async () => {
    const store = useMobileMaterialsStore()
    for (const code of [300101, 300105, 300108, 300109]) {
      mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm1' }))
      await store.loadDetail('101', 'm1')
      expect(store.getCachedDetail('101', 'm1')).not.toBeNull()
      mockedDetail.mockRejectedValueOnce(createHttpError({
        type: 'business',
        statusCode: 200,
        code,
        message: 'original unavailable',
      }))
      await store.loadDetail('101', 'm1')
      expect(store.detailErrorType).toBe('unavailable')
      expect(store.currentDetail).toBeNull()
      expect(store.detailError).toContain(String(code))
      expect(store.getCachedDetail('101', 'm1')).toBeNull()
    }
  })

  it('supports cache clearing helpers and resets on invalid parameters', async () => {
    mockedDetail.mockResolvedValue(makeDetail({ id: 'm1' }))
    const store = useMobileMaterialsStore()
    await store.loadDetail('101', 'm1')
    await store.loadDetail('101', 'm2')
    await store.loadDetail('202', 'm3')
    expect(Object.keys(store.detailCache)).toHaveLength(3)

    store.clearDetail('101', 'm1')
    expect(store.getCachedDetail('101', 'm1')).toBeNull()
    expect(store.getCachedDetail('101', 'm2')).not.toBeNull()

    store.clearDetail('101')
    expect(store.getCachedDetail('101', 'm2')).toBeNull()
    expect(store.getCachedDetail('202', 'm3')).not.toBeNull()

    store.clearCourseCache('202')
    expect(store.getCachedDetail('202', 'm3')).toBeNull()
    expect(store.loadingDetail).toBe(false)

    await store.loadDetail('101', '')
    expect(store.detailErrorType).toBe('other')
    expect(store.detailError).toContain('无效')
    expect(mockedDetail).toHaveBeenCalledTimes(3)
  })

  it('reloads detail after service unavailable and supports clearing course cache while list matches', async () => {
    mockedList.mockResolvedValue({ list: [makeItem()], total: 1 })
    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'service_unavailable',
      statusCode: 503,
      code: 503,
      message: '',
    }))
    const store = useMobileMaterialsStore()
    await store.loadList('101')
    await store.loadDetail('101', 'm1')
    expect(store.detailErrorType).toBe('service_unavailable')
    expect(store.detailError).toContain('服务暂不可用')
    expect(store.currentDetail).toBeNull()

    store.clearCourseCache('101')
    expect(store.listCourseId).toBe('')
    expect(store.items).toEqual([])
    expect(store.keyword).toBe('')

    mockedList.mockResolvedValueOnce({ list: [makeItem()], total: 1 })
    store.keyword = '草稿'
    store.category = 'OTHER'
    await store.loadList('101')
    store.reset()
    expect(store.listCourseId).toBe('')
    expect(store.keyword).toBe('')
    expect(store.detailCache).toEqual({})
    expect(store.detailError).toBe('')
  })
})

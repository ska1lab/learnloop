import type { MobileMaterialDetail, MobileMaterialListItem, MobileMaterialQuery } from '@/api/materials'
import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from '@/store/auth'
import {
  describeMobileMaterialError,
  fetchMobileMaterialDetailApi,
  fetchMobileMaterialsApi,
  isMobileMaterialForbidden,
  isMobileMaterialUnavailableCode,
} from '@/api/materials'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileMaterialsErrorType = 'forbidden' | 'service_unavailable' | 'unavailable' | 'other' | null

function isServiceUnavailableError(err: unknown): boolean {
  return isMobileApiError(err)
    && (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503)
}

function detailKey(courseId: string, materialId: string): string {
  return `${courseId}:${materialId}`
}

export const useMobileMaterialsStore = defineStore('mobileMaterials', () => {
  const authStore = useAuthStore()
  const keyword = ref('')
  const category = ref('')
  const knowledgePointId = ref('')
  const appliedKeyword = ref('')
  const appliedCategory = ref('')
  const appliedKnowledgePointId = ref('')

  const listCourseId = ref('')
  const items = ref<MobileMaterialListItem[]>([])
  const total = ref(0)
  const pageNo = ref(0)
  const pageSize = ref(10)
  const loadingList = ref(false)
  const loadingMore = ref(false)
  const listError = ref('')
  const listErrorType = ref<MobileMaterialsErrorType>(null)

  const detailCache = ref<Record<string, MobileMaterialDetail>>({})
  const detailCourseId = ref('')
  const detailMaterialId = ref('')
  const currentDetail = ref<MobileMaterialDetail | null>(null)
  const loadingDetail = ref(false)
  const detailError = ref('')
  const detailErrorType = ref<MobileMaterialsErrorType>(null)

  let listSeq = 0
  let detailSeq = 0

  const hasMore = computed(() => items.value.length < total.value)

  function resetListState(clearFilters = true) {
    listSeq += 1
    listCourseId.value = ''
    items.value = []
    total.value = 0
    pageNo.value = 0
    loadingList.value = false
    loadingMore.value = false
    listError.value = ''
    listErrorType.value = null
    if (clearFilters) {
      keyword.value = ''
      category.value = ''
      knowledgePointId.value = ''
      appliedKeyword.value = ''
      appliedCategory.value = ''
      appliedKnowledgePointId.value = ''
    }
  }

  function resetDetailState() {
    detailSeq += 1
    detailCourseId.value = ''
    detailMaterialId.value = ''
    currentDetail.value = null
    loadingDetail.value = false
    detailError.value = ''
    detailErrorType.value = null
  }

  function dropDetailsForCourse(courseId: string) {
    const nextCache: Record<string, MobileMaterialDetail> = {}
    const prefix = `${courseId}:`
    for (const [key, value] of Object.entries(detailCache.value)) {
      if (!key.startsWith(prefix)) {
        nextCache[key] = value
      }
    }
    detailCache.value = nextCache
    if (detailCourseId.value === courseId) {
      resetDetailState()
    }
  }

  async function loadList(courseId: string): Promise<MobileMaterialListItem[] | null> {
    const cid = courseId.trim()
    const switchingCourse = listCourseId.value !== cid
    if (switchingCourse) {
      keyword.value = ''
      category.value = ''
      knowledgePointId.value = ''
      appliedKeyword.value = ''
      appliedCategory.value = ''
      appliedKnowledgePointId.value = ''
    }
    listSeq += 1
    const seq = listSeq
    listCourseId.value = cid
    items.value = []
    total.value = 0
    pageNo.value = 1
    loadingList.value = true
    loadingMore.value = false
    listError.value = ''
    listErrorType.value = null

    if (!cid) {
      loadingList.value = false
      listErrorType.value = 'other'
      listError.value = '无效的课程标识'
      return null
    }

    const targetKeyword = keyword.value.trim()
    const targetCategory = category.value
    const targetKnowledgePointId = knowledgePointId.value.trim()
    appliedKeyword.value = targetKeyword
    appliedCategory.value = targetCategory
    appliedKnowledgePointId.value = targetKnowledgePointId

    if (targetKeyword.length > 100) {
      loadingList.value = false
      listErrorType.value = 'other'
      listError.value = '搜索关键词不能超过 100 个字符'
      return null
    }

    const query: MobileMaterialQuery = {
      keyword: targetKeyword || undefined,
      category: (targetCategory || undefined) as any,
      pageNo: 1,
      pageSize: pageSize.value,
    }
    if (targetKnowledgePointId)
      query.knowledgePointId = targetKnowledgePointId

    try {
      const res = await fetchMobileMaterialsApi(cid, query)
      if (seq !== listSeq || listCourseId.value !== cid)
        return null
      items.value = res.list
      total.value = res.total
      pageNo.value = 1
      return res.list
    }
    catch (err) {
      if (seq !== listSeq || listCourseId.value !== cid)
        return null
      items.value = []
      total.value = 0
      pageNo.value = 0
      if (isMobileMaterialForbidden(err)) {
        listErrorType.value = 'forbidden'
        listError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该课程资料，登录会话保持有效'
        dropDetailsForCourse(cid)
      }
      else if (isServiceUnavailableError(err)) {
        listErrorType.value = 'service_unavailable'
        listError.value = err instanceof Error && err.message ? err.message : '服务暂不可用，请稍后重试'
      }
      else {
        listErrorType.value = 'other'
        listError.value = describeMobileMaterialError(err, '加载课程资料失败，请重试')
      }
      return null
    }
    finally {
      if (seq === listSeq && listCourseId.value === cid) {
        loadingList.value = false
      }
    }
  }

  async function search(courseId: string): Promise<MobileMaterialListItem[] | null> {
    return loadList(courseId)
  }

  async function clearFilters(courseId: string): Promise<MobileMaterialListItem[] | null> {
    keyword.value = ''
    category.value = ''
    knowledgePointId.value = ''
    return loadList(courseId)
  }

  async function loadMore(courseId: string): Promise<MobileMaterialListItem[] | null> {
    const cid = courseId.trim()
    if (!cid || listCourseId.value !== cid || loadingList.value || loadingMore.value)
      return null
    if (items.value.length >= total.value)
      return null
    const nextPage = pageNo.value + 1
    const targetKeyword = appliedKeyword.value
    const targetCategory = appliedCategory.value
    const targetKnowledgePointId = appliedKnowledgePointId.value
    const seq = ++listSeq
    loadingMore.value = true
    listError.value = ''
    listErrorType.value = null
    const query: MobileMaterialQuery = {
      keyword: targetKeyword || undefined,
      category: (targetCategory || undefined) as any,
      pageNo: nextPage,
      pageSize: pageSize.value,
    }
    if (targetKnowledgePointId)
      query.knowledgePointId = targetKnowledgePointId
    try {
      const res = await fetchMobileMaterialsApi(cid, query)
      if (seq !== listSeq || listCourseId.value !== cid)
        return null
      if (
        appliedKeyword.value !== targetKeyword
        || appliedCategory.value !== targetCategory
        || appliedKnowledgePointId.value !== targetKnowledgePointId
      ) {
        return null
      }
      const seen = new Set(items.value.map(item => item.id))
      const appended = res.list.filter(item => !seen.has(item.id))
      items.value = [...items.value, ...appended]
      total.value = res.total
      pageNo.value = nextPage
      return res.list
    }
    catch (err) {
      if (seq !== listSeq || listCourseId.value !== cid)
        return null
      if (isMobileMaterialForbidden(err)) {
        items.value = []
        total.value = 0
        pageNo.value = 0
        listErrorType.value = 'forbidden'
        listError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该课程资料，登录会话保持有效'
        dropDetailsForCourse(cid)
      }
      else if (isServiceUnavailableError(err)) {
        listErrorType.value = 'service_unavailable'
        listError.value = err instanceof Error && err.message ? err.message : '服务暂不可用，请稍后重试'
      }
      else {
        listErrorType.value = 'other'
        listError.value = describeMobileMaterialError(err, '加载更多资料失败，请重试')
      }
      return null
    }
    finally {
      if (seq === listSeq && listCourseId.value === cid) {
        loadingMore.value = false
      }
    }
  }

  async function loadDetail(courseId: string, materialId: string): Promise<MobileMaterialDetail | null> {
    const cid = courseId.trim()
    const mid = materialId.trim()
    const seq = ++detailSeq
    detailCourseId.value = cid
    detailMaterialId.value = mid
    detailError.value = ''
    detailErrorType.value = null

    if (!cid || !mid) {
      currentDetail.value = null
      loadingDetail.value = false
      detailErrorType.value = 'other'
      detailError.value = '无效的资料参数'
      return null
    }

    const key = detailKey(cid, mid)
    currentDetail.value = detailCache.value[key] ?? null
    loadingDetail.value = true
    try {
      const detail = await fetchMobileMaterialDetailApi(cid, mid)
      if (seq !== detailSeq || detailCourseId.value !== cid || detailMaterialId.value !== mid)
        return null
      detailCache.value = { ...detailCache.value, [key]: detail }
      currentDetail.value = detail
      return detail
    }
    catch (err) {
      if (seq !== detailSeq || detailCourseId.value !== cid || detailMaterialId.value !== mid)
        return null
      currentDetail.value = null
      if (isMobileMaterialForbidden(err)) {
        dropDetailsForCourse(cid)
        if (listCourseId.value === cid) {
          resetListState()
        }
        detailCourseId.value = cid
        detailMaterialId.value = mid
        detailErrorType.value = 'forbidden'
        detailError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该资料或课程，登录会话保持有效'
      }
      else if (isMobileApiError(err) && isMobileMaterialUnavailableCode(err.code)) {
        const nextCache = { ...detailCache.value }
        delete nextCache[key]
        detailCache.value = nextCache
        detailErrorType.value = 'unavailable'
        detailError.value = describeMobileMaterialError(err, '资料不可用或已失效')
      }
      else if (isServiceUnavailableError(err)) {
        detailErrorType.value = 'service_unavailable'
        detailError.value = err instanceof Error && err.message ? err.message : '服务暂不可用，请稍后重试'
      }
      else {
        detailErrorType.value = 'other'
        detailError.value = describeMobileMaterialError(err, '加载资料详情失败，请重试')
      }
      return null
    }
    finally {
      if (seq === detailSeq && detailCourseId.value === cid && detailMaterialId.value === mid) {
        loadingDetail.value = false
      }
    }
  }

  function clearList(expectedCourseId?: string) {
    if (expectedCourseId && listCourseId.value !== expectedCourseId)
      return
    resetListState()
  }

  function clearDetail(expectedCourseId?: string, expectedMaterialId?: string) {
    const nextCache = { ...detailCache.value }
    if (expectedCourseId && expectedMaterialId) {
      delete nextCache[detailKey(expectedCourseId, expectedMaterialId)]
    }
    else if (expectedCourseId) {
      for (const key of Object.keys(nextCache)) {
        if (key.startsWith(`${expectedCourseId}:`)) {
          delete nextCache[key]
        }
      }
    }
    else {
      for (const key of Object.keys(nextCache)) {
        delete nextCache[key]
      }
    }
    detailCache.value = nextCache

    const matchesCurrent = (!expectedCourseId || detailCourseId.value === expectedCourseId)
      && (!expectedMaterialId || detailMaterialId.value === expectedMaterialId)
    if (matchesCurrent) {
      resetDetailState()
    }
  }

  function clearCourseCache(courseId: string) {
    const cid = courseId.trim()
    if (!cid)
      return
    if (listCourseId.value === cid) {
      resetListState()
    }
    dropDetailsForCourse(cid)
  }

  function reset() {
    resetListState()
    resetDetailState()
    detailCache.value = {}
  }

  watch(
    () => authStore.loginEpoch,
    () => {
      reset()
    },
  )
  watch(
    () => authStore.accessToken,
    (nextToken, previousToken) => {
      if (!nextToken || (previousToken && !nextToken)) {
        reset()
      }
    },
  )
  watch(
    () => authStore.user?.id ?? authStore.user?.username ?? '',
    () => {
      reset()
    },
  )

  function getCachedDetail(courseId: string, materialId: string): MobileMaterialDetail | null {
    return detailCache.value[detailKey(courseId.trim(), materialId.trim())] ?? null
  }

  return {
    keyword,
    category,
    knowledgePointId,
    appliedKeyword,
    appliedCategory,
    appliedKnowledgePointId,
    listCourseId,
    items,
    total,
    pageNo,
    pageSize,
    loadingList,
    loadingMore,
    listError,
    listErrorType,
    detailCache,
    detailCourseId,
    detailMaterialId,
    currentDetail,
    loadingDetail,
    detailError,
    detailErrorType,
    hasMore,
    loadList,
    search,
    clearFilters,
    loadMore,
    loadDetail,
    clearList,
    clearDetail,
    clearCourseCache,
    getCachedDetail,
    reset,
  }
})

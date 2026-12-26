import type { MobileKnowledgePointDetail, MobileKnowledgeTree, MobileKnowledgeTreeNode } from '@/api/courseKnowledge'
import { defineStore } from 'pinia'
import { ref } from 'vue'
import {
  fetchMobileKnowledgeDetailApi,
  fetchMobileKnowledgeTreeApi,
} from '@/api/courseKnowledge'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileKnowledgeErrorType = 'forbidden' | 'service_unavailable' | 'unavailable' | 'other' | null

function isForbiddenError(err: unknown): boolean {
  return isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)
}

function isServiceUnavailableError(err: unknown): boolean {
  return isMobileApiError(err) && (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503)
}

function collectChapterIds(nodes: MobileKnowledgeTreeNode[], target: Set<string>, maxDepth = 2) {
  for (const node of nodes) {
    if (node.nodeType === 'CHAPTER' && node.depth <= maxDepth) {
      target.add(node.id)
    }
    if (node.children?.length) {
      collectChapterIds(node.children, target, maxDepth)
    }
  }
}

export const useMobileKnowledgeStore = defineStore('mobileKnowledge', () => {
  const treeCourseId = ref('')
  const tree = ref<MobileKnowledgeTree | null>(null)
  const keyword = ref('')
  const appliedKeyword = ref('')
  const expandedIds = ref<Set<string>>(new Set())
  const loadingTree = ref(false)
  const treeError = ref('')
  const treeErrorType = ref<MobileKnowledgeErrorType>(null)

  const detailCourseId = ref('')
  const detailPointId = ref('')
  const currentDetail = ref<MobileKnowledgePointDetail | null>(null)
  const loadingDetail = ref(false)
  const detailError = ref('')
  const detailErrorType = ref<MobileKnowledgeErrorType>(null)

  let treeSeq = 0
  let detailSeq = 0

  async function loadTree(courseId: string, searchKeyword?: string): Promise<MobileKnowledgeTree | null> {
    const normalizedCourseId = courseId.trim()
    const targetKeyword = (searchKeyword !== undefined ? searchKeyword : appliedKeyword.value).trim()
    const switchingCourse = treeCourseId.value !== normalizedCourseId

    if (switchingCourse) {
      // 切换课程时立即清空旧目录与筛选，避免同名课程间闪现旧数据
      tree.value = null
      keyword.value = searchKeyword !== undefined ? searchKeyword : ''
      appliedKeyword.value = targetKeyword
      expandedIds.value = new Set()
    }
    else {
      appliedKeyword.value = targetKeyword
    }

    treeCourseId.value = normalizedCourseId
    const seq = ++treeSeq
    loadingTree.value = true
    treeError.value = ''
    treeErrorType.value = null

    if (!normalizedCourseId) {
      loadingTree.value = false
      treeErrorType.value = 'other'
      treeError.value = '无效的课程标识'
      return null
    }

    try {
      const res = await fetchMobileKnowledgeTreeApi(normalizedCourseId, targetKeyword)
      if (seq !== treeSeq || treeCourseId.value !== normalizedCourseId)
        return null
      tree.value = res
      if (targetKeyword) {
        // 搜索态自动展开所有包含命中结果的祖先章节
        const autoExpand = new Set<string>()
        collectChapterIds(res.nodes, autoExpand, 2)
        expandedIds.value = autoExpand
      }
      else if (switchingCourse || expandedIds.value.size === 0 || (appliedKeyword.value === '' && searchKeyword === '')) {
        // 默认展开一级章节（清空搜索时恢复默认层级）
        const defaults = new Set<string>()
        collectChapterIds(res.nodes, defaults, 1)
        expandedIds.value = defaults
      }
      return res
    }
    catch (err) {
      if (seq !== treeSeq || treeCourseId.value !== normalizedCourseId)
        return null
      tree.value = null
      if (isForbiddenError(err)) {
        treeErrorType.value = 'forbidden'
        treeError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该课程知识点目录，登录会话保持有效'
      }
      else if (isServiceUnavailableError(err)) {
        treeErrorType.value = 'service_unavailable'
        treeError.value = err instanceof Error && err.message ? err.message : '服务暂不可用，请稍后重试'
      }
      else {
        treeErrorType.value = 'other'
        treeError.value = err instanceof Error && err.message ? err.message : '加载知识点目录失败，请重试'
      }
      return null
    }
    finally {
      if (seq === treeSeq && treeCourseId.value === normalizedCourseId) {
        loadingTree.value = false
      }
    }
  }

  function toggleExpand(chapterId: string) {
    const next = new Set(expandedIds.value)
    if (next.has(chapterId)) {
      next.delete(chapterId)
    }
    else {
      next.add(chapterId)
    }
    expandedIds.value = next
  }

  function expandAll() {
    if (!tree.value)
      return
    const next = new Set<string>()
    collectChapterIds(tree.value.nodes, next, 2)
    expandedIds.value = next
  }

  function collapseAll() {
    expandedIds.value = new Set()
  }

  async function loadDetail(courseId: string, pointId: string): Promise<MobileKnowledgePointDetail | null> {
    const normCourse = courseId.trim()
    const normPoint = pointId.trim()
    const seq = ++detailSeq
    detailCourseId.value = normCourse
    detailPointId.value = normPoint
    currentDetail.value = null
    detailError.value = ''
    detailErrorType.value = null

    if (!normCourse || !normPoint) {
      loadingDetail.value = false
      detailErrorType.value = 'other'
      detailError.value = '无效的知识点参数'
      return null
    }

    loadingDetail.value = true
    try {
      const detail = await fetchMobileKnowledgeDetailApi(normCourse, normPoint)
      if (seq !== detailSeq || detailCourseId.value !== normCourse || detailPointId.value !== normPoint)
        return null
      currentDetail.value = detail
      return detail
    }
    catch (err) {
      if (seq !== detailSeq || detailCourseId.value !== normCourse || detailPointId.value !== normPoint)
        return null
      currentDetail.value = null
      if (isForbiddenError(err)) {
        tree.value = treeCourseId.value === normCourse ? null : tree.value
        detailErrorType.value = 'forbidden'
        detailError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该知识点或课程，登录会话保持有效'
      }
      else if (isMobileApiError(err) && err.code === 200302) {
        detailErrorType.value = 'unavailable'
        detailError.value = err.message || '该知识点不存在或已停用'
      }
      else if (isServiceUnavailableError(err)) {
        detailErrorType.value = 'service_unavailable'
        detailError.value = err instanceof Error && err.message ? err.message : '服务暂不可用，请稍后重试'
      }
      else {
        detailErrorType.value = 'other'
        detailError.value = err instanceof Error && err.message ? err.message : '加载知识点详情失败，请重试'
      }
      return null
    }
    finally {
      if (seq === detailSeq && detailCourseId.value === normCourse && detailPointId.value === normPoint) {
        loadingDetail.value = false
      }
    }
  }

  function clearTree(expectedCourseId?: string) {
    if (expectedCourseId && treeCourseId.value !== expectedCourseId)
      return
    treeSeq += 1
    treeCourseId.value = ''
    tree.value = null
    keyword.value = ''
    appliedKeyword.value = ''
    expandedIds.value = new Set()
    loadingTree.value = false
    treeError.value = ''
    treeErrorType.value = null
  }

  function clearDetail(expectedCourseId?: string, expectedPointId?: string) {
    if (expectedCourseId && detailCourseId.value !== expectedCourseId)
      return
    if (expectedPointId && detailPointId.value !== expectedPointId)
      return
    detailSeq += 1
    detailCourseId.value = ''
    detailPointId.value = ''
    currentDetail.value = null
    loadingDetail.value = false
    detailError.value = ''
    detailErrorType.value = null
  }

  function reset() {
    clearTree()
    clearDetail()
  }

  return {
    treeCourseId,
    tree,
    keyword,
    appliedKeyword,
    expandedIds,
    loadingTree,
    treeError,
    treeErrorType,
    detailCourseId,
    detailPointId,
    currentDetail,
    loadingDetail,
    detailError,
    detailErrorType,
    loadTree,
    toggleExpand,
    expandAll,
    collapseAll,
    loadDetail,
    clearTree,
    clearDetail,
    reset,
  }
})

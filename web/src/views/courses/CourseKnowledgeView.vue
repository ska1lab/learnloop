<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import {
  AlertCircle,
  ChevronsDownUp,
  ChevronsUpDown,
  FolderPlus,
  GitFork,
  Lock,
  Plus,
  RefreshCw,
  Search,
  Upload,
  X,
} from 'lucide-vue-next'
import {
  fetchKnowledgePointDetailApi,
  fetchKnowledgeTreeApi,
  moveKnowledgePointApi,
} from '@/api/courseKnowledge'
import KnowledgePointDetailPanel from '@/components/courses/KnowledgePointDetailPanel.vue'
import KnowledgePointFormSheet from '@/components/courses/KnowledgePointFormSheet.vue'
import KnowledgePointImportDialog from '@/components/courses/KnowledgePointImportDialog.vue'
import KnowledgePointMoveDialog from '@/components/courses/KnowledgePointMoveDialog.vue'
import KnowledgeTreeItem, { type DropPosition } from '@/components/courses/KnowledgeTreeItem.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { usePermission } from '@/composables/usePermission'
import { useCourseContextStore } from '@/stores/courseContext'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  canMoveNodeToParent,
  flattenKnowledgeTree,
  KNOWLEDGE_POINT_DUPLICATE_NAME_CODE,
  KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
  type KnowledgeNodeType,
  type KnowledgePointDetail,
  type KnowledgeTree,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'
import { isApiError } from '@/utils/request'

const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()

const course = computed(() => courseContext.currentCourse)
const courseId = computed(() => course.value?.id ?? '')

const tree = ref<KnowledgeTree | null>(null)
// 始终保存未过滤、含已停用节点的全量目录快照，用于准确计算移动序号、移动弹窗选项与前置候选
const fullRootNodes = ref<KnowledgeTreeNode[]>([])
const fullNodesFlat = ref<KnowledgeTreeNode[]>([])

const treeLoading = ref(false)
const treeError = ref('')
const bannerError = ref('')

const searchInput = ref('')
const appliedKeyword = ref('')
const includeArchived = ref(false)
const expandedIds = ref<Set<string>>(new Set())

const selectedNodeId = ref<string | null>(null)
const selectedDetail = ref<KnowledgePointDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref('')

// Narrow screen (< lg) single-column pane switching
const mobilePane = ref<'tree' | 'detail'>('tree')

// Unsaved dirty state tracking across form sheet and prerequisite editor
const formDirty = ref(false)
const prereqDirty = ref(false)
const pendingSwitchNodeId = ref<string | null>(null)

// Drag & Drop state
const draggingNode = ref<KnowledgeTreeNode | null>(null)
const rootDropActive = ref(false)
const movingBusy = ref(false)

// Form sheet state
const formOpen = ref(false)
const formMode = ref<'create' | 'edit'>('create')
const formDefaultType = ref<KnowledgeNodeType>('POINT')
const formDefaultParent = ref<KnowledgeTreeNode | null>(null)
const formEditingNode = ref<KnowledgePointDetail | null>(null)

// Move dialog state
const moveDialogOpen = ref(false)
const moveDialogNode = ref<KnowledgeTreeNode | null>(null)

// Import dialog state
const importDialogOpen = ref(false)

let treeSeq = 0
let fullSeq = 0
let detailSeq = 0
let treeAbort: AbortController | null = null
let fullAbort: AbortController | null = null
let detailAbort: AbortController | null = null
let unmounted = false

const writable = computed(() => {
  if (!course.value) return false
  if (course.value.status === 'ARCHIVED') return false
  return tree.value ? tree.value.writable : true
})

const canList = computed(() => hasPermission('course:knowledge:list'))
const canQuery = computed(() => hasPermission('course:knowledge:query'))
const canCreate = computed(() => writable.value && hasPermission('course:knowledge:create'))
const canImport = computed(() => writable.value && hasPermission('course:knowledge:import'))
const canMove = computed(() => writable.value && hasPermission('course:knowledge:move'))
const hasUnsavedChanges = computed(() => formDirty.value || prereqDirty.value)

const visibleNodesFlat = computed(() => flattenKnowledgeTree(tree.value?.nodes ?? []))

const effectiveFullNodesFlat = computed(() =>
  fullNodesFlat.value.length > 0 ? fullNodesFlat.value : visibleNodesFlat.value,
)
const effectiveFullRootNodes = computed(() =>
  fullRootNodes.value.length > 0 ? fullRootNodes.value : (tree.value?.nodes ?? []),
)

const allNodesMap = computed(() => {
  const map = new Map<string, KnowledgeTreeNode>()
  for (const node of visibleNodesFlat.value) {
    map.set(node.id, node)
  }
  return map
})

const fullNodesMap = computed(() => {
  const map = new Map<string, KnowledgeTreeNode>()
  for (const node of effectiveFullNodesFlat.value) {
    map.set(node.id, node)
  }
  return map
})

const availableParentChapters = computed(() =>
  effectiveFullNodesFlat.value.filter((n) => n.nodeType === 'CHAPTER'),
)

function abortRequests() {
  treeAbort?.abort()
  treeAbort = null
  fullAbort?.abort()
  fullAbort = null
  detailAbort?.abort()
  detailAbort = null
}

function collectAllChapterIds(nodes: KnowledgeTreeNode[]): Set<string> {
  const ids = new Set<string>()
  for (const node of flattenKnowledgeTree(nodes)) {
    if (node.nodeType === 'CHAPTER') {
      ids.add(node.id)
    }
  }
  return ids
}

async function loadFullCatalog(cid: string): Promise<boolean> {
  fullAbort?.abort()
  const controller = new AbortController()
  fullAbort = controller
  const seq = ++fullSeq
  try {
    const full = await fetchKnowledgeTreeApi(cid, { includeArchived: true }, controller.signal)
    if (unmounted || seq !== fullSeq || courseId.value !== cid) return false
    fullRootNodes.value = full.nodes
    fullNodesFlat.value = flattenKnowledgeTree(full.nodes)
    return true
  } catch {
    return false
  } finally {
    if (fullAbort === controller) fullAbort = null
  }
}

async function loadTree(preserveSelection = true, options?: { preserveBanner?: boolean }) {
  const cid = courseId.value
  if (!cid || !canList.value) return

  treeAbort?.abort()
  const controller = new AbortController()
  treeAbort = controller
  const seq = ++treeSeq

  treeLoading.value = true
  treeError.value = ''
  if (!options?.preserveBanner) {
    bannerError.value = ''
  }

  try {
    const data = await fetchKnowledgeTreeApi(
      cid,
      {
        keyword: appliedKeyword.value || undefined,
        includeArchived: includeArchived.value,
      },
      controller.signal,
    )
    if (unmounted || seq !== treeSeq || courseId.value !== cid) return
    tree.value = data

    if (!appliedKeyword.value && includeArchived.value) {
      fullRootNodes.value = data.nodes
      fullNodesFlat.value = flattenKnowledgeTree(data.nodes)
    } else if (!appliedKeyword.value && data.archivedCount === 0) {
      fullRootNodes.value = data.nodes
      fullNodesFlat.value = flattenKnowledgeTree(data.nodes)
    } else {
      // 存在隐藏停用节点或搜索过滤时，同步刷新全量快照，保证移动序号与候选集始终准确
      void loadFullCatalog(cid)
    }

    if (appliedKeyword.value || expandedIds.value.size === 0) {
      expandedIds.value = collectAllChapterIds(data.nodes)
    }

    const flat = flattenKnowledgeTree(data.nodes)
    if (
      preserveSelection &&
      selectedNodeId.value &&
      (flat.some((n) => n.id === selectedNodeId.value) ||
        fullNodesFlat.value.some((n) => n.id === selectedNodeId.value))
    ) {
      if (canQuery.value) {
        await loadDetail(selectedNodeId.value)
      }
    } else if (flat.length > 0) {
      const firstId = flat[0]!.id
      selectedNodeId.value = firstId
      if (canQuery.value) {
        await loadDetail(firstId)
      }
    } else {
      selectedNodeId.value = null
      selectedDetail.value = null
      detailError.value = ''
      mobilePane.value = 'tree'
    }
  } catch (err) {
    if (unmounted || seq !== treeSeq || courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    treeError.value =
      err instanceof Error && err.message ? err.message : '加载知识点目录失败，请重试'
  } finally {
    if (seq === treeSeq) {
      treeLoading.value = false
      if (treeAbort === controller) treeAbort = null
    }
  }
}

async function loadDetail(pointId: string) {
  const cid = courseId.value
  if (!cid || !pointId || !canQuery.value) return

  detailAbort?.abort()
  const controller = new AbortController()
  detailAbort = controller
  const seq = ++detailSeq

  detailLoading.value = true
  detailError.value = ''
  try {
    const detail = await fetchKnowledgePointDetailApi(cid, pointId, controller.signal)
    if (unmounted || seq !== detailSeq || courseId.value !== cid) return
    selectedDetail.value = detail
  } catch (err) {
    if (unmounted || seq !== detailSeq || courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    selectedDetail.value = null
    detailError.value = err instanceof Error && err.message ? err.message : '加载节点详情失败'
  } finally {
    if (seq === detailSeq) {
      detailLoading.value = false
      if (detailAbort === controller) detailAbort = null
    }
  }
}

function handleSelectNode(nodeId: string) {
  if (nodeId === selectedNodeId.value) {
    mobilePane.value = 'detail'
    return
  }
  if (prereqDirty.value) {
    pendingSwitchNodeId.value = nodeId
    return
  }
  pendingSwitchNodeId.value = null
  selectedNodeId.value = nodeId
  mobilePane.value = 'detail'
  if (canQuery.value) {
    loadDetail(nodeId)
  }
}

function confirmDiscardPrereqAndSwitch() {
  const nextId = pendingSwitchNodeId.value
  pendingSwitchNodeId.value = null
  prereqDirty.value = false
  if (nextId) {
    selectedNodeId.value = nextId
    mobilePane.value = 'detail'
    if (canQuery.value) {
      loadDetail(nextId)
    }
  }
}

function handleToggleExpand(nodeId: string) {
  const next = new Set(expandedIds.value)
  if (next.has(nodeId)) {
    next.delete(nodeId)
  } else {
    next.add(nodeId)
  }
  expandedIds.value = next
}

function expandAll() {
  expandedIds.value = collectAllChapterIds(tree.value?.nodes ?? [])
}

function collapseAll() {
  expandedIds.value = new Set()
}

function handleSearchSubmit() {
  appliedKeyword.value = searchInput.value.trim()
  loadTree(true)
}

function clearSearch() {
  searchInput.value = ''
  appliedKeyword.value = ''
  loadTree(true)
}

function handleToggleArchived() {
  includeArchived.value = !includeArchived.value
  loadTree(true)
}

async function openCreateForm(type: KnowledgeNodeType, parent: KnowledgeTreeNode | null = null) {
  const cid = courseId.value
  if (!cid) return
  if (appliedKeyword.value || (!includeArchived.value && (tree.value?.archivedCount ?? 0) > 0)) {
    await loadFullCatalog(cid)
    if (unmounted || courseId.value !== cid) return
  }
  formMode.value = 'create'
  formDefaultType.value = type
  formDefaultParent.value = parent ? (fullNodesMap.value.get(parent.id) ?? parent) : null
  formEditingNode.value = null
  formOpen.value = true
}

function openEditForm(detail: KnowledgePointDetail) {
  formMode.value = 'edit'
  formEditingNode.value = detail
  formDefaultParent.value = null
  formOpen.value = true
}

async function openMoveDialogByNode(node: KnowledgeTreeNode) {
  const cid = courseId.value
  if (!cid) return
  if (appliedKeyword.value || (!includeArchived.value && (tree.value?.archivedCount ?? 0) > 0)) {
    await loadFullCatalog(cid)
    if (unmounted || courseId.value !== cid) return
  }
  const freshNode = fullNodesMap.value.get(node.id) ?? node
  moveDialogNode.value = freshNode
  moveDialogOpen.value = true
}

async function openMoveDialogById(nodeId: string) {
  const cid = courseId.value
  if (!cid) return
  if (!fullNodesMap.value.has(nodeId) || appliedKeyword.value) {
    await loadFullCatalog(cid)
    if (unmounted || courseId.value !== cid) return
  }
  const found = fullNodesMap.value.get(nodeId) ?? allNodesMap.value.get(nodeId)
  if (found) {
    moveDialogNode.value = found
    moveDialogOpen.value = true
  }
}

function getFullSiblings(parentId: string | null): KnowledgeTreeNode[] {
  if (!parentId) return effectiveFullRootNodes.value
  return fullNodesMap.value.get(parentId)?.children ?? []
}

async function handleMoveStep(node: KnowledgeTreeNode, delta: -1 | 1) {
  if (!canMove.value || movingBusy.value || appliedKeyword.value) return
  const visibleSiblings = node.parentId
    ? (allNodesMap.value.get(node.parentId)?.children ?? [])
    : (tree.value?.nodes ?? [])
  const visibleIdx = visibleSiblings.findIndex((s) => s.id === node.id)
  if (visibleIdx < 0) return
  const swapTarget = visibleSiblings[visibleIdx + delta]
  if (!swapTarget) return

  // 基于全量（含隐藏已停用节点）兄弟列表换算目标序号，防止隐藏停用节点导致“下移无反应”或错位
  const fullSiblings = getFullSiblings(node.parentId)
  const remaining = fullSiblings.filter((s) => s.id !== node.id)
  const swapIdx = remaining.findIndex((s) => s.id === swapTarget.id)
  if (swapIdx < 0) return
  const targetIndex = delta > 0 ? swapIdx + 1 : swapIdx

  await executeMove(node, node.parentId, targetIndex)
}

async function handleDropMove(
  sourceNode: KnowledgeTreeNode,
  targetNode: KnowledgeTreeNode,
  position: DropPosition,
) {
  draggingNode.value = null
  rootDropActive.value = false
  if (!canMove.value || movingBusy.value || appliedKeyword.value) return

  const fullSource = fullNodesMap.value.get(sourceNode.id) ?? sourceNode
  const fullTarget = fullNodesMap.value.get(targetNode.id) ?? targetNode

  if (position === 'inside') {
    if (!canMoveNodeToParent(fullSource, fullTarget)) return
    const nextExpanded = new Set(expandedIds.value)
    nextExpanded.add(fullTarget.id)
    expandedIds.value = nextExpanded
    await executeMove(fullSource, fullTarget.id, fullTarget.children.length)
    return
  }

  const targetParentId = fullTarget.parentId
  const targetParent = targetParentId ? (fullNodesMap.value.get(targetParentId) ?? null) : null
  if (!canMoveNodeToParent(fullSource, targetParent)) return

  const fullSiblings = getFullSiblings(targetParentId)
  const remaining = fullSiblings.filter((n) => n.id !== fullSource.id)
  const targetIdx = remaining.findIndex((n) => n.id === fullTarget.id)
  if (targetIdx < 0) return
  const insertIdx = position === 'before' ? targetIdx : targetIdx + 1
  await executeMove(fullSource, targetParentId, insertIdx)
}

async function handleRootDrop(event: DragEvent) {
  event.preventDefault()
  rootDropActive.value = false
  const source = draggingNode.value
  draggingNode.value = null
  if (!source || !canMove.value || movingBusy.value || appliedKeyword.value) return
  const fullSource = fullNodesMap.value.get(source.id) ?? source
  await executeMove(fullSource, null, effectiveFullRootNodes.value.length)
}

async function executeMove(
  node: KnowledgeTreeNode,
  targetParentId: string | null,
  targetIndex: number,
) {
  const cid = courseId.value
  if (!cid) return
  movingBusy.value = true
  bannerError.value = ''
  try {
    const moved = await moveKnowledgePointApi(cid, node.id, {
      version: node.version,
      targetParentId,
      targetIndex,
    })
    if (unmounted || courseId.value !== cid) return
    selectedNodeId.value = moved.id
    selectedDetail.value = moved
    if (moved.parentId) {
      const nextExpanded = new Set(expandedIds.value)
      nextExpanded.add(moved.parentId)
      expandedIds.value = nextExpanded
    }
    await loadTree(true)
  } catch (err) {
    if (unmounted || courseId.value !== cid) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        await courseContext.loadCourse(cid)
        bannerError.value = err.message || '课程已归档，当前处于只读状态。'
      } else if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        bannerError.value =
          err.message || '目录已被其他教师更新，已为您刷新最新目录，请核对后重试。'
        await loadTree(true, { preserveBanner: true })
      } else if (
        err.businessCode === KNOWLEDGE_POINT_DUPLICATE_NAME_CODE ||
        err.businessCode === KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE
      ) {
        bannerError.value = err.message || '目标位置不符合目录规则，移动未生效。'
      } else {
        bannerError.value = err.message || '调整位置失败，请重试'
      }
    } else {
      bannerError.value = err instanceof Error && err.message ? err.message : '调整位置失败'
    }
  } finally {
    movingBusy.value = false
  }
}

async function handleNodeSaved(saved: KnowledgePointDetail) {
  selectedNodeId.value = saved.id
  selectedDetail.value = saved
  if (saved.parentId) {
    const nextExpanded = new Set(expandedIds.value)
    nextExpanded.add(saved.parentId)
    expandedIds.value = nextExpanded
  }
  await loadTree(true)
}

async function handleNodeDeleted(deletedId: string) {
  if (selectedNodeId.value === deletedId) {
    selectedNodeId.value = null
    selectedDetail.value = null
    mobilePane.value = 'tree'
  }
  await loadTree(false)
}

async function handleImported() {
  if (courseId.value) {
    await loadTree(true)
  }
}

async function handleCourseStatusChanged() {
  if (courseId.value) {
    await courseContext.loadCourse(courseId.value)
    await loadTree(true)
  }
}

function handleBeforeUnload(event: BeforeUnloadEvent) {
  if (hasUnsavedChanges.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

onBeforeRouteLeave(() => {
  if (prereqDirty.value) {
    if (typeof window !== 'undefined' && typeof window.confirm === 'function') {
      const ok = window.confirm('前置知识点修改尚未保存，确定离开当前页面吗？')
      if (!ok) return false
      prereqDirty.value = false
    }
  }
  return true
})

onBeforeRouteUpdate(() => {
  if (prereqDirty.value) {
    if (typeof window !== 'undefined' && typeof window.confirm === 'function') {
      const ok = window.confirm('前置知识点修改尚未保存，确定切换课程吗？')
      if (!ok) return false
      prereqDirty.value = false
    }
  }
  return true
})

watch(
  courseId,
  (nextId) => {
    abortRequests()
    treeSeq += 1
    fullSeq += 1
    detailSeq += 1
    tree.value = null
    fullRootNodes.value = []
    fullNodesFlat.value = []
    selectedNodeId.value = null
    selectedDetail.value = null
    searchInput.value = ''
    appliedKeyword.value = ''
    includeArchived.value = false
    expandedIds.value = new Set()
    treeError.value = ''
    detailError.value = ''
    bannerError.value = ''
    pendingSwitchNodeId.value = null
    prereqDirty.value = false
    mobilePane.value = 'tree'
    if (!formDirty.value) {
      formOpen.value = false
    }
    moveDialogOpen.value = false
    importDialogOpen.value = false
    if (nextId && canList.value) {
      loadTree(false)
    }
  },
  { immediate: true },
)

onMounted(() => {
  if (typeof window !== 'undefined') {
    window.addEventListener('beforeunload', handleBeforeUnload)
  }
})

onBeforeUnmount(() => {
  unmounted = true
  if (typeof window !== 'undefined') {
    window.removeEventListener('beforeunload', handleBeforeUnload)
  }
  abortRequests()
})
</script>

<template>
  <div v-if="course" class="flex flex-col gap-4" data-testid="course-knowledge-view">
    <!-- Archived course read-only notice -->
    <Alert v-if="!writable" variant="accent" data-testid="knowledge-archived-readonly-alert">
      <Lock />
      <AlertTitle>归档课程只读模式</AlertTitle>
      <AlertDescription>
        当前课程已归档，知识点目录与前置关系仅支持查阅，禁止新增、编辑、移动、停用/恢复或删除。
      </AlertDescription>
    </Alert>

    <Alert v-if="bannerError" variant="destructive" data-testid="knowledge-banner-error">
      <AlertCircle />
      <AlertTitle>操作未生效</AlertTitle>
      <AlertDescription>{{ bannerError }}</AlertDescription>
    </Alert>

    <!-- Unsaved prerequisite switch confirmation -->
    <Alert v-if="pendingSwitchNodeId" variant="destructive" data-testid="kp-prereq-discard-alert">
      <AlertCircle />
      <AlertTitle>前置知识点修改尚未保存</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>切换节点将丢失当前未保存的前置关系修改，确定放弃并切换吗？</span>
        <div class="flex items-center gap-2">
          <Button type="button" size="sm" variant="outline" @click="pendingSwitchNodeId = null">
            继续编辑
          </Button>
          <Button
            type="button"
            size="sm"
            variant="destructive"
            data-testid="kp-prereq-confirm-discard"
            @click="confirmDiscardPrereqAndSwitch"
          >
            放弃并切换
          </Button>
        </div>
      </AlertDescription>
    </Alert>

    <Alert v-if="!canList" variant="destructive" data-testid="knowledge-no-permission">
      <AlertCircle />
      <AlertTitle>缺少目录查询权限</AlertTitle>
      <AlertDescription>
        当前账号未授予 `course:knowledge:list` 权限，无法查看课程知识点目录。
      </AlertDescription>
    </Alert>

    <!-- Master-Detail Layout (desktop: 2 columns; < lg: single-column switch via mobilePane) -->
    <div v-else class="grid gap-4 lg:grid-cols-[minmax(300px,380px)_1fr] lg:items-start">
      <!-- Left pane: Directory Tree -->
      <Card
        :class="['flex-col overflow-hidden', mobilePane === 'detail' ? 'hidden lg:flex' : 'flex']"
        data-testid="knowledge-tree-pane"
      >
        <CardHeader class="flex flex-col gap-3 border-b border-border pb-3">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <GitFork class="size-4 text-primary" aria-hidden="true" />
              <CardTitle class="text-base">课程目录</CardTitle>
              <Badge
                v-if="tree"
                variant="outline"
                class="text-[11px]"
                data-testid="knowledge-tree-count"
              >
                {{ tree.chapterCount }} 章 · {{ tree.pointCount }} 点
              </Badge>
            </div>
            <div v-if="canCreate || canImport" class="flex flex-wrap items-center gap-1.5">
              <Button
                v-if="canImport"
                type="button"
                variant="outline"
                size="sm"
                data-testid="kp-import-btn"
                @click="importDialogOpen = true"
              >
                <Upload />
                <span>导入 Excel</span>
              </Button>
              <Button
                v-if="canCreate"
                type="button"
                variant="outline"
                size="sm"
                data-testid="kp-create-chapter-btn"
                @click="openCreateForm('CHAPTER', null)"
              >
                <FolderPlus />
                <span>新建章节</span>
              </Button>
              <Button
                v-if="canCreate"
                type="button"
                size="sm"
                data-testid="kp-create-point-btn"
                @click="openCreateForm('POINT', null)"
              >
                <Plus />
                <span>新建知识点</span>
              </Button>
            </div>
          </div>

          <!-- Search bar -->
          <form class="flex items-center gap-1.5" @submit.prevent="handleSearchSubmit">
            <div class="relative flex-1">
              <Search
                class="pointer-events-none absolute top-1/2 left-2.5 size-3.5 -translate-y-1/2 text-muted-foreground"
              />
              <Input
                v-model="searchInput"
                class="h-8 pl-8 pr-7 text-xs"
                placeholder="按名称搜索章节或知识点..."
                data-testid="kp-search-input"
              />
              <button
                v-if="searchInput || appliedKeyword"
                type="button"
                class="absolute top-1/2 right-2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                aria-label="清空搜索"
                data-testid="kp-search-clear"
                @click="clearSearch"
              >
                <X class="size-3.5" />
              </button>
            </div>
            <Button
              type="submit"
              variant="secondary"
              size="sm"
              class="h-8"
              data-testid="kp-search-submit"
            >
              搜索
            </Button>
          </form>

          <!-- Tree toolbar: archived toggle & expand/collapse -->
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <label class="inline-flex cursor-pointer items-center gap-1.5 text-muted-foreground">
              <input
                type="checkbox"
                :checked="includeArchived"
                data-testid="kp-toggle-archived"
                class="size-3.5 accent-primary"
                @change="handleToggleArchived"
              />
              <span>
                显示已停用
                <template v-if="tree && tree.archivedCount > 0">
                  （{{ tree.archivedCount }}）
                </template>
              </span>
            </label>
            <div class="flex items-center gap-1">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                class="h-6 px-1.5 text-xs"
                @click="expandAll"
              >
                <ChevronsUpDown class="size-3" />
                <span>展开</span>
              </Button>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                class="h-6 px-1.5 text-xs"
                @click="collapseAll"
              >
                <ChevronsDownUp class="size-3" />
                <span>折叠</span>
              </Button>
            </div>
          </div>
        </CardHeader>

        <CardContent class="flex flex-col gap-2 pt-3">
          <!-- Loading state -->
          <div
            v-if="treeLoading && !tree"
            class="flex flex-col gap-2"
            data-testid="knowledge-tree-loading"
          >
            <div class="h-8 animate-pulse rounded-md bg-muted/60" />
            <div class="h-8 animate-pulse rounded-md bg-muted/50" />
            <div class="h-8 animate-pulse rounded-md bg-muted/40" />
          </div>

          <!-- Error state -->
          <Alert v-else-if="treeError" variant="destructive" data-testid="knowledge-tree-error">
            <AlertCircle />
            <AlertTitle>加载失败</AlertTitle>
            <AlertDescription class="flex items-center justify-between gap-2">
              <span>{{ treeError }}</span>
              <Button type="button" variant="outline" size="sm" @click="loadTree(true)">
                <RefreshCw />
                <span>重试</span>
              </Button>
            </AlertDescription>
          </Alert>

          <!-- All nodes archived & hidden -->
          <div
            v-else-if="tree && tree.nodes.length === 0 && !appliedKeyword && tree.archivedCount > 0"
            class="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border px-4 py-8 text-center"
            data-testid="knowledge-tree-all-archived"
          >
            <GitFork class="size-8 text-muted-foreground/50" />
            <p class="text-sm font-medium text-foreground">
              当前仅存在 {{ tree.archivedCount }} 个已停用知识点
            </p>
            <p class="text-xs text-muted-foreground">
              已停用节点默认隐藏，可勾选“显示已停用”查看或恢复使用。
            </p>
            <Button
              type="button"
              size="sm"
              variant="outline"
              data-testid="kp-show-archived-quick-btn"
              @click="handleToggleArchived"
            >
              显示已停用节点
            </Button>
          </div>

          <!-- Empty directory / search empty state -->
          <div
            v-else-if="tree && tree.nodes.length === 0"
            class="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border px-4 py-8 text-center"
            data-testid="knowledge-tree-empty"
          >
            <GitFork class="size-8 text-muted-foreground/50" />
            <p class="text-sm font-medium text-foreground">
              {{ appliedKeyword ? '未找到匹配的章节或知识点' : '当前课程尚未建立知识点目录' }}
            </p>
            <p class="text-xs text-muted-foreground">
              {{
                appliedKeyword
                  ? '请尝试更换关键词，或切换“显示已停用”查看停用节点。'
                  : '可以直接在根层新建知识点，或按章节逐级组织最多三级目录。'
              }}
            </p>
            <div v-if="!appliedKeyword && canCreate" class="mt-2 flex items-center gap-2">
              <Button
                type="button"
                size="sm"
                variant="outline"
                @click="openCreateForm('CHAPTER', null)"
              >
                新建章节
              </Button>
              <Button type="button" size="sm" @click="openCreateForm('POINT', null)">
                新建根层知识点
              </Button>
            </div>
          </div>

          <!-- Tree nodes -->
          <div v-else-if="tree" class="flex flex-col gap-0.5" data-testid="knowledge-tree-list">
            <p v-if="appliedKeyword" class="mb-1 text-xs text-muted-foreground">
              共命中
              {{ tree.matchedCount }} 个节点（搜索筛选时请使用“移动”按钮或清空搜索后拖拽排序）
            </p>
            <KnowledgeTreeItem
              v-for="(rootNode, idx) in tree.nodes"
              :key="rootNode.id"
              :node="rootNode"
              :siblings-count="tree.nodes.length"
              :sibling-index="idx"
              :selected-id="selectedNodeId"
              :expanded-ids="expandedIds"
              :writable="writable"
              :can-create="canCreate"
              :can-move="canMove"
              :disable-inline-reorder="Boolean(appliedKeyword)"
              :dragging-node="draggingNode"
              :all-nodes-map="allNodesMap"
              :show-full-path="Boolean(appliedKeyword)"
              @select="handleSelectNode"
              @toggle-expand="handleToggleExpand"
              @create-child="(parent) => openCreateForm('POINT', parent)"
              @move-step="handleMoveStep"
              @open-move-dialog="openMoveDialogByNode"
              @drag-start="(node) => (draggingNode = node)"
              @drag-end="
                () => {
                  draggingNode = null
                  rootDropActive = false
                }
              "
              @drop-move="handleDropMove"
            />

            <!-- Drop zone to move nested node to root level -->
            <div
              v-if="draggingNode && draggingNode.parentId !== null && canMove && !appliedKeyword"
              data-testid="kp-root-dropzone"
              :class="[
                'mt-2 rounded-lg border border-dashed px-3 py-2 text-center text-xs transition-colors',
                rootDropActive
                  ? 'border-primary bg-primary/10 text-foreground'
                  : 'border-border text-muted-foreground',
              ]"
              @dragover.prevent="rootDropActive = true"
              @dragleave="rootDropActive = false"
              @drop="handleRootDrop"
            >
              拖放到此处以移动到课程根目录（第一级）
            </div>
          </div>
        </CardContent>
      </Card>

      <!-- Right pane: Selected Node Detail -->
      <div
        :class="[mobilePane === 'tree' ? 'hidden lg:block' : 'block']"
        data-testid="knowledge-detail-pane"
      >
        <Alert v-if="!canQuery" variant="destructive" data-testid="knowledge-detail-no-permission">
          <AlertCircle />
          <AlertTitle>缺少节点详情查询权限</AlertTitle>
          <AlertDescription>
            当前账号未授予 `course:knowledge:query` 权限，无法查看知识点详情。
          </AlertDescription>
        </Alert>
        <div
          v-else-if="detailLoading && !selectedDetail"
          class="h-64 animate-pulse rounded-xl border border-border bg-muted/40"
        />
        <Alert v-else-if="detailError" variant="destructive" data-testid="knowledge-detail-error">
          <AlertCircle />
          <AlertTitle>无法加载节点详情</AlertTitle>
          <AlertDescription class="flex items-center justify-between gap-2">
            <span>{{ detailError }}</span>
            <Button
              v-if="selectedNodeId"
              type="button"
              variant="outline"
              size="sm"
              @click="loadDetail(selectedNodeId)"
            >
              重试
            </Button>
          </AlertDescription>
        </Alert>
        <KnowledgePointDetailPanel
          v-else-if="selectedDetail"
          :course-id="course.id"
          :detail="selectedDetail"
          :all-nodes-flat="effectiveFullNodesFlat"
          show-back-button
          @back="mobilePane = 'tree'"
          @edit="openEditForm"
          @open-move="openMoveDialogById"
          @select-node="handleSelectNode"
          @updated="handleNodeSaved"
          @deleted="handleNodeDeleted"
          @prereq-dirty-change="(dirty) => (prereqDirty = dirty)"
          @forbidden="(msg) => courseContext.markForbidden(msg)"
          @status-changed="handleCourseStatusChanged"
        />
        <Card v-else class="border-dashed" data-testid="knowledge-detail-empty">
          <CardContent class="flex flex-col items-center gap-2 py-14 text-center text-sm">
            <GitFork class="size-8 text-muted-foreground/40" />
            <p class="font-medium text-foreground">请选择左侧目录节点查看详情</p>
            <p class="text-xs text-muted-foreground">
              选中知识点后可查看或编辑教学属性、配置前置知识点、停用/恢复或删除未引用节点。
            </p>
          </CardContent>
        </Card>
      </div>
    </div>

    <!-- Create / Edit Sheet -->
    <KnowledgePointFormSheet
      v-model:open="formOpen"
      :mode="formMode"
      :course-id="course.id"
      :default-node-type="formDefaultType"
      :default-parent="formDefaultParent"
      :node="formEditingNode"
      :available-parent-chapters="availableParentChapters"
      @saved="handleNodeSaved"
      @refreshed="(latest) => (selectedDetail = latest)"
      @dirty-change="(dirty) => (formDirty = dirty)"
      @forbidden="(msg) => courseContext.markForbidden(msg)"
      @status-changed="handleCourseStatusChanged"
    />

    <!-- Move Dialog -->
    <KnowledgePointMoveDialog
      v-model:open="moveDialogOpen"
      :course-id="course.id"
      :node="moveDialogNode"
      :all-nodes-flat="effectiveFullNodesFlat"
      :root-nodes="effectiveFullRootNodes"
      @moved="handleNodeSaved"
      @forbidden="(msg) => courseContext.markForbidden(msg)"
      @status-changed="handleCourseStatusChanged"
    />

    <!-- Excel Import Dialog -->
    <KnowledgePointImportDialog
      v-model:open="importDialogOpen"
      :course-id="course.id"
      :course-name="course.name"
      :class-name="course.className"
      :writable="writable"
      @imported="handleImported"
      @forbidden="(msg) => courseContext.markForbidden(msg)"
      @status-changed="handleCourseStatusChanged"
    />
  </div>
</template>

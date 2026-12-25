<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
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
  X,
} from 'lucide-vue-next'
import {
  fetchKnowledgePointDetailApi,
  fetchKnowledgeTreeApi,
  moveKnowledgePointApi,
} from '@/api/courseKnowledge'
import KnowledgePointDetailPanel from '@/components/courses/KnowledgePointDetailPanel.vue'
import KnowledgePointFormSheet from '@/components/courses/KnowledgePointFormSheet.vue'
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
const unfilteredRootNodes = ref<KnowledgeTreeNode[]>([])
const unfilteredNodesFlat = ref<KnowledgeTreeNode[]>([])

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

let treeSeq = 0
let detailSeq = 0
let treeAbort: AbortController | null = null
let detailAbort: AbortController | null = null
let unmounted = false

const writable = computed(() => {
  if (!course.value) return false
  if (course.value.status === 'ARCHIVED') return false
  return tree.value ? tree.value.writable : true
})

const canList = computed(() => hasPermission('course:knowledge:list'))
const canCreate = computed(() => writable.value && hasPermission('course:knowledge:create'))
const canMove = computed(() => writable.value && hasPermission('course:knowledge:move'))

const visibleNodesFlat = computed(() => flattenKnowledgeTree(tree.value?.nodes ?? []))

const allNodesMap = computed(() => {
  const map = new Map<string, KnowledgeTreeNode>()
  for (const node of visibleNodesFlat.value) {
    map.set(node.id, node)
  }
  return map
})

const availableParentChapters = computed(() => {
  const source =
    unfilteredNodesFlat.value.length > 0 ? unfilteredNodesFlat.value : visibleNodesFlat.value
  return source.filter((n) => n.nodeType === 'CHAPTER')
})

function abortRequests() {
  treeAbort?.abort()
  treeAbort = null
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

async function loadTree(preserveSelection = true) {
  const cid = courseId.value
  if (!cid || !canList.value) return

  treeAbort?.abort()
  const controller = new AbortController()
  treeAbort = controller
  const seq = ++treeSeq

  treeLoading.value = true
  treeError.value = ''
  bannerError.value = ''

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

    if (!appliedKeyword.value) {
      unfilteredRootNodes.value = data.nodes
      unfilteredNodesFlat.value = flattenKnowledgeTree(data.nodes)
    }

    // Auto-expand chapters on first load or when searching
    if (appliedKeyword.value || expandedIds.value.size === 0) {
      expandedIds.value = collectAllChapterIds(data.nodes)
    }

    const flat = flattenKnowledgeTree(data.nodes)
    if (
      preserveSelection &&
      selectedNodeId.value &&
      flat.some((n) => n.id === selectedNodeId.value)
    ) {
      await loadDetail(selectedNodeId.value)
    } else if (flat.length > 0) {
      const firstId = flat[0]!.id
      selectedNodeId.value = firstId
      await loadDetail(firstId)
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
  if (!cid || !pointId) return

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

async function ensureUnfilteredNodesLoaded() {
  const cid = courseId.value
  if (!cid || !appliedKeyword.value) return
  try {
    const full = await fetchKnowledgeTreeApi(cid, { includeArchived: includeArchived.value })
    if (unmounted || courseId.value !== cid) return
    unfilteredRootNodes.value = full.nodes
    unfilteredNodesFlat.value = flattenKnowledgeTree(full.nodes)
  } catch {
    // fallback to currently visible nodes
  }
}

function handleSelectNode(nodeId: string) {
  selectedNodeId.value = nodeId
  mobilePane.value = 'detail'
  loadDetail(nodeId)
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
  await ensureUnfilteredNodesLoaded()
  formMode.value = 'create'
  formDefaultType.value = type
  formDefaultParent.value = parent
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
  await ensureUnfilteredNodesLoaded()
  const freshNode = unfilteredNodesFlat.value.find((n) => n.id === node.id) ?? node
  moveDialogNode.value = freshNode
  moveDialogOpen.value = true
}

async function openMoveDialogById(nodeId: string) {
  await ensureUnfilteredNodesLoaded()
  const found =
    unfilteredNodesFlat.value.find((n) => n.id === nodeId) ??
    visibleNodesFlat.value.find((n) => n.id === nodeId)
  if (found) {
    moveDialogNode.value = found
    moveDialogOpen.value = true
  }
}

async function handleMoveStep(node: KnowledgeTreeNode, delta: -1 | 1) {
  if (!canMove.value || movingBusy.value) return
  const siblings = node.parentId
    ? (allNodesMap.value.get(node.parentId)?.children ?? [])
    : (tree.value?.nodes ?? [])
  const idx = siblings.findIndex((s) => s.id === node.id)
  if (idx < 0) return
  const targetIndex = idx + delta
  if (targetIndex < 0 || targetIndex >= siblings.length) return

  await executeMove(node, node.parentId, targetIndex)
}

async function handleDropMove(
  sourceNode: KnowledgeTreeNode,
  targetNode: KnowledgeTreeNode,
  position: DropPosition,
) {
  draggingNode.value = null
  rootDropActive.value = false
  if (!canMove.value || movingBusy.value) return

  if (position === 'inside') {
    if (!canMoveNodeToParent(sourceNode, targetNode)) return
    const nextExpanded = new Set(expandedIds.value)
    nextExpanded.add(targetNode.id)
    expandedIds.value = nextExpanded
    await executeMove(sourceNode, targetNode.id, targetNode.children.length)
    return
  }

  const targetParentId = targetNode.parentId
  const targetParent = targetParentId ? (allNodesMap.value.get(targetParentId) ?? null) : null
  if (!canMoveNodeToParent(sourceNode, targetParent)) return

  const siblings = targetParent ? targetParent.children : (tree.value?.nodes ?? [])
  const remaining = siblings.filter((n) => n.id !== sourceNode.id)
  const targetIdx = remaining.findIndex((n) => n.id === targetNode.id)
  if (targetIdx < 0) return
  const insertIdx = position === 'before' ? targetIdx : targetIdx + 1
  await executeMove(sourceNode, targetParentId, insertIdx)
}

async function handleRootDrop(event: DragEvent) {
  event.preventDefault()
  rootDropActive.value = false
  const source = draggingNode.value
  draggingNode.value = null
  if (!source || !canMove.value || movingBusy.value) return
  const rootCount = tree.value?.nodes.length ?? 0
  await executeMove(source, null, rootCount)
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
        bannerError.value = err.message || '目录已被其他教师更新，正在为您刷新最新目录。'
        await loadTree(true)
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

async function handleCourseStatusChanged() {
  if (courseId.value) {
    await courseContext.loadCourse(courseId.value)
    await loadTree(true)
  }
}

watch(
  courseId,
  (nextId) => {
    abortRequests()
    treeSeq += 1
    detailSeq += 1
    tree.value = null
    unfilteredRootNodes.value = []
    unfilteredNodesFlat.value = []
    selectedNodeId.value = null
    selectedDetail.value = null
    searchInput.value = ''
    appliedKeyword.value = ''
    includeArchived.value = false
    expandedIds.value = new Set()
    treeError.value = ''
    detailError.value = ''
    bannerError.value = ''
    mobilePane.value = 'tree'
    formOpen.value = false
    moveDialogOpen.value = false
    if (nextId && canList.value) {
      loadTree(false)
    }
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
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

    <Alert v-if="!canList" variant="destructive" data-testid="knowledge-no-permission">
      <AlertCircle />
      <AlertTitle>缺少目录查询权限</AlertTitle>
      <AlertDescription
        >当前账号未授予 `course:knowledge:list` 权限，无法查看课程知识点目录。</AlertDescription
      >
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
            <div v-if="canCreate" class="flex items-center gap-1.5">
              <Button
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

          <!-- Empty directory state -->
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
              共命中 {{ tree.matchedCount }} 个节点（已展开所属路径）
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
              v-if="draggingNode && draggingNode.parentId !== null && canMove"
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
        <div
          v-if="detailLoading && !selectedDetail"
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
          :all-nodes-flat="unfilteredNodesFlat.length > 0 ? unfilteredNodesFlat : visibleNodesFlat"
          show-back-button
          @back="mobilePane = 'tree'"
          @edit="openEditForm"
          @open-move="openMoveDialogById"
          @select-node="handleSelectNode"
          @updated="handleNodeSaved"
          @deleted="handleNodeDeleted"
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
      @forbidden="(msg) => courseContext.markForbidden(msg)"
      @status-changed="handleCourseStatusChanged"
    />

    <!-- Move Dialog -->
    <KnowledgePointMoveDialog
      v-model:open="moveDialogOpen"
      :course-id="course.id"
      :node="moveDialogNode"
      :all-nodes-flat="unfilteredNodesFlat.length > 0 ? unfilteredNodesFlat : visibleNodesFlat"
      :root-nodes="unfilteredRootNodes.length > 0 ? unfilteredRootNodes : (tree?.nodes ?? [])"
      @moved="handleNodeSaved"
      @forbidden="(msg) => courseContext.markForbidden(msg)"
      @status-changed="handleCourseStatusChanged"
    />
  </div>
</template>

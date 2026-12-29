<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  AlertCircle,
  CheckCircle2,
  Download,
  FileText,
  Loader2,
  Pencil,
  Plus,
  RefreshCw,
  Replace,
  Search,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  Undo2,
} from 'lucide-vue-next'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import {
  confirmHiddenContentApi,
  deleteMaterialApi,
  fetchMaterialOriginalBlobApi,
  fetchMaterialsApi,
  fetchMaterialQuotaApi,
  restoreMaterialApi,
} from '@/api/materials'
import MaterialDetailSheet from '@/components/materials/MaterialDetailSheet.vue'
import MaterialEditSheet from '@/components/materials/MaterialEditSheet.vue'
import MaterialReplaceSheet from '@/components/materials/MaterialReplaceSheet.vue'
import MaterialUploadSheet from '@/components/materials/MaterialUploadSheet.vue'
import IndexProgressPanel from '@/components/rag/IndexProgressPanel.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { usePermission } from '@/composables/usePermission'
import { useCourseContextStore } from '@/stores/courseContext'
import { flattenKnowledgeTree, type KnowledgeTreeNode } from '@/types/courseKnowledge'
import {
  MATERIAL_CATEGORY_LABELS,
  MATERIAL_CATEGORY_OPTIONS,
  MATERIAL_ERROR_CODES,
  MATERIAL_FORMAT_LABELS,
  MATERIAL_HIDDEN_STATUS_LABELS,
  MATERIAL_INDEX_STATUS_LABELS,
  MATERIAL_VISIBILITY_LABELS,
  type MaterialCategory,
  type MaterialIndexStatus,
  type MaterialListItem,
  type MaterialQuota,
  type MaterialVersionSummary,
  type MaterialView,
  type MaterialVisibility,
} from '@/types/material'
import { formatDateTime } from '@/utils/date'
import {
  describeMaterialError,
  formatFileSize,
  isMaterialInvalidationCode,
  triggerBlobDownload,
} from '@/utils/materialFiles'
import { isApiError } from '@/utils/request'

type ConfirmKind = 'delete' | 'restore' | 'confirm-hidden'

interface ConfirmState {
  kind: ConfirmKind
  item: MaterialListItem
  title: string
  message: string
  confirmLabel: string
  busy: boolean
  error: string
}

const route = useRoute()
const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()

const courseId = computed(() => String(route.params.courseId ?? ''))
const course = computed(() => courseContext.currentCourse)
const isCourseWritable = computed(() => course.value?.status !== 'ARCHIVED')

const canQuery = computed(() => hasPermission('course:material:query'))
const canUpload = computed(() => hasPermission('course:material:upload'))
const canUpdate = computed(() => hasPermission('course:material:update'))
const canReplace = computed(() => hasPermission('course:material:replace'))
const canDelete = computed(() => hasPermission('course:material:delete'))
const canRestore = computed(() => hasPermission('course:material:restore'))
const canDownload = computed(() => hasPermission('course:material:download'))
const canViewIndex = computed(() => hasPermission('course:rag:list'))
const canRebuildIndex = computed(() => hasPermission('course:rag:rebuild'))
const canRetryIndex = computed(() => hasPermission('course:rag:retry'))
const canCancelIndex = computed(() => hasPermission('course:rag:cancel'))
const canExcludeIndex = computed(() => hasPermission('course:rag:exclude'))

const viewTabs: Array<{ value: MaterialView; label: string }> = [
  { value: 'all', label: '全部' },
  { value: 'processing', label: '处理中' },
  { value: 'failed', label: '索引失败' },
  { value: 'trash', label: '回收站' },
]

const activeView = ref<MaterialView>('all')
const keyword = ref('')
const category = ref<MaterialCategory | ''>('')
const visibility = ref<MaterialVisibility | ''>('')
const indexStatus = ref<MaterialIndexStatus | ''>('')
const knowledgePointId = ref('')
const pageNo = ref(1)
const pageSize = 20
const total = ref(0)

const items = ref<MaterialListItem[]>([])
const quota = ref<MaterialQuota | null>(null)
const allNodesFlat = ref<KnowledgeTreeNode[]>([])

const listLoading = ref(false)
const quotaLoading = ref(false)
const knowledgeLoading = ref(false)
const listError = ref('')
const quotaError = ref('')
const knowledgeError = ref('')
const listNotice = ref('')
const listActionError = ref('')
const downloadingId = ref('')
const forbidden = ref(false)
const forbiddenMessage = ref('')

const uploadOpen = ref(false)
const uploadSuccessCount = ref(0)
const editOpen = ref(false)
const editMaterialId = ref<string | null>(null)
const replaceOpen = ref(false)
const replaceRefreshing = ref(false)
const replaceTarget = ref<MaterialListItem | null>(null)
const detailOpen = ref(false)
const detailMaterialId = ref<string | null>(null)
const confirmState = ref<ConfirmState | null>(null)

let listSeq = 0
let quotaSeq = 0
let knowledgeSeq = 0
let downloadAbort: AbortController | null = null
let listAbort: AbortController | null = null
let quotaAbort: AbortController | null = null
let knowledgeAbort: AbortController | null = null
let downloadSeq = 0
let replaceRefreshSeq = 0
let unmounted = false

const knowledgePoints = computed(() =>
  allNodesFlat.value.filter((node) => node.nodeType === 'POINT'),
)

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

const quotaPercent = computed(() => {
  if (!quota.value || quota.value.quotaBytes <= 0) return 0
  return Math.min(100, Math.round((quota.value.usedBytes / quota.value.quotaBytes) * 100))
})

function abortList() {
  if (listAbort) {
    listAbort.abort()
    listAbort = null
  }
  listSeq += 1
}

function abortQuota() {
  if (quotaAbort) {
    quotaAbort.abort()
    quotaAbort = null
  }
  quotaSeq += 1
}

function abortKnowledge() {
  if (knowledgeAbort) {
    knowledgeAbort.abort()
    knowledgeAbort = null
  }
  knowledgeSeq += 1
}

function abortDownload() {
  if (downloadAbort) {
    downloadAbort.abort()
    downloadAbort = null
  }
  downloadSeq += 1
  downloadingId.value = ''
}

function invalidateReplaceRefresh() {
  replaceRefreshSeq += 1
  replaceRefreshing.value = false
}

function handleForbidden(message?: string) {
  forbidden.value = true
  forbiddenMessage.value = message || '无权访问该课程资料，或已不再具备课程访问权限（403）'
  abortList()
  abortQuota()
  abortKnowledge()
  abortDownload()
  invalidateReplaceRefresh()
  replaceOpen.value = false
  replaceTarget.value = null
  items.value = []
  total.value = 0
  quota.value = null
  allNodesFlat.value = []
  listLoading.value = false
  quotaLoading.value = false
  knowledgeLoading.value = false
  listError.value = ''
  quotaError.value = ''
  uploadOpen.value = false
  editOpen.value = false
  detailOpen.value = false
  confirmState.value = null
}

async function loadMaterials(options: { isStale?: () => boolean } = {}): Promise<boolean> {
  if (!courseId.value || forbidden.value) return false
  abortList()
  const seq = listSeq
  const controller = new AbortController()
  listAbort = controller
  listLoading.value = true
  listError.value = ''
  try {
    const res = await fetchMaterialsApi(
      courseId.value,
      {
        view: activeView.value,
        keyword: keyword.value.trim() || undefined,
        category: category.value || undefined,
        visibility: visibility.value || undefined,
        indexStatus: indexStatus.value || undefined,
        knowledgePointId: knowledgePointId.value || undefined,
        pageNo: pageNo.value,
        pageSize,
      },
      controller.signal,
    )
    if (seq !== listSeq) return false
    if (options.isStale?.()) return false
    if (res.list.length === 0 && res.total > 0 && pageNo.value > 1) {
      pageNo.value = Math.max(1, Math.ceil(res.total / pageSize))
      return await loadMaterials(options)
    }
    items.value = res.list
    total.value = res.total
    return true
  } catch (err) {
    if (seq !== listSeq) return false
    if (isApiError(err) && err.kind === 'canceled') return false
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return false
    }
    if (options.isStale?.()) return false
    listError.value = describeMaterialError(err, '加载课程资料失败')
    if (isApiError(err) && isMaterialInvalidationCode(err.businessCode)) {
      items.value = []
      total.value = 0
    }
    return false
  } finally {
    if (seq === listSeq) {
      listLoading.value = false
      if (listAbort === controller) listAbort = null
    }
  }
}

async function loadQuota() {
  if (!courseId.value || forbidden.value) return
  abortQuota()
  const seq = quotaSeq
  const controller = new AbortController()
  quotaAbort = controller
  quotaLoading.value = true
  quotaError.value = ''
  try {
    const res = await fetchMaterialQuotaApi(courseId.value, controller.signal)
    if (seq !== quotaSeq) return
    quota.value = res
  } catch (err) {
    if (seq !== quotaSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    quota.value = null
    quotaError.value = describeMaterialError(err, '加载资料配额失败')
  } finally {
    if (seq === quotaSeq) {
      quotaLoading.value = false
      if (quotaAbort === controller) quotaAbort = null
    }
  }
}

async function loadKnowledgePoints() {
  if (!courseId.value || forbidden.value) return
  abortKnowledge()
  const seq = knowledgeSeq
  const controller = new AbortController()
  knowledgeAbort = controller
  knowledgeLoading.value = true
  knowledgeError.value = ''
  try {
    const tree = await fetchKnowledgeTreeApi(
      courseId.value,
      { includeArchived: true },
      controller.signal,
    )
    if (seq !== knowledgeSeq) return
    allNodesFlat.value = flattenKnowledgeTree(tree.nodes)
  } catch (err) {
    if (seq !== knowledgeSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    allNodesFlat.value = []
    knowledgeError.value = describeMaterialError(err, '加载知识点选项失败')
  } finally {
    if (seq === knowledgeSeq) {
      knowledgeLoading.value = false
      if (knowledgeAbort === controller) knowledgeAbort = null
    }
  }
}

function syncReplaceTarget() {
  if (!replaceTarget.value) return
  const latest = items.value.find((item) => item.id === replaceTarget.value?.id) ?? null
  replaceTarget.value = latest
  if (!latest) {
    replaceOpen.value = false
    invalidateReplaceRefresh()
  }
}

async function reloadAll() {
  await Promise.all([loadMaterials(), loadQuota()])
  syncReplaceTarget()
}

function refreshAll() {
  if (forbidden.value) return
  listActionError.value = ''
  void loadMaterials()
  void loadQuota()
  if (allNodesFlat.value.length === 0) {
    void loadKnowledgePoints()
  }
}

function applyFilters() {
  if (keyword.value.trim().length > 100) {
    listActionError.value = '搜索关键词不能超过 100 个字符'
    return
  }
  if (pageNo.value !== 1) {
    pageNo.value = 1
  }
  void loadMaterials()
}

function resetFilters() {
  keyword.value = ''
  category.value = ''
  visibility.value = ''
  indexStatus.value = ''
  knowledgePointId.value = ''
  pageNo.value = 1
  void loadMaterials()
}

function switchView(view: MaterialView) {
  if (activeView.value === view) return
  activeView.value = view
  pageNo.value = 1
  void loadMaterials()
}

function goToPage(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value || nextPage === pageNo.value) return
  pageNo.value = nextPage
  void loadMaterials()
}

function openUpload() {
  uploadSuccessCount.value = 0
  uploadOpen.value = true
}

function handleUploaded() {
  uploadSuccessCount.value += 1
  listNotice.value = `已成功上传 ${uploadSuccessCount.value} 份资料；可查看详情或刷新列表了解处理状态`
  void reloadAll()
}

function openDetail(item: MaterialListItem) {
  detailMaterialId.value = item.id
  detailOpen.value = true
}

function handleDetailChanged() {
  void reloadAll()
}

function openEdit(item: MaterialListItem) {
  editMaterialId.value = item.id
  editOpen.value = true
}

function handleEditUpdated() {
  editOpen.value = false
  listActionError.value = ''
  listNotice.value = '资料信息已更新'
  void reloadAll()
}

function openReplace(item: MaterialListItem) {
  invalidateReplaceRefresh()
  replaceTarget.value = item
  replaceOpen.value = true
}

function handleReplaceOpenChange(open: boolean) {
  replaceOpen.value = open
  if (!open) {
    invalidateReplaceRefresh()
  }
}

async function handleReplaceRefresh() {
  if (forbidden.value || !replaceOpen.value || !replaceTarget.value) return
  const refreshSeq = ++replaceRefreshSeq
  const targetId = replaceTarget.value.id
  const targetVersion = replaceTarget.value.version
  const targetCourseId = courseId.value
  const isStale = () =>
    unmounted ||
    refreshSeq !== replaceRefreshSeq ||
    !replaceOpen.value ||
    courseId.value !== targetCourseId ||
    replaceTarget.value?.id !== targetId ||
    replaceTarget.value?.version !== targetVersion
  replaceRefreshing.value = true
  const [listOk] = await Promise.all([loadMaterials({ isStale }), loadQuota()])
  if (isStale()) return
  replaceRefreshing.value = false
  if (!listOk || forbidden.value) {
    replaceRefreshSeq += 1
    replaceRefreshing.value = false
    replaceOpen.value = false
    replaceTarget.value = null
    if (!forbidden.value) {
      listActionError.value = '自动刷新最新资料版本失败，请手动刷新列表后重新打开替换（300901）'
    }
    return
  }
  syncReplaceTarget()
  if (!replaceTarget.value) {
    replaceRefreshSeq += 1
    replaceRefreshing.value = false
    replaceOpen.value = false
    listActionError.value = '刷新后未找到该资料记录，请手动刷新列表后重试（300901）'
  }
}

function handleReplaced() {
  replaceOpen.value = false
  invalidateReplaceRefresh()
  listActionError.value = ''
  listNotice.value = '已提交替换原件，新的候选版本已生成，等待后续检测与发布'
  void reloadAll()
}

function askDelete(item: MaterialListItem) {
  confirmState.value = {
    kind: 'delete',
    item,
    title: '删除资料到回收站',
    message: `确定将「${item.name}」移入回收站？回收站中的资料不可对学生开放，可后续恢复。`,
    confirmLabel: '移入回收站',
    busy: false,
    error: '',
  }
}

function askRestore(item: MaterialListItem) {
  confirmState.value = {
    kind: 'restore',
    item,
    title: '恢复资料',
    message: `确定恢复「${item.name}」？恢复后将重新执行隐藏内容检测并重置索引状态。`,
    confirmLabel: '确认恢复',
    busy: false,
    error: '',
  }
}

function askConfirmHidden(item: MaterialListItem) {
  if (!item.currentVersion) return
  confirmState.value = {
    kind: 'confirm-hidden',
    item,
    title: '确认隐藏内容',
    message: `当前版本（v${item.currentVersion.versionNo}）检测到隐藏页或演讲者备注。确认后表示教师已知晓隐藏内容，当前版本才可对全课开放。`,
    confirmLabel: '确认已知晓',
    busy: false,
    error: '',
  }
}

function closeConfirm() {
  if (confirmState.value?.busy) return
  confirmState.value = null
}

async function submitConfirm() {
  const state = confirmState.value
  if (!state || state.busy) return
  const targetCourseId = courseId.value
  state.busy = true
  state.error = ''
  try {
    if (state.kind === 'delete') {
      await deleteMaterialApi(targetCourseId, state.item.id, state.item.version)
    } else if (state.kind === 'restore') {
      await restoreMaterialApi(targetCourseId, state.item.id)
    } else {
      const versionId = state.item.currentVersion?.id
      if (!versionId) {
        state.error = '当前资料没有可确认隐藏内容的版本'
        return
      }
      await confirmHiddenContentApi(targetCourseId, state.item.id, versionId)
    }
    if (unmounted || courseId.value !== targetCourseId) return
    const message =
      state.kind === 'delete'
        ? '资料已移入回收站'
        : state.kind === 'restore'
          ? '资料已恢复，隐藏内容检测与索引状态将重新计算'
          : '已确认隐藏内容，当前版本满足对全课开放条件'
    if (confirmState.value === state) {
      confirmState.value = null
    }
    listActionError.value = ''
    listNotice.value = message
    await reloadAll()
  } catch (err) {
    if (unmounted || courseId.value !== targetCourseId) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.VERSION_CONFLICT) {
      if (confirmState.value === state) {
        confirmState.value = null
      }
      listActionError.value = ''
      listNotice.value = '数据已被其他操作修改，已刷新列表，请核对后重试（300901）'
      await reloadAll()
      return
    }
    if (confirmState.value === state) {
      state.error = describeMaterialError(err, '操作失败')
    }
    if (isApiError(err) && isMaterialInvalidationCode(err.businessCode)) {
      await reloadAll()
    }
  } finally {
    state.busy = false
  }
}

async function downloadRow(item: MaterialListItem) {
  if (!item.currentVersion || downloadingId.value) return
  listActionError.value = ''
  listNotice.value = ''
  const targetCourseId = courseId.value
  const seq = ++downloadSeq
  const controller = new AbortController()
  downloadAbort = controller
  downloadingId.value = item.id
  try {
    const { blob, fileName } = await fetchMaterialOriginalBlobApi(
      targetCourseId,
      item.id,
      item.currentVersion.id,
      item.currentVersion.originalFileName,
      controller.signal,
    )
    if (seq !== downloadSeq || unmounted || courseId.value !== targetCourseId) return
    triggerBlobDownload(blob, fileName)
    listNotice.value = `原件「${fileName}」已开始下载`
  } catch (err) {
    if (seq !== downloadSeq || unmounted || courseId.value !== targetCourseId) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    listActionError.value = describeMaterialError(err, '下载原件失败')
    if (isApiError(err) && isMaterialInvalidationCode(err.businessCode)) {
      void reloadAll()
    }
  } finally {
    if (downloadAbort === controller) {
      downloadAbort = null
      if (seq === downloadSeq) downloadingId.value = ''
    }
  }
}

function currentVersionHint(version: MaterialVersionSummary): string {
  if (version.hiddenContentStatus === 'HIDDEN_DETECTED') {
    return version.hiddenConfirmed ? '隐藏内容已确认' : '隐藏内容待教师确认'
  }
  if (version.hiddenContentStatus === 'INDETERMINATE') {
    return '隐藏内容检测不可靠'
  }
  return MATERIAL_HIDDEN_STATUS_LABELS[version.hiddenContentStatus]
}

function initCourseData() {
  abortDownload()
  invalidateReplaceRefresh()
  replaceTarget.value = null
  forbidden.value = false
  forbiddenMessage.value = ''
  listActionError.value = ''
  listNotice.value = ''
  items.value = []
  total.value = 0
  quota.value = null
  allNodesFlat.value = []
  activeView.value = 'all'
  keyword.value = ''
  category.value = ''
  visibility.value = ''
  indexStatus.value = ''
  knowledgePointId.value = ''
  pageNo.value = 1
  uploadOpen.value = false
  editOpen.value = false
  replaceOpen.value = false
  detailOpen.value = false
  confirmState.value = null
  if (!courseId.value) return
  void loadMaterials()
  void loadQuota()
  void loadKnowledgePoints()
}

watch(
  courseId,
  () => {
    initCourseData()
    const queryMaterial = (route as { query?: Record<string, unknown> }).query?.materialId
    if (typeof queryMaterial === 'string' && queryMaterial.trim() && canQuery.value) {
      detailMaterialId.value = queryMaterial.trim()
      detailOpen.value = true
    }
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  invalidateReplaceRefresh()
  abortList()
  abortQuota()
  abortKnowledge()
  abortDownload()
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="course-materials-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div>
        <h1 class="flex items-center gap-2 text-xl font-semibold tracking-tight text-foreground">
          <FileText class="size-5 text-primary" />
          <span>教学资料</span>
        </h1>
        <p class="mt-1 text-sm text-muted-foreground">
          管理本课程资料原件、分类与知识点关联、学生可见性及回收站；原件预览与下载均逐请求鉴权。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="listLoading && quotaLoading"
          data-testid="material-refresh-btn"
          @click="refreshAll"
        >
          <RefreshCw :class="listLoading ? 'animate-spin' : ''" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canUpload"
          type="button"
          size="sm"
          :disabled="!isCourseWritable || forbidden"
          data-testid="material-upload-open-btn"
          @click="openUpload"
        >
          <Plus />
          <span>上传资料</span>
        </Button>
      </div>
    </div>

    <Alert v-if="!isCourseWritable" data-testid="material-archived-banner">
      <ShieldAlert />
      <AlertTitle>课程已归档</AlertTitle>
      <AlertDescription
        >归档课程的资料仅可查看与下载，不能上传、编辑、替换、删除或恢复。</AlertDescription
      >
    </Alert>

    <Alert v-if="forbidden" variant="destructive" data-testid="materials-forbidden-alert">
      <ShieldAlert />
      <AlertTitle>无权访问课程资料（403）</AlertTitle>
      <AlertDescription>
        <span>{{ forbiddenMessage }}；当前登录会话保持有效，受限数据已清空。</span>
      </AlertDescription>
    </Alert>

    <template v-else>
      <IndexProgressPanel
        v-if="canViewIndex"
        :course-id="courseId"
        :can-rebuild="canRebuildIndex"
        :can-retry="canRetryIndex"
        :can-cancel="canCancelIndex"
        :can-exclude="canExcludeIndex"
        @forbidden="handleForbidden"
      />

      <!-- 配额条 -->
      <section class="rounded-xl border border-border bg-card p-4" data-testid="material-quota-bar">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-2 text-sm">
            <span class="font-medium text-foreground">课程资料配额</span>
            <Loader2 v-if="quotaLoading" class="size-3.5 animate-spin text-muted-foreground" />
          </div>
          <Button
            v-if="quotaError"
            type="button"
            variant="ghost"
            size="sm"
            data-testid="material-quota-retry"
            @click="loadQuota"
          >
            重试
          </Button>
        </div>
        <div v-if="quota" class="mt-2 flex flex-col gap-1.5">
          <div
            class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground"
          >
            <span data-testid="material-quota-text">
              已使用 {{ formatFileSize(quota.usedBytes) }} / 配额
              {{ formatFileSize(quota.quotaBytes) }}，剩余
              {{ formatFileSize(quota.remainingBytes) }}（{{ quotaPercent }}%）
            </span>
            <Badge
              v-if="quota.nearLimit"
              variant="destructive"
              data-testid="material-quota-near-limit"
            >
              配额接近上限
            </Badge>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-muted">
            <div
              class="h-full rounded-full transition-all"
              :class="quota.nearLimit ? 'bg-destructive' : 'bg-primary'"
              :style="{ width: `${quotaPercent}%` }"
            />
          </div>
        </div>
        <p
          v-else-if="quotaError"
          class="mt-2 text-xs text-destructive"
          data-testid="material-quota-error"
        >
          {{ quotaError }}
        </p>
        <p v-else-if="!quotaLoading" class="mt-2 text-xs text-muted-foreground">暂无配额信息</p>
      </section>

      <!-- 视图页签 -->
      <div class="flex flex-wrap items-center gap-1" role="tablist" aria-label="资料视图">
        <button
          v-for="tab in viewTabs"
          :key="tab.value"
          type="button"
          role="tab"
          :aria-selected="activeView === tab.value"
          :data-testid="`material-view-tab-${tab.value}`"
          :class="[
            'rounded-md px-3 py-1.5 text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
            activeView === tab.value
              ? 'bg-primary text-primary-foreground shadow-xs'
              : 'bg-muted/40 text-muted-foreground hover:bg-muted hover:text-foreground',
          ]"
          @click="switchView(tab.value)"
        >
          {{ tab.label }}
        </button>
      </div>

      <!-- 筛选 -->
      <section class="rounded-xl border border-border bg-card p-3">
        <div class="flex flex-wrap items-end gap-2">
          <div class="flex min-w-56 flex-1 flex-col gap-1">
            <label for="material-keyword" class="text-[11px] text-muted-foreground">
              关键词（最多 100 字）
            </label>
            <Input
              id="material-keyword"
              v-model="keyword"
              maxlength="100"
              placeholder="搜索资料名称或简介..."
              class="h-8 text-xs"
              data-testid="material-keyword-input"
              @keyup.enter="applyFilters"
            />
          </div>
          <div class="flex flex-col gap-1">
            <label for="material-category-filter" class="text-[11px] text-muted-foreground">
              分类
            </label>
            <select
              id="material-category-filter"
              v-model="category"
              class="h-8 rounded-md border border-input bg-background px-2 text-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              data-testid="material-category-filter"
              @change="applyFilters"
            >
              <option value="">全部分类</option>
              <option
                v-for="option in MATERIAL_CATEGORY_OPTIONS"
                :key="option.value"
                :value="option.value"
              >
                {{ option.label }}
              </option>
            </select>
          </div>
          <div class="flex flex-col gap-1">
            <label for="material-visibility-filter" class="text-[11px] text-muted-foreground">
              学生可见性
            </label>
            <select
              id="material-visibility-filter"
              v-model="visibility"
              class="h-8 rounded-md border border-input bg-background px-2 text-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              data-testid="material-visibility-filter"
              @change="applyFilters"
            >
              <option value="">全部可见性</option>
              <option value="TEACHER_ONLY">{{ MATERIAL_VISIBILITY_LABELS.TEACHER_ONLY }}</option>
              <option value="ALL_COURSE">{{ MATERIAL_VISIBILITY_LABELS.ALL_COURSE }}</option>
            </select>
          </div>
          <div class="flex flex-col gap-1">
            <label for="material-index-filter" class="text-[11px] text-muted-foreground">
              索引状态
            </label>
            <select
              id="material-index-filter"
              v-model="indexStatus"
              class="h-8 rounded-md border border-input bg-background px-2 text-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              data-testid="material-index-status-filter"
              @change="applyFilters"
            >
              <option value="">全部索引状态</option>
              <option value="PENDING">{{ MATERIAL_INDEX_STATUS_LABELS.PENDING }}</option>
              <option value="INDEXING">{{ MATERIAL_INDEX_STATUS_LABELS.INDEXING }}</option>
              <option value="READY">{{ MATERIAL_INDEX_STATUS_LABELS.READY }}</option>
              <option value="FAILED">{{ MATERIAL_INDEX_STATUS_LABELS.FAILED }}</option>
            </select>
          </div>
          <div class="flex flex-col gap-1">
            <label for="material-kp-filter" class="text-[11px] text-muted-foreground">
              关联知识点
            </label>
            <select
              id="material-kp-filter"
              v-model="knowledgePointId"
              class="h-8 max-w-48 rounded-md border border-input bg-background px-2 text-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              data-testid="material-kp-filter"
              @change="applyFilters"
            >
              <option value="">全部知识点</option>
              <option v-for="node in knowledgePoints" :key="node.id" :value="node.id">
                {{ node.fullPath }}
              </option>
            </select>
          </div>
          <Button
            type="button"
            variant="outline"
            size="sm"
            class="h-8"
            data-testid="material-search-btn"
            @click="applyFilters"
          >
            <Search />
            <span>筛选</span>
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            class="h-8"
            data-testid="material-filter-reset-btn"
            @click="resetFilters"
          >
            重置
          </Button>
        </div>
        <p
          v-if="knowledgeError"
          class="mt-2 text-xs text-destructive"
          data-testid="material-kp-error"
        >
          {{ knowledgeError }}
          <button
            type="button"
            class="ml-1 underline"
            data-testid="material-kp-retry"
            @click="loadKnowledgePoints"
          >
            重试
          </button>
        </p>
        <p v-else-if="knowledgeLoading" class="mt-2 text-xs text-muted-foreground">
          正在加载知识点选项...
        </p>
      </section>

      <Alert v-if="listActionError" variant="destructive" data-testid="materials-action-error">
        <AlertCircle />
        <AlertTitle>操作失败</AlertTitle>
        <AlertDescription>{{ listActionError }}</AlertDescription>
      </Alert>
      <Alert
        v-if="listNotice"
        data-testid="materials-notice"
        class="border-emerald-500/40 bg-emerald-500/10 text-emerald-900 dark:text-emerald-200"
      >
        <CheckCircle2 />
        <AlertTitle>提示</AlertTitle>
        <AlertDescription>{{ listNotice }}</AlertDescription>
      </Alert>

      <Alert v-if="listError" variant="destructive" data-testid="materials-error-alert">
        <AlertCircle />
        <AlertTitle>加载资料列表失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ listError }}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            data-testid="materials-retry-btn"
            @click="loadMaterials()"
          >
            重试
          </Button>
        </AlertDescription>
      </Alert>

      <section class="rounded-xl border border-border bg-card">
        <div
          v-if="listLoading && items.length === 0"
          class="flex flex-col gap-2 p-4"
          data-testid="materials-loading"
        >
          <div v-for="i in 3" :key="i" class="h-16 animate-pulse rounded-lg bg-muted/40" />
        </div>

        <div
          v-else-if="items.length === 0 && !listError"
          class="flex flex-col items-center gap-2 px-4 py-12 text-center"
          data-testid="materials-empty"
        >
          <FileText class="size-8 text-muted-foreground/60" />
          <p class="text-sm font-medium text-foreground">
            <template v-if="activeView === 'trash'">回收站为空</template>
            <template v-else-if="activeView === 'failed'">暂无索引失败的资料</template>
            <template v-else-if="activeView === 'processing'">暂无处理中的资料</template>
            <template v-else>暂无课程资料</template>
          </p>
          <p class="text-xs text-muted-foreground">
            <template v-if="activeView === 'all'">
              可调整筛选条件，或在上方上传新的课程资料。
            </template>
            <template v-else>切换其他视图查看课程资料。</template>
          </p>
        </div>

        <div v-else class="flex flex-col divide-y divide-border" data-testid="materials-list">
          <article
            v-for="item in items"
            :key="item.id"
            class="flex flex-col gap-3 p-4"
            :data-testid="`material-row-${item.id}`"
          >
            <div class="flex flex-wrap items-start justify-between gap-3">
              <div class="flex min-w-0 flex-col gap-1">
                <div class="flex flex-wrap items-center gap-1.5">
                  <h2
                    class="text-sm font-semibold text-foreground"
                    :data-testid="`material-name-${item.id}`"
                  >
                    {{ item.name }}
                  </h2>
                  <Badge variant="secondary">{{ MATERIAL_CATEGORY_LABELS[item.category] }}</Badge>
                  <Badge variant="outline">{{ MATERIAL_VISIBILITY_LABELS[item.visibility] }}</Badge>
                  <Badge variant="outline">v{{ item.version }}</Badge>
                  <Badge v-if="item.deleted" variant="destructive">回收站</Badge>
                </div>
                <p v-if="item.description" class="line-clamp-2 text-xs text-muted-foreground">
                  {{ item.description }}
                </p>
                <p v-if="item.deletedAt" class="text-[11px] text-muted-foreground">
                  删除时间：{{ formatDateTime(item.deletedAt) }}
                </p>
                <div
                  v-if="item.currentVersion"
                  class="flex flex-wrap items-center gap-1.5 text-[11px] text-muted-foreground"
                >
                  <span class="break-all">{{ item.currentVersion.originalFileName }}</span>
                  <span>
                    {{
                      item.currentVersion.fileFormat
                        ? MATERIAL_FORMAT_LABELS[item.currentVersion.fileFormat]
                        : '未知格式'
                    }}
                    · {{ formatFileSize(item.currentVersion.sizeBytes) }}
                  </span>
                  <Badge
                    :variant="
                      item.currentVersion.indexStatus === 'FAILED' ? 'destructive' : 'secondary'
                    "
                    class="h-4 px-1 text-[10px]"
                    :data-testid="`material-index-status-${item.id}`"
                  >
                    {{ MATERIAL_INDEX_STATUS_LABELS[item.currentVersion.indexStatus] }}
                  </Badge>
                  <Badge
                    variant="outline"
                    class="h-4 px-1 text-[10px]"
                    :class="
                      item.currentVersion.hiddenContentStatus === 'HIDDEN_DETECTED' &&
                      !item.currentVersion.hiddenConfirmed
                        ? 'border-amber-500/50 text-amber-900 dark:text-amber-200'
                        : item.currentVersion.hiddenContentStatus === 'INDETERMINATE'
                          ? 'border-destructive/50 text-destructive'
                          : ''
                    "
                    :data-testid="`material-hidden-status-${item.id}`"
                  >
                    {{ currentVersionHint(item.currentVersion) }}
                  </Badge>
                </div>
                <p v-if="item.currentVersion?.failureCode" class="text-[11px] text-destructive">
                  失败码：{{ item.currentVersion.failureCode }}
                </p>
                <p class="text-[11px] text-muted-foreground">
                  更新时间：{{ formatDateTime(item.updateTime) }}
                </p>
              </div>

              <div class="flex flex-wrap items-center justify-end gap-1.5">
                <Button
                  v-if="canQuery"
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`material-detail-btn-${item.id}`"
                  @click="openDetail(item)"
                >
                  详情/预览
                </Button>
                <Button
                  v-if="canDownload && item.currentVersion"
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="downloadingId === item.id"
                  :data-testid="`material-download-btn-${item.id}`"
                  @click="downloadRow(item)"
                >
                  <Loader2 v-if="downloadingId === item.id" class="animate-spin" />
                  <Download v-else />
                  <span>{{ downloadingId === item.id ? '下载中...' : '下载' }}</span>
                </Button>
                <Button
                  v-if="canUpdate && isCourseWritable && !item.deleted"
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`material-edit-btn-${item.id}`"
                  @click="openEdit(item)"
                >
                  <Pencil />
                  <span>编辑</span>
                </Button>
                <Button
                  v-if="canReplace && isCourseWritable && !item.deleted"
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`material-replace-btn-${item.id}`"
                  @click="openReplace(item)"
                >
                  <Replace />
                  <span>替换</span>
                </Button>
                <Button
                  v-if="
                    canUpdate &&
                    isCourseWritable &&
                    !item.deleted &&
                    item.currentVersion?.hiddenContentStatus === 'HIDDEN_DETECTED' &&
                    !item.currentVersion?.hiddenConfirmed
                  "
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`material-confirm-hidden-btn-${item.id}`"
                  @click="askConfirmHidden(item)"
                >
                  <ShieldCheck />
                  <span>确认隐藏内容</span>
                </Button>
                <Button
                  v-if="canDelete && isCourseWritable && !item.deleted"
                  type="button"
                  variant="outline"
                  size="sm"
                  class="text-destructive hover:text-destructive"
                  :data-testid="`material-delete-btn-${item.id}`"
                  @click="askDelete(item)"
                >
                  <Trash2 />
                  <span>删除</span>
                </Button>
                <Button
                  v-if="canRestore && isCourseWritable && item.deleted"
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`material-restore-btn-${item.id}`"
                  @click="askRestore(item)"
                >
                  <Undo2 />
                  <span>恢复</span>
                </Button>
              </div>
            </div>
          </article>
        </div>

        <div
          v-if="total > 0"
          class="flex flex-wrap items-center justify-between gap-2 border-t border-border px-4 py-2.5 text-xs text-muted-foreground"
          data-testid="materials-pagination"
        >
          <span data-testid="material-page-info">
            共 {{ total }} 条，第 {{ pageNo }} / {{ totalPages }} 页
          </span>
          <div class="flex items-center gap-1.5">
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7"
              :disabled="pageNo <= 1 || listLoading"
              data-testid="material-page-prev"
              @click="goToPage(pageNo - 1)"
            >
              上一页
            </Button>
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7"
              :disabled="pageNo >= totalPages || listLoading"
              data-testid="material-page-next"
              @click="goToPage(pageNo + 1)"
            >
              下一页
            </Button>
          </div>
        </div>
      </section>

      <p class="text-xs text-muted-foreground" data-testid="materials-index-hint">
        说明：上方“课程索引进度”支持查看索引进度、按需重试任务或重建；资料详情中可查看当前版本的结构化内容预览。
      </p>
    </template>

    <MaterialUploadSheet
      :open="uploadOpen"
      :course-id="courseId"
      :all-nodes-flat="allNodesFlat"
      @update:open="uploadOpen = $event"
      @uploaded="handleUploaded"
      @refresh="reloadAll"
      @forbidden="handleForbidden"
    />

    <MaterialDetailSheet
      :open="detailOpen"
      :course-id="courseId"
      :material-id="detailMaterialId"
      :can-update="canUpdate"
      :can-download="canDownload"
      :can-replace="canReplace"
      :read-only-course="!isCourseWritable"
      :can-view-index="canViewIndex"
      @update:open="detailOpen = $event"
      @changed="handleDetailChanged"
      @forbidden="handleForbidden"
    />

    <MaterialEditSheet
      :open="editOpen"
      :course-id="courseId"
      :material-id="editMaterialId"
      :can-update="canUpdate"
      :read-only-course="!isCourseWritable"
      :all-nodes-flat="allNodesFlat"
      @update:open="editOpen = $event"
      @updated="handleEditUpdated"
      @refresh="reloadAll"
      @forbidden="handleForbidden"
    />

    <MaterialReplaceSheet
      :open="replaceOpen"
      :course-id="courseId"
      :material-id="replaceTarget?.id ?? null"
      :material-name="replaceTarget?.name ?? ''"
      :expected-version="replaceTarget?.version ?? 0"
      :read-only-course="!isCourseWritable"
      :refreshing="replaceRefreshing"
      @update:open="handleReplaceOpenChange"
      @replaced="handleReplaced"
      @refresh="handleReplaceRefresh"
      @forbidden="handleForbidden"
    />

    <!-- 二次确认对话框 -->
    <div
      v-if="confirmState"
      class="fixed inset-0 z-[60] flex items-center justify-center bg-black/50 p-4"
      role="dialog"
      aria-modal="true"
      data-testid="material-confirm-dialog"
    >
      <div
        class="flex w-full max-w-md flex-col gap-3 rounded-xl border border-border bg-background p-5 shadow-xl"
      >
        <h3 class="text-base font-semibold text-foreground" data-testid="material-confirm-title">
          {{ confirmState.title }}
        </h3>
        <p class="text-sm text-muted-foreground" data-testid="material-confirm-message">
          {{ confirmState.message }}
        </p>
        <p
          v-if="confirmState.error"
          class="flex items-start gap-1 text-xs text-destructive"
          data-testid="material-confirm-error"
        >
          <AlertCircle class="mt-0.5 size-3.5 shrink-0" />
          <span>{{ confirmState.error }}</span>
        </p>
        <div class="flex flex-wrap items-center justify-end gap-2 pt-1">
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="confirmState.busy"
            data-testid="material-confirm-cancel"
            @click="closeConfirm"
          >
            取消
          </Button>
          <Button
            type="button"
            size="sm"
            :variant="confirmState.kind === 'delete' ? 'destructive' : 'default'"
            :disabled="confirmState.busy"
            data-testid="material-confirm-submit"
            @click="submitConfirm"
          >
            <Loader2 v-if="confirmState.busy" class="animate-spin" />
            <span>{{ confirmState.busy ? '处理中...' : confirmState.confirmLabel }}</span>
          </Button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  Download,
  FileText,
  Loader2,
  ShieldAlert,
} from 'lucide-vue-next'
import {
  confirmHiddenContentApi,
  fetchMaterialDetailApi,
  fetchMaterialOriginalBlobApi,
} from '@/api/materials'
import { restoreRagIndexVersionApi } from '@/api/ragIndex'
import MaterialPreviewPanel from '@/components/materials/MaterialPreviewPanel.vue'
import IndexPreviewPanel from '@/components/rag/IndexPreviewPanel.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  MATERIAL_CATEGORY_LABELS,
  MATERIAL_ERROR_CODES,
  MATERIAL_FORMAT_LABELS,
  MATERIAL_HIDDEN_STATUS_LABELS,
  MATERIAL_INDEX_STATUS_LABELS,
  MATERIAL_VERSION_STATE_LABELS,
  MATERIAL_VISIBILITY_LABELS,
  type MaterialDetail,
  type MaterialVersion,
} from '@/types/material'
import { formatDateTime } from '@/utils/date'
import {
  describeMaterialError,
  formatFileSize,
  isMaterialInvalidationCode,
  triggerBlobDownload,
} from '@/utils/materialFiles'
import { createQaIdempotencyKey } from '@/utils/qa'
import { isApiError } from '@/utils/request'

const props = withDefaults(
  defineProps<{
    open: boolean
    courseId: string
    materialId: string | null
    canUpdate: boolean
    canDownload: boolean
    canReplace?: boolean
    readOnlyCourse: boolean
    canViewIndex?: boolean
  }>(),
  { canReplace: false, canViewIndex: true },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
  changed: []
  forbidden: [message?: string]
}>()

const detail = ref<MaterialDetail | null>(null)
const loading = ref(false)
const error = ref('')
const actionError = ref('')
const notice = ref('')
const downloading = ref(false)
const confirmingHiddenVersionId = ref('')
const confirmHiddenVersionId = ref('')
const previewVersionId = ref('')
const confirmRestoreVersionId = ref('')
const restoringVersionId = ref('')
let loadSeq = 0
let abortController: AbortController | null = null
let downloadAbort: AbortController | null = null
let downloadSeq = 0
let unmounted = false

const currentVersion = computed<MaterialVersion | null>(() => {
  if (!detail.value?.currentVersionId) return null
  return detail.value.versions.find((v) => v.id === detail.value?.currentVersionId) ?? null
})

function canConfirmHiddenForVersion(version: MaterialVersion | null | undefined): boolean {
  if (!version || !detail.value) return false
  if (detail.value.deleted) return false
  if (!props.canUpdate || props.readOnlyCourse) return false
  return version.hiddenContentStatus === 'HIDDEN_DETECTED' && !version.hiddenConfirmed
}

const canConfirmHidden = computed(() => canConfirmHiddenForVersion(currentVersion.value))

const hiddenIndeterminate = computed(
  () => currentVersion.value?.hiddenContentStatus === 'INDETERMINATE',
)

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  loadSeq += 1
}

function abortDownload() {
  if (downloadAbort) {
    downloadAbort.abort()
    downloadAbort = null
  }
  downloadSeq += 1
  downloading.value = false
}

async function loadDetail() {
  abortInFlight()
  abortDownload()
  actionError.value = ''
  notice.value = ''
  confirmHiddenVersionId.value = ''
  confirmRestoreVersionId.value = ''
  previewVersionId.value = ''
  if (!props.open || !props.materialId) {
    detail.value = null
    loading.value = false
    error.value = ''
    return
  }
  const seq = loadSeq
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  error.value = ''
  try {
    const res = await fetchMaterialDetailApi(props.courseId, props.materialId, controller.signal)
    if (seq !== loadSeq) return
    detail.value = res
  } catch (err) {
    if (seq !== loadSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    detail.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      error.value = err.message || '无权查看该课程资料（403）'
      emit('forbidden', error.value)
      emit('update:open', false)
      return
    }
    error.value = describeMaterialError(err, '加载资料详情失败')
    if (isApiError(err) && isMaterialInvalidationCode(err.businessCode)) {
      emit('changed')
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      if (abortController === controller) abortController = null
    }
  }
}

async function downloadOriginal() {
  if (!detail.value || !currentVersion.value || downloading.value) return
  const targetCourseId = props.courseId
  const targetMaterialId = detail.value.id
  const targetVersion = currentVersion.value
  actionError.value = ''
  notice.value = ''
  const seq = ++downloadSeq
  const controller = new AbortController()
  downloadAbort = controller
  downloading.value = true
  try {
    const { blob, fileName } = await fetchMaterialOriginalBlobApi(
      targetCourseId,
      targetMaterialId,
      targetVersion.id,
      targetVersion.originalFileName,
      controller.signal,
    )
    if (unmounted || seq !== downloadSeq || props.courseId !== targetCourseId) return
    triggerBlobDownload(blob, fileName)
    notice.value = '原件已开始下载'
  } catch (err) {
    if (unmounted || seq !== downloadSeq || props.courseId !== targetCourseId) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      actionError.value = err.message || '无权下载该课程资料原件（403）'
      emit('forbidden', actionError.value)
      return
    }
    actionError.value = describeMaterialError(err, '下载原件失败')
    if (isApiError(err) && isMaterialInvalidationCode(err.businessCode)) {
      emit('changed')
    }
  } finally {
    if (downloadAbort === controller) {
      downloadAbort = null
      if (seq === downloadSeq && !unmounted) downloading.value = false
    }
  }
}

function canRestoreVersion(version: MaterialVersion): boolean {
  if (!detail.value || detail.value.deleted || detail.value.purgedAt) return false
  if (!props.canReplace || props.readOnlyCourse) return false
  if (detail.value.versions.some((v) => v.state === 'CANDIDATE')) return false
  return version.state === 'HISTORY'
}

async function submitRestoreVersion(version: MaterialVersion) {
  if (!detail.value || restoringVersionId.value) return
  const targetCourseId = props.courseId
  const targetMaterialId = detail.value.id
  actionError.value = ''
  notice.value = ''
  restoringVersionId.value = version.id
  try {
    const result = await restoreRagIndexVersionApi(
      targetCourseId,
      targetMaterialId,
      version.id,
      createQaIdempotencyKey(),
    )
    if (
      unmounted ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    confirmRestoreVersionId.value = ''
    notice.value = `已将 v${version.versionNo} 恢复为新候选版本（ID: ${result.versionId}），索引完成后生效。`
    emit('changed')
    await loadDetail()
  } catch (err) {
    if (
      unmounted ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      actionError.value = err.message || '无权恢复历史版本（403）'
      emit('forbidden', actionError.value)
      return
    }
    actionError.value = describeMaterialError(err, '恢复历史版本失败')
  } finally {
    if (!unmounted) restoringVersionId.value = ''
  }
}

async function submitConfirmHidden(versionId: string) {
  if (!detail.value || !versionId || confirmingHiddenVersionId.value) return
  const targetCourseId = props.courseId
  const targetMaterialId = detail.value.id
  actionError.value = ''
  notice.value = ''
  confirmingHiddenVersionId.value = versionId
  try {
    const updated = await confirmHiddenContentApi(targetCourseId, targetMaterialId, versionId)
    if (
      unmounted ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    detail.value = updated
    confirmHiddenVersionId.value = ''
    notice.value =
      versionId === currentVersion.value?.id
        ? '已确认隐藏内容，当前版本满足对全课开放条件'
        : '已确认候选版本隐藏内容，索引流程将在校验后继续发布'
    emit('changed')
  } catch (err) {
    if (
      unmounted ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      actionError.value = err.message || '无权确认隐藏内容（403）'
      emit('forbidden', actionError.value)
      return
    }
    const message = describeMaterialError(err, '确认隐藏内容失败')
    actionError.value = message
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.VERSION_CONFLICT) {
      emit('changed')
      await loadDetail()
      if (
        !unmounted &&
        props.open &&
        props.courseId === targetCourseId &&
        props.materialId === targetMaterialId &&
        !error.value
      ) {
        actionError.value = message
      }
    }
  } finally {
    if (!unmounted && confirmingHiddenVersionId.value === versionId) {
      confirmingHiddenVersionId.value = ''
    }
  }
}

function handlePreviewForbidden(message?: string) {
  abortDownload()
  detail.value = null
  error.value = ''
  emit('forbidden', message || '无权预览该资料原件（403）')
  emit('update:open', false)
}

function handleOpenChange(open: boolean) {
  if (!open) {
    abortInFlight()
    abortDownload()
    confirmHiddenVersionId.value = ''
    confirmRestoreVersionId.value = ''
  }
  emit('update:open', open)
}

onBeforeUnmount(() => {
  unmounted = true
  abortInFlight()
  abortDownload()
})

watch(
  () => [props.open, props.materialId, props.courseId],
  () => {
    void loadDetail()
  },
  { immediate: true },
)
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭资料详情"
      class="w-full max-w-2xl border-sidebar-border bg-background text-foreground sm:max-w-2xl"
      data-testid="material-detail-sheet"
    >
      <div class="flex h-full flex-col gap-4 overflow-y-auto p-5">
        <div class="pr-8">
          <SheetTitle class="text-base">资料详情</SheetTitle>
          <SheetDescription class="text-xs">
            查看元数据、知识点关联、版本历史与当前原件预览/下载。
          </SheetDescription>
        </div>

        <div
          v-if="loading"
          class="flex items-center gap-2 text-sm text-muted-foreground"
          data-testid="material-detail-loading"
        >
          <Loader2 class="size-4 animate-spin" />
          <span>正在加载资料详情...</span>
        </div>

        <Alert v-else-if="error" variant="destructive" data-testid="material-detail-error">
          <AlertCircle />
          <AlertTitle>加载资料详情失败</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ error }}</span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              data-testid="material-detail-retry-btn"
              @click="loadDetail"
            >
              重试
            </Button>
          </AlertDescription>
        </Alert>

        <template v-else-if="detail">
          <div
            v-if="detail.deleted"
            class="rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-900 dark:text-amber-200"
            data-testid="material-detail-deleted-hint"
          >
            该资料位于回收站<template v-if="detail.deletedAt">
              （删除时间：{{ formatDateTime(detail.deletedAt) }}）</template
            >，回收站中的资料不可对学生开放；可恢复后继续使用。
          </div>

          <Alert
            v-if="actionError"
            variant="destructive"
            data-testid="material-detail-action-error"
          >
            <AlertCircle />
            <AlertTitle>操作失败</AlertTitle>
            <AlertDescription>{{ actionError }}</AlertDescription>
          </Alert>
          <Alert
            v-if="notice"
            data-testid="material-detail-notice"
            class="border-emerald-500/40 bg-emerald-500/10 text-emerald-900 dark:text-emerald-200"
          >
            <CheckCircle2 />
            <AlertTitle>操作成功</AlertTitle>
            <AlertDescription>{{ notice }}</AlertDescription>
          </Alert>

          <section class="flex flex-col gap-2">
            <h3 class="text-sm font-semibold text-foreground" data-testid="material-detail-name">
              {{ detail.name }}
            </h3>
            <p class="whitespace-pre-wrap text-xs text-muted-foreground">
              {{ detail.description || '暂无资料简介' }}
            </p>
            <div class="flex flex-wrap items-center gap-1.5">
              <Badge variant="secondary">{{ MATERIAL_CATEGORY_LABELS[detail.category] }}</Badge>
              <Badge variant="outline">{{ MATERIAL_VISIBILITY_LABELS[detail.visibility] }}</Badge>
              <Badge variant="outline">v{{ detail.version }}</Badge>
              <Badge v-if="detail.deleted" variant="destructive">回收站</Badge>
              <Badge v-if="detail.purgedAt" variant="destructive">已永久清理</Badge>
            </div>
            <dl class="grid grid-cols-1 gap-1 text-xs text-muted-foreground sm:grid-cols-2">
              <div class="flex gap-1">
                <dt>创建时间：</dt>
                <dd class="text-foreground">{{ formatDateTime(detail.createTime) }}</dd>
              </div>
              <div class="flex gap-1">
                <dt>更新时间：</dt>
                <dd class="text-foreground">{{ formatDateTime(detail.updateTime) }}</dd>
              </div>
            </dl>
          </section>

          <section class="flex flex-col gap-2">
            <h4 class="text-xs font-semibold text-foreground">关联知识点</h4>
            <div
              v-if="detail.knowledgePoints.length > 0"
              class="flex flex-wrap gap-1.5"
              data-testid="material-detail-knowledge-points"
            >
              <Badge
                v-for="kp in detail.knowledgePoints"
                :key="kp.id"
                :variant="kp.status === 'ARCHIVED' ? 'outline' : 'secondary'"
                :class="
                  kp.status === 'ARCHIVED'
                    ? 'border-amber-500/50 text-amber-900 dark:text-amber-200'
                    : ''
                "
              >
                {{ kp.name }}<template v-if="kp.status === 'ARCHIVED'">（已停用）</template>
              </Badge>
            </div>
            <p v-else class="text-xs text-muted-foreground">尚未关联知识点</p>
          </section>

          <Separator />

          <section class="flex flex-col gap-2">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h4 class="text-xs font-semibold text-foreground">当前版本原件</h4>
              <Button
                type="button"
                variant="outline"
                size="sm"
                :disabled="!currentVersion || !canDownload || downloading"
                data-testid="material-detail-download-btn"
                @click="downloadOriginal"
              >
                <Loader2 v-if="downloading" class="animate-spin" />
                <Download v-else />
                <span>{{ downloading ? '下载中...' : '下载原件' }}</span>
              </Button>
            </div>

            <div
              v-if="currentVersion"
              class="flex flex-col gap-2 rounded-lg border border-border bg-muted/20 p-3"
              data-testid="material-detail-current-version"
            >
              <div class="flex flex-wrap items-center gap-1.5 text-xs">
                <FileText class="size-3.5 text-muted-foreground" />
                <span class="font-medium text-foreground">{{
                  currentVersion.originalFileName
                }}</span>
                <span class="text-muted-foreground">
                  {{
                    currentVersion.fileFormat
                      ? MATERIAL_FORMAT_LABELS[currentVersion.fileFormat]
                      : '未知格式'
                  }}
                  · {{ formatFileSize(currentVersion.sizeBytes) }}
                </span>
                <Badge variant="outline">{{
                  MATERIAL_VERSION_STATE_LABELS[currentVersion.state]
                }}</Badge>
                <Badge
                  :variant="currentVersion.indexStatus === 'FAILED' ? 'destructive' : 'secondary'"
                >
                  {{ MATERIAL_INDEX_STATUS_LABELS[currentVersion.indexStatus] }}
                </Badge>
                <Badge
                  :variant="
                    currentVersion.hiddenContentStatus === 'CLEAR'
                      ? 'secondary'
                      : currentVersion.hiddenContentStatus === 'HIDDEN_DETECTED'
                        ? 'outline'
                        : 'destructive'
                  "
                  :class="
                    currentVersion.hiddenContentStatus === 'HIDDEN_DETECTED'
                      ? 'border-amber-500/50 text-amber-900 dark:text-amber-200'
                      : ''
                  "
                  data-testid="material-detail-hidden-badge"
                >
                  {{ MATERIAL_HIDDEN_STATUS_LABELS[currentVersion.hiddenContentStatus] }}
                  <template v-if="currentVersion.hiddenConfirmed">（教师已确认）</template>
                </Badge>
              </div>
              <p
                v-if="currentVersion.hiddenConfirmed && currentVersion.hiddenConfirmedAt"
                class="text-[11px] text-muted-foreground"
              >
                隐藏内容确认时间：{{ formatDateTime(currentVersion.hiddenConfirmedAt) }}
              </p>
              <p
                v-if="currentVersion.failureCode || currentVersion.failureReason"
                class="text-[11px] text-destructive"
                data-testid="material-detail-failure"
              >
                失败信息：{{ currentVersion.failureCode || '' }}
                {{ currentVersion.failureReason || '' }}
              </p>

              <Alert v-if="hiddenIndeterminate" data-testid="material-hidden-indeterminate-hint">
                <ShieldAlert />
                <AlertTitle>隐藏内容检测不可靠</AlertTitle>
                <AlertDescription>
                  当前版本无法确认是否含隐藏页或备注，不能对学生开放；请替换为可检测的新版本。
                </AlertDescription>
              </Alert>

              <div
                v-if="
                  currentVersion.hiddenContentStatus === 'HIDDEN_DETECTED' &&
                  !currentVersion.hiddenConfirmed
                "
                class="flex flex-col gap-2 rounded-md border border-amber-500/40 bg-amber-500/10 p-2.5"
                data-testid="material-hidden-detected-hint"
              >
                <p class="text-xs text-amber-900 dark:text-amber-200">
                  当前版本检测到隐藏页或演讲者备注。确认后教师已知晓隐藏内容，方可将资料对全课开放；请核对原件后再确认。
                </p>
                <div v-if="canConfirmHidden" class="flex flex-wrap items-center gap-2">
                  <Button
                    v-if="confirmHiddenVersionId !== currentVersion.id"
                    type="button"
                    variant="outline"
                    size="sm"
                    data-testid="material-confirm-hidden-btn"
                    @click="confirmHiddenVersionId = currentVersion.id"
                  >
                    确认隐藏内容
                  </Button>
                  <template v-else>
                    <Button
                      type="button"
                      size="sm"
                      :disabled="confirmingHiddenVersionId === currentVersion.id"
                      data-testid="material-confirm-hidden-submit"
                      @click="submitConfirmHidden(currentVersion.id)"
                    >
                      <Loader2
                        v-if="confirmingHiddenVersionId === currentVersion.id"
                        class="animate-spin"
                      />
                      <span>{{
                        confirmingHiddenVersionId === currentVersion.id
                          ? '提交中...'
                          : '确认已知晓并提交'
                      }}</span>
                    </Button>
                    <Button
                      type="button"
                      variant="outline"
                      size="sm"
                      :disabled="confirmingHiddenVersionId === currentVersion.id"
                      data-testid="material-confirm-hidden-cancel"
                      @click="confirmHiddenVersionId = ''"
                    >
                      取消
                    </Button>
                  </template>
                </div>
                <p v-else class="text-[11px] text-muted-foreground">
                  <template v-if="readOnlyCourse"
                    >课程已归档，仅可查看，不能确认隐藏内容。</template
                  >
                  <template v-else>当前账号没有确认隐藏内容的权限。</template>
                </p>
              </div>

              <IndexPreviewPanel
                v-if="currentVersion && props.canViewIndex"
                :course-id="courseId"
                :material-id="detail.id"
                :version-id="currentVersion.id"
                @forbidden="handlePreviewForbidden"
              />
              <MaterialPreviewPanel
                v-if="currentVersion"
                :course-id="courseId"
                :material-id="detail.id"
                :version-id="currentVersion.id"
                :file-format="currentVersion.fileFormat"
                :file-name="currentVersion.originalFileName"
                @forbidden="handlePreviewForbidden"
              />
            </div>
            <p
              v-else
              class="text-xs text-muted-foreground"
              data-testid="material-detail-no-current"
            >
              当前没有可用的原件版本。
            </p>
          </section>

          <Separator />

          <section class="flex flex-col gap-2">
            <h4 class="text-xs font-semibold text-foreground">版本历史</h4>
            <div class="flex flex-col gap-2" data-testid="material-version-list">
              <div
                v-for="version in detail.versions"
                :key="version.id"
                class="rounded-md border border-border bg-background p-2.5 text-xs"
                :data-testid="`material-version-item-${version.versionNo}`"
              >
                <div class="flex flex-wrap items-center gap-1.5">
                  <span class="font-medium text-foreground">v{{ version.versionNo }}</span>
                  <Badge variant="outline">{{
                    MATERIAL_VERSION_STATE_LABELS[version.state]
                  }}</Badge>
                  <Badge :variant="version.indexStatus === 'FAILED' ? 'destructive' : 'secondary'">
                    {{ MATERIAL_INDEX_STATUS_LABELS[version.indexStatus] }}
                  </Badge>
                  <Badge variant="outline">
                    {{ MATERIAL_HIDDEN_STATUS_LABELS[version.hiddenContentStatus] }}
                    <template v-if="version.hiddenConfirmed">（已确认）</template>
                  </Badge>
                </div>
                <p class="mt-1 break-all text-muted-foreground">
                  {{ version.originalFileName }}
                  ·
                  {{ version.fileFormat ? MATERIAL_FORMAT_LABELS[version.fileFormat] : '未知格式' }}
                  · {{ formatFileSize(version.sizeBytes) }} ·
                  {{ formatDateTime(version.createTime) }}
                </p>
                <p
                  v-if="version.failureCode || version.failureReason"
                  class="mt-1 text-destructive"
                >
                  失败信息：{{ version.failureCode || '' }} {{ version.failureReason || '' }}
                </p>
                <div
                  v-if="
                    version.state === 'CANDIDATE' && version.hiddenContentStatus === 'INDETERMINATE'
                  "
                  class="mt-1.5 rounded-md border border-destructive/40 bg-destructive/10 p-2 text-[11px] text-destructive"
                  :data-testid="`material-candidate-hidden-indeterminate-${version.id}`"
                >
                  该候选版本隐藏内容检测不可靠，不能确认放行对学生开放；请替换为可检测的新版本或放弃该候选版本。
                </div>
                <div
                  v-else-if="
                    version.state === 'CANDIDATE' &&
                    version.hiddenContentStatus === 'HIDDEN_DETECTED' &&
                    !version.hiddenConfirmed
                  "
                  class="mt-1.5 flex flex-col gap-1.5 rounded-md border border-amber-500/40 bg-amber-500/10 p-2 text-[11px]"
                  :data-testid="`material-candidate-hidden-detected-${version.id}`"
                >
                  <p class="text-amber-900 dark:text-amber-200">
                    该候选版本检测到隐藏页或演讲者备注（未继承历史版本确认），确认后方可对全课发布。
                  </p>
                  <div
                    v-if="canConfirmHiddenForVersion(version)"
                    class="flex flex-wrap items-center gap-2"
                  >
                    <Button
                      v-if="confirmHiddenVersionId !== version.id"
                      type="button"
                      variant="outline"
                      size="sm"
                      class="h-7"
                      :disabled="confirmingHiddenVersionId !== ''"
                      :data-testid="`material-candidate-confirm-hidden-btn-${version.id}`"
                      @click="confirmHiddenVersionId = version.id"
                    >
                      确认候选版本隐藏内容
                    </Button>
                    <template v-else>
                      <Button
                        type="button"
                        size="sm"
                        class="h-7"
                        :disabled="confirmingHiddenVersionId === version.id"
                        :data-testid="`material-candidate-confirm-hidden-submit-${version.id}`"
                        @click="submitConfirmHidden(version.id)"
                      >
                        <Loader2
                          v-if="confirmingHiddenVersionId === version.id"
                          class="animate-spin"
                        />
                        <span>{{
                          confirmingHiddenVersionId === version.id
                            ? '提交中...'
                            : '确认已知晓并提交'
                        }}</span>
                      </Button>
                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        class="h-7"
                        :disabled="confirmingHiddenVersionId === version.id"
                        :data-testid="`material-candidate-confirm-hidden-cancel-${version.id}`"
                        @click="confirmHiddenVersionId = ''"
                      >
                        取消
                      </Button>
                    </template>
                  </div>
                  <p v-else class="text-muted-foreground">
                    <template v-if="readOnlyCourse"
                      >课程已归档，仅可查看，不能确认隐藏内容。</template
                    >
                    <template v-else>当前账号没有确认隐藏内容的权限。</template>
                  </p>
                </div>
                <div class="mt-1.5 flex flex-wrap items-center gap-2">
                  <Button
                    v-if="props.canViewIndex && version.id !== currentVersion?.id"
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7"
                    :data-testid="`material-version-preview-btn-${version.id}`"
                    @click="previewVersionId = previewVersionId === version.id ? '' : version.id"
                  >
                    {{ previewVersionId === version.id ? '收起结构化预览' : '查看结构化预览' }}
                  </Button>
                  <template v-if="canRestoreVersion(version)">
                    <template v-if="confirmRestoreVersionId === version.id">
                      <Button
                        type="button"
                        size="sm"
                        class="h-7"
                        :disabled="restoringVersionId === version.id"
                        :data-testid="`material-version-restore-confirm-${version.id}`"
                        @click="submitRestoreVersion(version)"
                      >
                        {{ restoringVersionId === version.id ? '恢复中…' : '确认恢复为候选版本' }}
                      </Button>
                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        class="h-7"
                        :disabled="restoringVersionId === version.id"
                        :data-testid="`material-version-restore-cancel-${version.id}`"
                        @click="confirmRestoreVersionId = ''"
                      >
                        取消
                      </Button>
                    </template>
                    <Button
                      v-else
                      type="button"
                      variant="outline"
                      size="sm"
                      class="h-7"
                      :disabled="restoringVersionId !== ''"
                      :data-testid="`material-version-restore-btn-${version.id}`"
                      @click="confirmRestoreVersionId = version.id"
                    >
                      恢复为此版本
                    </Button>
                  </template>
                </div>
                <IndexPreviewPanel
                  v-if="
                    props.canViewIndex &&
                    previewVersionId === version.id &&
                    version.id !== currentVersion?.id
                  "
                  class="mt-2"
                  :course-id="courseId"
                  :material-id="detail.id"
                  :version-id="version.id"
                  @forbidden="handlePreviewForbidden"
                />
              </div>
              <p v-if="detail.versions.length === 0" class="text-xs text-muted-foreground">
                暂无版本记录
              </p>
            </div>
          </section>
        </template>
      </div>
    </SheetContent>
  </Sheet>
</template>

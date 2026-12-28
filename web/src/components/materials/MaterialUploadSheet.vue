<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  FileUp,
  Loader2,
  RefreshCw,
  Trash2,
  Upload,
} from 'lucide-vue-next'
import { uploadMaterialApi } from '@/api/materials'
import TaskKnowledgePointPicker from '@/components/courses/TaskKnowledgePointPicker.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  MATERIAL_ACCEPT,
  MAX_UPLOAD_BATCH_FILES,
  UPLOAD_CONCURRENCY,
  defaultMaterialName,
  describeMaterialError,
  generateIdempotencyKey,
  validateMaterialFile,
} from '@/utils/materialFiles'
import { isApiError } from '@/utils/request'
import {
  MATERIAL_CATEGORY_OPTIONS,
  type MaterialCategory,
  type MaterialUploadResult,
} from '@/types/material'
import type { KnowledgeTreeNode } from '@/types/courseKnowledge'
import type { CourseTaskKnowledgeRef } from '@/types/courseTask'

type QueueStatus = 'waiting' | 'uploading' | 'success' | 'error'

interface UploadSnapshot {
  name: string
  description: string
  category: MaterialCategory
  knowledgePointIds: string[]
}

interface UploadQueueItem {
  localId: string
  file: File
  name: string
  status: QueueStatus
  fileValid: boolean
  error: string
  idempotencyKey: string
  snapshot: UploadSnapshot | null
  result: MaterialUploadResult | null
}

interface UploadRun {
  cancelled: boolean
}

const props = defineProps<{
  open: boolean
  courseId: string
  allNodesFlat: KnowledgeTreeNode[]
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  uploaded: [result: MaterialUploadResult]
  refresh: []
  forbidden: [message?: string]
}>()

const category = ref<MaterialCategory>('COURSEWARE')
const description = ref('')
const knowledgePointIds = ref<string[]>([])
const queue = ref<UploadQueueItem[]>([])
const formError = ref('')
const uploadingCount = ref(0)
let localIdSeq = 0
let stopOnForbidden = false
let activeRun: UploadRun | null = null
const abortControllers = new Map<string, AbortController>()

const isUploading = computed(() => uploadingCount.value > 0)
const pendingCount = computed(
  () => queue.value.filter((item) => item.status === 'waiting' || item.status === 'error').length,
)
const successCount = computed(() => queue.value.filter((item) => item.status === 'success').length)

const existingRefs = computed<CourseTaskKnowledgeRef[]>(() => [])

function cancelActiveRun(markUploadingItems = false) {
  if (activeRun) {
    activeRun.cancelled = true
    activeRun = null
  }
  if (markUploadingItems) {
    for (const item of queue.value) {
      if (item.status === 'uploading') {
        item.status = 'error'
        item.error = '上传已取消；若为网络中断结果可能尚未确认，请刷新列表核对后再决定重试'
      }
    }
  }
  const controllers = Array.from(abortControllers.values())
  abortControllers.clear()
  controllers.forEach((controller) => controller.abort())
  uploadingCount.value = 0
}

function resetState() {
  cancelActiveRun()
  category.value = 'COURSEWARE'
  description.value = ''
  knowledgePointIds.value = []
  queue.value = []
  formError.value = ''
  uploadingCount.value = 0
  stopOnForbidden = false
}

function addFiles(fileList: FileList | null) {
  if (!fileList || fileList.length === 0) return
  formError.value = ''
  const incoming = Array.from(fileList)
  if (queue.value.length + incoming.length > MAX_UPLOAD_BATCH_FILES) {
    formError.value = `单次最多上传 ${MAX_UPLOAD_BATCH_FILES} 份资料，请减少选择后重试`
    return
  }
  for (const file of incoming) {
    const validation = validateMaterialFile(file)
    const valid = !validation.error
    localIdSeq += 1
    queue.value.push({
      localId: `upload-${localIdSeq}`,
      file,
      name: defaultMaterialName(file.name),
      status: valid ? 'waiting' : 'error',
      fileValid: valid,
      error: validation.error ?? '',
      idempotencyKey: generateIdempotencyKey('material-upload'),
      snapshot: null,
      result: null,
    })
  }
}

function handleFileInputChange(event: Event) {
  const input = event.target as HTMLInputElement
  addFiles(input.files)
  input.value = ''
}

function removeItem(localId: string) {
  if (isUploading.value) return
  const controller = abortControllers.get(localId)
  if (controller) {
    controller.abort()
    abortControllers.delete(localId)
  }
  queue.value = queue.value.filter((item) => item.localId !== localId)
}

function buildSnapshot(item: UploadQueueItem): UploadSnapshot {
  return {
    name: item.name.trim() || defaultMaterialName(item.file.name),
    description: description.value.trim(),
    category: category.value,
    knowledgePointIds: [...knowledgePointIds.value],
  }
}

function validateSnapshot(snapshot: UploadSnapshot): string {
  if (!snapshot.name) return '资料名称不能为空'
  if (snapshot.name.length > 200) return '资料名称不能超过 200 个字符'
  if (snapshot.description.length > 2000) return '资料简介不能超过 2000 个字符'
  if (!snapshot.category) return '请选择资料分类'
  return ''
}

async function uploadItem(
  item: UploadQueueItem,
  reuseSnapshot: boolean,
  run: UploadRun,
): Promise<void> {
  if (item.status === 'uploading' || item.status === 'success') return
  if (run.cancelled || stopOnForbidden) return
  if (!reuseSnapshot || !item.snapshot) {
    const snapshot = buildSnapshot(item)
    const validationError = validateSnapshot(snapshot)
    if (validationError) {
      item.status = 'error'
      item.error = validationError
      return
    }
    item.snapshot = snapshot
  }
  const snapshot = item.snapshot
  item.status = 'uploading'
  item.error = ''
  uploadingCount.value += 1
  const controller = new AbortController()
  abortControllers.set(item.localId, controller)
  const wasAbortedByCancel = () => controller.signal.aborted
  try {
    const result = await uploadMaterialApi(
      props.courseId,
      {
        file: item.file,
        name: snapshot.name,
        description: snapshot.description || undefined,
        category: snapshot.category,
        knowledgePointIds: snapshot.knowledgePointIds,
      },
      item.idempotencyKey,
      controller.signal,
    )
    if (run.cancelled || abortControllers.get(item.localId) !== controller) {
      return
    }
    item.result = result
    item.status = 'success'
    emit('uploaded', result)
  } catch (err) {
    if (abortControllers.get(item.localId) !== controller) {
      return
    }
    item.status = 'error'
    if (run.cancelled || wasAbortedByCancel()) {
      item.error = '上传已取消；若为网络中断结果可能尚未确认，请刷新列表核对后再决定重试'
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      const message = err.message || '无权上传该课程资料（403）'
      item.error = message
      stopOnForbidden = true
      run.cancelled = true
      abortControllers.forEach((other, localId) => {
        if (localId !== item.localId) other.abort()
      })
      formError.value = message
      emit('forbidden', message)
      return
    }
    item.error = describeMaterialError(err, '上传失败')
    if (
      isApiError(err) &&
      (err.businessCode === 300901 || err.businessCode === 300902 || err.businessCode === 300903)
    ) {
      emit('refresh')
    }
  } finally {
    if (abortControllers.get(item.localId) === controller) {
      abortControllers.delete(item.localId)
    }
    if (activeRun === run) {
      uploadingCount.value = Math.max(0, uploadingCount.value - 1)
    }
  }
}

async function startUpload() {
  if (isUploading.value) return
  formError.value = ''
  stopOnForbidden = false
  const pending = queue.value.filter(
    (item) => item.fileValid && (item.status === 'waiting' || item.status === 'error'),
  )
  if (pending.length === 0) {
    formError.value = '请先选择待上传的合法资料文件'
    return
  }
  // 先本地校验元数据，避免无意义并发请求
  for (const item of pending) {
    if (!item.snapshot) {
      const snapshot = buildSnapshot(item)
      const message = validateSnapshot(snapshot)
      if (message) {
        item.status = 'error'
        item.error = message
      } else {
        item.snapshot = snapshot
      }
    }
  }
  const targets = queue.value.filter(
    (item) => (item.status === 'waiting' || item.status === 'error') && item.snapshot,
  )
  if (targets.length === 0) {
    if (!formError.value) formError.value = '请修正上传信息后重试'
    return
  }
  const waiting = [...targets]
  const run: UploadRun = { cancelled: false }
  activeRun = run
  const workerCount = Math.min(UPLOAD_CONCURRENCY, waiting.length)
  const workers = Array.from({ length: workerCount }, async () => {
    while (waiting.length > 0 && !run.cancelled && !stopOnForbidden) {
      const item = waiting.shift()
      if (!item) break
      if (run.cancelled || stopOnForbidden) break
      await uploadItem(item, true, run)
    }
  })
  await Promise.all(workers)
  if (activeRun === run) {
    activeRun = null
  }
}

function retryItem(item: UploadQueueItem) {
  if (isUploading.value || stopOnForbidden) return
  if (item.status !== 'error' || !item.fileValid) return
  if (!item.snapshot) {
    const snapshot = buildSnapshot(item)
    const message = validateSnapshot(snapshot)
    if (message) {
      item.error = message
      return
    }
    item.snapshot = snapshot
  }
  const run: UploadRun = { cancelled: false }
  activeRun = run
  void uploadItem(item, true, run).finally(() => {
    if (activeRun === run) {
      activeRun = null
    }
  })
}

function cancelUploads() {
  cancelActiveRun(true)
}

function handleOpenChange(open: boolean) {
  if (!open) {
    if (isUploading.value) {
      formError.value = '正在上传中，请等待完成或取消上传后再关闭'
      return
    }
    resetState()
  }
  emit('update:open', open)
}

watch(
  () => props.open,
  (open) => {
    if (!open) {
      resetState()
    }
  },
)

watch(
  () => props.courseId,
  () => {
    resetState()
  },
)

onBeforeUnmount(() => {
  cancelActiveRun()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭上传资料"
      class="w-full max-w-2xl border-sidebar-border bg-background text-foreground sm:max-w-2xl"
      data-testid="material-upload-sheet"
    >
      <div class="flex h-full flex-col gap-4 overflow-y-auto p-5">
        <div class="pr-8">
          <SheetTitle class="text-base">上传课程资料</SheetTitle>
          <SheetDescription class="text-xs">
            支持 PDF、PPTX、DOCX、TXT 与 Markdown（.md/.markdown）。单次最多
            {{ MAX_UPLOAD_BATCH_FILES }} 份，并发 {{ UPLOAD_CONCURRENCY }}，逐文件反馈。
          </SheetDescription>
        </div>

        <Alert v-if="formError" variant="destructive" data-testid="material-upload-form-error">
          <AlertCircle />
          <AlertTitle>无法继续上传</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <div class="flex flex-col gap-3 rounded-lg border border-border bg-muted/15 p-3">
          <div class="grid gap-3 sm:grid-cols-2">
            <div class="flex flex-col gap-1.5">
              <Label for="material-upload-category">资料分类</Label>
              <select
                id="material-upload-category"
                v-model="category"
                class="h-9 w-full rounded-md border border-input bg-background px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
                data-testid="material-upload-category-select"
                :disabled="isUploading"
              >
                <option
                  v-for="option in MATERIAL_CATEGORY_OPTIONS"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.label }}
                </option>
              </select>
            </div>
            <div class="flex flex-col gap-1.5">
              <Label for="material-upload-files">选择文件</Label>
              <input
                id="material-upload-files"
                type="file"
                multiple
                :accept="MATERIAL_ACCEPT"
                class="block h-9 w-full cursor-pointer rounded-md border border-input bg-background px-2 text-xs file:mr-2 file:h-7 file:rounded file:border-0 file:bg-secondary file:px-2 file:text-xs file:text-secondary-foreground"
                data-testid="material-upload-file-input"
                :disabled="isUploading"
                @change="handleFileInputChange"
              />
            </div>
          </div>
          <div class="flex flex-col gap-1.5">
            <Label for="material-upload-description">资料简介（可选）</Label>
            <textarea
              id="material-upload-description"
              v-model="description"
              rows="2"
              maxlength="2000"
              placeholder="批量上传时共用该简介，最多 2000 个字符"
              class="w-full rounded-md border border-input bg-background px-2.5 py-1.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              data-testid="material-upload-description-input"
              :disabled="isUploading"
            />
          </div>
          <div class="flex flex-col gap-1.5">
            <Label>关联知识点（可选）</Label>
            <TaskKnowledgePointPicker
              v-model="knowledgePointIds"
              :all-nodes-flat="allNodesFlat"
              :existing-refs="existingRefs"
              :disabled="isUploading"
            />
          </div>
        </div>

        <div class="flex flex-wrap items-center justify-between gap-2">
          <p class="text-xs text-muted-foreground">
            已选 {{ queue.length }} 份，成功 {{ successCount }} 份
          </p>
          <div class="flex flex-wrap items-center gap-2">
            <Button
              v-if="isUploading"
              type="button"
              variant="outline"
              size="sm"
              data-testid="material-upload-cancel-btn"
              @click="cancelUploads"
            >
              取消上传
            </Button>
            <Button
              type="button"
              size="sm"
              :disabled="isUploading || pendingCount === 0"
              data-testid="material-upload-start-btn"
              @click="startUpload"
            >
              <Loader2 v-if="isUploading" class="animate-spin" />
              <Upload v-else />
              <span>{{ isUploading ? '上传中...' : '开始上传' }}</span>
            </Button>
          </div>
        </div>

        <div
          v-if="queue.length === 0"
          class="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border py-8 text-center text-xs text-muted-foreground"
          data-testid="material-upload-empty"
        >
          <FileUp class="size-6 text-muted-foreground/60" />
          <span>尚未选择文件</span>
        </div>

        <div v-else class="flex flex-col gap-2" data-testid="material-upload-queue">
          <div
            v-for="item in queue"
            :key="item.localId"
            class="flex flex-col gap-2 rounded-lg border border-border bg-background p-3"
            :data-testid="`material-upload-item-${item.localId}`"
          >
            <div class="flex flex-wrap items-start justify-between gap-2">
              <div class="flex min-w-0 flex-col gap-0.5">
                <span class="truncate text-xs font-medium text-foreground">
                  {{ item.file.name }}
                </span>
                <span class="text-[11px] text-muted-foreground"> {{ item.file.size }} 字节 </span>
              </div>
              <div class="flex items-center gap-1.5">
                <Badge
                  v-if="item.status === 'waiting'"
                  variant="secondary"
                  :data-testid="`material-upload-status-${item.localId}`"
                >
                  待上传
                </Badge>
                <Badge v-else-if="item.status === 'uploading'" variant="outline">
                  <Loader2 class="size-3 animate-spin" />
                  <span :data-testid="`material-upload-status-${item.localId}`">上传中</span>
                </Badge>
                <Badge v-else-if="item.status === 'success'" variant="secondary">
                  <CheckCircle2 class="size-3" />
                  <span :data-testid="`material-upload-status-${item.localId}`">已上传</span>
                </Badge>
                <Badge v-else variant="destructive">
                  <span :data-testid="`material-upload-status-${item.localId}`">失败</span>
                </Badge>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :disabled="isUploading || item.status === 'uploading'"
                  :aria-label="`移除 ${item.file.name}`"
                  :data-testid="`material-upload-remove-${item.localId}`"
                  @click="removeItem(item.localId)"
                >
                  <Trash2 />
                </Button>
              </div>
            </div>

            <div class="flex flex-col gap-1">
              <Label :for="`material-upload-name-${item.localId}`" class="text-[11px]">
                资料名称
              </Label>
              <Input
                :id="`material-upload-name-${item.localId}`"
                v-model="item.name"
                maxlength="200"
                class="h-8 text-xs"
                :disabled="isUploading || item.status === 'success' || Boolean(item.snapshot)"
                :data-testid="`material-upload-name-${item.localId}`"
              />
            </div>

            <p
              v-if="item.error"
              class="flex items-start gap-1 text-xs text-destructive"
              :data-testid="`material-upload-error-${item.localId}`"
            >
              <AlertCircle class="mt-0.5 size-3.5 shrink-0" />
              <span>{{ item.error }}</span>
            </p>

            <div v-if="item.status === 'error' && item.fileValid" class="flex justify-end">
              <Button
                type="button"
                variant="outline"
                size="sm"
                :disabled="isUploading || stopOnForbidden"
                :data-testid="`material-upload-retry-${item.localId}`"
                @click="retryItem(item)"
              >
                <RefreshCw />
                <span>重试（复用同一幂等键）</span>
              </Button>
            </div>
          </div>
        </div>

        <p class="text-[11px] text-muted-foreground">
          上传成功后可关闭本面板并在列表查看处理状态；索引进度与隐藏内容确认属于后续步骤。
        </p>
      </div>
    </SheetContent>
  </Sheet>
</template>

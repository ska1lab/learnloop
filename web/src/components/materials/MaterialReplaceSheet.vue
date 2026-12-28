<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Loader2, Replace } from 'lucide-vue-next'
import { replaceMaterialApi } from '@/api/materials'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  MATERIAL_ACCEPT,
  describeMaterialError,
  formatFileSize,
  generateIdempotencyKey,
  validateMaterialFile,
} from '@/utils/materialFiles'
import { isApiError } from '@/utils/request'
import { MATERIAL_ERROR_CODES } from '@/types/material'

const props = defineProps<{
  open: boolean
  courseId: string
  materialId: string | null
  materialName: string
  expectedVersion: number
  readOnlyCourse: boolean
  refreshing?: boolean
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  replaced: []
  refresh: []
  forbidden: [message?: string]
}>()

const file = ref<File | null>(null)
const fileError = ref('')
const formError = ref('')
const submitting = ref(false)
const awaitingRefresh = ref(false)
const idempotencyKey = ref('')
let submitAbort: AbortController | null = null
let unmounted = false

const isRefreshing = computed(() => Boolean(props.refreshing) || awaitingRefresh.value)
const canSubmit = computed(
  () =>
    Boolean(file.value) &&
    !fileError.value &&
    !submitting.value &&
    !isRefreshing.value &&
    !props.readOnlyCourse,
)

function clearSelectedFile() {
  file.value = null
  fileError.value = ''
  idempotencyKey.value = ''
}

function abortSubmit() {
  if (submitAbort) {
    submitAbort.abort()
    submitAbort = null
  }
}

function resetState() {
  abortSubmit()
  file.value = null
  fileError.value = ''
  formError.value = ''
  submitting.value = false
  awaitingRefresh.value = false
  idempotencyKey.value = ''
}

function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  if (isRefreshing.value) {
    input.value = ''
    return
  }
  const picked = input.files?.[0] ?? null
  input.value = ''
  formError.value = ''
  fileError.value = ''
  file.value = null
  idempotencyKey.value = ''
  if (!picked) return
  const validation = validateMaterialFile(picked)
  if (validation.error) {
    fileError.value = validation.error
    return
  }
  file.value = picked
  idempotencyKey.value = generateIdempotencyKey('material-replace')
}

async function submit() {
  if (!canSubmit.value || !file.value || !props.materialId) return
  formError.value = ''
  if (!idempotencyKey.value) {
    idempotencyKey.value = generateIdempotencyKey('material-replace')
  }
  const targetCourseId = props.courseId
  const targetMaterialId = props.materialId
  const controller = new AbortController()
  submitAbort = controller
  submitting.value = true
  try {
    await replaceMaterialApi(
      targetCourseId,
      targetMaterialId,
      { file: file.value, expectedVersion: props.expectedVersion },
      idempotencyKey.value,
      controller.signal,
    )
    if (
      unmounted ||
      submitAbort !== controller ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    emit('replaced')
    emit('update:open', false)
  } catch (err) {
    if (
      unmounted ||
      submitAbort !== controller ||
      !props.open ||
      props.courseId !== targetCourseId ||
      props.materialId !== targetMaterialId
    ) {
      return
    }
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      formError.value = err.message || '无权替换该课程资料（403）'
      emit('forbidden', formError.value)
      emit('update:open', false)
      return
    }
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.CANDIDATE_EXISTS) {
      formError.value = '当前资料已有待处理的替换版本（候选版本），请先处理后再替换（300104）'
      return
    }
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.VERSION_CONFLICT) {
      formError.value =
        '数据已被其他操作修改，正在刷新最新资料版本；刷新完成前请勿重新选择文件或提交（300901）'
      clearSelectedFile()
      awaitingRefresh.value = true
      emit('refresh')
      return
    }
    formError.value = describeMaterialError(err, '替换原件失败')
    if (isApiError(err) && isIdempotencyConflict(err.businessCode)) {
      idempotencyKey.value = ''
      emit('refresh')
    }
  } finally {
    if (submitAbort === controller) submitAbort = null
    if (!unmounted) submitting.value = false
  }
}

function isIdempotencyConflict(code: number | undefined): boolean {
  return code === MATERIAL_ERROR_CODES.IDEMPOTENCY_CONFLICT
}

function handleOpenChange(open: boolean) {
  if (!open && submitting.value) return
  if (!open) resetState()
  emit('update:open', open)
}

watch(
  () => [props.open, props.materialId, props.expectedVersion],
  () => {
    if (!props.open) resetState()
  },
)

watch(
  () => props.refreshing,
  (next, prev) => {
    if (prev && !next && awaitingRefresh.value) {
      awaitingRefresh.value = false
    }
  },
)

watch(
  [() => props.materialId, () => props.expectedVersion],
  ([nextId, nextVersion], [previousId, previousVersion]) => {
    if (!props.open) return
    if (nextId !== previousId || nextVersion !== previousVersion) {
      if (awaitingRefresh.value) {
        formError.value = ''
      }
      awaitingRefresh.value = false
    }
    if (!submitting.value) {
      clearSelectedFile()
    }
  },
)

onBeforeUnmount(() => {
  unmounted = true
  abortSubmit()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭替换原件"
      class="w-full max-w-lg border-sidebar-border bg-background text-foreground sm:max-w-lg"
    >
      <div
        class="flex h-full flex-col gap-4 overflow-y-auto p-5"
        data-testid="material-replace-sheet"
      >
        <div class="pr-8">
          <SheetTitle class="text-base">替换资料原件</SheetTitle>
          <SheetDescription class="text-xs">
            为「{{ materialName }}」上传新原件将生成待发布候选版本，不影响当前版本；当前版本 v{{
              expectedVersion
            }}。
          </SheetDescription>
        </div>

        <Alert v-if="readOnlyCourse" data-testid="material-replace-readonly-hint">
          <AlertCircle />
          <AlertTitle>课程已归档</AlertTitle>
          <AlertDescription>归档课程资料仅可查看，不能替换原件。</AlertDescription>
        </Alert>

        <Alert v-if="isRefreshing" data-testid="material-replace-refreshing">
          <Loader2 class="animate-spin" />
          <AlertTitle>正在刷新最新资料版本</AlertTitle>
          <AlertDescription>
            刷新完成前暂不可选择新文件或提交替换，避免继续使用旧版本提交。
          </AlertDescription>
        </Alert>

        <Alert v-if="formError" variant="destructive" data-testid="material-replace-error">
          <AlertCircle />
          <AlertTitle>替换失败</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <div class="flex flex-col gap-1.5">
          <Label for="material-replace-file">新原件文件</Label>
          <input
            id="material-replace-file"
            type="file"
            :accept="MATERIAL_ACCEPT"
            class="block h-9 w-full cursor-pointer rounded-md border border-input bg-background px-2 text-xs file:mr-2 file:h-7 file:rounded file:border-0 file:bg-secondary file:px-2 file:text-xs file:text-secondary-foreground"
            :disabled="submitting || readOnlyCourse || isRefreshing"
            data-testid="material-replace-file-input"
            @change="handleFileChange"
          />
          <p
            v-if="file"
            class="text-xs text-muted-foreground"
            data-testid="material-replace-file-info"
          >
            已选择：{{ file.name }}（{{ formatFileSize(file.size) }}）
          </p>
          <p
            v-if="fileError"
            class="flex items-start gap-1 text-xs text-destructive"
            data-testid="material-replace-file-error"
          >
            <AlertCircle class="mt-0.5 size-3.5 shrink-0" />
            <span>{{ fileError }}</span>
          </p>
        </div>

        <p
          class="rounded-md border border-border bg-muted/20 p-2.5 text-[11px] text-muted-foreground"
        >
          候选版本创建后需等待隐藏内容检测/索引等后续步骤；本页面不提供候选激活操作。
        </p>

        <div
          class="mt-auto flex flex-wrap items-center justify-end gap-2 border-t border-border pt-4"
        >
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="submitting"
            data-testid="material-replace-cancel"
            @click="handleOpenChange(false)"
          >
            取消
          </Button>
          <Button
            type="button"
            size="sm"
            :disabled="!canSubmit"
            data-testid="material-replace-submit"
            @click="submit"
          >
            <Loader2 v-if="submitting || isRefreshing" class="animate-spin" />
            <Replace v-else />
            <span>{{ isRefreshing ? '刷新中...' : submitting ? '提交中...' : '提交替换' }}</span>
          </Button>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import {
  AlertCircle,
  CheckCircle2,
  Download,
  FileSpreadsheet,
  Folder,
  Loader2,
  Sparkles,
  Upload,
  X,
} from 'lucide-vue-next'
import {
  confirmKnowledgeImportApi,
  downloadKnowledgeImportTemplateApi,
  previewKnowledgeImportApi,
} from '@/api/courseKnowledge'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { COURSE_STATUS_NOT_ALLOWED_CODE } from '@/types/course'
import {
  COURSE_IMPORT_PREVIEW_CHANGED_CODE,
  formatKnowledgeDifficulty,
  KNOWLEDGE_IMPORT_MAX_BYTES,
  KNOWLEDGE_IMPORT_MAX_ROWS,
  type KnowledgeImportPreviewNode,
  type KnowledgePointImportPreview,
  type KnowledgePointImportResult,
} from '@/types/courseKnowledge'
import { isApiError } from '@/utils/request'
import { saveWorkbook } from '@/utils/userCredentialsWorkbook'

const props = defineProps<{
  open: boolean
  courseId: string
  courseName: string
  className: string
  writable: boolean
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  imported: [result: KnowledgePointImportResult]
  forbidden: [message: string]
  statusChanged: []
}>()

const fileInputRef = ref<HTMLInputElement | null>(null)
const selectedFile = ref<File | null>(null)
const downloadBusy = ref(false)
const previewBusy = ref(false)
const commitBusy = ref(false)
const errorMessage = ref('')
const preview = ref<KnowledgePointImportPreview | null>(null)
const commitResult = ref<KnowledgePointImportResult | null>(null)

let previewSeq = 0
let commitSeq = 0
let downloadSeq = 0
let unmounted = false

onBeforeUnmount(() => {
  unmounted = true
  previewSeq += 1
  commitSeq += 1
  downloadSeq += 1
})

const hasChangesToCommit = computed(() => {
  if (!preview.value) return false
  return preview.value.newChapterCount > 0 || preview.value.newPointCount > 0
})

const canConfirm = computed(() => {
  return (
    props.writable &&
    Boolean(selectedFile.value) &&
    Boolean(preview.value) &&
    preview.value!.canCommit &&
    hasChangesToCommit.value &&
    !previewBusy.value &&
    !commitBusy.value
  )
})

const flatPreviewRows = computed(() => {
  const rows: Array<{ node: KnowledgeImportPreviewNode; indent: number }> = []
  function walk(nodes: KnowledgeImportPreviewNode[], indent: number) {
    for (const node of nodes) {
      rows.push({ node, indent })
      if (node.children?.length) {
        walk(node.children, indent + 1)
      }
    }
  }
  walk(preview.value?.previewTree ?? [], 0)
  return rows
})

function resetState() {
  previewSeq += 1
  commitSeq += 1
  downloadSeq += 1
  selectedFile.value = null
  preview.value = null
  commitResult.value = null
  errorMessage.value = ''
  downloadBusy.value = false
  previewBusy.value = false
  commitBusy.value = false
  if (fileInputRef.value) {
    fileInputRef.value.value = ''
  }
}

watch(
  () => [props.open, props.courseId] as const,
  ([isOpen], [prevOpen, prevCourseId]) => {
    if (!isOpen || prevCourseId !== props.courseId || (isOpen && !prevOpen)) {
      resetState()
    }
  },
)

function closeDialog() {
  if (commitBusy.value) return
  emit('update:open', false)
}

function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0] ?? null
  // 选择或清空文件立即废弃旧预览并递增序号丢弃迟到响应
  previewSeq += 1
  preview.value = null
  commitResult.value = null
  errorMessage.value = ''

  if (!picked) {
    selectedFile.value = null
    return
  }
  if (!picked.name.toLowerCase().endsWith('.xlsx')) {
    selectedFile.value = null
    errorMessage.value = '仅支持标准 .xlsx 工作簿文件。'
    input.value = ''
    return
  }
  if (picked.size === 0) {
    selectedFile.value = null
    errorMessage.value = '所选文件为空，请重新选择。'
    input.value = ''
    return
  }
  if (picked.size > KNOWLEDGE_IMPORT_MAX_BYTES) {
    selectedFile.value = null
    errorMessage.value = '文件超过 5 MiB 上限，请精简后重试。'
    input.value = ''
    return
  }
  selectedFile.value = picked
}

function clearFile() {
  previewSeq += 1
  selectedFile.value = null
  preview.value = null
  commitResult.value = null
  errorMessage.value = ''
  if (fileInputRef.value) {
    fileInputRef.value.value = ''
  }
}

async function handleDownloadTemplate() {
  if (downloadBusy.value || !props.courseId) return
  const seq = ++downloadSeq
  downloadBusy.value = true
  errorMessage.value = ''
  const cid = props.courseId
  try {
    const blob = await downloadKnowledgeImportTemplateApi(cid)
    if (unmounted || seq !== downloadSeq || props.courseId !== cid) return
    saveWorkbook(blob, 'learnloop-knowledge-point-import-template.xlsx')
  } catch (err) {
    if (unmounted || seq !== downloadSeq || props.courseId !== cid) return
    handleRequestError(err, '下载导入模板失败，请重试。')
  } finally {
    if (!unmounted && seq === downloadSeq) {
      downloadBusy.value = false
    }
  }
}

async function handlePreview() {
  if (!selectedFile.value || !props.writable || previewBusy.value || commitBusy.value) return
  const seq = ++previewSeq
  const cid = props.courseId
  const file = selectedFile.value
  previewBusy.value = true
  errorMessage.value = ''
  preview.value = null
  commitResult.value = null

  try {
    const result = await previewKnowledgeImportApi(cid, file)
    if (unmounted || seq !== previewSeq || props.courseId !== cid) return
    preview.value = result
  } catch (err) {
    if (unmounted || seq !== previewSeq || props.courseId !== cid) return
    handleRequestError(err, '解析预览失败，请检查是否使用标准 6 列模板。')
  } finally {
    if (!unmounted && seq === previewSeq) {
      previewBusy.value = false
    }
  }
}

async function handleConfirm() {
  if (!canConfirm.value || !selectedFile.value || !preview.value) return
  const seq = ++commitSeq
  const cid = props.courseId
  const file = selectedFile.value
  const previewVersion = preview.value.previewVersion
  commitBusy.value = true
  errorMessage.value = ''

  try {
    const result = await confirmKnowledgeImportApi(cid, file, previewVersion)
    if (unmounted || seq !== commitSeq || props.courseId !== cid) return
    commitResult.value = result
    preview.value = null
    selectedFile.value = null
    if (fileInputRef.value) {
      fileInputRef.value.value = ''
    }
    emit('imported', result)
  } catch (err) {
    if (unmounted || seq !== commitSeq || props.courseId !== cid) return
    if (isApiError(err) && err.businessCode === COURSE_IMPORT_PREVIEW_CHANGED_CODE) {
      // 目录或文件已变化：清空旧预览并强制重做预览
      preview.value = null
      errorMessage.value = err.message || '课程目录或文件内容已变化，请重新解析预览后再确认导入。'
      return
    }
    handleRequestError(err, '确认导入失败，整批未写入，请核对后重试。')
  } finally {
    if (!unmounted && seq === commitSeq) {
      commitBusy.value = false
    }
  }
}

function handleRequestError(err: unknown, fallback: string) {
  if (isApiError(err)) {
    if (err.kind === 'forbidden') {
      emit('forbidden', err.message || '无权操作该课程知识点导入')
      emit('update:open', false)
      return
    }
    if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      preview.value = null
      errorMessage.value = err.message || '课程已归档，当前仅支持只读查阅。'
      emit('statusChanged')
      return
    }
    errorMessage.value = err.message || fallback
    return
  }
  errorMessage.value = err instanceof Error && err.message ? err.message : fallback
}

function actionLabel(action: KnowledgeImportPreviewNode['action']): string {
  switch (action) {
    case 'CREATE':
      return '新增'
    case 'SKIP':
      return '跳过（不覆盖）'
    default:
      return '已有'
  }
}
</script>

<template>
  <DialogRoot :open="open" @update:open="(val) => (val ? undefined : closeDialog())">
    <DialogPortal>
      <DialogOverlay
        class="fixed inset-0 z-50 bg-black/45 data-[state=closed]:animate-out data-[state=open]:animate-in data-[state=closed]:fade-out-0 data-[state=open]:fade-in-0"
      />
      <DialogContent
        class="fixed top-1/2 left-1/2 z-50 flex max-h-[88vh] w-[min(94vw,760px)] -translate-x-1/2 -translate-y-1/2 flex-col overflow-hidden rounded-xl border border-border bg-background shadow-xl"
        data-testid="kp-import-dialog"
      >
        <div class="flex items-start justify-between gap-3 border-b border-border px-5 py-4">
          <div class="space-y-1">
            <DialogTitle class="flex items-center gap-2 text-base font-semibold">
              <FileSpreadsheet class="size-4 text-primary" aria-hidden="true" />
              <span>批量导入知识点</span>
            </DialogTitle>
            <DialogDescription class="text-xs text-muted-foreground">
              目标课程：<span class="font-medium text-foreground">{{ courseName }}</span> （{{
                className
              }}）· 单文件 ≤ 5 MiB、≤ {{ KNOWLEDGE_IMPORT_MAX_ROWS }} 行；
              缺失章节自动补建，同路径已有知识点跳过不覆盖，冲突整批零写入。前置关系请在导入后手动维护。
            </DialogDescription>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="icon"
            class="size-7 shrink-0"
            aria-label="关闭弹窗"
            :disabled="commitBusy"
            @click="closeDialog"
          >
            <X class="size-4" />
          </Button>
        </div>

        <div class="flex flex-1 flex-col gap-4 overflow-y-auto px-5 py-4">
          <!-- Step 1 & 2: Template + File Picker -->
          <div
            class="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border bg-muted/30 p-3"
          >
            <div class="text-xs text-muted-foreground">
              标准 6
              列：一级章节、二级章节、知识点名称、难度（基础/进阶/挑战）、预计时长（分钟）、教学重点（是/否）。
            </div>
            <Button
              type="button"
              variant="outline"
              size="sm"
              :disabled="downloadBusy"
              data-testid="kp-import-download-tpl"
              @click="handleDownloadTemplate"
            >
              <Loader2 v-if="downloadBusy" class="animate-spin" />
              <Download v-else />
              <span>下载模板</span>
            </Button>
          </div>

          <div class="flex flex-wrap items-center gap-2">
            <input
              ref="fileInputRef"
              type="file"
              accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
              class="hidden"
              data-testid="kp-import-file-input"
              @change="handleFileChange"
            />
            <Button
              type="button"
              variant="outline"
              size="sm"
              :disabled="!writable || previewBusy || commitBusy"
              data-testid="kp-import-pick-btn"
              @click="fileInputRef?.click()"
            >
              <Upload />
              <span>{{ selectedFile ? '更换文件' : '选择 XLSX 文件' }}</span>
            </Button>
            <span
              v-if="selectedFile"
              class="inline-flex items-center gap-1.5 rounded-md border border-border bg-background px-2.5 py-1 text-xs"
              data-testid="kp-import-selected-name"
            >
              <FileSpreadsheet class="size-3.5 text-primary" />
              <span>{{ selectedFile.name }}</span>
              <span class="text-muted-foreground"
                >（{{ (selectedFile.size / 1024).toFixed(1) }} KB）</span
              >
              <button
                type="button"
                class="ml-1 text-muted-foreground hover:text-foreground"
                aria-label="移除文件"
                :disabled="previewBusy || commitBusy"
                @click="clearFile"
              >
                <X class="size-3.5" />
              </button>
            </span>
            <Button
              type="button"
              size="sm"
              :disabled="!writable || !selectedFile || previewBusy || commitBusy"
              data-testid="kp-import-preview-btn"
              @click="handlePreview"
            >
              <Loader2 v-if="previewBusy" class="animate-spin" />
              <span>解析并预览</span>
            </Button>
          </div>

          <Alert v-if="errorMessage" variant="destructive" data-testid="kp-import-error">
            <AlertCircle />
            <AlertTitle>无法继续导入</AlertTitle>
            <AlertDescription>{{ errorMessage }}</AlertDescription>
          </Alert>

          <Alert v-if="commitResult" variant="accent" data-testid="kp-import-success">
            <CheckCircle2 />
            <AlertTitle>导入已完成</AlertTitle>
            <AlertDescription>
              共解析 {{ commitResult.totalRows }} 行：新增章节
              {{ commitResult.createdChapterCount }} 个， 新增知识点
              {{ commitResult.createdPointCount }} 个， 跳过已有知识点
              {{ commitResult.skippedCount }} 条。
            </AlertDescription>
          </Alert>

          <!-- Preview Summary & Errors & Tree -->
          <template v-if="preview">
            <div class="flex flex-wrap items-center gap-2" data-testid="kp-import-summary">
              <Badge variant="outline">共 {{ preview.totalRows }} 行</Badge>
              <Badge variant="default">新增章节 {{ preview.newChapterCount }}</Badge>
              <Badge variant="default">新增知识点 {{ preview.newPointCount }}</Badge>
              <Badge variant="secondary">跳过 {{ preview.skipCount }}</Badge>
              <Badge v-if="preview.errorCount > 0" variant="destructive">
                冲突/错误 {{ preview.errorCount }}
              </Badge>
            </div>

            <Alert
              v-if="preview.errorCount > 0"
              variant="destructive"
              data-testid="kp-import-conflicts"
            >
              <AlertCircle />
              <AlertTitle>存在 {{ preview.errorCount }} 处格式或层级冲突，整批零写入</AlertTitle>
              <AlertDescription>
                <ul class="mt-1 list-disc space-y-1 pl-4 text-xs">
                  <li v-for="(issue, idx) in preview.errors" :key="`${issue.rowNumber}-${idx}`">
                    第 {{ issue.rowNumber }} 行（{{ issue.reasonCode }}）：{{ issue.message }}
                  </li>
                </ul>
              </AlertDescription>
            </Alert>

            <Alert
              v-else-if="!hasChangesToCommit"
              variant="accent"
              data-testid="kp-import-noop-alert"
            >
              <AlertCircle />
              <AlertTitle>无新增内容，无需导入</AlertTitle>
              <AlertDescription>
                文件中的所有知识点在当前课程目录中已存在（已跳过且不覆盖），无需执行写入。
              </AlertDescription>
            </Alert>

            <div v-if="preview.skippedRows.length > 0" class="rounded-lg border border-border p-3">
              <div class="mb-1.5 text-xs font-medium text-muted-foreground">
                以下已有知识点将跳过（保留原有属性与状态，不覆盖）：
              </div>
              <ul class="max-h-28 space-y-1 overflow-y-auto text-xs text-muted-foreground">
                <li v-for="item in preview.skippedRows" :key="`${item.rowNumber}-${item.fullPath}`">
                  第 {{ item.rowNumber }} 行 · {{ item.fullPath }} — {{ item.message }}
                </li>
              </ul>
            </div>

            <div class="rounded-lg border border-border">
              <div class="border-b border-border bg-muted/40 px-3 py-2 text-xs font-medium">
                目录变更预览（未写入数据库）
              </div>
              <div
                class="max-h-64 divide-y divide-border overflow-y-auto"
                data-testid="kp-import-tree"
              >
                <div
                  v-for="(row, idx) in flatPreviewRows"
                  :key="`${row.node.fullPath}-${idx}`"
                  class="flex items-center justify-between gap-2 px-3 py-2 text-xs"
                  :style="{ paddingLeft: `${12 + row.indent * 18}px` }"
                >
                  <div class="flex min-w-0 items-center gap-1.5">
                    <Folder
                      v-if="row.node.nodeType === 'CHAPTER'"
                      class="size-3.5 shrink-0 text-amber-600"
                    />
                    <Sparkles v-else class="size-3.5 shrink-0 text-primary" />
                    <span class="truncate font-medium">{{ row.node.name }}</span>
                    <Badge v-if="row.node.isKeyPoint" variant="secondary" class="text-[10px]">
                      重点
                    </Badge>
                    <span v-if="row.node.difficulty" class="text-[11px] text-muted-foreground">
                      {{ formatKnowledgeDifficulty(row.node.difficulty) }}
                    </span>
                    <span
                      v-if="row.node.estimatedMinutes"
                      class="text-[11px] text-muted-foreground"
                    >
                      {{ row.node.estimatedMinutes }} 分钟
                    </span>
                  </div>
                  <Badge
                    :variant="
                      row.node.action === 'CREATE'
                        ? 'default'
                        : row.node.action === 'SKIP'
                          ? 'secondary'
                          : 'outline'
                    "
                    class="shrink-0 text-[10px]"
                  >
                    {{ actionLabel(row.node.action) }}
                  </Badge>
                </div>
              </div>
            </div>
          </template>
        </div>

        <div class="flex items-center justify-end gap-2 border-t border-border px-5 py-3">
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="commitBusy"
            @click="closeDialog"
          >
            {{ commitResult ? '关闭' : '取消' }}
          </Button>
          <Button
            type="button"
            size="sm"
            :disabled="!canConfirm"
            data-testid="kp-import-confirm-btn"
            @click="handleConfirm"
          >
            <Loader2 v-if="commitBusy" class="animate-spin" />
            <span>确认导入</span>
          </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

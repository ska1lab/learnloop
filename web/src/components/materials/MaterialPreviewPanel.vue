<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import {
  AlertCircle,
  ChevronLeft,
  ChevronRight,
  FileText,
  Loader2,
  RefreshCw,
} from 'lucide-vue-next'
import { fetchMaterialOriginalApi, materialOriginalUrl } from '@/api/materials'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  MATERIAL_ERROR_CODES,
  MATERIAL_FORMAT_LABELS,
  type MaterialFileFormat,
} from '@/types/material'
import { decodeMaterialText, describeMaterialError } from '@/utils/materialFiles'
import { openPdfPreview, type PdfPreviewController } from '@/utils/pdfPreview'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  materialId: string
  versionId: string
  fileFormat: MaterialFileFormat | null
  fileName?: string
}>()

const emit = defineEmits<{
  forbidden: [message?: string]
}>()

const loading = ref(false)
const error = ref('')
const pdfController = shallowRef<PdfPreviewController | null>(null)
const pdfPageNo = ref(1)
const pdfPageCount = ref(0)
const pdfRendering = ref(false)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const textContent = ref('')

let loadSeq = 0
let abortController: AbortController | null = null
let renderSeq = 0

const isPdf = computed(() => props.fileFormat === 'PDF')
const isText = computed(() => props.fileFormat === 'TXT' || props.fileFormat === 'MD')
const isUnsupportedOffice = computed(
  () => props.fileFormat === 'PPTX' || props.fileFormat === 'DOCX',
)
const formatLabel = computed(() =>
  props.fileFormat ? MATERIAL_FORMAT_LABELS[props.fileFormat] : '未知格式',
)

function describePreviewError(err: unknown): string {
  if (isApiError(err)) {
    if (err.kind === 'forbidden') {
      return '无权预览该资料原件（403），请确认课程成员关系与权限'
    }
    if (err.businessCode === MATERIAL_ERROR_CODES.NOT_AVAILABLE) {
      return '资料当前不可访问或已清理，无法预览（300105）'
    }
    if (err.businessCode === MATERIAL_ERROR_CODES.PURGED) {
      return '资料原件已永久清理，无法预览（300108）'
    }
    if (err.businessCode === MATERIAL_ERROR_CODES.ORIGINAL_MISSING) {
      return '资料原件缺失，无法读取预览（300109）'
    }
    if (err.businessCode === MATERIAL_ERROR_CODES.RANGE_NOT_SATISFIABLE) {
      return '预览字节范围无效，无法读取 PDF 分段（300110）'
    }
    if (err.businessCode === MATERIAL_ERROR_CODES.NOT_FOUND) {
      return '资料不存在或不可用（300101）'
    }
  }
  return describeMaterialError(err, '加载预览失败')
}

function notifyForbidden(err: unknown, fallback: string): boolean {
  if (!isApiError(err) || err.kind !== 'forbidden') return false
  disposePdf()
  textContent.value = ''
  error.value = describePreviewError(err)
  emit('forbidden', err.message || describePreviewError(err) || fallback)
  return true
}

function disposePdf() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  if (pdfController.value) {
    pdfController.value.destroy()
    pdfController.value = null
  }
  renderSeq += 1
  pdfRendering.value = false
}

async function renderCurrentPdfPage() {
  const controller = pdfController.value
  const canvas = canvasRef.value
  if (!controller || !canvas) return
  const seq = ++renderSeq
  pdfRendering.value = true
  error.value = ''
  try {
    await controller.renderPage(pdfPageNo.value, canvas, { maxWidth: 860 })
  } catch (err) {
    if (seq !== renderSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (notifyForbidden(err, '无权预览该资料原件（403）')) return
    if (pdfController.value === controller) {
      controller.destroy()
      pdfController.value = null
    }
    error.value = describePreviewError(err)
  } finally {
    if (seq === renderSeq) {
      pdfRendering.value = false
    }
  }
}

async function loadPdf(seq: number, initialPage = 1) {
  const controller = new AbortController()
  abortController = controller
  const url = materialOriginalUrl(props.courseId, props.materialId, props.versionId)
  const pdf = await openPdfPreview(url, { signal: controller.signal })
  if (seq !== loadSeq) {
    pdf.destroy()
    return
  }
  pdfController.value = pdf
  pdfPageCount.value = pdf.pageCount
  pdfPageNo.value = Math.min(Math.max(initialPage, 1), Math.max(pdf.pageCount, 1))
  await nextTick()
  if (seq !== loadSeq) return
  await renderCurrentPdfPage()
}

async function loadText(seq: number) {
  const controller = new AbortController()
  abortController = controller
  const res = await fetchMaterialOriginalApi(props.courseId, props.materialId, props.versionId, {
    signal: controller.signal,
  })
  if (seq !== loadSeq) return
  textContent.value = decodeMaterialText(res.data)
}

async function loadPreview(initialPage = 1) {
  const seq = ++loadSeq
  disposePdf()
  loading.value = false
  error.value = ''
  pdfPageCount.value = 0
  pdfPageNo.value = initialPage
  textContent.value = ''
  if (!props.courseId || !props.materialId || !props.versionId || !props.fileFormat) {
    return
  }
  if (isUnsupportedOffice.value || (!isPdf.value && !isText.value)) {
    return
  }
  loading.value = true
  try {
    if (isPdf.value) {
      await loadPdf(seq, initialPage)
    } else {
      await loadText(seq)
    }
  } catch (err) {
    if (seq !== loadSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (notifyForbidden(err, '无权预览该资料原件（403）')) return
    error.value = describePreviewError(err)
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function goPrevPage() {
  if (pdfPageNo.value <= 1 || pdfRendering.value) return
  const targetPage = pdfPageNo.value - 1
  if (!pdfController.value) {
    void loadPreview(targetPage)
    return
  }
  pdfPageNo.value = targetPage
  void renderCurrentPdfPage()
}

function goNextPage() {
  if (pdfPageNo.value >= pdfPageCount.value || pdfRendering.value) return
  const targetPage = pdfPageNo.value + 1
  if (!pdfController.value) {
    void loadPreview(targetPage)
    return
  }
  pdfPageNo.value = targetPage
  void renderCurrentPdfPage()
}

watch(
  () => [props.courseId, props.materialId, props.versionId, props.fileFormat],
  () => {
    void loadPreview()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  loadSeq += 1
  disposePdf()
})
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="material-preview-panel">
    <!-- PPTX / DOCX：不提供假预览 -->
    <Alert v-if="isUnsupportedOffice" data-testid="material-preview-unsupported">
      <FileText />
      <AlertTitle>{{ formatLabel }} 暂不支持在线预览</AlertTitle>
      <AlertDescription>
        请使用下方「下载原件」保存到本地后查看。结构化内容预览将在后续任务接入。
      </AlertDescription>
    </Alert>

    <!-- 无原件或格式未知 -->
    <Alert v-else-if="!versionId || !fileFormat" data-testid="material-preview-unavailable">
      <FileText />
      <AlertTitle>当前版本没有可预览的原件</AlertTitle>
      <AlertDescription> 该版本可能已清理或未保存原始文件信息。 </AlertDescription>
    </Alert>

    <!-- PDF 预览 -->
    <div v-else-if="isPdf" class="flex flex-col gap-2" data-testid="material-pdf-preview">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-1.5">
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="loading || pdfPageNo <= 1 || pdfRendering"
            data-testid="material-pdf-prev"
            @click="goPrevPage"
          >
            <ChevronLeft />
            <span>上一页</span>
          </Button>
          <span
            class="min-w-20 text-center text-xs text-muted-foreground"
            data-testid="material-pdf-page-info"
          >
            <template v-if="pdfPageCount > 0">
              第 {{ pdfPageNo }} / {{ pdfPageCount }} 页
            </template>
            <template v-else>—</template>
          </span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="loading || pdfPageCount === 0 || pdfPageNo >= pdfPageCount || pdfRendering"
            data-testid="material-pdf-next"
            @click="goNextPage"
          >
            <span>下一页</span>
            <ChevronRight />
          </Button>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          :disabled="loading"
          data-testid="material-preview-retry"
          @click="loadPreview"
        >
          <RefreshCw :class="loading ? 'animate-spin' : ''" />
          <span>重新加载预览</span>
        </Button>
      </div>

      <div
        v-if="loading"
        class="flex items-center gap-2 rounded-lg border border-border bg-muted/30 px-3 py-2 text-xs text-muted-foreground"
        data-testid="material-preview-loading"
      >
        <Loader2 class="size-3.5 animate-spin" />
        <span>正在通过鉴权分段读取 PDF...</span>
      </div>

      <Alert v-if="error" variant="destructive" data-testid="material-preview-error">
        <AlertCircle />
        <AlertTitle>PDF 预览加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ error }}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            data-testid="material-preview-error-retry"
            @click="loadPreview"
          >
            重试
          </Button>
        </AlertDescription>
      </Alert>

      <div
        class="flex min-h-40 items-center justify-center overflow-auto rounded-lg border border-border bg-muted/20 p-3"
      >
        <canvas
          ref="canvasRef"
          data-testid="material-pdf-canvas"
          class="max-w-full rounded bg-white shadow-sm"
          :class="loading || error ? 'hidden' : ''"
        />
        <div
          v-if="pdfRendering && !error"
          class="flex items-center gap-2 py-10 text-xs text-muted-foreground"
          data-testid="material-pdf-rendering"
        >
          <Loader2 class="size-3.5 animate-spin" />
          <span>正在渲染页面...</span>
        </div>
      </div>
    </div>

    <!-- TXT / MD 纯文本预览 -->
    <div v-else-if="isText" class="flex flex-col gap-2" data-testid="material-text-preview">
      <div
        v-if="loading"
        class="flex items-center gap-2 rounded-lg border border-border bg-muted/30 px-3 py-2 text-xs text-muted-foreground"
        data-testid="material-preview-loading"
      >
        <Loader2 class="size-3.5 animate-spin" />
        <span>正在读取文本原件...</span>
      </div>

      <Alert v-if="error" variant="destructive" data-testid="material-preview-error">
        <AlertCircle />
        <AlertTitle>文本预览加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ error }}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            data-testid="material-preview-error-retry"
            @click="loadPreview"
          >
            重试
          </Button>
        </AlertDescription>
      </Alert>

      <div
        v-if="!loading && !error"
        class="max-h-96 overflow-auto rounded-lg border border-border bg-background p-3"
      >
        <pre
          class="whitespace-pre-wrap break-words font-mono text-xs leading-relaxed text-foreground"
          data-testid="material-preview-text"
          >{{ textContent }}</pre>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { MobilePdfPreviewController } from '@/utils/pdfPreview'
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  decodeMobileMaterialText,
  describeMobileMaterialError,
  fetchMobileMaterialOriginalBinaryApi,
  fetchMobileMaterialOriginalBlobApi,
  formatMobileMaterialSize,
  isMobileMaterialForbidden,
  isMobileMaterialUnavailableCode,
  mobileMaterialCategoryLabel,
  mobileMaterialFormatLabel,
  triggerMobileBlobDownload,
} from '@/api/materials'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'
import { formatBeijingDateTime } from '@/utils/beijingTime'
import { openMobilePdfPreview } from '@/utils/pdfPreview'

definePage({
  style: {
    navigationBarTitleText: '资料详情',
  },
})

type PreviewMode = 'none' | 'pdf' | 'text' | 'document'

const materialsStore = useMobileMaterialsStore()
const authStore = useAuthStore()
const canAskQuestion = computed(() =>
  (authStore.user?.permissions ?? []).includes('course:qa:ask'),
)
const route = useRoute()
const routePath = route.path

const courseId = ref('')
const materialId = ref('')
const pageForbidden = ref(false)
const pageForbiddenMessage = ref('')
const pageUnavailable = ref(false)
const pageUnavailableMessage = ref('')

const previewMode = ref<PreviewMode>('none')
const previewLoading = ref(false)
const previewError = ref('')
const textContent = ref('')
const pdfPage = ref(1)
const pdfPageCount = ref(0)
const pdfRendering = ref(false)
const pdfRenderError = ref('')
const pdfHostRef = ref<unknown>(null)

const downloading = ref(false)
const downloadError = ref('')
const downloadNotice = ref('')

let visible = false
let backgrounded = false
let previewSeq = 0
let pdfRenderSeq = 0
let downloadSeq = 0
let downloadAbort: AbortController | null = null
let pdfOpenAbort: AbortController | null = null
let textPreviewAbort: AbortController | null = null
let pdfController: MobilePdfPreviewController | null = null

const detail = computed(() => {
  const current = materialsStore.currentDetail
  if (
    !current
    || materialsStore.detailCourseId !== courseId.value
    || materialsStore.detailMaterialId !== materialId.value
  ) {
    return null
  }
  return current
})

const isForbidden = computed(() => pageForbidden.value || materialsStore.detailErrorType === 'forbidden')
const forbiddenText = computed(() =>
  pageForbiddenMessage.value
  || materialsStore.detailError
  || '您无权访问该资料或已不再是该课程成员。当前登录会话保持有效，其他课程不受影响。',
)
const isUnavailable = computed(() =>
  !isForbidden.value
  && (pageUnavailable.value || materialsStore.detailErrorType === 'unavailable'),
)
const unavailableText = computed(() =>
  pageUnavailableMessage.value
  || materialsStore.detailError
  || '该资料不可用、已失效或原件已被清理。',
)
const hasLoadError = computed(() =>
  !isForbidden.value
  && !isUnavailable.value
  && !detail.value
  && !!materialsStore.detailError,
)

const previewDescription = computed(() => {
  const format = detail.value?.fileFormat
  if (format === 'PDF') {
    return 'PDF 原件通过带权限校验的 HTTP Range 分片读取并逐页渲染。'
  }
  if (format === 'TXT' || format === 'MD') {
    return '文本资料以纯文本形式展示，不执行其中的任何标记或脚本。'
  }
  return '该格式暂不支持在线预览，可下载原件查看。'
})

const previewKey = computed(() => {
  const current = detail.value
  if (!current || isForbidden.value || pageUnavailable.value) {
    return ''
  }
  return `${courseId.value}:${materialId.value}:${current.currentVersionId}:${current.fileFormat}`
})

function readId(value: unknown): string {
  if (typeof value !== 'string') {
    return ''
  }
  try {
    return decodeURIComponent(value).trim()
  }
  catch {
    return ''
  }
}

function resolvePdfHost(): HTMLElement | null {
  const value = pdfHostRef.value
  if (value) {
    if (typeof HTMLElement !== 'undefined' && value instanceof HTMLElement) {
      return value
    }
    if (typeof value === 'object' && '$el' in value) {
      const el = (value as { $el?: unknown }).$el
      if (typeof HTMLElement !== 'undefined' && el instanceof HTMLElement) {
        return el
      }
    }
  }
  if (typeof document !== 'undefined' && typeof document.getElementById === 'function') {
    return document.getElementById('mobile-material-pdf-host')
  }
  return null
}

function clearPdfCanvasHost() {
  const host = resolvePdfHost()
  if (host && typeof host.replaceChildren === 'function') {
    host.replaceChildren()
  }
}

function closePreview() {
  previewSeq += 1
  pdfRenderSeq += 1
  if (pdfOpenAbort) {
    pdfOpenAbort.abort()
    pdfOpenAbort = null
  }
  if (textPreviewAbort) {
    textPreviewAbort.abort()
    textPreviewAbort = null
  }
  if (pdfController) {
    pdfController.destroy()
    pdfController = null
  }
  clearPdfCanvasHost()
  previewMode.value = 'none'
  previewLoading.value = false
  previewError.value = ''
  textContent.value = ''
  pdfPage.value = 1
  pdfPageCount.value = 0
  pdfRendering.value = false
  pdfRenderError.value = ''
}

function cancelDownload() {
  if (downloadAbort) {
    downloadAbort.abort()
    downloadAbort = null
  }
  downloadSeq += 1
  downloading.value = false
}

function handlePageForbidden(message: string) {
  closePreview()
  cancelDownload()
  downloadError.value = ''
  downloadNotice.value = ''
  materialsStore.clearCourseCache(courseId.value)
  pageForbidden.value = true
  pageForbiddenMessage.value = message || '无权访问该资料或课程（403），登录会话保持有效'
}

function handleUnavailableMaterial(message: string) {
  closePreview()
  cancelDownload()
  downloadError.value = ''
  downloadNotice.value = ''
  materialsStore.clearDetail(courseId.value, materialId.value)
  pageUnavailable.value = true
  pageUnavailableMessage.value = message || '资料不可用或已失效'
}

function handlePreviewError(err: unknown): boolean {
  if (isMobileMaterialForbidden(err)) {
    handlePageForbidden(describeMobileMaterialError(err, '无权访问该资料或课程（403）'))
    return true
  }
  const code = isMobileApiError(err) && typeof err.code === 'number' ? err.code : null
  if (code !== null && isMobileMaterialUnavailableCode(code)) {
    handleUnavailableMaterial(describeMobileMaterialError(err, '资料不可用或已失效'))
    return true
  }
  return false
}

async function renderPdfPage(pageNumber: number) {
  const controller = pdfController
  if (!controller) {
    return
  }
  if (pageNumber < 1 || pageNumber > controller.pageCount) {
    return
  }
  const renderId = ++pdfRenderSeq
  pdfPage.value = pageNumber
  pdfPageCount.value = controller.pageCount
  pdfRendering.value = true
  pdfRenderError.value = ''
  try {
    if (typeof document === 'undefined') {
      throw new TypeError('当前环境不支持 PDF 预览')
    }
    const host = resolvePdfHost()
    if (!host) {
      throw new Error('PDF 渲染容器未就绪，请重试')
    }
    let canvas = host.querySelector<HTMLCanvasElement>('canvas[data-material-pdf-canvas="true"]')
    if (!canvas) {
      canvas = document.createElement('canvas')
      canvas.setAttribute('data-material-pdf-canvas', 'true')
      canvas.setAttribute('data-testid', 'material-pdf-canvas')
      canvas.style.maxWidth = '100%'
      host.appendChild(canvas)
    }
    const hostWidth = typeof host.clientWidth === 'number' && host.clientWidth > 0 ? host.clientWidth : 0
    const windowWidth = typeof window !== 'undefined' && window.innerWidth > 0 ? window.innerWidth : 360
    const maxWidth = hostWidth > 0 ? hostWidth : Math.max(240, windowWidth - 32)
    await controller.renderPage(pageNumber, canvas, { maxWidth })
    if (renderId !== pdfRenderSeq || controller !== pdfController) {
      return
    }
  }
  catch (err) {
    if (renderId !== pdfRenderSeq) {
      return
    }
    if (isMobileApiError(err) && err.type === 'canceled') {
      return
    }
    if (handlePreviewError(err)) {
      return
    }
    pdfRenderError.value = describeMobileMaterialError(err, 'PDF 页面渲染失败，请重试')
  }
  finally {
    if (renderId === pdfRenderSeq) {
      pdfRendering.value = false
    }
  }
}

async function openPdfPreview(initialPage = 1) {
  const current = detail.value
  if (!current) {
    return
  }
  const contextCourse = courseId.value
  const contextMaterial = materialId.value
  const versionId = current.currentVersionId
  const seq = ++previewSeq
  const openAbort = new AbortController()
  pdfOpenAbort = openAbort
  previewMode.value = 'pdf'
  previewLoading.value = true
  previewError.value = ''
  pdfPage.value = initialPage
  pdfPageCount.value = 0
  pdfRenderError.value = ''
  try {
    const controller = await openMobilePdfPreview(contextCourse, contextMaterial, versionId, {
      signal: openAbort.signal,
    })
    if (
      seq !== previewSeq
      || courseId.value !== contextCourse
      || materialId.value !== contextMaterial
      || pdfOpenAbort !== openAbort
    ) {
      controller.destroy()
      return
    }
    pdfOpenAbort = null
    pdfController = controller
    pdfPageCount.value = controller.pageCount
    previewLoading.value = false
    const targetPage = Math.min(Math.max(initialPage, 1), Math.max(controller.pageCount, 1))
    await nextTick()
    if (seq !== previewSeq) {
      return
    }
    await renderPdfPage(targetPage)
  }
  catch (err) {
    if (pdfOpenAbort === openAbort) {
      pdfOpenAbort = null
    }
    if (seq !== previewSeq) {
      return
    }
    previewLoading.value = false
    if (handlePreviewError(err)) {
      return
    }
    previewError.value = describeMobileMaterialError(err, 'PDF 资料预览失败，请重试')
  }
}

async function loadTextPreview() {
  const current = detail.value
  if (!current) {
    return
  }
  const contextCourse = courseId.value
  const contextMaterial = materialId.value
  const versionId = current.currentVersionId
  const seq = ++previewSeq
  const abortController = new AbortController()
  textPreviewAbort = abortController
  previewMode.value = 'text'
  previewLoading.value = true
  previewError.value = ''
  textContent.value = ''
  try {
    const response = await fetchMobileMaterialOriginalBinaryApi(contextCourse, contextMaterial, versionId, {
      signal: abortController.signal,
    })
    if (seq !== previewSeq || textPreviewAbort !== abortController) {
      return
    }
    textContent.value = decodeMobileMaterialText(response.data)
    previewLoading.value = false
  }
  catch (err) {
    if (seq !== previewSeq) {
      return
    }
    if (isMobileApiError(err) && err.type === 'canceled') {
      return
    }
    previewLoading.value = false
    if (handlePreviewError(err)) {
      return
    }
    previewError.value = describeMobileMaterialError(err, '文本资料预览失败，请重试')
  }
  finally {
    if (textPreviewAbort === abortController) {
      textPreviewAbort = null
    }
  }
}

function startPreview() {
  closePreview()
  const current = detail.value
  if (!current) {
    return
  }
  if (current.fileFormat === 'PDF') {
    void openPdfPreview()
  }
  else if (current.fileFormat === 'TXT' || current.fileFormat === 'MD') {
    void loadTextPreview()
  }
  else {
    previewMode.value = 'document'
  }
}

function retryPreview() {
  startPreview()
}

function retryPdfPage() {
  if (pdfRendering.value) {
    return
  }
  const targetPage = pdfPage.value
  if (pdfRenderError.value || !pdfController) {
    closePreview()
    void openPdfPreview(targetPage)
    return
  }
  void renderPdfPage(targetPage)
}

function navigatePdfPage(targetPage: number) {
  if (pdfRendering.value || !pdfController) {
    return
  }
  if (targetPage < 1 || targetPage > pdfPageCount.value) {
    return
  }
  if (pdfRenderError.value) {
    closePreview()
    void openPdfPreview(targetPage)
    return
  }
  void renderPdfPage(targetPage)
}

function goPrevPdfPage() {
  navigatePdfPage(pdfPage.value - 1)
}

function goNextPdfPage() {
  navigatePdfPage(pdfPage.value + 1)
}

async function handleDownload() {
  if (downloading.value) {
    return
  }
  const current = detail.value
  if (!current) {
    return
  }
  const contextCourse = courseId.value
  const contextMaterial = materialId.value
  const versionId = current.currentVersionId
  const seq = ++downloadSeq
  const controller = new AbortController()
  downloadAbort = controller
  downloading.value = true
  downloadError.value = ''
  downloadNotice.value = ''
  try {
    const file = await fetchMobileMaterialOriginalBlobApi(
      contextCourse,
      contextMaterial,
      versionId,
      current.originalFileName,
      controller.signal,
    )
    if (seq !== downloadSeq || courseId.value !== contextCourse || materialId.value !== contextMaterial) {
      return
    }
    const started = triggerMobileBlobDownload(file.blob, file.fileName)
    if (!started) {
      downloadError.value = '当前环境不支持文件下载，请在手机浏览器 H5 中重试'
      return
    }
    downloadNotice.value = `已开始下载「${file.fileName}」`
  }
  catch (err) {
    if (seq !== downloadSeq) {
      return
    }
    if (isMobileApiError(err) && err.type === 'canceled') {
      return
    }
    if (handlePreviewError(err)) {
      return
    }
    downloadError.value = describeMobileMaterialError(err, '资料原件下载失败，请重试')
    uni.showToast({ icon: 'none', title: downloadError.value })
  }
  finally {
    if (downloadAbort === controller) {
      downloadAbort = null
      if (seq === downloadSeq) {
        downloading.value = false
      }
    }
  }
}

async function refresh() {
  const contextCourse = courseId.value
  const contextMaterial = materialId.value
  const wasBlockedBefore = pageForbidden.value || pageUnavailable.value
  const loaded = await materialsStore.loadDetail(contextCourse, contextMaterial)
  if (courseId.value !== contextCourse || materialId.value !== contextMaterial) {
    return
  }
  if (loaded) {
    if (wasBlockedBefore) {
      pageForbidden.value = false
      pageForbiddenMessage.value = ''
      pageUnavailable.value = false
      pageUnavailableMessage.value = ''
    }
    return
  }
  if (materialsStore.detailErrorType === 'forbidden') {
    handlePageForbidden(materialsStore.detailError || '无权访问该资料或课程（403），登录会话保持有效')
  }
  else if (materialsStore.detailErrorType === 'unavailable') {
    closePreview()
  }
}

function retryDetail() {
  pageForbidden.value = false
  pageForbiddenMessage.value = ''
  pageUnavailable.value = false
  pageUnavailableMessage.value = ''
  downloadError.value = ''
  downloadNotice.value = ''
  void refresh()
}

function goBack() {
  closePreview()
  uni.navigateBack({
    fail() {
      goBackToCourseList()
    },
  })
}

function askAboutMaterial() {
  const current = detail.value
  if (!current || !courseId.value || !canAskQuestion.value)
    return
  closePreview()
  uni.navigateTo({
    url: `/pages/qa/chat?courseId=${encodeURIComponent(courseId.value)}&scopeType=MATERIALS&materialIds=${encodeURIComponent(current.id)}&materialName=${encodeURIComponent(current.name)}&fresh=1`,
  })
}

function goBackToCourseList() {
  closePreview()
  materialsStore.clearCourseCache(courseId.value)
  uni.switchTab({
    url: '/pages/course/index',
  })
}

function applyQuery(query: Record<string, unknown>): boolean {
  const nextCourse = readId(query.courseId)
  const nextMaterial = readId(query.materialId)
  if (nextCourse === courseId.value && nextMaterial === materialId.value) {
    return false
  }
  closePreview()
  cancelDownload()
  downloadError.value = ''
  downloadNotice.value = ''
  pageForbidden.value = false
  pageForbiddenMessage.value = ''
  pageUnavailable.value = false
  pageUnavailableMessage.value = ''
  if (courseId.value && materialId.value) {
    materialsStore.clearDetail(courseId.value, materialId.value)
  }
  courseId.value = nextCourse
  materialId.value = nextMaterial
  return true
}

function handleVisibilityChange() {
  if (document.visibilityState !== 'visible') {
    backgrounded = true
  }
  else if (visible && backgrounded) {
    backgrounded = false
    void refresh()
  }
}

watch(previewKey, (key) => {
  if (!key) {
    closePreview()
    return
  }
  startPreview()
})

// #ifdef H5
watch(() => route.query, (query) => {
  if (visible && !backgrounded && route.path === routePath && applyQuery(query)) {
    void refresh()
  }
}, { flush: 'post' })
// #endif

onLoad((options) => {
  applyQuery((options ?? {}) as Record<string, unknown>)
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', handleVisibilityChange)
  }
})

onShow(() => {
  visible = true
  backgrounded = false
  // #ifdef H5
  if (route.path === routePath) {
    applyQuery(route.query as Record<string, unknown>)
  }
  // #endif
  void refresh()
})

onHide(() => {
  visible = false
})

onUnload(() => {
  visible = false
  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
  }
  closePreview()
  cancelDownload()
  if (courseId.value) {
    materialsStore.clearDetail(courseId.value)
  }
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4" data-testid="material-detail-page">
    <!-- 403 失权 -->
    <view v-if="isForbidden" class="ll-card p-5" data-testid="material-detail-forbidden">
      <view class="text-16px text-[#b43e32] font-600">
        无法访问该资料（403）
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ forbiddenText }}
      </view>
      <button
        data-testid="material-forbidden-back-btn"
        class="mt-4 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        @click="goBackToCourseList"
      >
        返回课程列表
      </button>
    </view>

    <!-- 资料不可用/失效 -->
    <view v-else-if="isUnavailable" class="ll-card p-5" data-testid="material-detail-unavailable">
      <view class="text-15px text-[#17211f] font-600">
        资料不可用或已失效
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ unavailableText }}
      </view>
      <view class="mt-4 flex gap-2">
        <button
          data-testid="material-unavailable-retry-btn"
          class="h-38px center flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="retryDetail"
        >
          重试
        </button>
        <button
          data-testid="material-unavailable-back-btn"
          class="h-38px center flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white"
          @click="goBack"
        >
          返回上一页
        </button>
      </view>
    </view>

    <!-- 其他加载错误 -->
    <view v-else-if="hasLoadError" class="ll-card p-5" data-testid="material-detail-error">
      <view class="text-15px text-[#17211f] font-600">
        {{ materialsStore.detailErrorType === 'service_unavailable' ? '服务暂不可用' : '加载资料详情失败' }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ materialsStore.detailError }}
      </view>
      <view class="mt-4 flex gap-2">
        <button
          data-testid="material-detail-retry-btn"
          class="h-38px center flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="retryDetail"
        >
          重试
        </button>
        <button
          data-testid="material-detail-back-btn"
          class="h-38px center flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white"
          @click="goBack"
        >
          返回上一页
        </button>
      </view>
    </view>

    <!-- 加载态 -->
    <view v-else-if="!detail" class="flex flex-col gap-3" data-testid="material-detail-loading">
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
      <view class="h-140px rounded-14px bg-[#eef2f0]" />
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
    </view>

    <!-- 资料详情 -->
    <template v-else>
      <view class="ll-card mb-3 p-4" data-testid="material-detail-card">
        <view class="flex items-start justify-between gap-2">
          <view class="min-w-0 flex-1">
            <view class="text-18px text-[#17211f] font-600 leading-snug" data-testid="material-detail-name">
              {{ detail.name }}
            </view>
            <view class="mt-1 break-all text-11px text-[#5a6663]" data-testid="material-detail-original-name">
              原文件：{{ detail.originalFileName }}
            </view>
          </view>
        </view>
        <view class="mt-2.5 flex flex-wrap items-center gap-2">
          <view
            class="rounded-full bg-[#e4eeeb] px-2.5 py-0.5 text-11px text-[#1f5e5b] font-500"
            data-testid="material-detail-category"
          >
            {{ mobileMaterialCategoryLabel(detail.category) }}
          </view>
          <view
            class="rounded-full bg-[#eef2f0] px-2.5 py-0.5 text-11px text-[#17211f]"
            data-testid="material-detail-format"
          >
            {{ mobileMaterialFormatLabel(detail.fileFormat) }}
          </view>
          <view
            class="rounded-full bg-[#eef2f0] px-2.5 py-0.5 text-11px text-[#17211f]"
            data-testid="material-detail-size"
          >
            {{ formatMobileMaterialSize(detail.sizeBytes) }}
          </view>
          <view
            class="rounded-full bg-[#fef3e2] px-2.5 py-0.5 text-11px text-[#9a5b13]"
            data-testid="material-detail-version"
          >
            v{{ detail.versionNo }}
          </view>
        </view>
        <view class="mt-3 border-t border-[#eef2f0] pt-3">
          <view class="mb-1 text-13px text-[#17211f] font-600">
            资料说明
          </view>
          <view class="text-13px text-[#5a6663] leading-relaxed" data-testid="material-detail-description">
            {{ detail.description || '授课教师暂未填写资料说明。' }}
          </view>
        </view>
        <view class="mt-3 border-t border-[#eef2f0] pt-3 text-11px text-[#5a6663]" data-testid="material-detail-update-time">
          更新时间：{{ formatBeijingDateTime(detail.updateTime, '—') }}
        </view>
        <button
          v-if="canAskQuestion"
          class="m-0 mt-3 h-38px w-full rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
          data-testid="qa-material-ask-btn"
          @click="askAboutMaterial"
        >
          针对本资料提问
        </button>
      </view>

      <view class="ll-card mb-3 p-4" data-testid="material-detail-knowledge-points">
        <view class="mb-2 text-14px text-[#17211f] font-600">
          关联知识点
        </view>
        <view v-if="detail.knowledgePoints.length === 0" class="text-12px text-[#5a6663]">
          未关联知识点。
        </view>
        <view v-else class="flex flex-wrap gap-2">
          <view
            v-for="point in detail.knowledgePoints"
            :key="point.id"
            class="rounded-full bg-[#e4eeeb] px-2.5 py-1 text-11px text-[#1f5e5b]"
            :data-testid="`material-knowledge-point-${point.id}`"
          >
            {{ point.name }}
          </view>
        </view>
      </view>

      <view class="ll-card mb-3 p-4" data-testid="material-preview-section">
        <view class="mb-1 flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            资料预览
          </view>
          <text class="text-11px text-[#5a6663]">每次打开均校验权限</text>
        </view>
        <view class="text-12px text-[#5a6663] leading-relaxed">
          {{ previewDescription }}
        </view>

        <view
          v-if="previewMode === 'document'"
          data-testid="material-preview-document-notice"
          class="mt-3 rounded-10px bg-[#f7f8f6] px-3 py-3 text-12px text-[#5a6663] leading-relaxed"
        >
          暂不支持该格式（{{ mobileMaterialFormatLabel(detail.fileFormat) }}）在线预览，请使用下方按钮下载原件查看。
        </view>

        <template v-else-if="previewMode === 'pdf' || previewMode === 'text'">
          <view v-if="previewError" data-testid="material-preview-error" class="mt-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5">
            <view class="text-12px text-[#b43e32] leading-relaxed">
              {{ previewError }}
            </view>
            <button
              data-testid="material-preview-retry-btn"
              class="mt-2 h-34px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
              @click="retryPreview"
            >
              重试预览
            </button>
          </view>

          <view
            v-else-if="previewLoading"
            data-testid="material-preview-loading"
            class="mt-3 rounded-10px bg-[#f7f8f6] px-3 py-3 text-12px text-[#5a6663]"
          >
            正在加载{{ previewMode === 'pdf' ? ' PDF ' : '文本' }}预览…
          </view>

          <template v-else-if="previewMode === 'pdf'">
            <view class="mt-3 flex items-center justify-between gap-2">
              <button
                data-testid="material-pdf-prev"
                class="m-0 h-34px flex-1 border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
                :disabled="pdfPage <= 1 || pdfRendering"
                @click="goPrevPdfPage"
              >
                上一页
              </button>
              <text data-testid="material-pdf-page-info" class="shrink-0 text-12px text-[#17211f]">
                第 {{ pdfPage }} / {{ pdfPageCount }} 页
              </text>
              <button
                data-testid="material-pdf-next"
                class="m-0 h-34px flex-1 border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
                :disabled="pdfPage >= pdfPageCount || pdfRendering"
                @click="goNextPdfPage"
              >
                下一页
              </button>
            </view>
            <view v-if="pdfRendering" data-testid="material-pdf-rendering" class="mt-2 text-center text-11px text-[#5a6663]">
              正在渲染第 {{ pdfPage }} 页…
            </view>
            <view v-if="pdfRenderError" data-testid="material-pdf-render-error" class="mt-2 rounded-10px bg-[#fdf2f0] px-3 py-2.5">
              <view class="text-12px text-[#b43e32] leading-relaxed">
                {{ pdfRenderError }}
              </view>
              <button
                data-testid="material-pdf-render-retry"
                class="mt-2 h-34px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
                @click="retryPdfPage"
              >
                重试当前页
              </button>
            </view>
            <view class="mt-3 max-h-70vh w-full overflow-auto rounded-10px bg-[#f7f8f6] p-1">
              <view
                id="mobile-material-pdf-host"
                ref="pdfHostRef"
                data-testid="material-pdf-canvas-host"
                class="w-full flex justify-center"
              />
            </view>
          </template>

          <view
            v-else-if="previewMode === 'text'"
            data-testid="material-text-preview"
            class="mt-3 max-h-60vh overflow-auto rounded-10px bg-[#f7f8f6] p-3"
          >
            <text
              v-if="textContent"
              data-testid="material-preview-text"
              selectable
              class="whitespace-pre-wrap break-all text-13px text-[#17211f] leading-relaxed"
            >
              {{ textContent }}
            </text>
            <text v-else class="text-12px text-[#5a6663]">（文本内容为空）</text>
          </view>
        </template>
      </view>

      <view class="ll-card mb-3 p-4" data-testid="material-download-section">
        <view class="mb-1 text-14px text-[#17211f] font-600">
          原件下载
        </view>
        <view class="text-12px text-[#5a6663] leading-relaxed">
          将重新校验课程成员权限，按原文件名保存；不生成公开访问链接。
        </view>
        <button
          data-testid="material-download-btn"
          class="mt-3 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
          :disabled="downloading"
          @click="handleDownload"
        >
          {{ downloading ? '正在准备下载…' : '下载原件' }}
        </button>
        <view
          v-if="downloadError"
          data-testid="material-download-error"
          class="mt-2 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32] leading-relaxed"
        >
          {{ downloadError }}
        </view>
        <view
          v-if="downloadNotice"
          data-testid="material-download-notice"
          class="mt-2 rounded-10px bg-[#e4eeeb] px-3 py-2.5 text-12px text-[#1f5e5b] leading-relaxed"
        >
          {{ downloadNotice }}
        </view>
      </view>

      <view class="px-1 pt-1 text-center text-11px text-[#5a6663] leading-relaxed">
        仅展示已向全体课程成员开放且当前版本可用的资料，预览与下载均需有效课程成员身份。
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Download, FileSpreadsheet, X } from 'lucide-vue-next'
import { exportCourseAnalyticsApi } from '@/api/courseAnalytics'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  analyticsSourceLabel,
  COURSE_ANALYTICS_EXPORT_SHEETS,
  COURSE_ANALYTICS_EXPORT_WARNING,
  COURSE_ANALYTICS_SOURCE_ARCHIVE,
  COURSE_ANALYTICS_SOURCE_LIVE,
  COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE,
  type CourseAnalyticsOverview,
} from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  snapshotId: string | null
  overview: CourseAnalyticsOverview | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  forbidden: [message: string]
}>()

const loading = ref(false)
const errorMessage = ref('')

let requestSeq = 0
let abortController: AbortController | null = null

const meta = computed(() => props.overview?.meta ?? null)

const sourceDetail = computed(() => {
  const current = meta.value
  if (!current) return ''
  const sequence = current.sequenceNo ? `批次 #${current.sequenceNo}` : '批次 #—'
  if (current.source === COURSE_ANALYTICS_SOURCE_LIVE) {
    return '实时统计 LIVE（按当前数据生成，非归档冻结）'
  }
  if (current.source === COURSE_ANALYTICS_SOURCE_ARCHIVE) {
    return `归档冻结快照 ARCHIVE · ${sequence} · 归档于 ${formatUtcToBeijingMinute(current.archivedAt ?? current.asOf)}`
  }
  if (current.source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE) {
    return `升级时补建基线 · ${sequence} · 采集于 ${formatUtcToBeijingMinute(current.capturedAt ?? current.asOf)}`
  }
  return `${analyticsSourceLabel(current.source)} · ${sequence}`
})

const fallbackFileName = computed(() => {
  const snapshotId = props.snapshotId?.trim()
  return snapshotId
    ? `course-analytics-${props.courseId}-snapshot-${snapshotId}.xlsx`
    : `course-analytics-${props.courseId}-live.xlsx`
})

function cancelPending() {
  abortController?.abort()
  abortController = null
  requestSeq += 1
  loading.value = false
}

function close() {
  cancelPending()
  errorMessage.value = ''
  emit('update:open', false)
}

function triggerDownload(blob: Blob, fileName: string) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.rel = 'noopener'
  link.style.display = 'none'
  document.body.appendChild(link)
  try {
    link.click()
  } finally {
    link.remove()
    URL.revokeObjectURL(url)
  }
}

function resolveErrorMessage(err: unknown): string {
  if (err instanceof Error && err.message) return err.message
  return '导出失败，未生成文件，请稍后重试'
}

async function confirmExport() {
  if (loading.value || !props.open || !props.overview) return
  const cid = props.courseId
  const snapshotId = props.snapshotId ?? null
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await exportCourseAnalyticsApi(cid, snapshotId, controller.signal)
    if (seq !== requestSeq || !props.open || props.courseId !== cid) return
    triggerDownload(result.blob, result.fileName || fallbackFileName.value)
    loading.value = false
    emit('update:open', false)
  } catch (err) {
    if (seq !== requestSeq || props.courseId !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    errorMessage.value = resolveErrorMessage(err)
    if (isApiError(err) && (err.kind === 'forbidden' || err.httpStatus === 403)) {
      emit('forbidden', err.message || '无权导出该课程学情数据')
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      errorMessage.value = ''
      return
    }
    cancelPending()
  },
)

onBeforeUnmount(() => {
  cancelPending()
})
</script>

<template>
  <div
    v-if="open"
    class="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
    data-testid="analytics-export-dialog-backdrop"
    @click.self="close"
  >
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="analytics-export-dialog-title"
      class="max-h-[90vh] w-full max-w-xl overflow-y-auto rounded-xl border border-border bg-background p-5 shadow-xl"
      data-testid="analytics-export-dialog"
    >
      <div class="flex items-start justify-between gap-3">
        <div class="flex flex-col gap-1">
          <h3
            id="analytics-export-dialog-title"
            class="flex items-center gap-2 text-base font-semibold text-foreground"
          >
            <FileSpreadsheet class="size-4 text-primary" />
            <span>确认导出学情分析 Excel</span>
          </h3>
          <p class="text-xs text-muted-foreground">
            请核对数据范围与工作表内容；确认后才会发起导出请求，取消不会产生任何请求。
          </p>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-7 w-7 p-0"
          aria-label="关闭导出确认"
          :disabled="loading"
          data-testid="analytics-export-cancel-icon"
          @click="close"
        >
          <X class="size-4" />
        </Button>
      </div>

      <div class="mt-4 flex flex-col gap-3 text-xs">
        <div
          class="rounded-lg border border-border bg-muted/20 p-3"
          data-testid="analytics-export-scope"
        >
          <div class="flex flex-wrap items-center gap-2">
            <span class="text-muted-foreground">课程 / 教学班：</span>
            <span class="font-medium text-foreground" data-testid="analytics-export-course">
              {{ overview?.courseName || '—' }} · {{ overview?.className || '—' }}
            </span>
          </div>
          <div class="mt-1.5 flex flex-wrap items-center gap-2">
            <span class="text-muted-foreground">数据来源与批次：</span>
            <Badge
              variant="outline"
              class="h-5 px-1.5 text-[10px]"
              data-testid="analytics-export-source"
            >
              {{ sourceDetail }}
            </Badge>
          </div>
          <div class="mt-1.5 text-muted-foreground">
            统计口径版本：{{ meta?.metricVersion || '—' }}
            <template v-if="meta?.snapshotId"> · 快照：{{ meta.snapshotId }} </template>
            <template v-else> · 实时数据</template>
          </div>
        </div>

        <div>
          <p class="font-medium text-foreground">将生成以下 4 张工作表</p>
          <ul class="mt-2 grid gap-1.5 sm:grid-cols-2" data-testid="analytics-export-sheets">
            <li
              v-for="sheet in COURSE_ANALYTICS_EXPORT_SHEETS"
              :key="sheet"
              class="flex items-center gap-2 rounded-md border border-border px-2.5 py-1.5 text-foreground"
            >
              <FileSpreadsheet class="size-3.5 text-primary" />
              <span>{{ sheet }}</span>
            </li>
          </ul>
        </div>

        <Alert data-testid="analytics-export-warning">
          <AlertCircle />
          <AlertTitle>数据范围提示</AlertTitle>
          <AlertDescription>
            导出文件{{
              COURSE_ANALYTICS_EXPORT_WARNING
            }}。学号与文本按字符串写入并做公式注入中和，不修改任何学生数据或快照。
          </AlertDescription>
        </Alert>

        <Alert v-if="errorMessage" variant="destructive" data-testid="analytics-export-error">
          <AlertCircle />
          <AlertTitle>导出失败，未生成文件</AlertTitle>
          <AlertDescription>
            <span>{{ errorMessage }}</span>
            <span class="mt-1 block text-[11px]">请稍后重试；本次未触发浏览器下载。</span>
          </AlertDescription>
        </Alert>
      </div>

      <div class="mt-5 flex justify-end gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="loading"
          data-testid="analytics-export-cancel"
          @click="close"
        >
          取消
        </Button>
        <Button
          type="button"
          size="sm"
          :disabled="loading"
          data-testid="analytics-export-confirm"
          @click="confirmExport"
        >
          <Download :class="loading ? 'size-3.5 animate-spin' : 'size-3.5'" />
          <span>{{ loading ? '正在生成并审计…' : '确认导出' }}</span>
        </Button>
      </div>
    </div>
  </div>
</template>

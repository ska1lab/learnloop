<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { Activity, AlertCircle, RefreshCw } from 'lucide-vue-next'
import { fetchCourseAnalyticsTrendApi } from '@/api/courseAnalytics'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import {
  COURSE_ANALYTICS_TREND_RANGE_OPTIONS,
  type CourseAnalyticsTrend,
  type CourseAnalyticsTrendPreset,
} from '@/types/courseAnalytics'
import { isApiError } from '@/utils/request'

type RangeSelection = `${CourseAnalyticsTrendPreset}` | 'custom'

const props = defineProps<{
  courseId: string
  snapshotId: string | null
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const rangeButtons: Array<{ key: `${CourseAnalyticsTrendPreset}`; label: string }> =
  COURSE_ANALYTICS_TREND_RANGE_OPTIONS.map((days) => ({
    key: `${days}` as `${CourseAnalyticsTrendPreset}`,
    label: `近 ${days} 天`,
  }))

const rangeSelection = ref<RangeSelection>('14')
const customFrom = ref('')
const customTo = ref('')
const customError = ref('')
const loading = ref(false)
const errorMessage = ref('')
const trend = ref<CourseAnalyticsTrend | null>(null)

let requestSeq = 0
let abortController: AbortController | null = null

const chart = computed(() => {
  const items = trend.value?.items ?? []
  const width = 640
  const height = 148
  const padX = 16
  const padY = 14
  const maxCount = Math.max(1, ...items.map((item) => item.completedCount))
  const usableWidth = width - padX * 2
  const usableHeight = height - padY * 2
  const step = items.length > 1 ? usableWidth / (items.length - 1) : 0
  const points = items.map((item, index) => {
    const x = items.length > 1 ? padX + index * step : width / 2
    const barHeight =
      item.completedCount > 0 ? Math.max(6, (item.completedCount / maxCount) * usableHeight) : 2
    const y = height - padY - barHeight
    return {
      ...item,
      x,
      y,
      yBottom: height - padY,
      isPeak: item.completedCount > 0 && item.completedCount === maxCount,
      isActive: item.completedCount > 0,
    }
  })
  return {
    width,
    height,
    padX,
    padY,
    maxCount,
    points,
  }
})

function validateCustomRange(): string {
  const from = customFrom.value.trim()
  const to = customTo.value.trim()
  if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(to)) {
    return '请选择完整的自定义起止日期'
  }
  if (from > to) {
    return '起始日期不能晚于结束日期'
  }
  const fromMs = Date.parse(`${from}T00:00:00Z`)
  const toMs = Date.parse(`${to}T00:00:00Z`)
  if (!Number.isFinite(fromMs) || !Number.isFinite(toMs)) {
    return '日期格式不正确，须为 YYYY-MM-DD'
  }
  const span = Math.round((toMs - fromMs) / 86400000) + 1
  if (span > 366) {
    return '自定义日期范围最多 366 天'
  }
  return ''
}

function selectRange(selection: RangeSelection) {
  if (rangeSelection.value === selection) return
  rangeSelection.value = selection
  customError.value = ''
  if (selection !== 'custom') {
    void loadTrend()
  }
}

function applyCustomRange() {
  const validation = validateCustomRange()
  customError.value = validation
  if (validation) {
    abortController?.abort()
    abortController = null
    requestSeq += 1
    loading.value = false
    trend.value = null
    return
  }
  void loadTrend()
}

async function loadTrend() {
  const cid = props.courseId
  const snapshotId = props.snapshotId ?? null
  if (!cid) return
  if (rangeSelection.value === 'custom') {
    const validation = validateCustomRange()
    if (validation) {
      customError.value = validation
      return
    }
  }
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  customError.value = ''
  const selectionAtRequest = rangeSelection.value
  const query =
    selectionAtRequest === 'custom'
      ? { from: customFrom.value.trim(), to: customTo.value.trim() }
      : { range: Number(selectionAtRequest) as CourseAnalyticsTrendPreset }

  const isStale = () =>
    seq !== requestSeq ||
    props.courseId !== cid ||
    (props.snapshotId ?? null) !== snapshotId ||
    rangeSelection.value !== selectionAtRequest

  try {
    const res = await fetchCourseAnalyticsTrendApi(cid, query, {
      snapshotId,
      signal: controller.signal,
    })
    if (isStale()) return
    trend.value = res
  } catch (err) {
    if (isStale()) return
    if (isApiError(err) && err.kind === 'canceled') return
    trend.value = null
    if (
      isApiError(err) &&
      (err.kind === 'forbidden' || err.httpStatus === 403 || err.code === 403)
    ) {
      const message = err.message || '无权查看该课程的趋势统计'
      errorMessage.value = message
      emit('forbidden', message)
      return
    }
    if (isApiError(err) && err.businessCode === 200601) {
      errorMessage.value = '该统计批次暂不可用，无法展示趋势。'
    } else if (isApiError(err) && err.kind === 'service_unavailable') {
      errorMessage.value = '趋势统计服务暂不可用，请稍后重试。'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载完成趋势失败，请稍后重试'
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
  [() => props.courseId, () => props.snapshotId],
  ([cid, _snapshotId], previous) => {
    const previousCid = previous?.[0]
    if (cid !== previousCid) {
      rangeSelection.value = '14'
      customFrom.value = ''
      customTo.value = ''
      customError.value = ''
    }
    void loadTrend()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  abortController?.abort()
  abortController = null
  requestSeq += 1
})
</script>

<template>
  <Card data-testid="analytics-trend-panel">
    <CardHeader class="pb-2">
      <div class="flex flex-wrap items-start justify-between gap-2">
        <div class="flex flex-col gap-1">
          <CardTitle class="flex items-center gap-2 text-base">
            <Activity class="size-4 text-primary" />
            <span>完成趋势（北京时间自然日）</span>
          </CardTitle>
          <CardDescription class="text-xs">
            仅统计当前有效学生的当前有效完成记录（含必做与选做）；撤销后原日期不计，重做只计新日期，无完成日期显示
            0。
          </CardDescription>
        </div>
        <div
          class="flex flex-wrap items-center gap-1 rounded-[8px] border border-border bg-surface-column p-0.5"
          role="group"
          aria-label="趋势日期范围"
        >
          <button
            v-for="option in rangeButtons"
            :key="option.key"
            type="button"
            :aria-pressed="rangeSelection === option.key"
            :data-testid="`analytics-trend-range-${option.key}`"
            :class="[
              'h-7 cursor-pointer rounded-[6px] px-2.5 text-xs transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
              rangeSelection === option.key
                ? 'bg-card font-medium text-foreground shadow-[var(--raise)]'
                : 'text-[var(--ink-2)] hover:text-foreground',
            ]"
            @click="selectRange(option.key)"
          >
            {{ option.label }}
          </button>
          <button
            type="button"
            :aria-pressed="rangeSelection === 'custom'"
            data-testid="analytics-trend-range-custom"
            :class="[
              'h-7 cursor-pointer rounded-[6px] px-2.5 text-xs transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
              rangeSelection === 'custom'
                ? 'bg-card font-medium text-foreground shadow-[var(--raise)]'
                : 'text-[var(--ink-2)] hover:text-foreground',
            ]"
            @click="selectRange('custom')"
          >
            自定义
          </button>
        </div>
      </div>
      <div
        v-if="rangeSelection === 'custom'"
        class="mt-2 flex flex-wrap items-end gap-2"
        data-testid="analytics-trend-custom"
      >
        <label class="flex flex-col gap-1 text-[11px] text-muted-foreground">
          开始日期
          <input
            v-model="customFrom"
            type="date"
            class="h-7 rounded-md border border-input bg-background px-2 text-xs text-foreground"
            data-testid="analytics-trend-from"
          />
        </label>
        <label class="flex flex-col gap-1 text-[11px] text-muted-foreground">
          结束日期
          <input
            v-model="customTo"
            type="date"
            class="h-7 rounded-md border border-input bg-background px-2 text-xs text-foreground"
            data-testid="analytics-trend-to"
          />
        </label>
        <Button
          type="button"
          size="sm"
          class="h-7 text-xs"
          :disabled="loading"
          data-testid="analytics-trend-apply"
          @click="applyCustomRange"
        >
          应用
        </Button>
        <span
          v-if="customError"
          class="text-[11px] text-destructive"
          data-testid="analytics-trend-custom-error"
        >
          {{ customError }}
        </span>
      </div>
    </CardHeader>
    <CardContent>
      <Alert v-if="errorMessage" variant="destructive" data-testid="analytics-trend-error">
        <AlertCircle />
        <AlertTitle>加载完成趋势失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ errorMessage }}</span>
          <Button type="button" variant="outline" size="sm" class="h-7 text-xs" @click="loadTrend">
            <RefreshCw class="size-3" />
            重试
          </Button>
        </AlertDescription>
      </Alert>
      <div
        v-else-if="loading && !trend"
        class="flex items-center gap-2 py-8 text-xs text-muted-foreground"
        data-testid="analytics-trend-loading"
      >
        <RefreshCw class="size-3.5 animate-spin" />
        <span>正在加载完成趋势…</span>
      </div>
      <div v-else-if="trend" class="flex flex-col gap-3" :data-trend-mode="trend.mode">
        <div
          class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground"
        >
          <span data-testid="analytics-trend-summary">
            {{ trend.from }} 至 {{ trend.to }}（北京时间） · 区间合计完成
            <strong class="text-foreground">{{ trend.totalCompletedCount }}</strong>
            人次
          </span>
          <span v-if="loading" data-testid="analytics-trend-refreshing">正在刷新趋势…</span>
        </div>
        <svg
          :viewBox="`0 0 ${chart.width} ${chart.height}`"
          role="img"
          :aria-label="`${trend.from} 至 ${trend.to} 完成趋势刻度柱图`"
          class="h-36 w-full"
          data-testid="analytics-trend-chart"
        >
          <line
            :x1="chart.padX"
            :y1="chart.height - chart.padY"
            :x2="chart.width - chart.padX"
            :y2="chart.height - chart.padY"
            stroke="var(--border)"
            stroke-width="1"
          />
          <g data-testid="analytics-trend-line">
            <line
              v-for="(point, index) in chart.points"
              :key="point.date"
              :x1="point.x"
              :x2="point.x"
              :y1="point.yBottom"
              :y2="point.y"
              :stroke="
                point.isPeak
                  ? 'var(--primary)'
                  : point.isActive
                    ? 'var(--chart-blue)'
                    : 'var(--line-deep)'
              "
              :stroke-width="chart.points.length > 45 ? 2 : 4"
              stroke-linecap="round"
              :data-testid="`analytics-trend-point-${index}`"
            >
              <title>{{ point.date }}：{{ point.completedCount }} 人次</title>
            </line>
          </g>
        </svg>
        <div
          class="flex justify-between text-[11px] text-muted-foreground"
          data-testid="analytics-trend-axis"
        >
          <span>{{ trend.from }}</span>
          <span>{{ trend.to }}</span>
        </div>
        <div class="flex flex-wrap gap-1" data-testid="analytics-trend-days">
          <span
            v-for="day in trend.items"
            :key="day.date"
            class="rounded border border-border px-1.5 py-0.5 text-[11px] tabular-nums"
            :data-testid="`analytics-trend-day-${day.date}`"
          >
            {{ day.date.slice(5) }}：{{ day.completedCount }}
          </span>
        </div>
        <p class="text-[11px] text-muted-foreground">
          趋势为独立查询，切换区间不会改变概览人数、必做完成率或任务/学生统计。
        </p>
      </div>
    </CardContent>
  </Card>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { MOBILE_ANALYTICS_TREND_RANGE_OPTIONS } from '@/api/courseAnalytics'
import type { MobileAnalyticsTrendPreset, MobileAnalyticsTrendQuery } from '@/api/courseAnalytics'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'

type TrendRangeSelection = `${MobileAnalyticsTrendPreset}` | 'custom'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const analyticsStore = useMobileAnalyticsStore()
let loadToken = 0
let lastCourseId = props.courseId

const rangeSelection = ref<TrendRangeSelection>('14')
const activeQuery = ref<MobileAnalyticsTrendQuery>({ range: 14 })
const customFrom = ref('')
const customTo = ref('')
const customError = ref('')

const trend = computed(() => analyticsStore.getTrend(props.courseId, activeQuery.value))

const trendContextKey = computed(() => {
  const meta = analyticsStore.getAnalytics(props.courseId)?.meta
  if (!meta)
    return ''
  return [meta.source, meta.snapshotId ?? '', meta.metricVersion, meta.asOf].join('|')
})
const loading = computed(
  () => analyticsStore.trendLoading && analyticsStore.trendCourseId === props.courseId,
)
const error = computed(() => {
  if (analyticsStore.trendCourseId !== props.courseId)
    return ''
  return analyticsStore.trendError
})
const errorType = computed(() => {
  if (analyticsStore.trendCourseId !== props.courseId)
    return null
  return analyticsStore.trendErrorType
})

const chart = computed(() => {
  const items = trend.value?.items ?? []
  const width = 600
  const height = 170
  const padX = 24
  const padY = 16
  const maxCount = Math.max(1, ...items.map(item => item.completedCount))
  const step = items.length > 1 ? (width - padX * 2) / (items.length - 1) : 0
  const points = items.map((item, index) => ({
    ...item,
    x: items.length > 1 ? padX + index * step : width / 2,
    y: height - padY - (item.completedCount / maxCount) * (height - padY * 2),
  }))
  return {
    width,
    height,
    padX,
    padY,
    points,
    polyline: points.map(point => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(' '),
  }
})

function validateCustomRange(): string {
  const from = customFrom.value.trim()
  const to = customTo.value.trim()
  if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(to))
    return '请填写完整的自定义起止日期（YYYY-MM-DD）'
  if (from > to)
    return '起始日期不能晚于结束日期'
  const fromMs = Date.parse(`${from}T00:00:00Z`)
  const toMs = Date.parse(`${to}T00:00:00Z`)
  if (!Number.isFinite(fromMs) || !Number.isFinite(toMs))
    return '日期格式不正确，须为 YYYY-MM-DD'
  const span = Math.round((toMs - fromMs) / 86400000) + 1
  if (span > 366)
    return '自定义日期范围最多 366 天'
  return ''
}

async function loadTrend() {
  const cid = props.courseId
  if (!cid)
    return
  if (rangeSelection.value === 'custom') {
    const validation = validateCustomRange()
    if (validation) {
      customError.value = validation
      return
    }
  }
  const token = ++loadToken
  const selection = rangeSelection.value
  const query = selection === 'custom'
    ? { from: customFrom.value.trim(), to: customTo.value.trim() }
    : { range: Number(selection) as MobileAnalyticsTrendPreset }
  customError.value = ''
  activeQuery.value = query
  const result = await analyticsStore.loadTrend(cid, query)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result && analyticsStore.trendErrorType === 'forbidden' && analyticsStore.trendCourseId === cid)
    emit('forbidden', analyticsStore.trendError || '无权访问该课程或您已不再是该课程成员')
}

function selectRange(selection: TrendRangeSelection) {
  if (rangeSelection.value === selection)
    return
  rangeSelection.value = selection
  customError.value = ''
  if (selection !== 'custom')
    void loadTrend()
}

function applyCustomRange() {
  const validation = validateCustomRange()
  customError.value = validation
  if (validation) {
    loadToken += 1
    analyticsStore.invalidateTrendRequest(props.courseId)
    return
  }
  void loadTrend()
}

function retry() {
  void loadTrend()
}

watch(trendContextKey, (nextKey, prevKey) => {
  if (!nextKey || !prevKey || nextKey === prevKey || !props.courseId)
    return
  if (props.courseId !== lastCourseId)
    return
  void loadTrend()
})

watch(
  () => props.courseId,
  (nextId, prevId) => {
    if (!nextId || nextId === prevId)
      return
    lastCourseId = nextId
    rangeSelection.value = '14'
    customFrom.value = ''
    customTo.value = ''
    customError.value = ''
    void loadTrend()
  },
)

onMounted(() => {
  if (props.courseId)
    void loadTrend()
})

onBeforeUnmount(() => {
  loadToken += 1
})
</script>

<template>
  <view class="ll-card p-4" data-testid="mobile-trend-panel">
    <view class="flex items-center justify-between gap-2">
      <view class="text-14px text-[#17211f] font-600">
        本人完成趋势（北京时间自然日）
      </view>
      <text class="text-11px text-[#5a6663]">
        独立查询
      </text>
    </view>
    <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
      仅统计本人当前有效完成记录（含必做与选做）；撤销后原日期不计，重做只计新完成日期，无完成日显示 0。切换范围只刷新趋势，不影响上方完成率、到期数量或知识点进度。
    </view>

    <view class="mt-2.5 flex flex-wrap items-center gap-1.5" role="group" aria-label="趋势日期范围">
      <button
        v-for="days in MOBILE_ANALYTICS_TREND_RANGE_OPTIONS"
        :key="days"
        class="m-0 h-28px border rounded-full px-2.5 text-11px leading-normal"
        :class="rangeSelection === String(days)
          ? 'border-[#1f5e5b] bg-[#1f5e5b] text-white'
          : 'border-[#cfd8d4] bg-white text-[#3d4a47]'"
        :data-testid="`mobile-trend-range-${days}`"
        @click="selectRange(String(days) as TrendRangeSelection)"
      >
        近 {{ days }} 天
      </button>
      <button
        class="m-0 h-28px border rounded-full px-2.5 text-11px leading-normal"
        :class="rangeSelection === 'custom'
          ? 'border-[#1f5e5b] bg-[#1f5e5b] text-white'
          : 'border-[#cfd8d4] bg-white text-[#3d4a47]'"
        data-testid="mobile-trend-range-custom"
        @click="selectRange('custom')"
      >
        自定义
      </button>
    </view>

    <view
      v-if="rangeSelection === 'custom'"
      class="mt-2.5 flex flex-col gap-2 rounded-10px bg-[#f7f8f6] p-2.5"
      data-testid="mobile-trend-custom"
    >
      <view class="flex items-center gap-2">
        <input
          v-model="customFrom"
          type="text"
          :maxlength="10"
          placeholder="开始日期 YYYY-MM-DD"
          class="h-32px min-w-0 flex-1 border border-[#dfe6e3] rounded-8px bg-white px-2 text-12px text-[#17211f]"
          data-testid="mobile-trend-from"
        >
        <text class="text-11px text-[#5a6663]">至</text>
        <input
          v-model="customTo"
          type="text"
          :maxlength="10"
          placeholder="结束日期 YYYY-MM-DD"
          class="h-32px min-w-0 flex-1 border border-[#dfe6e3] rounded-8px bg-white px-2 text-12px text-[#17211f]"
          data-testid="mobile-trend-to"
        >
      </view>
      <view class="flex items-center gap-2">
        <button
          class="m-0 h-30px border border-[#1f5e5b] rounded-8px bg-[#1f5e5b] px-3 text-12px text-white leading-normal"
          :disabled="loading"
          data-testid="mobile-trend-apply"
          @click="applyCustomRange"
        >
          应用自定义日期
        </button>
        <text
          v-if="customError"
          class="text-11px text-[#b43e32]"
          data-testid="mobile-trend-custom-error"
        >
          {{ customError }}
        </text>
      </view>
    </view>

    <view v-if="error" class="mt-3 rounded-10px bg-[#fdf2f0] px-3 py-3" data-testid="mobile-trend-error">
      <view class="text-12px text-[#b43e32] font-500">
        {{ errorType === 'forbidden' ? '无法查看本人完成趋势（403）' : errorType === 'batch_unavailable' ? '趋势批次暂不可用' : errorType === 'service_unavailable' ? '趋势服务暂不可用（503）' : '加载本人完成趋势失败' }}
      </view>
      <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
        {{ error }}
      </view>
      <button
        v-if="errorType !== 'forbidden'"
        class="m-0 mt-2 h-30px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f] leading-normal"
        data-testid="mobile-trend-retry"
        @click="retry"
      >
        重试
      </button>
    </view>

    <view v-else-if="loading && !trend" class="mt-3 flex flex-col gap-2" data-testid="mobile-trend-loading">
      <view class="h-120px rounded-10px bg-[#eef2f0]" />
    </view>

    <view v-else-if="trend && !customError" class="mt-3 flex flex-col gap-2" :data-trend-mode="trend.mode">
      <view class="flex items-center justify-between gap-2 text-11px text-[#5a6663]">
        <text data-testid="mobile-trend-summary">
          {{ trend.from }} 至 {{ trend.to }}（北京时间）· 合计完成 {{ trend.totalCompletedCount }} 人次
        </text>
        <text v-if="loading" data-testid="mobile-trend-refreshing">刷新中…</text>
      </view>
      <svg
        :viewBox="`0 0 ${chart.width} ${chart.height}`"
        role="img"
        :aria-label="`${trend.from} 至 ${trend.to} 本人完成趋势折线图`"
        class="h-130px w-full"
        data-testid="mobile-trend-chart"
      >
        <line
          :x1="chart.padX"
          :y1="chart.height - chart.padY"
          :x2="chart.width - chart.padX"
          :y2="chart.height - chart.padY"
          stroke="#dfe6e3"
          stroke-width="1"
        />
        <line
          :x1="chart.padX"
          :y1="chart.padY"
          :x2="chart.width - chart.padX"
          :y2="chart.padY"
          stroke="#dfe6e3"
          stroke-width="1"
          stroke-dasharray="4 4"
        />
        <polyline
          :points="chart.polyline"
          fill="none"
          stroke="#2f8a7d"
          stroke-width="2"
          data-testid="mobile-trend-line"
        />
        <circle
          v-for="(point, index) in chart.points"
          :key="point.date"
          :cx="point.x"
          :cy="point.y"
          r="3"
          fill="#2f8a7d"
          :data-testid="`mobile-trend-point-${index}`"
        />
      </svg>
      <view class="flex justify-between text-10px text-[#5a6663]">
        <text>{{ trend.from }}</text>
        <text>{{ trend.to }}</text>
      </view>
      <view class="flex flex-wrap gap-1" data-testid="mobile-trend-days">
        <text
          v-for="day in trend.items"
          :key="day.date"
          class="border border-[#dfe6e3] rounded-full bg-[#f7f8f6] px-2 py-0.5 text-10px text-[#3d4a47] tabular-nums"
          :data-testid="`mobile-trend-day-${day.date}`"
        >
          {{ day.date.slice(5) }}：{{ day.completedCount }}
        </text>
      </view>
      <view class="text-10px text-[#5a6663] leading-relaxed">
        折线仅展示每日完成人次，不绘制面积图或预测线。
      </view>
    </view>
  </view>
</template>

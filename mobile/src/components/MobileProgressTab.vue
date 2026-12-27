<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import {
  buildMobileDeadlineItems,
  formatMobileAnalyticsPercent,
  formatMobileAnalyticsPercentValue,
  formatMobileAnalyticsRatioCount,
  formatMobileAnalyticsSourceLabel,
  mobileAnalyticsPercentWidth,
  mobileAnalyticsPercentWidthValue,
} from '@/api/courseAnalytics'
import { formatTaskPriority, formatTaskType } from '@/api/courseTasks'
import MobileAnalyticsTrendPanel from '@/components/MobileAnalyticsTrendPanel.vue'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'
import { formatBeijingDateTime } from '@/utils/beijingTime'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const analyticsStore = useMobileAnalyticsStore()
let loadToken = 0
let backgrounded = false

const analytics = computed(() => analyticsStore.getAnalytics(props.courseId))

const loading = computed(() => analyticsStore.loading && analyticsStore.activeCourseId === props.courseId)

const error = computed(() => {
  if (analyticsStore.activeCourseId !== props.courseId)
    return ''
  return analyticsStore.error
})

const errorType = computed(() => {
  if (analyticsStore.activeCourseId !== props.courseId)
    return null
  return analyticsStore.errorType
})

const deadlineItems = computed(() => {
  if (!analytics.value)
    return []
  return buildMobileDeadlineItems(analytics.value.deadlines)
})

const meta = computed(() => analytics.value?.meta ?? null)

const metaSourceLabel = computed(() => (meta.value ? formatMobileAnalyticsSourceLabel(meta.value) : ''))

const metaAsOfLabel = computed(() => {
  if (!meta.value)
    return '统计时点'
  if (meta.value.source === 'ARCHIVE')
    return '归档统计时点'
  if (meta.value.source === 'UPGRADE_BASELINE')
    return '采集时点'
  return '统计时点'
})

function hasPercent(ratio: { percent: number | null } | null | undefined): boolean {
  return Boolean(ratio && ratio.percent !== null && ratio.percent !== undefined)
}

function hasPercentValue(percent: number | null | undefined): boolean {
  return percent !== null && percent !== undefined
}

async function load() {
  const cid = props.courseId
  if (!cid) {
    loadToken += 1
    return
  }
  const token = ++loadToken
  const result = await analyticsStore.loadAnalytics(cid)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result && analyticsStore.errorType === 'forbidden') {
    emit('forbidden', analyticsStore.error || '无权访问该课程或您已不再是该课程成员')
  }
}

function retry() {
  void load()
}

function onTrendForbidden(message: string) {
  emit('forbidden', message || '无权访问该课程或您已不再是该课程成员')
}

function openTask(taskId: string) {
  if (!props.courseId || !taskId)
    return
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(props.courseId)}&taskId=${encodeURIComponent(taskId)}`,
  })
}

function handleVisibilityChange() {
  if (typeof document === 'undefined')
    return
  if (document.visibilityState === 'hidden') {
    backgrounded = true
  }
  else if (backgrounded) {
    backgrounded = false
    void load()
  }
}

function handleWindowFocus() {
  if (typeof document !== 'undefined' && document.visibilityState === 'hidden')
    return
  void load()
}

watch(
  () => props.courseId,
  (nextId, prevId) => {
    if (!nextId || nextId === prevId)
      return
    void load()
  },
)

onMounted(() => {
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', handleVisibilityChange)
  }
  if (typeof window !== 'undefined') {
    window.addEventListener('focus', handleWindowFocus)
  }
  if (props.courseId) {
    void load()
  }
})

onBeforeUnmount(() => {
  loadToken += 1
  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
  }
  if (typeof window !== 'undefined') {
    window.removeEventListener('focus', handleWindowFocus)
  }
})
</script>

<template>
  <view class="flex flex-col gap-3" data-testid="mobile-progress-tab">
    <!-- 隐私与措辞边界：仅本人任务执行进度 -->
    <view class="rounded-12px bg-[#e4eeeb] px-3 py-2.5 text-11px text-[#1f5e5b] leading-relaxed">
      仅本人任务执行进度，不代表知识掌握程度，不含同学数据或排名。
    </view>

    <!-- 403 越权/已退出：由课程详情页统一清理并回到无权态 -->
    <view v-if="errorType === 'forbidden'" class="ll-card p-5" data-testid="progress-forbidden">
      <view class="text-14px text-[#b43e32] font-600">
        无法查看本人学习进度（403）
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        {{ error || '您无权访问该课程或已不再是该课程成员，登录会话保持有效。' }}
      </view>
    </view>

    <!-- 批次不可用 200601：不展示实时值、零值或伪造快照 -->
    <view v-else-if="errorType === 'batch_unavailable'" class="ll-card p-5" data-testid="progress-batch-unavailable">
      <view class="text-14px text-[#17211f] font-600">
        统计批次暂不可用
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        该课程暂无可用归档学情快照或不包含本人记录，不展示实时值、零值或伪造快照。
      </view>
    </view>

    <!-- 503 或一般错误：可重试，不显示成暂无数据 -->
    <view v-else-if="error" class="ll-card p-5" data-testid="progress-error">
      <view class="text-14px text-[#17211f] font-600">
        {{ errorType === 'service_unavailable' ? '学情服务暂不可用（503）' : '加载本人学习进度失败' }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ error }}
      </view>
      <button
        class="mt-3 h-36px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        @click="retry"
      >
        重试
      </button>
    </view>

    <!-- 加载态 -->
    <view v-else-if="loading && !analytics" class="flex flex-col gap-3" data-testid="progress-loading">
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
      <view class="h-140px rounded-14px bg-[#eef2f0]" />
      <view class="h-120px rounded-14px bg-[#eef2f0]" />
    </view>

    <template v-else-if="analytics">
      <!-- 统计元数据 -->
      <view v-if="meta" class="flex flex-wrap items-center gap-x-3 gap-y-1 px-1 text-11px text-[#5a6663]" data-testid="progress-meta">
        <view
          class="border border-[#dfe6e3] rounded-full bg-[#f7f8f6] px-2 py-0.5 text-10px"
          data-testid="progress-meta-source"
        >
          {{ metaSourceLabel }}
        </view>
        <text v-if="meta.sequenceNo" data-testid="progress-meta-sequence">批次 #{{ meta.sequenceNo }}</text>
        <text>{{ metaAsOfLabel }}：{{ formatBeijingDateTime(meta.asOf) }}（北京时间）</text>
        <text v-if="meta.source === 'UPGRADE_BASELINE' && meta.archivedAt">
          原课程归档时间：{{ formatBeijingDateTime(meta.archivedAt) }}（北京时间）
        </text>
        <text>口径版本：{{ meta.metricVersion }}</text>
        <text v-if="meta.snapshotId">快照：{{ meta.snapshotId }}</text>
        <text v-else>当前为实时计算，非归档冻结快照</text>
        <text v-if="meta.source === 'UPGRADE_BASELINE'" data-testid="progress-meta-baseline-note">
          升级时补建基线：依据升级时保留的课程事实采集，不代表原始归档时点数据
        </text>
        <text v-else-if="meta.source === 'ARCHIVE'" data-testid="progress-meta-archive-note">
          归档冻结快照：按归档时点课程事实只读展示
        </text>
      </view>

      <!-- 必做任务完成率 -->
      <view class="ll-card p-4" data-testid="progress-required-summary">
        <view class="flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            必做任务完成率（任务人次）
          </view>
          <button
            class="m-0 border border-[#cfd8d4] rounded-full bg-white px-2.5 py-0.5 text-11px text-[#1f5e5b] leading-normal"
            :disabled="loading"
            @click="load"
          >
            刷新
          </button>
        </view>
        <view class="mt-3 flex items-end justify-between gap-2">
          <text
            class="text-30px font-700 leading-none tabular-nums"
            :class="hasPercent(analytics.requiredCompletion) ? 'text-[#1f5e5b]' : 'text-[#5a6663]'"
            data-testid="progress-required-percent"
          >
            {{ formatMobileAnalyticsPercent(analytics.requiredCompletion) }}
          </text>
          <text class="text-12px text-[#5a6663]">
            {{ formatMobileAnalyticsRatioCount(analytics.requiredCompletion) }} 人次
          </text>
        </view>
        <view v-if="hasPercent(analytics.requiredCompletion)" class="mt-2.5 h-6px w-full overflow-hidden rounded-full bg-[#eef2f0]">
          <view
            class="h-full rounded-full bg-[#1f5e5b]"
            :style="{ width: `${mobileAnalyticsPercentWidth(analytics.requiredCompletion)}%` }"
          />
        </view>
        <view class="mt-2.5 flex flex-wrap items-center gap-x-4 gap-y-1 text-12px text-[#5a6663]">
          <text>已完成 {{ analytics.requiredCompletedCount }} 项</text>
          <text>未完成 {{ analytics.requiredIncompleteCount }} 项</text>
        </view>
        <view class="mt-1.5 text-11px text-[#5a6663] leading-relaxed">
          按本人有效必做任务人次计算，不平均个人百分比；未完成包含尚未到期、已逾期未完成与无截止未完成。
        </view>
      </view>

      <!-- 本人完成趋势独立区块：范围切换不改动上方统计 -->
      <MobileAnalyticsTrendPanel :course-id="courseId" @forbidden="onTrendForbidden" />

      <!-- 已截止必做进度 -->
      <view class="ll-card p-4" data-testid="progress-deadlines">
        <view class="text-14px text-[#17211f] font-600">
          已截止必做进度
        </view>
        <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
          到期必做 {{ analytics.deadlines.denominator }} 人次；截止分钟仍算按时，下一分钟起算逾期。
        </view>
        <view class="grid grid-cols-2 mt-3 gap-2.5">
          <view
            v-for="item in deadlineItems"
            :key="item.key"
            class="rounded-10px bg-[#f7f8f6] px-3 py-2.5"
            :data-testid="`progress-deadline-${item.key}`"
          >
            <view class="text-11px text-[#5a6663]">
              {{ item.label }}
            </view>
            <view
              class="mt-1 text-16px font-600 tabular-nums"
              :class="hasPercent(item.ratio) ? 'text-[#17211f]' : 'text-[#5a6663]'"
            >
              {{ formatMobileAnalyticsPercent(item.ratio) }}
            </view>
            <view class="mt-0.5 text-10px text-[#5a6663] tabular-nums">
              {{ formatMobileAnalyticsRatioCount(item.ratio) }} 人次
            </view>
            <view v-if="hasPercent(item.ratio)" class="mt-1.5 h-4px w-full overflow-hidden rounded-full bg-[#e4ebe8]">
              <view
                class="h-full rounded-full bg-[#2f8a7d]"
                :style="{ width: `${mobileAnalyticsPercentWidth(item.ratio)}%` }"
              />
            </view>
          </view>
        </view>
      </view>

      <!-- 选做与历史补学单列 -->
      <view class="grid grid-cols-2 gap-3">
        <view class="ll-card p-3" data-testid="progress-optional">
          <view class="text-12px text-[#17211f] font-600">
            选做任务（单列）
          </view>
          <view class="mt-1.5 text-13px text-[#1f5e5b] font-500 tabular-nums">
            已完成 {{ analytics.optionalCompletedCount }} / 已分配 {{ analytics.optionalAssignedCount }} 项
          </view>
          <view class="mt-1 text-10px text-[#5a6663] leading-relaxed">
            不计入必做完成率与逾期指标。
          </view>
        </view>
        <view class="ll-card p-3" data-testid="progress-historical">
          <view class="text-12px text-[#17211f] font-600">
            历史补学（单列）
          </view>
          <view class="mt-1.5 text-13px text-[#5a6663] font-500 tabular-nums">
            已完成 {{ analytics.historicalCompletedCount }} / 已分配 {{ analytics.historicalAssignedCount }} 项
          </view>
          <view class="mt-1 text-10px text-[#5a6663] leading-relaxed">
            不计入当前必做完成率、逾期或选做参与率。
          </view>
        </view>
      </view>

      <!-- 即将截止的必做任务 -->
      <view class="ll-card p-4" data-testid="progress-upcoming">
        <view class="flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            即将截止的必做任务
          </view>
          <text class="text-11px text-[#5a6663]">
            最多显示 5 项
          </text>
        </view>
        <view class="mt-1 text-11px text-[#5a6663]">
          按截止时间升序展示未完成必做，不含已逾期与无截止任务。
        </view>

        <view
          v-if="analytics.upcomingDeadlines.length === 0"
          class="mt-3 rounded-10px bg-[#f7f8f6] px-3 py-3 text-center text-12px text-[#5a6663]"
          data-testid="progress-upcoming-empty"
        >
          暂无即将截止的未完成必做任务。
        </view>
        <view v-else class="mt-2.5 flex flex-col border border-[#e4ebe8] rounded-12px bg-[#fbfcfb] divide-y divide-[#eef2f0]">
          <view
            v-for="task in analytics.upcomingDeadlines"
            :key="task.taskId"
            class="flex items-center justify-between gap-2 px-3 py-2.5 active:bg-[#f7f8f6]"
            :data-testid="`progress-upcoming-task-${task.taskId}`"
            @click="openTask(task.taskId)"
          >
            <view class="min-w-0 flex-1">
              <view class="flex flex-wrap items-center gap-1.5">
                <text class="text-13px text-[#17211f] font-500 leading-snug">
                  {{ task.title || '未命名任务' }}
                </text>
                <view class="rounded-full bg-[#eef2f0] px-2 py-0.5 text-10px text-[#5a6663]">
                  {{ formatTaskType(task.taskType) }}
                </view>
                <view
                  v-if="task.priority === 'URGENT' || task.priority === 'IMPORTANT'"
                  class="rounded-full px-2 py-0.5 text-10px"
                  :class="task.priority === 'URGENT'
                    ? 'bg-[#fdf2f0] text-[#b43e32]'
                    : 'bg-[#fef3e2] text-[#9a5b13]'"
                >
                  {{ formatTaskPriority(task.priority) }}
                </view>
              </view>
              <view class="mt-1 text-11px text-[#5a6663]">
                截止 {{ formatBeijingDateTime(task.dueAt) }}（北京时间）
              </view>
            </view>
            <text class="shrink-0 text-12px text-[#1f5e5b]">
              去查看 →
            </text>
          </view>
        </view>
      </view>

      <!-- 关联知识点任务进度：仅任务执行进度，不作能力评价 -->
      <view class="ll-card p-4" data-testid="progress-knowledge">
        <view class="text-14px text-[#17211f] font-600">
          关联知识点任务进度
        </view>
        <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
          仅展示与本人关联的必做任务完成进度（x / y 项任务），不代表知识掌握程度；同一任务关联的每个知识点各计一次。
        </view>

        <view
          v-if="analytics.knowledgePoints.length === 0"
          class="mt-3 rounded-10px bg-[#f7f8f6] px-3 py-3 text-center text-12px text-[#5a6663]"
          data-testid="progress-knowledge-empty"
        >
          暂无关联知识点的必做任务记录。
        </view>
        <view v-else class="mt-2.5 flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="point in analytics.knowledgePoints"
            :key="point.pointId"
            class="py-2.5"
            :data-testid="`progress-knowledge-point-${point.pointId}`"
          >
            <view class="flex items-center justify-between gap-2">
              <view class="min-w-0 flex-1">
                <view class="flex flex-wrap items-center gap-1.5">
                  <text class="text-13px text-[#17211f] font-500">
                    {{ point.name }}
                  </text>
                  <view
                    v-if="point.pointStatus === 'ARCHIVED'"
                    class="rounded-full bg-[#fdf2f0] px-2 py-0.5 text-10px text-[#b43e32]"
                  >
                    已停用
                  </view>
                </view>
                <view class="mt-0.5 text-10px text-[#5a6663]">
                  {{ point.fullPath }}
                </view>
              </view>
              <view class="shrink-0 text-right">
                <view
                  class="text-13px font-600 tabular-nums"
                  :class="hasPercentValue(point.percent) ? 'text-[#1f5e5b]' : 'text-[#5a6663]'"
                >
                  {{ formatMobileAnalyticsPercentValue(point.percent) }}
                </view>
                <view class="text-10px text-[#5a6663] tabular-nums">
                  {{ point.completedCount }} / {{ point.totalCount }} 项
                </view>
              </view>
            </view>
            <view v-if="hasPercentValue(point.percent)" class="mt-1.5 h-4px w-full overflow-hidden rounded-full bg-[#eef2f0]">
              <view
                class="h-full rounded-full bg-[#2f8a7d]"
                :style="{ width: `${mobileAnalyticsPercentWidthValue(point.percent)}%` }"
              />
            </view>
          </view>
        </view>
      </view>

      <view class="px-1 pb-2 text-11px text-[#5a6663] leading-relaxed">
        打开本页只读展示本人任务执行进度，不会写入查看记录、完成状态或进度事件。
      </view>
    </template>
  </view>
</template>

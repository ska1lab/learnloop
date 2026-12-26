<script setup lang="ts">
import type { MobileTaskKnowledgeRef } from '@/api/courseTasks'
import { onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import {
  formatTaskEventType,
  formatTaskPriority,
  formatTaskProgressState,
  formatTaskScope,
  formatTaskType,
  isOverdueTaskState,
  taskProgressBadgeClass,
} from '@/api/courseTasks'
import { useMobileTasksStore } from '@/store/mobileTasks'
import { formatBeijingDateTime, formatBeijingDateTimeSeconds } from '@/utils/beijingTime'

definePage({
  style: {
    navigationBarTitleText: '任务详情',
  },
})

const tasksStore = useMobileTasksStore()
const courseId = ref('')
const taskId = ref('')
const eventsOpen = ref(false)
let skipNextShow = false
let loadToken = 0

function handleVisibilityChange() {
  if (typeof document !== 'undefined' && document.visibilityState === 'visible' && courseId.value && taskId.value) {
    // H5 页面重新可见时拉取最新任务版本、截止时间与派生状态，避免继续展示旧缓存
    void refreshDetail()
  }
}

const detail = computed(() => {
  const cur = tasksStore.currentDetail
  if (!cur || cur.courseId !== courseId.value || cur.id !== taskId.value)
    return null
  return cur
})

const busy = computed(() => tasksStore.submittingCompletion)

function safeDecode(raw?: unknown): string {
  if (typeof raw !== 'string')
    return ''
  try {
    return decodeURIComponent(raw).trim()
  }
  catch {
    return ''
  }
}

async function refreshDetail() {
  const token = ++loadToken
  await tasksStore.openTaskDetail(courseId.value, taskId.value)
  if (token !== loadToken)
    return
  if (eventsOpen.value && tasksStore.currentDetail) {
    void tasksStore.loadProgressEvents(courseId.value, taskId.value)
  }
}

function goBack() {
  uni.navigateBack({
    fail() {
      if (courseId.value) {
        uni.redirectTo({
          url: `/pages/course/detail?courseId=${encodeURIComponent(courseId.value)}`,
        })
      }
      else {
        uni.switchTab({
          url: '/pages/index/index',
        })
      }
    },
  })
}

function openKnowledgePoint(point: MobileTaskKnowledgeRef) {
  if (!courseId.value || !point.id)
    return
  uni.navigateTo({
    url: `/pages/course/knowledge-detail?courseId=${encodeURIComponent(courseId.value)}&pointId=${encodeURIComponent(point.id)}`,
  })
}

async function handleComplete() {
  if (busy.value || !detail.value || detail.value.completed || !detail.value.canComplete || detail.value.readOnly)
    return
  const result = await tasksStore.updateTaskCompletion(courseId.value, taskId.value, true)
  if (result.ok) {
    uni.showToast({ icon: 'success', title: '已标记为完成' })
    if (eventsOpen.value) {
      void tasksStore.loadProgressEvents(courseId.value, taskId.value)
    }
    return
  }
  if (result.busy || result.forbidden || result.withdrawn)
    return
  uni.showToast({ icon: 'none', title: result.error || '更新进度失败，请重试' })
  if (eventsOpen.value && result.conflict) {
    void tasksStore.loadProgressEvents(courseId.value, taskId.value)
  }
}

function confirmRevoke() {
  if (busy.value || !detail.value || !detail.value.completed || !detail.value.canComplete || detail.value.readOnly)
    return
  uni.showModal({
    title: '确认撤销完成',
    content: '撤销后该任务将回到未完成状态，并记录一次撤销。如需再次完成，将使用新的完成时间。',
    confirmText: '确认撤销',
    confirmColor: '#b43e32',
    success(res) {
      if (res.confirm) {
        void handleRevoke()
      }
    },
  })
}

async function handleRevoke() {
  if (busy.value)
    return
  const result = await tasksStore.updateTaskCompletion(courseId.value, taskId.value, false)
  if (result.ok) {
    uni.showToast({ icon: 'success', title: '已撤销完成' })
    if (eventsOpen.value) {
      void tasksStore.loadProgressEvents(courseId.value, taskId.value)
    }
    return
  }
  if (result.busy || result.forbidden || result.withdrawn)
    return
  uni.showToast({ icon: 'none', title: result.error || '撤销失败，请重试' })
  if (eventsOpen.value && result.conflict) {
    void tasksStore.loadProgressEvents(courseId.value, taskId.value)
  }
}

async function toggleEvents() {
  eventsOpen.value = !eventsOpen.value
  if (eventsOpen.value && detail.value) {
    await tasksStore.loadProgressEvents(courseId.value, taskId.value)
  }
}

function loadEvents() {
  if (!courseId.value || !taskId.value)
    return
  void tasksStore.loadProgressEvents(courseId.value, taskId.value)
}

onLoad((options) => {
  courseId.value = safeDecode(options?.courseId)
  taskId.value = safeDecode(options?.taskId)
  skipNextShow = true
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', handleVisibilityChange)
  }
  void refreshDetail()
})

onShow(() => {
  if (skipNextShow) {
    skipNextShow = false
    return
  }
  if (courseId.value && taskId.value) {
    // 从知识点详情返回时刷新详情并重新上报查看
    void refreshDetail()
  }
})

onUnload(() => {
  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
  }
  tasksStore.clearTaskDetail(courseId.value, taskId.value)
})
</script>

<template>
  <view class="ll-page px-4 pb-32 pt-4">
    <!-- 加载态 -->
    <view v-if="tasksStore.loadingDetail && !detail" class="flex flex-col gap-3">
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
      <view class="h-140px rounded-14px bg-[#eef2f0]" />
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
    </view>

    <!-- 403 越权 / 非成员 / 草稿未分配 -->
    <view v-else-if="tasksStore.detailErrorType === 'forbidden'" class="ll-card p-5">
      <view class="text-16px text-[#b43e32] font-600">
        无法访问该任务（403）
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ tasksStore.detailError || '您无权访问该任务或已不再是该课程成员。当前登录会话保持有效，其他课程不受影响。' }}
      </view>
      <button
        class="mt-4 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        @click="goBack"
      >
        返回上一页
      </button>
    </view>

    <!-- 已撤回 -->
    <view v-else-if="tasksStore.detailErrorType === 'withdrawn'" class="ll-card p-5">
      <view class="text-16px text-[#17211f] font-600">
        该任务已撤回
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ tasksStore.detailError || '授课教师已撤回该任务，任务已从列表移除，无法继续查看或操作。' }}
      </view>
      <button
        class="mt-4 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        @click="goBack"
      >
        返回任务列表
      </button>
    </view>

    <!-- 503 / 其他错误 -->
    <view v-else-if="tasksStore.detailError && !detail" class="ll-card p-5">
      <view class="text-15px text-[#17211f] font-600">
        {{ tasksStore.detailErrorType === 'service_unavailable' ? '服务暂不可用' : '加载任务详情失败' }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ tasksStore.detailError }}
      </view>
      <view class="mt-4 flex gap-2">
        <button
          class="h-38px center flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="refreshDetail"
        >
          重试
        </button>
        <button
          class="h-38px center flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white"
          @click="goBack"
        >
          返回上一页
        </button>
      </view>
    </view>

    <!-- 任务详情 -->
    <template v-else-if="detail">
      <view
        v-if="detail.readOnly"
        class="mb-3 rounded-12px bg-[#eef2f0] px-4 py-2.5 text-12px text-[#5a6663]"
      >
        该课程已归档，当前仅支持只读查看，不能上报查看或更改完成状态。
      </view>

      <view
        v-if="detail.updatedAfterPublish"
        class="mb-3 border border-[#b7d6d0] rounded-12px bg-[#e4eeeb] px-4 py-2.5 text-12px text-[#1f5e5b]"
        data-testid="task-updated-notice"
      >
        <view class="font-600">
          任务已更新
        </view>
        <view class="mt-0.5 text-[#5a6663] leading-relaxed">
          授课教师已调整任务内容或截止时间（v{{ detail.taskVersion }}<text v-if="detail.latestUpdateAt"> · 最近更新 {{ formatBeijingDateTime(detail.latestUpdateAt) }}（北京时间）</text>）。请以当前截止时间与状态为准，历史完成记录保持不变。
        </view>
      </view>

      <!-- 标题与状态 -->
      <view class="ll-card mb-3 p-4">
        <view class="text-11px text-[#5a6663] leading-relaxed">
          {{ detail.courseName }} · {{ detail.className }}
        </view>
        <view class="mt-1 text-18px text-[#17211f] font-600 leading-snug">
          {{ detail.title }}
        </view>
        <view class="mt-2.5 flex flex-wrap items-center gap-1.5">
          <view
            class="rounded-full px-2.5 py-0.5 text-11px"
            :class="detail.assignmentScope === 'REQUIRED'
              ? 'bg-[#e4eeeb] text-[#1f5e5b]'
              : detail.assignmentScope === 'OPTIONAL'
                ? 'bg-[#fef3e2] text-[#9a5b13]'
                : 'bg-[#eef2f0] text-[#5a6663]'"
          >
            {{ formatTaskScope(detail.assignmentScope) }}
          </view>
          <view class="rounded-full px-2.5 py-0.5 text-11px" :class="taskProgressBadgeClass(detail.progressState)">
            {{ formatTaskProgressState(detail.progressState) }}
          </view>
          <view class="rounded-full bg-[#eef2f0] px-2.5 py-0.5 text-11px text-[#17211f]">
            {{ formatTaskType(detail.taskType) }}
          </view>
          <view
            v-if="detail.updatedAfterPublish"
            class="rounded-full bg-[#e4eeeb] px-2.5 py-0.5 text-11px text-[#1f5e5b] font-500"
          >
            任务已更新
          </view>
          <view
            v-if="detail.priority === 'URGENT' || detail.priority === 'IMPORTANT'"
            class="rounded-full px-2.5 py-0.5 text-11px"
            :class="detail.priority === 'URGENT'
              ? 'bg-[#fdf2f0] text-[#b43e32]'
              : 'bg-[#fef3e2] text-[#9a5b13]'"
          >
            {{ formatTaskPriority(detail.priority) }}
          </view>
        </view>
      </view>

      <!-- 时间信息 -->
      <view class="ll-card mb-3 p-4">
        <view class="flex items-center justify-between gap-3 py-1">
          <text class="text-12px text-[#5a6663]">截止时间</text>
          <text class="text-right text-13px" :class="detail.overdue ? 'text-[#b43e32] font-500' : 'text-[#17211f]'">
            {{ detail.dueAt ? `${formatBeijingDateTime(detail.dueAt)}（北京时间）` : '无截止时间' }}
          </text>
        </view>
        <view v-if="detail.completed && detail.completedAt" class="mt-1 flex items-center justify-between gap-3 border-t border-[#eef2f0] pt-2">
          <text class="text-12px text-[#5a6663]">
            {{ detail.progressState === 'OVERDUE_COMPLETED' ? '逾期完成时间' : '完成时间' }}
          </text>
          <text class="text-right text-13px" :class="isOverdueTaskState(detail.progressState) ? 'text-[#9a5b13]' : 'text-[#1f5e5b]'">
            {{ formatBeijingDateTime(detail.completedAt) }}（北京时间）
          </text>
        </view>
        <view v-if="detail.firstViewedAt" class="mt-1 flex items-center justify-between gap-3 border-t border-[#eef2f0] pt-2">
          <text class="text-12px text-[#5a6663]">首次查看</text>
          <text class="text-right text-12px text-[#17211f]">
            {{ formatBeijingDateTime(detail.firstViewedAt) }}（北京时间）
          </text>
        </view>
      </view>

      <!-- 任务要求与学习目标 -->
      <view class="ll-card mb-3 p-4">
        <view class="mb-2 text-14px text-[#17211f] font-600">
          任务说明
        </view>
        <view class="whitespace-pre-wrap text-13px text-[#5a6663] leading-relaxed">
          {{ detail.instructions || '授课教师暂未填写任务说明。' }}
        </view>
        <view v-if="detail.learningObjective" class="mt-3 border-t border-[#eef2f0] pt-3">
          <view class="mb-1 text-13px text-[#17211f] font-600">
            学习目标
          </view>
          <view class="text-13px text-[#5a6663] leading-relaxed">
            {{ detail.learningObjective }}
          </view>
        </view>
        <view v-if="detail.estimatedMinutes" class="mt-3 text-12px text-[#5a6663]">
          预计用时：{{ detail.estimatedMinutes }} 分钟
        </view>
      </view>

      <!-- 关联知识点 -->
      <view class="ll-card mb-3 p-4">
        <view class="mb-1 flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            关联知识点
          </view>
          <text class="text-11px text-[#5a6663]">
            共 {{ detail.knowledgePoints.length }} 个
          </text>
        </view>
        <view v-if="detail.knowledgePoints.length === 0" class="py-2 text-12px text-[#5a6663]">
          该任务暂未关联可用知识点。
        </view>
        <view v-else class="mt-1 flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="point in detail.knowledgePoints"
            :key="point.id"
            class="flex items-center justify-between gap-2 py-2.5 active:bg-[#f7f8f6]"
            @click="openKnowledgePoint(point)"
          >
            <view class="min-w-0 flex-1">
              <view class="text-14px text-[#17211f] font-500">
                {{ point.name }}
              </view>
              <view class="mt-0.5 text-11px text-[#5a6663]">
                {{ point.fullPath }}
              </view>
            </view>
            <text class="shrink-0 text-12px text-[#1f5e5b]">
              查看 →
            </text>
          </view>
        </view>
      </view>

      <!-- 进度记录 -->
      <view class="ll-card mb-3 p-4">
        <view class="flex items-center justify-between gap-2">
          <view>
            <view class="text-14px text-[#17211f] font-600">
              我的完成记录
            </view>
            <view class="mt-0.5 text-11px text-[#5a6663]">
              仅展示本人完成/撤销事件，查看不产生记录
            </view>
          </view>
          <button
            class="m-0 h-30px shrink-0 border border-[#cfd8d4] rounded-full bg-white px-3 text-12px text-[#1f5e5b] leading-30px"
            @click="toggleEvents"
          >
            {{ eventsOpen ? '收起' : '查看记录' }}
          </button>
        </view>

        <view v-if="eventsOpen" class="mt-3 border-t border-[#eef2f0] pt-3">
          <view v-if="tasksStore.loadingEvents && tasksStore.progressEvents.length === 0" class="py-2 text-12px text-[#5a6663]">
            正在加载进度记录…
          </view>
          <view v-else-if="tasksStore.eventsError" class="py-1">
            <view class="text-12px text-[#b43e32] leading-relaxed">
              {{ tasksStore.eventsError }}
            </view>
            <button
              v-if="tasksStore.eventsErrorType !== 'withdrawn'"
              class="mt-2 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
              @click="loadEvents"
            >
              重试
            </button>
          </view>
          <view v-else-if="tasksStore.progressEvents.length === 0" class="py-2 text-12px text-[#5a6663]">
            暂无完成/撤销记录。
          </view>
          <view v-else class="flex flex-col divide-y divide-[#eef2f0]">
            <view
              v-for="event in tasksStore.progressEvents"
              :key="event.id"
              class="flex items-center justify-between gap-3 py-2"
            >
              <view class="flex items-center gap-2">
                <view
                  class="rounded-full px-2 py-0.5 text-10px"
                  :class="event.eventType === 'COMPLETED'
                    ? 'bg-[#e4eeeb] text-[#1f5e5b]'
                    : 'bg-[#fdf2f0] text-[#b43e32]'"
                >
                  {{ formatTaskEventType(event.eventType) }}
                </view>
                <text class="text-11px text-[#5a6663]">
                  版本 {{ event.progressVersion }}
                </text>
              </view>
              <text class="text-11px text-[#5a6663]">
                {{ formatBeijingDateTimeSeconds(event.occurredAt) }}
              </text>
            </view>
          </view>
        </view>
      </view>

      <!-- 固定底部操作栏 -->
      <view
        class="fixed bottom-0 left-0 right-0 z-10 border-t border-[#dfe6e3] bg-white px-4 py-3"
        style="padding-bottom: calc(12px + env(safe-area-inset-bottom));"
      >
        <view v-if="detail.readOnly" class="h-42px center rounded-12px bg-[#eef2f0] text-13px text-[#5a6663] font-500">
          课程已归档，仅只读查看
        </view>
        <button
          v-else-if="!detail.canComplete"
          class="m-0 h-42px w-full center rounded-12px border-none bg-[#eef2f0] text-13px text-[#5a6663] font-500 leading-42px"
          disabled
        >
          当前不可操作
        </button>
        <button
          v-else-if="detail.completed"
          class="m-0 h-42px w-full center border border-[#e8b4ad] rounded-12px bg-white text-13px text-[#b43e32] font-500 leading-42px"
          :disabled="busy"
          @click="confirmRevoke"
        >
          {{ busy ? '提交中…' : '撤销完成' }}
        </button>
        <button
          v-else
          class="m-0 h-42px w-full center rounded-12px border-none bg-[#1f5e5b] text-13px text-white font-500 leading-42px"
          :disabled="busy"
          @click="handleComplete"
        >
          {{ busy ? '提交中…' : '标记为已完成' }}
        </button>
      </view>
    </template>
  </view>
</template>

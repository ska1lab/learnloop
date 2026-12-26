<script setup lang="ts">
import type { MobileTaskCompletionFilter, MobileTaskDueFilter, MobileTaskScope, MobileTaskSummary } from '@/api/courseTasks'
import { computed, onMounted, watch } from 'vue'
import {
  formatTaskPriority,
  formatTaskProgressState,
  formatTaskScope,
  formatTaskType,
  isOverdueTaskState,
} from '@/api/courseTasks'
import { useMobileTasksStore } from '@/store/mobileTasks'
import { formatBeijingDateTime } from '@/utils/beijingTime'

const props = defineProps<{
  courseId: string
  readOnly: boolean
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const tasksStore = useMobileTasksStore()

const scopeTabs: Array<{ value: MobileTaskScope, label: string }> = [
  { value: 'REQUIRED', label: '必做' },
  { value: 'OPTIONAL', label: '选做' },
  { value: 'HISTORICAL', label: '历史补学' },
]

const completionOptions: Array<{ value: '' | MobileTaskCompletionFilter, label: string }> = [
  { value: '', label: '全部' },
  { value: 'INCOMPLETE', label: '未完成' },
  { value: 'COMPLETED', label: '已完成' },
]

const dueOptions: Array<{ value: '' | MobileTaskDueFilter, label: string }> = [
  { value: '', label: '全部截止' },
  { value: 'OVERDUE', label: '仅逾期' },
  { value: 'WITH_DUE', label: '有截止' },
  { value: 'NO_DUE', label: '无截止' },
]

const filters = computed(() => tasksStore.listFilters)

const currentList = computed(() => {
  if (!tasksStore.taskList || tasksStore.taskList.courseId !== props.courseId)
    return null
  return tasksStore.taskList
})

const items = computed<MobileTaskSummary[]>(() => currentList.value?.items ?? [])

const counts = computed(() => {
  if (!currentList.value)
    return null
  return currentList.value.counts
})

const isArchivedReadOnly = computed(() => Boolean(props.readOnly || currentList.value?.readOnly))

function scopeCount(scope: MobileTaskScope): string {
  if (!counts.value)
    return ''
  if (scope === 'REQUIRED')
    return ` ${counts.value.requiredTotal}`
  if (scope === 'OPTIONAL')
    return ` ${counts.value.optionalTotal}`
  return ` ${counts.value.historicalTotal}`
}

let loadToken = 0

function handleLoadFailure(token: number, cid: string) {
  if (token !== loadToken || props.courseId !== cid)
    return
  if (tasksStore.listErrorType === 'forbidden') {
    emit('forbidden', tasksStore.listError || '无权访问该课程任务')
  }
}

async function loadList() {
  if (!props.courseId)
    return
  const token = ++loadToken
  const cid = props.courseId
  const result = await tasksStore.loadTaskList(cid)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result) {
    handleLoadFailure(token, cid)
  }
}

async function applyFilters(patch: Partial<{ scope: MobileTaskScope, completion: '' | MobileTaskCompletionFilter, due: '' | MobileTaskDueFilter }>) {
  if (!props.courseId)
    return
  const token = ++loadToken
  const cid = props.courseId
  const result = await tasksStore.setListFilters(cid, patch)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result) {
    handleLoadFailure(token, cid)
  }
}

function openTask(task: MobileTaskSummary) {
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(props.courseId)}&taskId=${encodeURIComponent(task.id)}`,
  })
}

function stateBadgeClass(state: string): string {
  if (state === 'OVERDUE')
    return 'll-badge !bg-[#fdf2f0] !text-[#b43e32]'
  if (state === 'OVERDUE_COMPLETED')
    return 'll-badge !bg-[#fdf2f0] !text-[#9a5b13]'
  if (state === 'COMPLETED')
    return 'll-badge !bg-[#e4eeeb] !text-[#1f5e5b]'
  if (state === 'PENDING')
    return 'll-badge !bg-[#fef3e2] !text-[#9a5b13]'
  return 'll-badge ll-badge-muted'
}

function emptyHint(): string {
  const hasExtraFilter = Boolean(filters.value.completion || filters.value.due)
  if (hasExtraFilter)
    return '当前筛选条件下暂无任务，可调整筛选查看其他任务。'
  if (filters.value.scope === 'REQUIRED')
    return '本课程暂无必做任务。'
  if (filters.value.scope === 'OPTIONAL')
    return '本课程暂无选做任务。'
  return '本课程暂无历史补学任务。'
}

watch(
  () => props.courseId,
  (nextId) => {
    if (nextId) {
      void loadList()
    }
  },
)

onMounted(() => {
  if (props.courseId) {
    void loadList()
  }
})
</script>

<template>
  <view class="flex flex-col gap-3">
    <!-- 范围页签 -->
    <view class="flex items-center gap-1 rounded-12px bg-[#eef2f0] p-1">
      <button
        v-for="tab in scopeTabs"
        :key="tab.value"
        class="m-0 h-32px center flex-1 rounded-8px border-none text-12px font-500"
        :class="filters.scope === tab.value
          ? 'bg-white text-[#17211f] shadow-sm'
          : 'bg-transparent text-[#5a6663]'"
        @click="applyFilters({ scope: tab.value })"
      >
        {{ tab.label }}{{ scopeCount(tab.value) }}
      </button>
    </view>

    <!-- 完成状态与截止筛选 -->
    <view class="ll-card p-3">
      <view class="flex flex-wrap items-center gap-1.5">
        <text class="mr-1 text-11px text-[#5a6663]">完成状态</text>
        <button
          v-for="option in completionOptions"
          :key="`completion-${option.value}`"
          class="m-0 h-26px border rounded-full px-2.5 text-11px leading-26px"
          :class="filters.completion === option.value
            ? 'border-[#1f5e5b] bg-[#e4eeeb] text-[#1f5e5b] font-500'
            : 'border-[#dfe6e3] bg-white text-[#5a6663]'"
          @click="applyFilters({ completion: option.value })"
        >
          {{ option.label }}
        </button>
      </view>
      <view class="mt-2 flex flex-wrap items-center gap-1.5">
        <text class="mr-1 text-11px text-[#5a6663]">截止状态</text>
        <button
          v-for="option in dueOptions"
          :key="`due-${option.value}`"
          class="m-0 h-26px border rounded-full px-2.5 text-11px leading-26px"
          :class="filters.due === option.value
            ? 'border-[#1f5e5b] bg-[#e4eeeb] text-[#1f5e5b] font-500'
            : 'border-[#dfe6e3] bg-white text-[#5a6663]'"
          @click="applyFilters({ due: option.value })"
        >
          {{ option.label }}
        </button>
      </view>
    </view>

    <view v-if="isArchivedReadOnly" class="rounded-12px bg-[#eef2f0] px-4 py-2.5 text-12px text-[#5a6663]">
      该课程已归档，任务仅支持只读查看，不能上报查看或更改完成状态。
    </view>

    <!-- 加载态 -->
    <view v-if="tasksStore.loadingList && items.length === 0" class="flex flex-col gap-2">
      <view v-for="n in 3" :key="n" class="h-64px rounded-12px bg-[#eef2f0]" />
    </view>

    <!-- 错误态 -->
    <view v-else-if="tasksStore.listError && tasksStore.listErrorType !== 'forbidden'" class="ll-card p-5">
      <view class="text-14px text-[#17211f] font-600">
        {{ tasksStore.listErrorType === 'service_unavailable' ? '服务暂不可用' : '加载课程任务失败' }}
      </view>
      <view class="mt-1 text-12px text-[#b43e32] leading-relaxed">
        {{ tasksStore.listError }}
      </view>
      <button
        class="mt-3 h-36px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        @click="loadList"
      >
        重试
      </button>
    </view>

    <!-- 空态 -->
    <view v-else-if="!tasksStore.loadingList && items.length === 0" class="ll-card px-5 py-8 text-center">
      <view class="text-14px text-[#17211f] font-600">
        {{ filters.scope === 'REQUIRED' && !filters.completion && !filters.due ? '暂无待办必做任务' : '暂无匹配任务' }}
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        {{ emptyHint() }}
      </view>
    </view>

    <!-- 任务列表 -->
    <view v-else class="ll-card overflow-hidden divide-y divide-[#eef2f0]">
      <view
        v-for="task in items"
        :key="task.id"
        class="flex items-center gap-3 px-3.5 py-3 active:bg-[#f7f8f6]"
        @click="openTask(task)"
      >
        <view class="min-w-0 flex-1">
          <view class="flex flex-wrap items-center gap-1.5">
            <text class="text-14px text-[#17211f] font-500 leading-snug">
              {{ task.title }}
            </text>
            <view
              class="rounded-full px-2 py-0.5 text-10px"
              :class="task.assignmentScope === 'REQUIRED'
                ? 'bg-[#e4eeeb] text-[#1f5e5b]'
                : task.assignmentScope === 'OPTIONAL'
                  ? 'bg-[#fef3e2] text-[#9a5b13]'
                  : 'bg-[#eef2f0] text-[#5a6663]'"
            >
              {{ formatTaskScope(task.assignmentScope) }}
            </view>
            <view :class="stateBadgeClass(task.progressState)">
              {{ formatTaskProgressState(task.progressState) }}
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
            {{ formatTaskType(task.taskType) }}
            <text v-if="task.dueAt">
              · 截止 {{ formatBeijingDateTime(task.dueAt) }}（北京时间）
            </text>
            <text v-else>
              · 无截止时间
            </text>
          </view>
          <view v-if="task.completed && task.completedAt" class="mt-0.5 text-11px" :class="isOverdueTaskState(task.progressState) ? 'text-[#9a5b13]' : 'text-[#1f5e5b]'">
            {{ task.progressState === 'OVERDUE_COMPLETED' ? '逾期完成于' : '完成于' }} {{ formatBeijingDateTime(task.completedAt) }}
          </view>
        </view>
        <text class="shrink-0 text-12px text-[#1f5e5b]">
          {{ isArchivedReadOnly ? '查看' : task.completed ? '查看' : '去完成' }} →
        </text>
      </view>
    </view>

    <view v-if="tasksStore.loadingList && items.length > 0" class="text-center text-11px text-[#5a6663]">
      正在刷新任务…
    </view>
  </view>
</template>

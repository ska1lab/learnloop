<script setup lang="ts">
import type { MobileTaskSummary } from '@/api/courseTasks'
import { computed, ref } from 'vue'
import {
  formatTaskPriority,
  formatTaskProgressState,
  formatTaskScope,
} from '@/api/courseTasks'
import { formatMobileKnowledgeDifficulty } from '@/api/courseKnowledge'
import MobileTaskUpdateBadge from '@/components/MobileTaskUpdateBadge.vue'
import { useCoursePage } from '@/composables/useCoursePage'
import { useAuthStore } from '@/store/auth'
import { useMobileKnowledgeStore } from '@/store/mobileKnowledge'
import { formatBeijingDateTime } from '@/utils/beijingTime'

definePage({
  style: {
    navigationBarTitleText: '知识点详情',
  },
})

const knowledgeStore = useMobileKnowledgeStore()
const authStore = useAuthStore()
const canAskQuestion = computed(() =>
  (authStore.user?.permissions ?? []).includes('course:qa:ask'),
)
const canManageRecords = computed(() =>
  (authStore.user?.permissions ?? []).includes('course:record:manage'),
)
const courseId = ref('')
const pointId = ref('')

const detail = computed(() => {
  const cur = knowledgeStore.currentDetail
  if (!cur || cur.courseId !== courseId.value || cur.id !== pointId.value)
    return null
  return cur
})

async function fetchDetail() {
  await knowledgeStore.loadDetail(courseId.value, pointId.value)
}

function goBackToCourseList() {
  knowledgeStore.clearDetail(courseId.value, pointId.value)
  uni.switchTab({
    url: '/pages/course/index',
  })
}

function goBack() {
  uni.navigateBack({
    fail() {
      goBackToCourseList()
    },
  })
}

function askAboutKnowledge() {
  const current = detail.value
  if (!current || !courseId.value || !canAskQuestion.value)
    return
  uni.navigateTo({
    url: `/pages/qa/chat?courseId=${encodeURIComponent(courseId.value)}&scopeType=KNOWLEDGE_POINT&knowledgePointId=${encodeURIComponent(pointId.value)}&knowledgePointName=${encodeURIComponent(current.name)}&fresh=1`,
  })
}

function openRecords() {
  if (!courseId.value || !pointId.value || !canManageRecords.value)
    return
  uni.navigateTo({
    url: `/pages/course/learning-records?courseId=${encodeURIComponent(courseId.value)}&pointId=${encodeURIComponent(pointId.value)}`,
  })
}

function openRelatedPoint(targetId: string) {
  if (!courseId.value || !targetId)
    return
  // 自由浏览同课前置或后继知识点，不锁定学习顺序
  uni.navigateTo({
    url: `/pages/course/knowledge-detail?courseId=${encodeURIComponent(courseId.value)}&pointId=${encodeURIComponent(targetId)}`,
  })
}

function openTask(task: MobileTaskSummary) {
  if (!courseId.value || !task.id)
    return
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(courseId.value)}&taskId=${encodeURIComponent(task.id)}`,
  })
}

const linkedTasks = computed(() => detail.value?.linkedTasks ?? [])

function taskStateBadgeClass(state: string): string {
  if (state === 'OVERDUE')
    return 'bg-[#fdf2f0] text-[#b43e32]'
  if (state === 'OVERDUE_COMPLETED')
    return 'bg-[#fdf2f0] text-[#9a5b13]'
  if (state === 'COMPLETED')
    return 'bg-[#e4eeeb] text-[#1f5e5b]'
  if (state === 'PENDING')
    return 'bg-[#fef3e2] text-[#9a5b13]'
  return 'bg-[#eef2f0] text-[#5a6663]'
}

useCoursePage('pointId', (course, point) => {
  courseId.value = course
  pointId.value = point
}, fetchDetail, () => {
  knowledgeStore.clearDetail(courseId.value, pointId.value)
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4">
    <!-- 加载态 -->
    <view v-if="knowledgeStore.loadingDetail && !detail" class="flex flex-col gap-3">
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
      <view class="h-140px rounded-14px bg-[#eef2f0]" />
      <view class="h-110px rounded-14px bg-[#eef2f0]" />
    </view>

    <!-- 403 越权 / 筹备不可见 / 已被移除 -->
    <view v-else-if="knowledgeStore.detailErrorType === 'forbidden'" class="ll-card p-5">
      <view class="text-16px text-[#b43e32] font-600">
        无法访问该知识点（403）
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ knowledgeStore.detailError || '您无权访问该课程或知识点。当前登录会话保持有效，其他课程不受影响。' }}
      </view>
      <button
        class="mt-4 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        @click="goBackToCourseList"
      >
        返回课程列表
      </button>
    </view>

    <!-- 已停用或不存在 / 503 / 其他错误 -->
    <view v-else-if="knowledgeStore.detailError && !detail" class="ll-card p-5">
      <view class="text-15px text-[#17211f] font-600">
        {{
          knowledgeStore.detailErrorType === 'unavailable'
            ? '知识点不可用'
            : knowledgeStore.detailErrorType === 'service_unavailable'
              ? '服务暂不可用'
              : '加载知识点失败'
        }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ knowledgeStore.detailError }}
      </view>
      <view class="mt-4 flex gap-2">
        <button
          v-if="knowledgeStore.detailErrorType !== 'unavailable'"
          class="h-38px center flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="fetchDetail"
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

    <!-- 知识点详情 -->
    <template v-else-if="detail">
      <view
        v-if="detail.readOnly"
        class="mb-3 rounded-12px bg-[#eef2f0] px-4 py-2.5 text-12px text-[#5a6663]"
        data-testid="archived-readonly"
      >
        该课程已归档，当前处于只读状态。
      </view>

      <!-- 基本信息 -->
      <view class="ll-card mb-3 p-4">
        <view class="text-11px text-[#5a6663] leading-relaxed">
          {{ detail.fullPath }}
        </view>
        <view class="mt-1.5 text-19px text-[#17211f] font-600 leading-snug">
          {{ detail.name }}
        </view>
        <view class="mt-2.5 flex flex-wrap items-center gap-2">
          <view
            v-if="detail.isKeyPoint"
            class="rounded-full bg-[#fef3e2] px-2.5 py-0.5 text-11px text-[#9a5b13] font-500"
          >
            教学重点
          </view>
          <view
            v-if="detail.difficulty"
            class="rounded-full bg-[#eef2f0] px-2.5 py-0.5 text-11px text-[#17211f]"
          >
            难度：{{ formatMobileKnowledgeDifficulty(detail.difficulty) }}
          </view>
          <view
            v-if="detail.estimatedMinutes"
            class="rounded-full bg-[#e4eeeb] px-2.5 py-0.5 text-11px text-[#1f5e5b]"
          >
            预计时长：{{ detail.estimatedMinutes }} 分钟
          </view>
        </view>
        <button
          v-if="canAskQuestion"
          class="m-0 mt-3 h-38px w-full rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
          data-testid="qa-knowledge-ask-btn"
          @click="askAboutKnowledge"
        >
          针对本知识点提问
        </button>
        <button
          v-if="canManageRecords"
          class="m-0 mt-2.5 h-38px w-full border border-[#1f5e5b] rounded-10px bg-white text-13px text-[#1f5e5b] font-500"
          data-testid="knowledge-records-btn"
          @click="openRecords"
        >
          查看本知识点学习记录
        </button>
      </view>

      <!-- 说明与学习目标 -->
      <view class="ll-card mb-3 p-4">
        <view class="mb-2 text-14px text-[#17211f] font-600">
          内容说明
        </view>
        <view class="text-13px text-[#5a6663] leading-relaxed">
          {{ detail.description || '授课教师暂未填写内容说明。' }}
        </view>
        <view v-if="detail.learningObjective" class="mt-3 border-t border-[#eef2f0] pt-3">
          <view class="mb-1 text-13px text-[#17211f] font-600">
            学习目标
          </view>
          <view class="text-13px text-[#5a6663] leading-relaxed">
            {{ detail.learningObjective }}
          </view>
        </view>
      </view>

      <!-- 前置知识点（仅建议，不锁定浏览顺序） -->
      <view class="ll-card mb-3 p-4">
        <view class="mb-1 flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            前置知识点
          </view>
          <text class="text-11px text-[#5a6663]">
            仅作学习建议，不锁定顺序
          </text>
        </view>

        <view v-if="detail.prerequisites.length === 0" class="py-3 text-12px text-[#5a6663]">
          无前置知识点，可直接开始学习。
        </view>
        <view v-else class="mt-2 flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="item in detail.prerequisites"
            :key="item.id"
            class="flex items-center justify-between gap-2 py-2.5 active:bg-[#f7f8f6]"
            @click="openRelatedPoint(item.id)"
          >
            <view class="min-w-0 flex-1">
              <view class="text-14px text-[#17211f] font-500">
                {{ item.name }}
              </view>
              <view class="mt-0.5 text-11px text-[#5a6663]">
                {{ item.fullPath }}
              </view>
            </view>
            <text class="shrink-0 text-12px text-[#1f5e5b]">
              查看 →
            </text>
          </view>
        </view>
      </view>

      <!-- 后续关联知识点 -->
      <view v-if="detail.dependents.length > 0" class="ll-card mb-3 p-4">
        <view class="mb-2 text-14px text-[#17211f] font-600">
          后续关联知识点
        </view>
        <view class="flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="item in detail.dependents"
            :key="item.id"
            class="flex items-center justify-between gap-2 py-2.5 active:bg-[#f7f8f6]"
            @click="openRelatedPoint(item.id)"
          >
            <view class="min-w-0 flex-1">
              <view class="text-14px text-[#17211f] font-500">
                {{ item.name }}
              </view>
              <view class="mt-0.5 text-11px text-[#5a6663]">
                {{ item.fullPath }}
              </view>
            </view>
            <text class="shrink-0 text-12px text-[#1f5e5b]">
              查看 →
            </text>
          </view>
        </view>
      </view>

      <!-- 关联教学任务（本人完成状态与任务详情/列表同步） -->
      <view class="ll-card mb-3 p-4">
        <view class="mb-1 flex items-center justify-between gap-2">
          <view class="text-14px text-[#17211f] font-600">
            关联任务
          </view>
          <text class="text-11px text-[#5a6663]">
            共 {{ linkedTasks.length }} 项 · 展示本人进度
          </text>
        </view>
        <view v-if="linkedTasks.length === 0" class="py-3 text-12px text-[#5a6663]">
          本知识点暂无已发布的关联任务。
        </view>
        <view v-else class="mt-1 flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="task in linkedTasks"
            :key="task.id"
            class="flex items-center justify-between gap-2 py-2.5 active:bg-[#f7f8f6]"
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
                <view class="rounded-full px-2 py-0.5 text-10px" :class="taskStateBadgeClass(task.progressState)">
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
                <MobileTaskUpdateBadge :task="task" />
              </view>
              <view class="mt-0.5 text-11px text-[#5a6663]">
                {{ task.dueAt ? `截止 ${formatBeijingDateTime(task.dueAt)}（北京时间）` : '无截止时间' }}
              </view>
            </view>
            <text class="shrink-0 text-12px text-[#1f5e5b]">
              {{ task.readOnly ? '查看' : task.completed ? '查看' : task.completionMode === 'SUBMISSION' ? '去提交' : '去完成' }} →
            </text>
          </view>
        </view>
      </view>

      <!-- 问答入口提示 -->
      <view class="px-1 pt-1 text-center text-11px text-[#5a6663] leading-relaxed">
        可点击上方按钮针对本知识点提问，回答仅依据当前课程资料并附原文引用。
      </view>
    </template>
  </view>
</template>

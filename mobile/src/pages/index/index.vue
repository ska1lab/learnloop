<script setup lang="ts">
import type { MobileCourseCard } from '@/api/courses'
import type { MobileTaskSummary } from '@/api/courseTasks'
import type { MobileRecentFeedback } from '@/api/feedback'
import { onLoad, onPullDownRefresh, onShow, onUnload } from '@dcloudio/uni-app'
import { computed, onScopeDispose, ref, watch } from 'vue'
import {
  formatTaskPriority,
  formatTaskProgressState,
  isOverdueTaskState,
  taskProgressBadgeWithPrefixClass,
} from '@/api/courseTasks'
import {
  fetchMobileCoursesApi,
  formatMobileCourseSemester,
  resolveMobileCoverGradient,
} from '@/api/courses'
import { fetchRecentFeedbackApi } from '@/api/feedback'
import MobileTaskUpdateBadge from '@/components/MobileTaskUpdateBadge.vue'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileCourseStore } from '@/store/mobileCourse'
import { useMobileTasksStore } from '@/store/mobileTasks'
import { formatBeijingDateTime } from '@/utils/beijingTime'
import { errorMessage } from '@/utils/errorMessage'

definePage({
  type: 'home',
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '首页',
    enablePullDownRefresh: true,
  },
})

const authStore = useAuthStore()
const courseStore = useMobileCourseStore()
const tasksStore = useMobileTasksStore()

const loadingCourses = ref(false)
const courseError = ref('')
const recentCourses = ref<MobileCourseCard[]>([])
const loadingFeedback = ref(false)
const feedbackError = ref('')
const recentFeedback = ref<MobileRecentFeedback[]>([])
let homeSeq = 0
let feedbackSeq = 0
let sessionReloadQueued = false
let homeDisposed = false

const todo = computed(() => tasksStore.todo)
const loading = computed(() => tasksStore.loadingTodo || loadingCourses.value || loadingFeedback.value)
const requiredTasks = computed(() => todo.value?.requiredTasks ?? [])
const optionalTasks = computed(() => todo.value?.optionalTasks ?? [])
const hasTodoData = computed(() => Boolean(todo.value))
const hasAnyPending = computed(() => {
  if (!todo.value)
    return false
  return todo.value.pendingCount > 0 || requiredTasks.value.length > 0 || optionalTasks.value.length > 0
})

async function loadTodo() {
  await tasksStore.loadTodo()
}

async function loadRecentCourses() {
  const seq = ++homeSeq
  loadingCourses.value = true
  courseError.value = ''
  try {
    const res = await fetchMobileCoursesApi({ pageNo: 1, pageSize: 4, status: 'ONGOING' })
    if (seq !== homeSeq)
      return
    recentCourses.value = res.list
  }
  catch (err) {
    if (seq !== homeSeq)
      return
    recentCourses.value = []
    if (isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)) {
      courseError.value = '当前账号无权读取课程信息，登录会话保持有效'
    }
    else {
      courseError.value = err instanceof Error && err.message ? err.message : '加载课程失败，请稍后重试'
    }
  }
  finally {
    if (seq === homeSeq) {
      loadingCourses.value = false
    }
  }
}

async function loadRecentFeedback() {
  const seq = ++feedbackSeq
  loadingFeedback.value = true
  feedbackError.value = ''
  try {
    const res = await fetchRecentFeedbackApi()
    if (seq !== feedbackSeq)
      return
    recentFeedback.value = res.items ?? []
  }
  catch (err) {
    if (seq !== feedbackSeq)
      return
    recentFeedback.value = []
    const code = (err as { code?: number } | null)?.code
    const statusCode = (err as { statusCode?: number } | null)?.statusCode
    if (code === 401 || code === 403 || statusCode === 401 || statusCode === 403) {
      feedbackError.value = isMobileApiError(err) && err.message
        ? err.message
        : '无权查看近期反馈或您已离开课程'
    }
    else {
      feedbackError.value = isMobileApiError(err) && err.message
        ? err.message
        : errorMessage(err, '加载近期反馈失败，请稍后重试')
    }
  }
  finally {
    if (seq === feedbackSeq)
      loadingFeedback.value = false
  }
}

async function loadHome() {
  await Promise.all([loadTodo(), loadRecentCourses(), loadRecentFeedback()])
}

function resetSessionScopedHome() {
  homeSeq++
  feedbackSeq++
  loadingCourses.value = false
  courseError.value = ''
  recentCourses.value = []
  loadingFeedback.value = false
  feedbackError.value = ''
  recentFeedback.value = []
  tasksStore.reset()
  courseStore.reset()
}

watch(
  [() => authStore.sessionId, () => authStore.user?.id, () => authStore.isAuthenticated, () => authStore.loginEpoch],
  () => {
    resetSessionScopedHome()
    if (!authStore.isAuthenticated || sessionReloadQueued || homeDisposed)
      return
    sessionReloadQueued = true
    void Promise.resolve().then(() => {
      sessionReloadQueued = false
      if (!authStore.isAuthenticated || homeDisposed)
        return
      void loadHome()
    })
  },
  { flush: 'sync' },
)

onScopeDispose(() => {
  homeDisposed = true
})

function goCourseList() {
  uni.switchTab({
    url: '/pages/course/index',
  })
}

function openCourseDetail(course: MobileCourseCard) {
  courseStore.clearCourseDetail()
  uni.navigateTo({
    url: `/pages/course/detail?courseId=${encodeURIComponent(course.id)}`,
  })
}

function openTaskDetail(task: MobileTaskSummary) {
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(task.courseId)}&taskId=${encodeURIComponent(task.id)}`,
  })
}

function openFeedback(item: MobileRecentFeedback) {
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(item.courseId)}&taskId=${encodeURIComponent(item.taskId)}`,
  })
}

function handleVisibilityChange() {
  if (typeof document !== 'undefined' && document.visibilityState === 'visible') {
    void loadHome()
  }
}

onLoad(() => {
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', handleVisibilityChange)
  }
})

onShow(() => {
  void loadHome()
})

onUnload(() => {
  homeDisposed = true
  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
  }
})

onPullDownRefresh(async () => {
  try {
    await loadHome()
  }
  finally {
    uni.stopPullDownRefresh()
  }
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-12">
    <!-- 顶部问候 -->
    <view class="mb-5 flex items-start justify-between gap-3">
      <view>
        <view class="text-12px text-[#5a6663]">
          LearnLoop 学习端
        </view>
        <view class="mt-1 text-22px text-[#17211f] font-600 leading-tight">
          {{ authStore.user?.displayName || authStore.user?.username || '同学' }}
        </view>
      </view>
      <button
        class="m-0 border border-[#cfd8d4] rounded-8px bg-white px-3 py-1.5 text-12px text-[#17211f] leading-none"
        :disabled="loading"
        @click="loadHome"
      >
        刷新
      </button>
    </view>

    <!-- 关键计数 -->
    <view class="grid grid-cols-3 mb-4 gap-2.5">
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          进行中课程
        </view>
        <view class="mt-1 text-20px text-[#1f5e5b] font-600">
          {{ todo ? todo.ongoingCourseCount : '—' }}
        </view>
      </view>
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          待完成任务
        </view>
        <view class="mt-1 text-20px text-[#17211f] font-600">
          {{ todo ? todo.pendingCount : '—' }}
        </view>
      </view>
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          已逾期必做
        </view>
        <view class="mt-1 text-20px font-600" :class="todo && todo.overdueRequiredCount > 0 ? 'text-[#b43e32]' : 'text-[#17211f]'">
          {{ todo ? todo.overdueRequiredCount : '—' }}
        </view>
      </view>
    </view>

    <!-- 待办任务 -->
    <view class="ll-card mb-4 p-4">
      <view class="flex items-center justify-between gap-2">
        <view class="text-15px text-[#17211f] font-600">
          待办任务
        </view>
        <view v-if="todo" class="ll-badge">
          未完成 {{ todo.pendingCount }} 项
        </view>
      </view>
      <view class="mt-1 text-11px text-[#5a6663]">
        汇总本人进行中课程的逾期必做与待完成选做，历史补学请前往对应课程任务页查看。
      </view>

      <!-- 待办加载态 -->
      <view v-if="tasksStore.loadingTodo && !hasTodoData" class="mt-3 flex flex-col gap-2">
        <view v-for="n in 3" :key="n" class="h-52px rounded-10px bg-[#eef2f0]" />
      </view>

      <!-- 待办错误（含 403 / 503） -->
      <view v-else-if="tasksStore.todoError" class="mt-3 border border-[#f0d3cf] rounded-12px bg-[#fdf2f0] p-3">
        <view class="text-13px text-[#b43e32] leading-relaxed">
          {{ tasksStore.todoError }}
        </view>
        <button
          class="mt-2.5 h-34px w-full border border-[#cfd8d4] rounded-9px bg-white text-12px text-[#17211f]"
          @click="loadTodo"
        >
          重试加载待办
        </button>
      </view>

      <template v-else-if="todo">
        <!-- 空态 -->
        <view v-if="!hasAnyPending" class="mt-3 rounded-12px bg-[#f7f8f6] px-4 py-5 text-center">
          <view class="text-13px text-[#17211f] font-500">
            暂无待办任务
          </view>
          <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
            {{ todo.ongoingCourseCount === 0 ? '您暂无进行中的课程，可前往课程页查看已归档课程。' : '当前进行中课程没有未完成的必做或选做任务。' }}
          </view>
        </view>

        <view v-else class="mt-3 flex flex-col gap-3">
          <!-- 必做（服务端已按逾期优先、截止升序、无截止优先级排好） -->
          <view>
            <view class="mb-1.5 flex items-center justify-between gap-2">
              <view class="flex items-center gap-1.5">
                <text class="text-13px text-[#17211f] font-600">必做任务</text>
                <view class="rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]">
                  {{ requiredTasks.length }} 项未完成
                </view>
              </view>
              <text v-if="todo.overdueRequiredCount > 0" class="text-11px text-[#b43e32]">
                {{ todo.overdueRequiredCount }} 项已逾期
              </text>
            </view>
            <view v-if="requiredTasks.length === 0" class="rounded-10px bg-[#f7f8f6] px-3 py-3 text-12px text-[#5a6663]">
              必做任务已全部完成。
            </view>
            <view v-else class="flex flex-col border border-[#e4ebe8] rounded-12px bg-[#fbfcfb] divide-y divide-[#eef2f0]">
              <view
                v-for="task in requiredTasks"
                :key="`required-${task.id}`"
                class="flex items-start gap-2 px-3 py-2.5 active:bg-[#f7f8f6]"
                @click="openTaskDetail(task)"
              >
                <view class="min-w-0 flex-1">
                  <view class="flex flex-wrap items-center gap-1.5">
                    <text class="text-13px text-[#17211f] font-500 leading-snug">
                      {{ task.title }}
                    </text>
                    <view :class="taskProgressBadgeWithPrefixClass(task.progressState)">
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
                  <view class="mt-1 text-11px text-[#5a6663]">
                    {{ task.courseName }}
                    <text v-if="task.dueAt">
                      · 截止 {{ formatBeijingDateTime(task.dueAt) }}（北京时间）
                    </text>
                    <text v-else>
                      · 无截止时间
                    </text>
                  </view>
                </view>
                <text class="mt-0.5 shrink-0 text-11px" :class="isOverdueTaskState(task.progressState) ? 'text-[#b43e32]' : 'text-[#1f5e5b]'">
                  {{ task.completionMode === 'SUBMISSION' ? '去提交' : '去完成' }} →
                </text>
              </view>
            </view>
          </view>

          <!-- 选做（与必做分开） -->
          <view>
            <view class="mb-1.5 flex items-center gap-1.5">
              <text class="text-13px text-[#17211f] font-600">选做任务</text>
              <view class="rounded-full bg-[#fef3e2] px-2 py-0.5 text-10px text-[#9a5b13]">
                {{ optionalTasks.length }} 项可选
              </view>
            </view>
            <view v-if="optionalTasks.length === 0" class="rounded-10px bg-[#f7f8f6] px-3 py-3 text-12px text-[#5a6663]">
              暂无选做任务，可查看课程任务了解历史补学。
            </view>
            <view v-else class="flex flex-col border border-[#e4ebe8] rounded-12px bg-[#fbfcfb] divide-y divide-[#eef2f0]">
              <view
                v-for="task in optionalTasks"
                :key="`optional-${task.id}`"
                class="flex items-start gap-2 px-3 py-2.5 active:bg-[#f7f8f6]"
                @click="openTaskDetail(task)"
              >
                <view class="min-w-0 flex-1">
                  <view class="flex flex-wrap items-center gap-1.5">
                    <text class="text-13px text-[#17211f] font-500 leading-snug">
                      {{ task.title }}
                    </text>
                    <view :class="taskProgressBadgeWithPrefixClass(task.progressState)">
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
                  <view class="mt-1 text-11px text-[#5a6663]">
                    {{ task.courseName }}
                    <text v-if="task.dueAt">
                      · 截止 {{ formatBeijingDateTime(task.dueAt) }}（北京时间）
                    </text>
                    <text v-else>
                      · 无截止时间
                    </text>
                  </view>
                </view>
                <text class="mt-0.5 shrink-0 text-11px text-[#1f5e5b]">
                  {{ task.completionMode === 'SUBMISSION' ? '去提交' : '去完成' }} →
                </text>
              </view>
            </view>
          </view>
        </view>
      </template>
    </view>

    <!-- 近期反馈 -->
    <view class="ll-card mb-4 p-4" data-testid="home-feedback-section">
      <view class="flex items-center justify-between gap-2">
        <view class="text-15px text-[#17211f] font-600">
          近期反馈
        </view>
        <view v-if="!feedbackError && recentFeedback.length > 0" class="ll-badge">
          {{ recentFeedback.length }} 条
        </view>
      </view>
      <view class="mt-1 text-11px text-[#5a6663]">
        展示本人已发布的作业评价，修正后会在原记录更新，点击查看任务详情。
      </view>

      <view v-if="loadingFeedback && recentFeedback.length === 0 && !feedbackError" class="mt-3 flex flex-col gap-2">
        <view v-for="n in 2" :key="n" class="h-52px rounded-10px bg-[#eef2f0]" />
      </view>

      <view v-else-if="feedbackError" class="mt-3 border border-[#f0d3cf] rounded-12px bg-[#fdf2f0] p-3" role="alert" data-testid="home-feedback-error">
        <view class="text-13px text-[#b43e32] leading-relaxed">
          {{ feedbackError }}
        </view>
        <button
          class="mt-2.5 h-34px w-full border border-[#cfd8d4] rounded-9px bg-white text-12px text-[#17211f]"
          data-testid="home-feedback-retry"
          @click="loadRecentFeedback"
        >
          重试加载反馈
        </button>
      </view>

      <view v-else-if="recentFeedback.length === 0 && !loadingFeedback" class="mt-3 rounded-12px bg-[#f7f8f6] px-4 py-5 text-center" data-testid="home-feedback-empty">
        <view class="text-13px text-[#17211f] font-500">
          暂无近期反馈
        </view>
        <view class="mt-1 text-11px text-[#5a6663] leading-relaxed">
          教师发布作业评价后会显示在这里。
        </view>
      </view>

      <view v-else-if="recentFeedback.length > 0" class="mt-3 flex flex-col gap-2.5" data-testid="home-feedback-list">
        <view
          v-for="item in recentFeedback"
          :key="item.evaluationId"
          class="border border-[#e4ebe8] rounded-12px bg-[#fbfcfb] p-3 active:bg-[#f7f8f6]"
          :data-testid="`home-feedback-item-${item.evaluationId}`"
          @click="openFeedback(item)"
        >
          <view class="flex items-start justify-between gap-2">
            <view class="min-w-0 flex-1">
              <view class="truncate text-13px text-[#17211f] font-600">
                {{ item.taskTitle }}
              </view>
              <view class="mt-0.5 truncate text-11px text-[#5a6663]">
                {{ item.courseName }} · {{ item.className }}
              </view>
            </view>
            <view class="shrink-0 text-15px text-[#1f5e5b] font-600">
              {{ item.score }} 分
            </view>
          </view>
          <view class="mt-1.5 flex flex-wrap items-center gap-1.5">
            <view v-if="item.version > 1" class="rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]">
              已修正
            </view>
            <view v-if="item.courseStatus === 'ARCHIVED'" class="rounded-full bg-[#eef2f0] px-2 py-0.5 text-10px text-[#5a6663]">
              已归档
            </view>
            <text class="text-10px text-[#5a6663]">
              {{ formatBeijingDateTime(item.updatedAt || item.publishedAt) }}
            </text>
          </view>
          <view class="mt-1.5 text-12px text-[#465851] leading-relaxed">
            {{ item.feedback }}
          </view>
        </view>
      </view>
    </view>

    <!-- 我的进行中课程 -->
    <view class="ll-card p-4">
      <view class="mb-3 flex items-center justify-between">
        <view class="text-15px text-[#17211f] font-600">
          我的课程
        </view>
        <text class="text-12px text-[#1f5e5b] font-500" @click="goCourseList">
          查看全部 →
        </text>
      </view>

      <view v-if="courseError" class="rounded-10px bg-[#fdf2f0] px-3 py-2.5">
        <view class="text-12px text-[#b43e32] leading-relaxed">
          {{ courseError }}
        </view>
        <button
          class="mt-2 h-32px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
          @click="loadRecentCourses"
        >
          重试
        </button>
      </view>

      <view v-else-if="loadingCourses && recentCourses.length === 0" class="py-6 text-center text-12px text-[#5a6663]">
        正在加载课程…
      </view>

      <view v-else-if="recentCourses.length === 0" class="py-6 text-center text-12px text-[#5a6663]">
        暂无进行中的课程，可点击“查看全部”查阅已归档课程。
      </view>

      <view v-else class="flex flex-col gap-2.5">
        <view
          v-for="course in recentCourses"
          :key="course.id"
          class="flex items-center gap-3 border border-[#e4ebe8] rounded-12px bg-[#f7f8f6] p-3"
          @click="openCourseDetail(course)"
        >
          <view
            class="h-42px w-42px center shrink-0 rounded-10px text-13px text-white font-600"
            :style="{ background: resolveMobileCoverGradient(course.coverKey) }"
          >
            {{ course.name.slice(0, 1) }}
          </view>
          <view class="min-w-0 flex-1">
            <view class="truncate text-14px text-[#17211f] font-600">
              {{ course.name }}
            </view>
            <view class="mt-0.5 truncate text-12px text-[#5a6663]">
              {{ course.className }} · {{ formatMobileCourseSemester(course.academicYear, course.term) }}
            </view>
          </view>
          <view class="i-carbon-chevron-right shrink-0 text-16px text-[#9aa5a2]" />
        </view>
      </view>
    </view>
  </view>
</template>

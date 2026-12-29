<script setup lang="ts">
import type { MobileTaskSummary } from '@/api/courseTasks'
import { onPageScroll } from '@dcloudio/uni-app'
import { computed, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import {
  formatTaskPriority,
  formatTaskProgressState,
  taskProgressBadgeClass,
} from '@/api/courseTasks'
import {
  formatMobileCourseSemester,
  formatMobileCourseStatus,
  resolveMobileCoverGradient,
} from '@/api/courses'
import MobileKnowledgeTab from '@/components/MobileKnowledgeTab.vue'
import MobileMaterialTab from '@/components/MobileMaterialTab.vue'
import MobileProgressTab from '@/components/MobileProgressTab.vue'
import MobileTaskTab from '@/components/MobileTaskTab.vue'
import MobileTaskUpdateBadge from '@/components/MobileTaskUpdateBadge.vue'
import { useCoursePage } from '@/composables/useCoursePage'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'
import { useMobileCourseStore } from '@/store/mobileCourse'
import { useMobileKnowledgeStore } from '@/store/mobileKnowledge'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'
import { useMobileTasksStore } from '@/store/mobileTasks'
import { formatBeijingDateTime } from '@/utils/beijingTime'
import {
  clearMobileQaLastCourse,
  mobileQaIdentity,
  readMobileQaLastCourse,
} from '@/utils/qaStorage'

definePage({
  style: {
    navigationBarTitleText: '课程详情',
  },
})

type DetailTab = 'overview' | 'tasks' | 'knowledge' | 'materials' | 'progress'

const courseStore = useMobileCourseStore()
const knowledgeStore = useMobileKnowledgeStore()
const materialsStore = useMobileMaterialsStore()
const analyticsStore = useMobileAnalyticsStore()
const qaStore = useMobileQaStore()
const authStore = useAuthStore()
const tasksStore = useMobileTasksStore()
const courseId = ref('')
const activeTab = ref<DetailTab>('overview')
const materialsReloadKey = ref(0)
let restoreTop = 0

const isVisible = useCoursePage(null, (course) => {
  if (courseId.value)
    clearCourseView()
  courseId.value = course
  activeTab.value = 'overview'
}, refreshActiveView, clearCourseView)

const tabs: Array<{ key: DetailTab, label: string }> = [
  { key: 'overview', label: '概览' },
  { key: 'tasks', label: '任务' },
  { key: 'knowledge', label: '知识点' },
  { key: 'materials', label: '资料' },
  { key: 'progress', label: '进度' },
]

const course = computed(() => {
  if (!courseStore.currentCourse || courseStore.currentCourse.id !== courseId.value)
    return null
  return courseStore.currentCourse
})

const recentTasks = computed<MobileTaskSummary[]>(() => {
  if (tasksStore.recentCourseId !== courseId.value)
    return []
  return tasksStore.recentTasks
})

const loadingRecent = computed(() => tasksStore.loadingRecent && tasksStore.recentCourseId === courseId.value)
const recentError = computed(() => tasksStore.recentCourseId === courseId.value && tasksStore.recentError ? tasksStore.recentError : '')

function fetchDetail() {
  return courseStore.loadCourseDetail(courseId.value)
}

function switchTab(key: DetailTab) {
  if (activeTab.value === key)
    return
  restoreTop = 0
  activeTab.value = key
  if (key === 'overview' && courseId.value) {
    void tasksStore.loadRecentTasks(courseId.value)
  }
}

function openTask(task: MobileTaskSummary) {
  if (!courseId.value)
    return
  uni.navigateTo({
    url: `/pages/course/task-detail?courseId=${encodeURIComponent(courseId.value)}&taskId=${encodeURIComponent(task.id)}`,
  })
}

// 课程详情刷新会重新挂载 MobileTaskTab，由子组件发起唯一一次列表加载。
watch(() => tasksStore.loadingList, (loading) => {
  if (loading || !isVisible() || activeTab.value !== 'tasks' || !restoreTop)
    return
  const top = restoreTop
  restoreTop = 0
  if (course.value && tasksStore.taskList?.courseId === courseId.value && !tasksStore.listErrorType) {
    uni.pageScrollTo({ scrollTop: top, duration: 0 })
  }
}, { flush: 'post' })

function clearQaCourseCache() {
  qaStore.clearCourseCache(courseId.value)
  const identity = mobileQaIdentity(authStore.user)
  if (identity && readMobileQaLastCourse(identity) === courseId.value)
    clearMobileQaLastCourse(identity)
}

function goBackToCourseList() {
  knowledgeStore.clearTree(courseId.value)
  knowledgeStore.clearDetail(courseId.value)
  materialsStore.clearCourseCache(courseId.value)
  clearQaCourseCache()
  courseStore.clearCourseDetail(courseId.value)
  uni.switchTab({
    url: '/pages/course/index',
  })
}

function handleForbidden(message: string) {
  knowledgeStore.clearTree(courseId.value)
  knowledgeStore.clearDetail(courseId.value)
  materialsStore.clearCourseCache(courseId.value)
  clearQaCourseCache()
  analyticsStore.clearCache(courseId.value)
  tasksStore.clearCourseCache(courseId.value)
  courseStore.courses = courseStore.courses.filter(item => item.id !== courseId.value)
  courseStore.currentCourse = null
  courseStore.detailErrorType = 'forbidden'
  courseStore.detailError = message
}

function openMoreActions() {
  if (!course.value || !course.value.canLeave || courseStore.leaving)
    return
  uni.showActionSheet({
    itemList: ['主动退课'],
    itemColor: '#b43e32',
    success(res) {
      if (res.tapIndex === 0) {
        confirmLeaveCourse()
      }
    },
  })
}

function confirmLeaveCourse() {
  if (!course.value || !course.value.canLeave)
    return
  const current = course.value
  uni.showModal({
    title: '确认主动退课',
    content: `确定退出「${current.name}（${current.className}）」？退出后将立即失去本课程访问权限，但不影响其他课程及登录会话；学习历史会被保留，后续可通过有效邀请码或教师重新加入。`,
    confirmText: '确认退课',
    confirmColor: '#b43e32',
    async success(res) {
      if (!res.confirm)
        return
      const outcome = await courseStore.leaveCourse(current.id)
      if (outcome.ok) {
        uni.showToast({ icon: 'success', title: '已退出课程' })
        goBackToCourseList()
      }
      else if (outcome.forbidden) {
        uni.showToast({ icon: 'none', title: outcome.error || '您已不再是该课程成员' })
      }
      else if (outcome.statusNotAllowed) {
        uni.showToast({ icon: 'none', title: outcome.error || '课程已归档，切换为只读状态' })
        void fetchDetail()
      }
      else {
        uni.showToast({ icon: 'none', title: outcome.error || '退课失败，请重试' })
      }
    },
  })
}

async function refreshProgressAnalytics(cid: string) {
  const result = await analyticsStore.loadAnalytics(cid)
  if (!isVisible() || cid !== courseId.value)
    return
  if (!result && analyticsStore.errorType === 'forbidden')
    handleForbidden(analyticsStore.error || '无权访问该课程或您已不再是该课程成员')
}

async function refreshActiveView() {
  const cid = courseId.value
  restoreTop = activeTab.value === 'tasks' ? tasksStore.getListScrollTop(cid) : 0
  const result = await fetchDetail()
  if (!isVisible() || cid !== courseId.value)
    return
  if (courseStore.detailErrorType === 'forbidden') {
    handleForbidden(courseStore.detailError || '无权访问该课程或您已不再是该课程成员')
    return
  }
  if (result && activeTab.value === 'overview')
    void tasksStore.loadRecentTasks(cid)
  if (result && activeTab.value === 'materials')
    materialsReloadKey.value += 1
  if (result && activeTab.value === 'progress')
    void refreshProgressAnalytics(cid)
}

function saveScrollTop(top: number) {
  if (isVisible() && !restoreTop && activeTab.value === 'tasks' && courseId.value) {
    tasksStore.setListScrollTop(courseId.value, top)
  }
}

onPageScroll(event => saveScrollTop(event.scrollTop))

// #ifdef H5
// 连续改参后 uni-app 可能漏发滚动事件，在路由重置窗口前保存实际位置。
onBeforeRouteLeave(() => {
  saveScrollTop(window.scrollY)
})
// #endif

function clearCourseView() {
  knowledgeStore.clearTree(courseId.value)
  knowledgeStore.clearDetail(courseId.value)
  materialsStore.clearCourseCache(courseId.value)
  clearQaCourseCache()
  analyticsStore.clearCache(courseId.value)
  tasksStore.clearList(courseId.value)
  tasksStore.clearRecentTasks(courseId.value)
  courseStore.clearCourseDetail(courseId.value)
}
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4">
    <!-- 加载中 -->
    <view v-if="courseStore.loadingDetail && !course" class="flex flex-col gap-3">
      <view class="h-120px rounded-14px bg-[#eef2f0]" />
      <view class="h-42px rounded-10px bg-[#eef2f0]" />
      <view class="h-160px rounded-14px bg-[#eef2f0]" />
    </view>

    <!-- 403 访问被拒或已被移出（保留登录会话） -->
    <view v-else-if="courseStore.detailErrorType === 'forbidden'" class="ll-card p-5">
      <view class="text-16px text-[#b43e32] font-600">
        无法访问该课程（403）
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ courseStore.detailError || '您无权访问该课程或已不再是该课程成员。当前登录会话保持有效，其他课程不受影响。' }}
      </view>
      <button
        class="mt-4 h-40px w-full center rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        @click="goBackToCourseList"
      >
        返回课程列表
      </button>
    </view>

    <!-- 其他错误 / 503 -->
    <view v-else-if="courseStore.detailError && !course" class="ll-card p-5">
      <view class="text-15px text-[#17211f] font-600">
        {{ courseStore.detailErrorType === 'service_unavailable' ? '服务暂不可用' : '加载课程详情失败' }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ courseStore.detailError }}
      </view>
      <view class="mt-4 flex gap-2">
        <button
          class="h-38px center flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="fetchDetail"
        >
          重试
        </button>
        <button
          class="h-38px center flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white"
          @click="goBackToCourseList"
        >
          返回列表
        </button>
      </view>
    </view>

    <!-- 课程详情 -->
    <template v-else-if="course">
      <view class="ll-card mb-4 overflow-hidden">
        <view
          class="p-4 text-white"
          :style="{ background: resolveMobileCoverGradient(course.coverKey) }"
        >
          <view class="flex items-center justify-between gap-2">
            <text class="text-11px font-mono opacity-90">
              {{ course.courseNo }}
            </text>
            <view class="flex items-center gap-2">
              <view class="rounded-full bg-black/25 px-2.5 py-0.5 text-11px text-white">
                {{ formatMobileCourseStatus(course.status) }}
              </view>
              <button
                v-if="course.canLeave"
                class="m-0 border border-white/40 rounded-full bg-black/20 px-2.5 py-0.5 text-11px text-white leading-normal"
                :disabled="courseStore.leaving"
                @click="openMoreActions"
              >
                更多
              </button>
            </view>
          </view>
          <view class="mt-2 text-19px font-600 leading-snug">
            {{ course.name }}
          </view>
          <view class="mt-1 text-12px opacity-90">
            {{ course.className }} · {{ formatMobileCourseSemester(course.academicYear, course.term) }}
          </view>
        </view>

        <view v-if="course.readOnly" class="border-t border-[#eef2f0] bg-[#f7f8f6] px-4 py-2 text-12px text-[#5a6663]">
          该课程已归档，当前处于只读状态，不支持主动退课或进度修改。
        </view>
      </view>

      <!-- 页签 -->
      <view class="mb-4 flex items-center gap-1 rounded-12px bg-[#eef2f0] p-1">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          class="m-0 h-32px center flex-1 rounded-8px border-none text-12px font-500"
          :class="activeTab === tab.key
            ? 'bg-white text-[#17211f] shadow-sm'
            : 'bg-transparent text-[#5a6663]'"
          @click="switchTab(tab.key)"
        >
          {{ tab.label }}
        </button>
      </view>

      <!-- 概览：课程信息 + 教师团队（严禁展示同学名单） -->
      <template v-if="activeTab === 'overview'">
        <navigator
          v-if="authStore.user?.permissions?.includes('course:record:manage')"
          :url="`/pages/course/learning-records?courseId=${encodeURIComponent(courseId)}`"
          class="ll-card mb-3 flex items-center justify-between p-4" data-testid="course-learning-records"
        >
          <text class="text-15px font-600">学习记录</text>
          <text class="text-13px text-[#176956]">私人笔记与错题 ›</text>
        </navigator>
        <navigator
          v-if="authStore.user?.permissions?.includes('course:plan:manage')"
          :url="`/pages/course/study-plan?courseId=${encodeURIComponent(courseId)}`"
          class="ll-card mb-3 flex items-center justify-between p-4" data-testid="course-study-plan"
        >
          <text class="text-15px font-600">学习计划</text>
          <text class="text-13px text-[#176956]">七天计划与 AI 调整 ›</text>
        </navigator>
        <view class="ll-card mb-3 p-4">
          <view class="mb-2 text-14px text-[#17211f] font-600">
            课程简介与目标
          </view>
          <view class="text-13px text-[#5a6663] leading-relaxed">
            {{ course.description || '授课教师暂未填写课程简介。' }}
          </view>
          <view v-if="course.objective" class="mt-2.5 border-t border-[#eef2f0] pt-2.5 text-13px text-[#5a6663] leading-relaxed">
            <text class="text-[#17211f] font-500">学习目标：</text>
            {{ course.objective }}
          </view>
          <view v-if="course.startDate || course.endDate" class="mt-2.5 border-t border-[#eef2f0] pt-2.5 text-12px text-[#5a6663]">
            参考日期：{{ course.startDate || '未设置' }} 至 {{ course.endDate || '未设置' }}
          </view>
        </view>

        <!-- 近期必做任务（复用任务列表接口，不写查看） -->
        <view class="ll-card mb-3 p-4">
          <view class="mb-1 flex items-center justify-between gap-2">
            <view class="text-14px text-[#17211f] font-600">
              近期必做任务
            </view>
            <text class="text-12px text-[#1f5e5b] font-500" @click="switchTab('tasks')">
              查看全部任务 →
            </text>
          </view>
          <view class="mb-2 text-11px text-[#5a6663]">
            按逾期优先、截止时间由近到远展示前 3 项未完成必做。
          </view>

          <view v-if="loadingRecent && recentTasks.length === 0" class="flex flex-col gap-2">
            <view v-for="n in 2" :key="n" class="h-40px rounded-10px bg-[#eef2f0]" />
          </view>

          <view v-else-if="recentError" class="rounded-10px bg-[#fdf2f0] px-3 py-2.5">
            <view class="text-12px text-[#b43e32] leading-relaxed">
              {{ recentError }}
            </view>
            <button
              class="mt-2 h-32px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
              @click="courseId && tasksStore.loadRecentTasks(courseId)"
            >
              重试
            </button>
          </view>

          <view v-else-if="recentTasks.length === 0" class="rounded-10px bg-[#f7f8f6] px-3 py-3 text-12px text-[#5a6663]">
            暂无待完成的必做任务。
          </view>

          <view v-else class="flex flex-col border border-[#e4ebe8] rounded-12px bg-[#fbfcfb] divide-y divide-[#eef2f0]">
            <view
              v-for="task in recentTasks"
              :key="`recent-${task.id}`"
              class="flex items-center justify-between gap-2 px-3 py-2.5 active:bg-[#f7f8f6]"
              @click="openTask(task)"
            >
              <view class="min-w-0 flex-1">
                <view class="flex flex-wrap items-center gap-1.5">
                  <text class="text-13px text-[#17211f] font-500 leading-snug">
                    {{ task.title }}
                  </text>
                  <view class="rounded-full px-2 py-0.5 text-10px" :class="taskProgressBadgeClass(task.progressState)">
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
                  {{ task.dueAt ? `截止 ${formatBeijingDateTime(task.dueAt)}（北京时间）` : '无截止时间' }}
                </view>
              </view>
              <text class="shrink-0 text-12px text-[#1f5e5b]">
                {{ task.completionMode === 'SUBMISSION' ? '去提交' : '去完成' }} →
              </text>
            </view>
          </view>
        </view>

        <view class="ll-card p-4">
          <view class="mb-2.5 flex items-center justify-between">
            <view class="text-14px text-[#17211f] font-600">
              教师团队
            </view>
            <text class="text-12px text-[#5a6663]">
              共 {{ course.teachers.length }} 人
            </text>
          </view>
          <view v-if="course.teachers.length === 0" class="py-4 text-center text-12px text-[#5a6663]">
            暂无教师信息
          </view>
          <view v-else class="flex flex-col divide-y divide-[#eef2f0]">
            <view
              v-for="teacher in course.teachers"
              :key="teacher.userId"
              class="flex items-center justify-between gap-3 py-2.5"
            >
              <view class="min-w-0 flex-1">
                <view class="flex items-center gap-2">
                  <text class="text-14px text-[#17211f] font-500">
                    {{ teacher.realName }}
                  </text>
                  <view
                    class="rounded-full px-2 py-0.5 text-10px"
                    :class="teacher.isOwner
                      ? 'bg-[#e4eeeb] text-[#1f5e5b]'
                      : 'bg-[#eef2f0] text-[#5a6663]'"
                  >
                    {{ teacher.isOwner ? '负责人' : '协作教师' }}
                  </view>
                </view>
                <view class="mt-0.5 text-12px text-[#5a6663]">
                  {{ [teacher.college, teacher.professionalTitle].filter(Boolean).join(' · ') || '授课教师' }}
                </view>
              </view>
            </view>
          </view>
        </view>
      </template>

      <MobileTaskTab
        v-else-if="activeTab === 'tasks'"
        :course-id="course.id"
        :read-only="course.readOnly"
        @forbidden="handleForbidden"
      />

      <MobileKnowledgeTab
        v-else-if="activeTab === 'knowledge'"
        :course-id="course.id"
        :read-only="course.readOnly"
        @forbidden="handleForbidden"
      />

      <MobileMaterialTab
        v-else-if="activeTab === 'materials'"
        :key="`materials-${materialsReloadKey}`"
        :course-id="course.id"
        @forbidden="handleForbidden"
      />

      <MobileProgressTab
        v-else
        :course-id="course.id"
        @forbidden="handleForbidden"
      />
    </template>
  </view>
</template>

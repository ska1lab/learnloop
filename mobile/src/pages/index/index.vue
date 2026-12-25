<script setup lang="ts">
import type { MobileCourseCard } from '@/api/courses'
import { onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { ref } from 'vue'
import {
  fetchMobileCoursesApi,
  formatMobileCourseSemester,
  resolveMobileCoverGradient,
} from '@/api/courses'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileCourseStore } from '@/store/mobileCourse'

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

const loading = ref(false)
const errorMessage = ref('')
const ongoingCount = ref<number | null>(null)
const archivedCount = ref<number | null>(null)
const recentCourses = ref<MobileCourseCard[]>([])
let homeSeq = 0

async function loadHomeSummary() {
  const seq = ++homeSeq
  loading.value = true
  errorMessage.value = ''
  try {
    const [ongoingRes, archivedRes] = await Promise.all([
      fetchMobileCoursesApi({ pageNo: 1, pageSize: 4, status: 'ONGOING' }),
      fetchMobileCoursesApi({ pageNo: 1, pageSize: 1, status: 'ARCHIVED' }),
    ])
    if (seq !== homeSeq)
      return
    ongoingCount.value = ongoingRes.total
    archivedCount.value = archivedRes.total
    recentCourses.value = ongoingRes.list
  }
  catch (err) {
    if (seq !== homeSeq)
      return
    ongoingCount.value = null
    archivedCount.value = null
    recentCourses.value = []
    if (isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)) {
      errorMessage.value = '当前账号无权读取课程信息，登录会话保持有效'
    }
    else {
      errorMessage.value = err instanceof Error && err.message ? err.message : '加载首页数据失败，请稍后重试'
    }
  }
  finally {
    if (seq === homeSeq) {
      loading.value = false
    }
  }
}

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

onShow(() => {
  void loadHomeSummary()
})

onPullDownRefresh(async () => {
  try {
    await loadHomeSummary()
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
        @click="loadHomeSummary"
      >
        刷新
      </button>
    </view>

    <!-- 错误提示 -->
    <view v-if="errorMessage" class="ll-card mb-4 p-4">
      <view class="text-13px text-[#b43e32] leading-relaxed">
        {{ errorMessage }}
      </view>
      <button
        class="mt-3 h-36px w-full center border border-[#cfd8d4] rounded-9px bg-white text-12px text-[#17211f]"
        @click="loadHomeSummary"
      >
        重试
      </button>
    </view>

    <!-- 关键计数 -->
    <view class="grid grid-cols-3 mb-4 gap-2.5">
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          进行中课程
        </view>
        <view class="mt-1 text-20px text-[#1f5e5b] font-600">
          {{ ongoingCount === null ? '—' : ongoingCount }}
        </view>
      </view>
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          已归档课程
        </view>
        <view class="mt-1 text-20px text-[#17211f] font-600">
          {{ archivedCount === null ? '—' : archivedCount }}
        </view>
      </view>
      <view class="ll-card p-3.5 text-center">
        <view class="text-11px text-[#5a6663]">
          待完成任务
        </view>
        <view class="mt-1 text-13px text-[#5a6663] font-500">
          待接入
        </view>
      </view>
    </view>

    <!-- 待办任务占位 -->
    <view class="ll-card mb-4 p-4">
      <view class="flex items-center justify-between">
        <view class="text-15px text-[#17211f] font-600">
          待办任务
        </view>
        <view class="ll-badge ll-badge-muted">
          M2.3 待接入
        </view>
      </view>
      <view class="mt-2 text-12px text-[#5a6663] leading-relaxed">
        进行中课程的逾期必做、近期截止任务将在 M2.3 教学任务接入后汇总展示。当前不展示虚构任务或逾期数字。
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

      <view v-if="loading && recentCourses.length === 0" class="py-6 text-center text-12px text-[#5a6663]">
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

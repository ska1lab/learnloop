<script setup lang="ts">
import type { MobileCourseCard, MobileCourseStatus } from '@/api/courses'
import type { MobileInvitationJoinResult } from '@/api/courseInvitations'
import { onHide, onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import {
  formatMobileCourseSemester,
  formatMobileCourseStatus,
  resolveMobileCoverGradient,
} from '@/api/courses'
import CourseJoinModal from '@/components/CourseJoinModal.vue'
import { useMobileCourseStore } from '@/store/mobileCourse'

definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '课程',
    enablePullDownRefresh: true,
  },
})

const courseStore = useMobileCourseStore()
const joinModalVisible = ref(false)
onHide(() => {
  joinModalVisible.value = false
})

const filterTabs: Array<{ key: MobileCourseStatus, label: string }> = [
  { key: 'ONGOING', label: '进行中' },
  { key: 'ARCHIVED', label: '已归档' },
]

const emptyText = computed(() =>
  courseStore.activeFilter === 'ONGOING'
    ? '暂无进行中的课程'
    : '暂无已归档的课程',
)

async function refreshList(status?: MobileCourseStatus) {
  await courseStore.loadCourses(status ?? courseStore.activeFilter)
}

function switchTab(status: MobileCourseStatus) {
  if (courseStore.activeFilter === status && courseStore.loadingList)
    return
  void refreshList(status)
}

function openCourseDetail(course: MobileCourseCard) {
  courseStore.clearCourseDetail()
  uni.navigateTo({
    url: `/pages/course/detail?courseId=${encodeURIComponent(course.id)}`,
  })
}

function handleJoinCourseEntry() {
  joinModalVisible.value = true
}

function handleJoinedCourse(result: MobileInvitationJoinResult) {
  uni.showToast({
    title: `已加入「${result.courseName}」`,
    icon: 'success',
  })
  courseStore.clearCourseDetail()
  uni.navigateTo({
    url: `/pages/course/detail?courseId=${encodeURIComponent(result.courseId)}`,
  })
}

onShow(() => {
  void refreshList(courseStore.activeFilter)
})

onPullDownRefresh(async () => {
  try {
    await refreshList(courseStore.activeFilter)
  }
  finally {
    uni.stopPullDownRefresh()
  }
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-12">
    <!-- 顶部栏 -->
    <view class="mb-4 flex items-center justify-between gap-3">
      <view>
        <view class="text-22px text-[#17211f] font-600 leading-tight">
          我的课程
        </view>
        <view class="mt-0.5 text-12px text-[#5a6663]">
          筹备中课程开课前不可见，详情不含同学名单
        </view>
      </view>
      <button
        class="m-0 shrink-0 rounded-10px border-none bg-[#1f5e5b] px-3 py-2 text-12px text-white font-500 leading-none"
        @click="handleJoinCourseEntry"
      >
        加入课程
      </button>
    </view>

    <!-- 状态分段切换：进行中 / 已归档 -->
    <view class="mb-4 flex items-center gap-2 rounded-12px bg-[#eef2f0] p-1">
      <button
        v-for="tab in filterTabs"
        :key="tab.key"
        class="m-0 h-34px center flex-1 rounded-9px border-none text-13px font-500 transition-colors"
        :class="courseStore.activeFilter === tab.key
          ? 'bg-white text-[#17211f] shadow-sm'
          : 'bg-transparent text-[#5a6663]'"
        @click="switchTab(tab.key)"
      >
        {{ tab.label }}
      </button>
    </view>

    <!-- 加载态 -->
    <view
      v-if="courseStore.loadingList && courseStore.courses.length === 0"
      class="flex flex-col gap-3"
    >
      <view
        v-for="n in 3"
        :key="n"
        class="h-116px rounded-14px bg-[#eef2f0]"
      />
    </view>

    <!-- 错误 / 403 / 503 -->
    <view v-else-if="courseStore.listError" class="ll-card p-5">
      <view class="text-14px text-[#17211f] font-600">
        {{
          courseStore.listErrorType === 'forbidden'
            ? '无权查看课程（403）'
            : courseStore.listErrorType === 'service_unavailable'
              ? '服务暂不可用'
              : '加载课程失败'
        }}
      </view>
      <view class="mt-1.5 text-12px text-[#b43e32] leading-relaxed">
        {{ courseStore.listError }}
      </view>
      <button
        class="mt-3 h-38px w-full center border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        @click="refreshList()"
      >
        重新加载
      </button>
    </view>

    <!-- 空状态 -->
    <view v-else-if="courseStore.courses.length === 0" class="ll-card px-5 py-10 text-center">
      <view class="mx-auto mb-3 h-11 w-11 center rounded-12px bg-[#e4eeeb] text-[#1f5e5b]">
        <view class="i-carbon-book text-22px" />
      </view>
      <view class="text-15px text-[#17211f] font-600">
        {{ emptyText }}
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        {{
          courseStore.activeFilter === 'ONGOING'
            ? '点击右上角“加入课程”输入教师发放的 8 位邀请码，或联系授课教师按学号添加入课。'
            : '历史归档课程仅支持只读查阅，不会出现在进行中列表。'
        }}
      </view>
    </view>

    <!-- 课程卡片列表 -->
    <view v-else class="flex flex-col gap-3">
      <view
        v-for="course in courseStore.courses"
        :key="course.id"
        class="ll-card overflow-hidden"
        @click="openCourseDetail(course)"
      >
        <view
          class="flex items-center justify-between px-4 py-3 text-white"
          :style="{ background: resolveMobileCoverGradient(course.coverKey) }"
        >
          <text class="text-11px font-mono opacity-90">
            {{ course.courseNo }}
          </text>
          <view class="rounded-full bg-black/25 px-2.5 py-0.5 text-11px text-white">
            {{ formatMobileCourseStatus(course.status) }}
          </view>
        </view>
        <view class="p-4">
          <view class="text-16px text-[#17211f] font-600 leading-snug">
            {{ course.name }}
          </view>
          <view class="mt-1 text-13px text-[#5a6663]">
            {{ course.className }} · {{ formatMobileCourseSemester(course.academicYear, course.term) }}
          </view>
          <view class="mt-3 flex items-center justify-between text-12px text-[#5a6663]">
            <text>负责人：{{ course.owner.realName }}</text>
            <text class="text-[#1f5e5b] font-500">进入课程 →</text>
          </view>
        </view>
      </view>
    </view>

    <CourseJoinModal
      v-model:visible="joinModalVisible"
      @joined="handleJoinedCourse"
    />
  </view>
</template>

<script setup lang="ts">
import type { MobileCourseCard } from '@/api/courses'
import type { MobileUserProfile } from '@/api/profile'
import { onHide, onShow } from '@dcloudio/uni-app'
import { computed, ref, watch } from 'vue'
import { useAvatar } from '@/api/avatar'
import { fetchMobileCoursesApi, formatMobileCourseSemester } from '@/api/courses'
import { fetchMobileProfileApi } from '@/api/profile'
import { useAuthStore } from '@/store/auth'

definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '我的',
  },
})

const authStore = useAuthStore()
const { preview } = useAvatar()
const profile = ref<MobileUserProfile | null>(null)
const profileError = ref('')

const displayName = computed(
  () => profile.value?.realName || authStore.user?.realName || authStore.user?.displayName || '未登录',
)

const usernameText = computed(
  () => profile.value?.username || authStore.user?.username || '—',
)

const avatarText = computed(() => {
  const name = displayName.value.trim() || 'S'
  return name.slice(0, 1).toUpperCase()
})

const studentMetaSummary = computed(() => {
  if (!profile.value) {
    return ''
  }
  const parts: string[] = []
  if (profile.value.college) {
    parts.push(profile.value.college)
  }
  const stu = profile.value.studentProfile
  if (stu) {
    const line = [stu.major, stu.grade ? `${stu.grade}级` : null, stu.className].filter(Boolean).join(' · ')
    if (line) {
      parts.push(line)
    }
  }
  return parts.join(' / ')
})

type LearningEntryKey = 'note' | 'mistake' | 'plan'

interface LearningEntry {
  key: LearningEntryKey
  title: string
  desc: string
  icon: string
  permission: 'course:record:manage' | 'course:plan:manage'
}

const LEARNING_ENTRIES: LearningEntry[] = [
  {
    key: 'note',
    title: '课程笔记',
    desc: '进入本课学习记录的笔记标签',
    icon: 'i-carbon-document',
    permission: 'course:record:manage',
  },
  {
    key: 'mistake',
    title: '错题本',
    desc: '进入本课学习记录的错题标签',
    icon: 'i-carbon-warning-alt',
    permission: 'course:record:manage',
  },
  {
    key: 'plan',
    title: '学习计划',
    desc: '查看或调整本课七天学习计划',
    icon: 'i-carbon-chart-line',
    permission: 'course:plan:manage',
  },
]

const visibleLearningEntries = computed(() => {
  const permissions = authStore.user?.permissions ?? []
  return LEARNING_ENTRIES.filter(entry => permissions.includes(entry.permission))
})

const pickerOpen = ref(false)
const activeTarget = ref<LearningEntryKey | null>(null)
const courses = ref<MobileCourseCard[]>([])
const coursesTotal = ref(0)
const coursesPage = ref(1)
const coursesLoading = ref(false)
const coursesLoadingMore = ref(false)
const coursesError = ref('')
const coursesRetryMode = ref<'first' | 'more'>('first')
const canListCourses = computed(() => (authStore.user?.permissions ?? []).includes('course:course:list'))
let pickerSeq = 0

const activeEntryTitle = computed(() =>
  LEARNING_ENTRIES.find(entry => entry.key === activeTarget.value)?.title ?? '选择课程',
)

const sortedCourses = computed(() => {
  const ongoing = courses.value.filter(course => course.status !== 'ARCHIVED')
  const archived = courses.value.filter(course => course.status === 'ARCHIVED')
  return [...ongoing, ...archived]
})

function authStamp(): string {
  return `${authStore.loginEpoch}:${authStore.user?.id ?? ''}:${authStore.isAuthenticated ? 'in' : 'out'}`
}

function buildTargetUrl(key: LearningEntryKey, courseId: string): string {
  const encoded = encodeURIComponent(courseId)
  if (key === 'note')
    return `/pages/course/learning-records?courseId=${encoded}&tab=NOTE`
  if (key === 'mistake')
    return `/pages/course/learning-records?courseId=${encoded}&tab=MISTAKE`
  return `/pages/course/study-plan?courseId=${encoded}`
}

function resetPickerCourses() {
  courses.value = []
  coursesTotal.value = 0
  coursesPage.value = 1
  coursesError.value = ''
  coursesLoading.value = false
  coursesLoadingMore.value = false
  coursesRetryMode.value = 'first'
}

function closePicker() {
  pickerSeq += 1
  pickerOpen.value = false
  activeTarget.value = null
  resetPickerCourses()
}

function appendUniqueCourses(list: MobileCourseCard[]) {
  const existing = new Set(courses.value.map(item => item.id))
  courses.value = [...courses.value, ...list.filter(item => !existing.has(item.id))]
}

async function fetchCoursesForPicker(mode: 'first' | 'more' = 'first') {
  const target = activeTarget.value
  if (!target)
    return
  if (!canListCourses.value) {
    pickerSeq += 1
    resetPickerCourses()
    coursesError.value = '当前账号暂无查看课程列表的权限，请联系管理员核对权限。'
    return
  }
  const loadMore = mode === 'more'
  if (loadMore && (coursesLoading.value || coursesLoadingMore.value || courses.value.length >= coursesTotal.value))
    return

  const seq = ++pickerSeq
  const stamp = authStamp()
  const targetPage = loadMore ? coursesPage.value + 1 : 1
  coursesError.value = ''
  if (loadMore) {
    coursesLoadingMore.value = true
  }
  else {
    courses.value = []
    coursesTotal.value = 0
    coursesPage.value = 1
    coursesLoading.value = true
    coursesLoadingMore.value = false
  }

  const isCurrent = () => seq === pickerSeq && stamp === authStamp() && pickerOpen.value && activeTarget.value === target
  try {
    const res = await fetchMobileCoursesApi({ pageNo: targetPage, pageSize: 50 })
    if (!isCurrent())
      return
    coursesPage.value = targetPage
    coursesTotal.value = res.total
    coursesRetryMode.value = 'first'
    if (loadMore) {
      appendUniqueCourses(res.list)
      return
    }
    courses.value = res.list
    if (res.total === 1 && res.list.length === 1) {
      const courseId = res.list[0].id
      closePicker()
      uni.navigateTo({ url: buildTargetUrl(target, courseId) })
    }
  }
  catch (err) {
    if (!isCurrent())
      return
    const statusOrCode = (err as { statusCode?: number, code?: number }) ?? {}
    const authLost = statusOrCode.statusCode === 401
      || statusOrCode.statusCode === 403
      || statusOrCode.code === 401
      || statusOrCode.code === 403
    coursesRetryMode.value = loadMore && !authLost ? 'more' : 'first'
    if (!loadMore || authLost) {
      courses.value = []
      coursesTotal.value = 0
      coursesPage.value = 1
    }
    coursesError.value = err instanceof Error && err.message ? err.message : '加载课程列表失败，请重试'
  }
  finally {
    if (seq === pickerSeq) {
      coursesLoading.value = false
      coursesLoadingMore.value = false
    }
  }
}

function handleLearningEntryClick(entry: LearningEntry) {
  pickerSeq += 1
  activeTarget.value = entry.key
  pickerOpen.value = true
  resetPickerCourses()
  void fetchCoursesForPicker('first')
}

function handleSelectCourse(course: MobileCourseCard) {
  const target = activeTarget.value
  if (!target || coursesLoading.value)
    return
  closePicker()
  uni.navigateTo({ url: buildTargetUrl(target, course.id) })
}

function goToCoursesTab() {
  closePicker()
  uni.switchTab({ url: '/pages/course/index' })
}

function retryPickerCourses() {
  void fetchCoursesForPicker(coursesRetryMode.value)
}

watch(
  [() => authStore.loginEpoch, () => authStore.user?.id, () => authStore.isAuthenticated],
  closePicker,
)

async function loadProfileSummary() {
  if (!authStore.isAuthenticated) {
    profile.value = null
    profileError.value = ''
    return
  }
  profileError.value = ''
  try {
    const epoch = authStore.loginEpoch
    const data = await fetchMobileProfileApi()
    if (epoch === authStore.loginEpoch && authStore.user?.id === data.id) {
      profile.value = data
      authStore.user.avatarUrl = data.avatarUrl
    }
  }
  catch (err) {
    profileError.value = err instanceof Error && err.message ? err.message : '资料加载失败，点击重试'
  }
}

onShow(() => {
  void loadProfileSummary()
})

onHide(() => {
  closePicker()
})

function openProfileInfo() {
  uni.navigateTo({
    url: '/pages/profile/info',
  })
}

function openChangePassword() {
  uni.navigateTo({
    url: '/pages/profile/password',
  })
}

function openDevices() {
  uni.navigateTo({
    url: '/pages/profile/devices',
  })
}

function handleLogout() {
  uni.showModal({
    title: '退出登录',
    content: '确认退出当前学生会话并返回登录页？',
    confirmColor: '#1F5E5B',
    async success(res) {
      if (!res.confirm) {
        return
      }
      try {
        const loggedOut = await authStore.logout()
        if (loggedOut) {
          uni.reLaunch({
            url: '/pages/login/index',
          })
        }
      }
      catch {
        uni.showToast({
          title: '退出失败，请检查网络后重试',
          icon: 'none',
        })
      }
    },
  })
}
</script>

<template>
  <view class="ll-page px-4 pb-8 pt-12">
    <view class="mb-5 text-22px text-[#17211f] font-600">
      我的
    </view>

    <!-- 用户信息卡片 -->
    <view class="ll-card mb-4 flex items-center gap-3.5 p-4" @click="openProfileInfo">
      <image v-if="preview" :src="preview" mode="aspectFill" class="h-12 w-12 shrink-0 rounded-full" @error="preview = ''" />
      <view v-else class="h-12 w-12 center shrink-0 rounded-full bg-[#1f5e5b] text-18px text-white font-600">
        {{ avatarText }}
      </view>
      <view class="min-w-0 flex-1">
        <view class="flex items-center gap-2">
          <view class="truncate text-16px text-[#17211f] font-600">
            {{ displayName }}
          </view>
          <view class="ll-badge shrink-0">
            学生
          </view>
        </view>
        <view class="mt-1 truncate text-12px text-[#5a6663]">
          学号：{{ usernameText }}
        </view>
        <view v-if="studentMetaSummary" class="mt-0.5 truncate text-12px text-[#5a6663]">
          {{ studentMetaSummary }}
        </view>
        <view
          v-else-if="profileError"
          class="mt-0.5 text-11px text-[#b43e32]"
          @click.stop="loadProfileSummary"
        >
          {{ profileError }}
        </view>
      </view>
      <view class="i-carbon-chevron-right shrink-0 text-18px text-[#8a9794]" />
    </view>

    <!-- 个人中心入口 -->
    <view class="ll-card mb-4 overflow-hidden">
      <view
        class="flex items-center gap-3 border-b border-[#eef2f0] px-4 py-3.5 active:bg-[#f7f8f6]"
        @click="openProfileInfo"
      >
        <view class="h-9 w-9 center shrink-0 rounded-10px bg-[#e4eeeb] text-[#1f5e5b]">
          <view class="i-carbon-user-profile text-18px" />
        </view>
        <view class="min-w-0 flex-1">
          <view class="text-14px text-[#17211f] font-500">
            个人资料
          </view>
          <view class="mt-0.5 truncate text-12px text-[#5a6663]">
            {{ profile?.mobile || profile?.email ? '查看身份信息与联系方式' : '补充或维护手机号与邮箱' }}
          </view>
        </view>
        <view class="i-carbon-chevron-right shrink-0 text-16px text-[#8a9794]" />
      </view>
      <view
        class="flex items-center gap-3 border-b border-[#eef2f0] px-4 py-3.5 active:bg-[#f7f8f6]"
        @click="openChangePassword"
      >
        <view class="h-9 w-9 center shrink-0 rounded-10px bg-[#e4eeeb] text-[#1f5e5b]">
          <view class="i-carbon-locked text-18px" />
        </view>
        <view class="min-w-0 flex-1">
          <view class="text-14px text-[#17211f] font-500">
            修改密码
          </view>
          <view class="mt-0.5 truncate text-12px text-[#5a6663]">
            验证原密码后更新，全部设备需重新登录
          </view>
        </view>
        <view class="i-carbon-chevron-right shrink-0 text-16px text-[#8a9794]" />
      </view>
      <view
        class="flex items-center gap-3 px-4 py-3.5 active:bg-[#f7f8f6]"
        @click="openDevices"
      >
        <view class="h-9 w-9 center shrink-0 rounded-10px bg-[#e4eeeb] text-[#1f5e5b]">
          <view class="i-carbon-devices text-18px" />
        </view>
        <view class="min-w-0 flex-1">
          <view class="text-14px text-[#17211f] font-500">
            登录设备
          </view>
          <view class="mt-0.5 truncate text-12px text-[#5a6663]">
            查看当前有效设备，支持指定或全部退出
          </view>
        </view>
        <view class="i-carbon-chevron-right shrink-0 text-16px text-[#8a9794]" />
      </view>
    </view>

    <!-- 课程学习入口 -->
    <view v-if="visibleLearningEntries.length > 0" class="ll-card mb-5 overflow-hidden">
      <view
        v-for="entry in visibleLearningEntries"
        :key="entry.key"
        :data-testid="`profile-entry-${entry.key}`"
        class="flex items-center gap-3 border-b border-[#eef2f0] px-4 py-3.5 last:border-b-0 active:bg-[#f7f8f6]"
        @click="handleLearningEntryClick(entry)"
      >
        <view class="h-9 w-9 center shrink-0 rounded-10px bg-[#e4eeeb] text-[#1f5e5b]">
          <view class="text-18px" :class="entry.icon" />
        </view>
        <view class="min-w-0 flex-1">
          <view class="text-14px text-[#17211f] font-500">
            {{ entry.title }}
          </view>
          <view class="mt-0.5 text-12px text-[#5a6663]">
            {{ entry.desc }}
          </view>
        </view>
        <view class="i-carbon-chevron-right shrink-0 text-16px text-[#8a9794]" />
      </view>
    </view>

    <!-- 选课弹层 -->
    <view
      v-if="pickerOpen"
      class="fixed inset-0 z-40 flex items-end bg-black/40"
      data-testid="profile-course-picker"
      role="dialog"
      @click.self="closePicker"
    >
      <view class="max-h-[75vh] w-full flex flex-col rounded-t-20px bg-white p-4 pb-6">
        <view class="mb-3 flex items-center justify-between gap-2">
          <view class="min-w-0">
            <view class="text-16px text-[#17211f] font-600">
              选择课程 · {{ activeEntryTitle }}
            </view>
            <view class="mt-0.5 text-12px text-[#5a6663]">
              进行中课程可编辑，已归档课程仅只读查看
            </view>
          </view>
          <button
            class="m-0 h-30px shrink-0 border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
            data-testid="profile-picker-close"
            @click="closePicker"
          >
            关闭
          </button>
        </view>

        <view v-if="coursesLoading" class="py-8 text-center text-13px text-[#5a6663]" data-testid="profile-courses-loading">
          正在加载课程…
        </view>

        <view v-else-if="coursesError" class="rounded-12px bg-[#fdf2f0] p-4" data-testid="profile-courses-error">
          <view class="text-13px text-[#b43e32] leading-relaxed">
            {{ coursesError }}
          </view>
          <button
            v-if="canListCourses"
            class="m-0 mt-3 h-36px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
            data-testid="profile-courses-retry"
            @click="retryPickerCourses"
          >
            重试
          </button>
        </view>

        <view v-else-if="sortedCourses.length === 0" class="rounded-12px bg-[#f7f8f6] p-5 text-center" data-testid="profile-courses-empty">
          <view class="text-14px text-[#17211f] font-500">
            暂无可访问课程
          </view>
          <view class="mt-1 text-12px text-[#5a6663] leading-relaxed">
            加入课程后即可从这里进入本课笔记、错题本或学习计划。
          </view>
          <button
            class="m-0 mt-4 h-38px w-full rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
            data-testid="profile-go-courses"
            @click="goToCoursesTab"
          >
            前往课程页加入课程
          </button>
        </view>

        <view v-else class="flex flex-col gap-2 overflow-y-auto">
          <view
            v-for="course in sortedCourses"
            :key="course.id"
            :data-testid="`profile-course-option-${course.id}`"
            class="flex items-center justify-between gap-2 border border-[#dce5e2] rounded-12px bg-white px-3.5 py-3 active:bg-[#f7f8f6]"
            @click="handleSelectCourse(course)"
          >
            <view class="min-w-0 flex-1">
              <view class="truncate text-14px text-[#17211f] font-600">
                {{ course.name }}
              </view>
              <view class="mt-0.5 truncate text-12px text-[#5a6663]">
                {{ course.className }} · {{ formatMobileCourseSemester(course.academicYear, course.term) }}
              </view>
            </view>
            <view
              class="shrink-0 rounded-full px-2 py-0.5 text-11px"
              :class="course.status === 'ARCHIVED' ? 'bg-[#eef2f0] text-[#5a6663]' : 'bg-[#e4eeeb] text-[#1f5e5b]'"
            >
              {{ course.status === 'ARCHIVED' ? '已归档 · 只读' : '进行中' }}
            </view>
          </view>

          <button
            v-if="courses.length < coursesTotal"
            class="m-0 mt-1 h-34px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
            :disabled="coursesLoadingMore"
            data-testid="profile-courses-more"
            @click="fetchCoursesForPicker('more')"
          >
            {{ coursesLoadingMore ? '加载中…' : '加载更多课程' }}
          </button>
        </view>
      </view>
    </view>

    <!-- 退出登录 -->
    <button
      class="h-44px w-full center border border-[#eccdc9] rounded-12px bg-[#fdf2f0] text-14px text-[#b43e32] font-500"
      @click="handleLogout"
    >
      <view class="i-carbon-logout mr-1.5 text-16px" />
      退出登录
    </button>
  </view>
</template>

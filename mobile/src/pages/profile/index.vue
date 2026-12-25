<script setup lang="ts">
import type { MobileUserProfile } from '@/api/profile'
import { onShow } from '@dcloudio/uni-app'
import { computed, ref } from 'vue'
import { useAvatar } from '@/api/avatar'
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

const placeholderEntries = [
  { title: '课程笔记', desc: '按课程与知识点归档', icon: 'i-carbon-document' },
  { title: '错题本', desc: '关联薄弱点与复习提醒', icon: 'i-carbon-warning-alt' },
  { title: '学习计划', desc: 'StudentAgent 建议与人工确认', icon: 'i-carbon-chart-line' },
]

async function loadProfileSummary() {
  if (!authStore.isAuthenticated || authStore.isDevPreviewSession) {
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

function openProfileInfo() {
  if (authStore.isDevPreviewSession) {
    uni.showToast({
      title: '开发预览模式不支持读取真实个人资料',
      icon: 'none',
    })
    return
  }
  uni.navigateTo({
    url: '/pages/profile/info',
  })
}

function openChangePassword() {
  if (authStore.isDevPreviewSession) {
    uni.showToast({
      title: '开发预览模式不支持修改密码',
      icon: 'none',
    })
    return
  }
  uni.navigateTo({
    url: '/pages/profile/password',
  })
}

function openDevices() {
  if (authStore.isDevPreviewSession) {
    uni.showToast({
      title: '开发预览模式不支持管理登录设备',
      icon: 'none',
    })
    return
  }
  uni.navigateTo({
    url: '/pages/profile/devices',
  })
}

function handlePlaceholderClick(title: string) {
  uni.showToast({
    title: `${title}暂未开放，待后端接口就绪`,
    icon: 'none',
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

    <!-- 占位功能入口 -->
    <view class="ll-card mb-5 overflow-hidden">
      <view
        v-for="entry in placeholderEntries"
        :key="entry.title"
        class="flex items-center gap-3 border-b border-[#eef2f0] px-4 py-3.5 last:border-b-0 active:bg-[#f7f8f6]"
        @click="handlePlaceholderClick(entry.title)"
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
        <view class="ll-badge ll-badge-muted shrink-0">
          待开发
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

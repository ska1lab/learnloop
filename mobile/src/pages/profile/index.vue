<script setup lang="ts">
import { computed } from 'vue'
import { useAuthStore } from '@/store/auth'

definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '我的',
  },
})

const authStore = useAuthStore()

const avatarText = computed(() => {
  const name = authStore.user?.username || 'S'
  return name.slice(0, 1).toUpperCase()
})

const placeholderEntries = [
  { title: '课程笔记', desc: '按课程与知识点归档', icon: 'i-carbon-document' },
  { title: '错题本', desc: '关联薄弱点与复习提醒', icon: 'i-carbon-warning-alt' },
  { title: '学习计划', desc: 'StudentAgent 建议与人工确认', icon: 'i-carbon-chart-line' },
]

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
    <view class="ll-card mb-4 flex items-center gap-3.5 p-4">
      <view class="h-12 w-12 shrink-0 center rounded-full bg-[#1f5e5b] text-18px text-white font-600">
        {{ avatarText }}
      </view>
      <view class="min-w-0 flex-1">
        <view class="flex items-center gap-2">
          <view class="truncate text-16px text-[#17211f] font-600">
            {{ authStore.user?.displayName || '未登录' }}
          </view>
          <view class="ll-badge shrink-0">
            学生
          </view>
        </view>
        <view class="mt-1 truncate text-12px text-[#5a6663]">
          账号：{{ authStore.user?.username || '—' }}
        </view>
      </view>
    </view>

    <!-- 占位功能入口 -->
    <view class="ll-card mb-5 overflow-hidden">
      <view
        v-for="entry in placeholderEntries"
        :key="entry.title"
        class="flex items-center gap-3 border-b border-[#eef2f0] px-4 py-3.5 active:bg-[#f7f8f6] last:border-b-0"
        @click="handlePlaceholderClick(entry.title)"
      >
        <view class="h-9 w-9 shrink-0 center rounded-10px bg-[#e4eeeb] text-[#1f5e5b]">
          <view :class="[entry.icon, 'text-18px']" />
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

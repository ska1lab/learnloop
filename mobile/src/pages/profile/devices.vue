<script setup lang="ts">
import type { MobileMySession } from '@/api/profile'
import { onShow } from '@dcloudio/uni-app'
import { useMobileDevices } from '@/composables/useMobileDevices'
import { useAuthStore } from '@/store/auth'

definePage({
  style: {
    navigationBarTitleText: '登录设备',
  },
})

const authStore = useAuthStore()
const {
  sessions,
  loading,
  loadError,
  actionError,
  revokingSessionId,
  loggingOutAll,
  busy,
  loadSessions,
  revokeSession,
  logoutAll,
  formatSessionTime,
} = useMobileDevices()

onShow(() => {
  void loadSessions()
})

function confirmRevoke(item: MobileMySession) {
  if (busy.value) {
    return
  }
  const title = item.current ? '退出当前设备' : '退出该设备'
  const content = item.current
    ? '退出后当前设备凭据将立即失效并返回登录页，其他设备不受影响。'
    : `确认退出「${item.deviceInfo}」？该设备凭据将立即失效，其他设备保持正常。`

  uni.showModal({
    title,
    content,
    confirmColor: '#b43e32',
    success(res) {
      if (res.confirm) {
        void revokeSession(item)
      }
    },
  })
}

function confirmLogoutAll() {
  if (busy.value || sessions.value.length === 0) {
    return
  }
  uni.showModal({
    title: '退出全部设备',
    content: '确认撤销本账号在所有设备上的有效会话与旧凭据？执行后需重新登录。',
    confirmColor: '#b43e32',
    success(res) {
      if (res.confirm) {
        void logoutAll()
      }
    },
  })
}
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4">
    <view
      v-if="authStore.isDevPreviewSession"
      class="ll-card mb-4 border border-[#c6deda] bg-[#e4eeeb] p-4 text-12px text-[#164442] leading-relaxed"
    >
      开发预览模式不支持读取或管理真实登录设备，请退出后使用正式学生账号登录。
    </view>

    <template v-else>
      <view class="mb-3 flex items-center justify-between gap-3">
        <view class="text-12px text-[#5a6663]">
          仅展示本人当前有效会话，IP 已脱敏处理
        </view>
        <button
          class="m-0 border border-[#cfd8d4] rounded-8px bg-white px-3 py-1 text-12px text-[#17211f] leading-none"
          :disabled="busy"
          @click="loadSessions"
        >
          刷新
        </button>
      </view>

      <view
        v-if="actionError"
        class="mb-3 border border-[#eccdc9] rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32] leading-relaxed"
      >
        {{ actionError }}
      </view>

      <view v-if="loading" class="ll-card py-10 text-center text-13px text-[#5a6663]">
        正在加载登录设备…
      </view>

      <view v-else-if="loadError" class="ll-card p-4">
        <view class="mb-3 text-13px text-[#b43e32] leading-relaxed">
          {{ loadError }}
        </view>
        <button
          class="h-38px w-full center border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          @click="loadSessions"
        >
          重新加载
        </button>
      </view>

      <view v-else-if="sessions.length === 0" class="ll-card py-10 text-center text-13px text-[#5a6663]">
        暂无有效登录设备记录
      </view>

      <view v-else class="flex flex-col gap-3">
        <view
          v-for="item in sessions"
          :key="item.id"
          class="ll-card p-4"
        >
          <view class="flex items-start justify-between gap-3">
            <view class="min-w-0 flex-1">
              <view class="flex flex-wrap items-center gap-2">
                <view class="truncate text-14px text-[#17211f] font-600">
                  {{ item.deviceInfo }}
                </view>
                <view class="ll-badge ll-badge-muted shrink-0">
                  {{ item.clientType }}
                </view>
                <view v-if="item.current" class="ll-badge shrink-0">
                  当前设备
                </view>
              </view>
              <view class="mt-2 flex flex-col gap-1 text-12px text-[#5a6663]">
                <view>来源 IP：{{ item.maskedIp || '—' }}</view>
                <view>登录时间：{{ formatSessionTime(item.loginAt) }}</view>
                <view>最近活动：{{ formatSessionTime(item.lastActiveAt) }}</view>
                <view>到期时间：{{ formatSessionTime(item.expiresAt) }}</view>
              </view>
            </view>
          </view>

          <button
            class="mt-3 h-38px w-full center rounded-10px text-13px font-500"
            :class="item.current
              ? 'border border-[#cfd8d4] bg-white text-[#17211f]'
              : 'border border-[#eccdc9] bg-[#fdf2f0] text-[#b43e32]'"
            :disabled="busy"
            @click="confirmRevoke(item)"
          >
            {{
              revokingSessionId === item.id
                ? '正在退出…'
                : item.current
                  ? '退出当前设备'
                  : '退出该设备'
            }}
          </button>
        </view>

        <button
          class="mt-2 h-44px w-full center border border-[#eccdc9] rounded-12px bg-[#b43e32] text-14px text-white font-500"
          :class="busy ? 'opacity-60' : ''"
          :disabled="busy"
          @click="confirmLogoutAll"
        >
          {{ loggingOutAll ? '正在退出全部设备…' : '退出全部设备' }}
        </button>
      </view>
    </template>
  </view>
</template>

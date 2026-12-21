<script setup lang="ts">
import { ref } from 'vue'
import { useAuthStore } from '@/store/auth'

definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '登录',
  },
})

const authStore = useAuthStore()

const username = ref('')
const password = ref('')
const showPassword = ref(false)
const submitting = ref(false)
const errorMessage = ref('')

async function handleSubmit() {
  errorMessage.value = ''
  const trimmedUsername = username.value.trim()

  if (!trimmedUsername) {
    errorMessage.value = '请输入学号或账号'
    return
  }
  if (!password.value) {
    errorMessage.value = '请输入密码'
    return
  }
  if (password.value.length < 4) {
    errorMessage.value = '密码长度至少为 4 位'
    return
  }

  submitting.value = true
  try {
    await authStore.login({
      username: trimmedUsername,
      password: password.value,
    })
    uni.showToast({
      title: '登录成功',
      icon: 'success',
    })
    uni.switchTab({
      url: '/pages/index/index',
    })
  }
  catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '登录失败，请稍后重试'
  }
  finally {
    submitting.value = false
  }
}
</script>

<template>
  <view class="ll-page flex flex-col justify-between px-6 pb-10 pt-16">
    <view>
      <!-- 品牌标识 -->
      <view class="mb-8 flex items-center gap-3">
        <view class="h-11 w-11 center rounded-12px bg-[#1f5e5b] text-white">
          <view class="i-carbon-book text-22px" />
        </view>
        <view>
          <view class="text-20px text-[#17211f] font-600 leading-tight">
            LearnLoop
          </view>
          <view class="mt-0.5 text-12px text-[#5a6663]">
            课程智能教学辅助平台 · 学习端
          </view>
        </view>
      </view>

      <!-- 欢迎标题 -->
      <view class="mb-6">
        <view class="text-24px text-[#17211f] font-600 leading-snug">
          学生账号登录
        </view>
        <view class="mt-1.5 text-14px text-[#5a6663] leading-relaxed">
          围绕任务发布、学习执行、评价反馈与计划调整，进入你的课程空间。
        </view>
      </view>

      <!-- 开发预览提示 -->
      <view
        v-if="authStore.isDevAuthEnabled"
        class="mb-5 flex items-start gap-2.5 border border-[#c6deda] rounded-12px bg-[#e4eeeb] px-3.5 py-3"
      >
        <view class="i-carbon-warning-alt mt-0.5 shrink-0 text-16px text-[#1f5e5b]" />
        <view class="text-12px text-[#164442] leading-relaxed">
          开发预览模式：后端 <text class="font-500">POST /api/mobile/auth/login</text> 尚待开发，当前启用本地占位登录以验证登录、导航与退出流程。
        </view>
      </view>
      <view
        v-else
        class="mb-5 flex items-start gap-2.5 border border-[#eccdc9] rounded-12px bg-[#fdf2f0] px-3.5 py-3"
      >
        <view class="i-carbon-locked mt-0.5 shrink-0 text-16px text-[#b43e32]" />
        <view class="text-12px text-[#8d2f25] leading-relaxed">
          当前环境已关闭本地占位登录，请先完成后端登录接口对接。
        </view>
      </view>

      <!-- 登录表单 -->
      <view class="ll-card p-5">
        <view class="mb-4">
          <view class="mb-2 text-13px text-[#17211f] font-500">
            学号 / 账号
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <view class="i-carbon-user mr-2.5 text-18px text-[#5a6663]" />
            <input
              v-model="username"
              type="text"
              placeholder="例如 20260001"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
              confirm-type="next"
            >
          </view>
        </view>

        <view class="mb-3">
          <view class="mb-2 text-13px text-[#17211f] font-500">
            密码
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <view class="i-carbon-locked mr-2.5 text-18px text-[#5a6663]" />
            <input
              v-model="password"
              :password="!showPassword"
              placeholder="请输入密码（至少 4 位）"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
              confirm-type="done"
              @confirm="handleSubmit"
            >
            <view
              class="ml-2 p-1 text-18px text-[#5a6663]"
              :class="showPassword ? 'i-carbon-view-off' : 'i-carbon-view'"
              @click="showPassword = !showPassword"
            />
          </view>
        </view>

        <view v-if="errorMessage" class="mb-3 mt-2 text-12px text-[#b43e32] leading-relaxed">
          {{ errorMessage }}
        </view>

        <button
          class="mt-4 h-44px w-full center border-none rounded-10px bg-[#1f5e5b] text-15px text-[#f7fbf9] font-500"
          :class="submitting ? 'opacity-70' : ''"
          :disabled="submitting"
          @click="handleSubmit"
        >
          {{ submitting ? '正在进入…' : '进入学习端' }}
        </button>
      </view>
    </view>

    <view class="mt-8 text-center text-12px text-[#5a6663]">
      工程化底座阶段 · 仅用于结构与接口契约联调
    </view>
  </view>
</template>

<script setup lang="ts">
import { onLoad } from '@dcloudio/uni-app'
import { ref } from 'vue'
import { useAuthStore } from '@/store/auth'
import { validateNewPasswordInput } from '@/utils/passwordPolicy'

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
const newPassword = ref('')
const confirmPassword = ref('')
const passwordChangeError = ref('')
const sessionNotice = ref('')

onLoad((query) => {
  if (query?.reason === 'password-changed') {
    sessionNotice.value = '密码已修改，全部登录设备已下线，请使用新密码重新登录。'
  }
  else if (query?.reason === 'logout-all') {
    sessionNotice.value = '已退出全部设备，全部旧凭据已失效，请重新登录。'
  }
  else if (query?.reason === 'session-revoked') {
    sessionNotice.value = '当前设备会话已退出，请重新登录。'
  }
  else {
    sessionNotice.value = ''
  }
})

async function handleRequiredPasswordSubmit() {
  const errMsg = validateNewPasswordInput(newPassword.value, confirmPassword.value)
  if (errMsg) {
    passwordChangeError.value = errMsg
    return
  }
  passwordChangeError.value = ''
  const value = newPassword.value

  submitting.value = true
  try {
    await authStore.completeRequiredPasswordChange(value)
    newPassword.value = ''
    confirmPassword.value = ''
    password.value = ''
    errorMessage.value = ''
    uni.showToast({ title: '密码已更新，请重新登录', icon: 'success' })
  }
  catch (err) {
    const msg = err instanceof Error ? err.message : '修改密码失败，请重试'
    if (!authStore.requiresPasswordChange) {
      newPassword.value = ''
      confirmPassword.value = ''
      password.value = ''
      passwordChangeError.value = ''
      errorMessage.value = msg
    }
    else {
      passwordChangeError.value = msg
    }
  }
  finally {
    submitting.value = false
  }
}

async function handleCancelPasswordChange() {
  await authStore.cancelRequiredPasswordChange()
  newPassword.value = ''
  confirmPassword.value = ''
  passwordChangeError.value = ''
  errorMessage.value = ''
}

async function handleRetryRestore() {
  submitting.value = true
  try {
    const status = await authStore.retryRestoreSession()
    if (status === 'authenticated') {
      const targetUrl = authStore.consumePendingRestoreTarget()
      if (targetUrl) {
        uni.reLaunch({ url: targetUrl })
        return
      }
      uni.switchTab({
        url: '/pages/index/index',
      })
    }
  }
  finally {
    submitting.value = false
  }
}

async function handleSubmit() {
  sessionNotice.value = ''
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
          开发预览模式：当前启用本地占位登录（<text class="font-500">VITE_ENABLE_DEV_AUTH=true</text>）以验证界面与导航流程。
        </view>
      </view>

      <!-- 会话退出 / 改密提示 -->
      <view
        v-if="sessionNotice"
        class="mb-5 flex items-start gap-2.5 border border-[#c6deda] rounded-12px bg-[#e4eeeb] px-3.5 py-3"
      >
        <view class="i-carbon-checkmark-outline mt-0.5 shrink-0 text-16px text-[#1f5e5b]" />
        <view class="text-12px text-[#164442] leading-relaxed">
          {{ sessionNotice }}
        </view>
      </view>

      <!-- 会话恢复失败重试提示 -->
      <view
        v-if="authStore.restoreError"
        class="mb-5 flex items-center justify-between gap-3 border border-[#eccdc9] rounded-12px bg-[#fdf2f0] px-3.5 py-3"
      >
        <view class="min-w-0 flex-1 text-12px text-[#b43e32] leading-relaxed">
          {{ authStore.restoreError }}
        </view>
        <button
          class="shrink-0 border border-[#eccdc9] rounded-8px bg-white px-2.5 py-1 text-12px text-[#b43e32] font-500"
          :disabled="submitting"
          @click="handleRetryRestore"
        >
          重试
        </button>
      </view>

      <!-- 强制改密表单 -->
      <view v-if="authStore.requiresPasswordChange" class="ll-card p-5">
        <view class="mb-3 text-16px text-[#17211f] font-600">
          请先设置新密码
        </view>
        <view class="mb-4 text-12px text-[#5a6663] leading-relaxed">
          首次登录或密码已重置，须先修改密码后重新登录。至少 15 个字符，UTF-8 编码不超过 72 字节（允许中文与空格）。
        </view>
        <view class="mb-3">
          <view class="mb-2 text-13px text-[#17211f] font-500">
            新密码
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <input
              v-model="newPassword"
              password
              placeholder="至少 15 个字符，最多 72 UTF-8 字节"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
            >
          </view>
        </view>
        <view class="mb-3">
          <view class="mb-2 text-13px text-[#17211f] font-500">
            确认新密码
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <input
              v-model="confirmPassword"
              password
              placeholder="请再次输入新密码"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
            >
          </view>
        </view>
        <view v-if="passwordChangeError" class="mb-3 text-12px text-[#b43e32] leading-relaxed">
          {{ passwordChangeError }}
        </view>
        <button
          class="mt-3 h-44px w-full center rounded-10px border-none bg-[#1f5e5b] text-15px text-[#f7fbf9] font-500"
          :disabled="submitting"
          @click="handleRequiredPasswordSubmit"
        >
          {{ submitting ? '正在保存…' : '确认修改密码' }}
        </button>
        <button
          class="mt-2.5 h-42px w-full center border border-[#cfd8d4] rounded-10px bg-transparent text-14px text-[#5a6663] font-500"
          :disabled="submitting"
          @click="handleCancelPasswordChange"
        >
          取消并返回登录
        </button>
      </view>

      <!-- 登录表单 -->
      <view v-else class="ll-card p-5">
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
              placeholder="请输入登录密码"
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
          class="mt-4 h-44px w-full center rounded-10px border-none bg-[#1f5e5b] text-15px text-[#f7fbf9] font-500"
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

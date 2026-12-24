<script setup lang="ts">
import { computed, ref } from 'vue'
import { changeMobilePasswordApi } from '@/api/profile'
import { useAuthStore } from '@/store/auth'
import {
  measurePassword,
  PASSWORD_MAX_UTF8_BYTES,
  PASSWORD_MIN_CODE_POINTS,
  validateNewPasswordInput,
} from '@/utils/passwordPolicy'

definePage({
  style: {
    navigationBarTitleText: '修改密码',
  },
})

const authStore = useAuthStore()

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')

const showOldPassword = ref(false)
const showNewPassword = ref(false)
const showConfirmPassword = ref(false)

const submitting = ref(false)
const errorMessage = ref('')

const newPasswordMetrics = computed(() => measurePassword(newPassword.value))
const canSubmit = computed(
  () =>
    !submitting.value
    && Boolean(oldPassword.value)
    && Boolean(newPassword.value)
    && Boolean(confirmPassword.value),
)

function clearInputs() {
  oldPassword.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  showOldPassword.value = false
  showNewPassword.value = false
  showConfirmPassword.value = false
}

async function handleSubmit() {
  if (submitting.value) {
    return
  }
  if (authStore.isDevPreviewSession) {
    errorMessage.value = '开发预览模式不支持修改密码'
    return
  }
  errorMessage.value = ''

  if (!oldPassword.value) {
    errorMessage.value = '请输入当前密码'
    return
  }

  const policyError = validateNewPasswordInput(
    newPassword.value,
    confirmPassword.value,
    oldPassword.value,
  )
  if (policyError) {
    errorMessage.value = policyError
    return
  }

  submitting.value = true
  const sessionSnapshot = {
    loginEpoch: authStore.loginEpoch,
    sessionId: authStore.sessionId,
  }
  try {
    await changeMobilePasswordApi({
      oldPassword: oldPassword.value,
      newPassword: newPassword.value,
    })
  }
  catch (err) {
    errorMessage.value = err instanceof Error && err.message ? err.message : '修改密码失败，请稍后重试'
    submitting.value = false
    return
  }

  clearInputs()
  try {
    const cleared = await authStore.clearSessionAfterPasswordChange(sessionSnapshot)
    if (cleared) {
      uni.showToast({ title: '密码已修改，请重新登录', icon: 'success' })
      uni.reLaunch({
        url: '/pages/login/index?reason=password-changed',
      })
    }
  }
  finally {
    submitting.value = false
  }
}
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4">
    <view class="ll-card p-4">
      <view
        v-if="authStore.isDevPreviewSession"
        class="mb-3 border border-[#c6deda] rounded-10px bg-[#e4eeeb] px-3 py-2.5 text-12px text-[#164442] leading-relaxed"
      >
        开发预览模式不支持真实修改密码，请退出后使用正式学生账号登录。
      </view>
      <view class="mb-1 text-15px text-[#17211f] font-600">
        修改登录密码
      </view>
      <view class="mb-4 text-12px text-[#5a6663] leading-relaxed">
        验证原密码后设置新密码；修改成功后全部在线设备将立即失效，需使用新密码重新登录。
      </view>

      <view
        v-if="errorMessage"
        class="mb-3 border border-[#eccdc9] rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32] leading-relaxed"
      >
        {{ errorMessage }}
      </view>

      <view class="mb-4">
        <view class="mb-2 text-13px text-[#17211f] font-500">
          当前密码
        </view>
        <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
          <input
            v-model="oldPassword"
            :password="!showOldPassword"
            placeholder="请输入当前登录密码"
            placeholder-class="text-[#8a9794]"
            class="flex-1 bg-transparent text-15px text-[#17211f]"
            :disabled="submitting"
          >
          <view
            class="ml-2 p-1 text-18px text-[#5a6663]"
            :class="showOldPassword ? 'i-carbon-view-off' : 'i-carbon-view'"
            @click="showOldPassword = !showOldPassword"
          />
        </view>
      </view>

      <view class="mb-4">
        <view class="mb-2 text-13px text-[#17211f] font-500">
          新密码
        </view>
        <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
          <input
            v-model="newPassword"
            :password="!showNewPassword"
            placeholder="至少 15 个字符，最多 72 UTF-8 字节"
            placeholder-class="text-[#8a9794]"
            class="flex-1 bg-transparent text-15px text-[#17211f]"
            :disabled="submitting"
          >
          <view
            class="ml-2 p-1 text-18px text-[#5a6663]"
            :class="showNewPassword ? 'i-carbon-view-off' : 'i-carbon-view'"
            @click="showNewPassword = !showNewPassword"
          />
        </view>
        <view class="mt-1.5 text-11px text-[#5a6663]">
          当前 {{ newPasswordMetrics.codePoints }} / {{ PASSWORD_MIN_CODE_POINTS }}+ 字符 · {{ newPasswordMetrics.utf8Bytes }} / {{ PASSWORD_MAX_UTF8_BYTES }} UTF-8 字节（允许中文与空格）
        </view>
      </view>

      <view class="mb-5">
        <view class="mb-2 text-13px text-[#17211f] font-500">
          确认新密码
        </view>
        <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
          <input
            v-model="confirmPassword"
            :password="!showConfirmPassword"
            placeholder="请再次输入新密码"
            placeholder-class="text-[#8a9794]"
            class="flex-1 bg-transparent text-15px text-[#17211f]"
            :disabled="submitting"
            @confirm="handleSubmit"
          >
          <view
            class="ml-2 p-1 text-18px text-[#5a6663]"
            :class="showConfirmPassword ? 'i-carbon-view-off' : 'i-carbon-view'"
            @click="showConfirmPassword = !showConfirmPassword"
          />
        </view>
      </view>

      <button
        class="h-44px w-full center rounded-10px border-none bg-[#1f5e5b] text-15px text-[#f7fbf9] font-500"
        :class="!canSubmit ? 'opacity-50' : ''"
        :disabled="!canSubmit"
        @click="handleSubmit"
      >
        {{ submitting ? '正在修改…' : '确认修改密码' }}
      </button>
    </view>
  </view>
</template>

<script setup lang="ts">
import type { MobileUserProfile, UpdateMobileProfilePayload } from '@/api/profile'
import { computed, onMounted, ref } from 'vue'
import { useAvatar } from '@/api/avatar'
import { useAuthStore } from '@/store/auth'
import { fetchMobileProfileApi, updateMobileProfileApi } from '@/api/profile'

definePage({
  style: {
    navigationBarTitleText: '个人资料',
  },
})

const MOBILE_REGEX = /^1[3-9]\d{9}$/
const EMAIL_REGEX = /^(?!.*\.\.)[\w.%+-]+@(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/i

const auth = useAuthStore()
const { preview, busy, error: avatarError, chooseAvatar } = useAvatar()
const loading = ref(false)
const loadError = ref('')
const profile = ref<MobileUserProfile | null>(null)

const mobileInput = ref('')
const emailInput = ref('')

const saving = ref(false)
const formError = ref('')
const saveSuccess = ref('')

const normalizedMobile = computed(() => mobileInput.value.trim())
const normalizedEmail = computed(() => emailInput.value.trim())

const hasChanges = computed(() => {
  if (!profile.value) {
    return false
  }
  return (
    normalizedMobile.value !== (profile.value.mobile ?? '')
    || normalizedEmail.value !== (profile.value.email ?? '')
  )
})

function formatDateTime(iso: string | null | undefined): string {
  if (!iso) {
    return '—'
  }
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) {
    return iso
  }
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
}

function syncForm(data: MobileUserProfile) {
  mobileInput.value = data.mobile ?? ''
  emailInput.value = data.email ?? ''
}

async function loadProfile() {
  loading.value = true
  loadError.value = ''
  saveSuccess.value = ''
  formError.value = ''
  try {
    const epoch = auth.loginEpoch
    const data = await fetchMobileProfileApi()
    if (epoch !== auth.loginEpoch || auth.user?.id !== data.id)
      return
    auth.user.avatarUrl = data.avatarUrl
    profile.value = data
    syncForm(data)
  }
  catch (err) {
    loadError.value = err instanceof Error && err.message ? err.message : '加载个人资料失败，请重试'
  }
  finally {
    loading.value = false
  }
}

function clearMobile() {
  mobileInput.value = ''
  formError.value = ''
  saveSuccess.value = ''
}

function clearEmail() {
  emailInput.value = ''
  formError.value = ''
  saveSuccess.value = ''
}

async function handleSave() {
  if (!profile.value || saving.value) {
    return
  }
  formError.value = ''
  saveSuccess.value = ''

  const payload: UpdateMobileProfilePayload = {}
  const origMobile = profile.value.mobile ?? ''
  const origEmail = profile.value.email ?? ''

  if (normalizedMobile.value !== origMobile) {
    if (normalizedMobile.value === '') {
      payload.mobile = null
    }
    else if (!MOBILE_REGEX.test(normalizedMobile.value)) {
      formError.value = '手机号格式不正确，请输入 11 位有效手机号'
      return
    }
    else {
      payload.mobile = normalizedMobile.value
    }
  }

  if (normalizedEmail.value !== origEmail) {
    if (normalizedEmail.value === '') {
      payload.email = null
    }
    else if (normalizedEmail.value.length > 254 || !EMAIL_REGEX.test(normalizedEmail.value)) {
      formError.value = '邮箱格式不正确'
      return
    }
    else {
      payload.email = normalizedEmail.value
    }
  }

  if (!('mobile' in payload) && !('email' in payload)) {
    return
  }

  saving.value = true
  try {
    await updateMobileProfileApi(payload)
  }
  catch (err) {
    formError.value = err instanceof Error && err.message ? err.message : '保存失败，请稍后重试'
    saving.value = false
    return
  }

  try {
    // 保存成功后独立重新读取，避免回读失败误报为保存失败
    const latest = await fetchMobileProfileApi()
    profile.value = latest
    syncForm(latest)
    saveSuccess.value = '联系方式已保存，当前登录会话保持有效'
    uni.showToast({ title: '保存成功', icon: 'success' })
  }
  catch {
    saveSuccess.value = '联系方式已保存，但重新读取最新资料失败，请稍后刷新确认'
  }
  finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadProfile()
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4">
    <!-- 加载态 -->
    <view v-if="loading" class="ll-card p-8 text-center text-14px text-[#5a6663]">
      正在加载个人资料…
    </view>

    <!-- 失败态 -->
    <view v-else-if="loadError" class="ll-card p-5">
      <view class="mb-2 text-15px text-[#b43e32] font-600">
        加载失败
      </view>
      <view class="mb-4 text-13px text-[#5a6663] leading-relaxed">
        {{ loadError }}
      </view>
      <button
        class="h-40px w-full center border border-[#cfd8d4] rounded-10px bg-white text-14px text-[#17211f] font-500"
        @click="loadProfile"
      >
        重新加载
      </button>
    </view>

    <!-- 资料与联系方式表单 -->
    <template v-else-if="profile">
      <view class="ll-card mb-4 p-4">
        <view class="flex items-center gap-3">
          <image v-if="preview" :src="preview" mode="aspectFill" class="h-12 w-12 rounded-full" @error="preview = ''" />
          <view v-else class="h-12 w-12 center rounded-full bg-[#1f5e5b] text-white">
            {{ profile.realName.slice(0, 1) }}
          </view>
          <view class="flex-1 text-12px text-[#5a6663]">
            JPG、PNG 或 WebP，最大 2 MB
          </view>
          <button v-if="auth.isAuthenticated && !auth.isDevPreviewSession" size="mini" :disabled="busy" @click="chooseAvatar">
            {{ busy ? '上传中…' : '更换头像' }}
          </button>
        </view>
        <view v-if="avatarError" class="mt-2 text-13px text-red-600">
          {{ avatarError }}
        </view>
      </view>
      <!-- 只读身份与学生专属资料 -->
      <view class="ll-card mb-4 p-4">
        <view class="mb-3 flex items-center justify-between">
          <view class="text-15px text-[#17211f] font-600">
            基本与学生资料
          </view>
          <view class="ll-badge">
            学生
          </view>
        </view>

        <view class="text-14px divide-y divide-[#eef2f0]">
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">真实姓名</text>
            <text class="text-[#17211f] font-500">{{ profile.realName }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">学号 / 登录名</text>
            <text class="text-[#17211f] font-mono">{{ profile.username }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">学院</text>
            <text class="text-[#17211f]">{{ profile.college || '—' }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">专业</text>
            <text class="text-[#17211f]">{{ profile.studentProfile?.major || '—' }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">年级</text>
            <text class="text-[#17211f]">{{ profile.studentProfile?.grade || '—' }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5">
            <text class="text-[#5a6663]">行政班级</text>
            <text class="text-[#17211f]">{{ profile.studentProfile?.className || '—' }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5 text-13px">
            <text class="text-[#5a6663]">最近登录</text>
            <text class="text-[#17211f] font-mono">{{ formatDateTime(profile.lastLoginAt) }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5 text-13px">
            <text class="text-[#5a6663]">最近改密</text>
            <text class="text-[#17211f] font-mono">{{ formatDateTime(profile.passwordChangedAt) }}</text>
          </view>
          <view class="flex items-center justify-between py-2.5 text-13px">
            <text class="text-[#5a6663]">创建时间</text>
            <text class="text-[#17211f] font-mono">{{ formatDateTime(profile.createTime) }}</text>
          </view>
        </view>

        <view class="mt-3 text-12px text-[#8a9794] leading-relaxed">
          姓名、学号、身份、学院与专业班级由平台管理员统一维护，不可在此修改。
        </view>
      </view>

      <!-- 可编辑联系方式 -->
      <view class="ll-card p-4">
        <view class="mb-1 text-15px text-[#17211f] font-600">
          联系方式维护
        </view>
        <view class="mb-4 text-12px text-[#5a6663]">
          仅限本人修改手机号和邮箱，留空或点“清空”可清除已填内容。
        </view>

        <view
          v-if="saveSuccess"
          class="mb-3 border border-[#c6deda] rounded-10px bg-[#e4eeeb] px-3 py-2.5 text-12px text-[#164442]"
        >
          {{ saveSuccess }}
        </view>
        <view
          v-if="formError"
          class="mb-3 border border-[#eccdc9] rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]"
        >
          {{ formError }}
        </view>

        <view class="mb-4">
          <view class="mb-2 flex items-center justify-between">
            <text class="text-13px text-[#17211f] font-500">手机号（选填）</text>
            <text
              v-if="mobileInput || profile.mobile"
              class="text-12px text-[#1f5e5b]"
              @click="clearMobile"
            >
              清空
            </text>
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <input
              v-model="mobileInput"
              type="text"
              placeholder="未设置（11 位手机号）"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
              :disabled="saving"
              @input="saveSuccess = ''"
            >
          </view>
        </view>

        <view class="mb-4">
          <view class="mb-2 flex items-center justify-between">
            <text class="text-13px text-[#17211f] font-500">邮箱（选填）</text>
            <text
              v-if="emailInput || profile.email"
              class="text-12px text-[#1f5e5b]"
              @click="clearEmail"
            >
              清空
            </text>
          </view>
          <view class="flex items-center border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3.5 py-2.5">
            <input
              v-model="emailInput"
              type="text"
              placeholder="未设置（如 name@example.edu.cn）"
              placeholder-class="text-[#8a9794]"
              class="flex-1 bg-transparent text-15px text-[#17211f]"
              :disabled="saving"
              @input="saveSuccess = ''"
            >
          </view>
        </view>

        <button
          class="h-44px w-full center rounded-10px border-none bg-[#1f5e5b] text-15px text-[#f7fbf9] font-500"
          :class="saving || !hasChanges ? 'opacity-50' : ''"
          :disabled="saving || !hasChanges"
          @click="handleSave"
        >
          {{ saving ? '正在保存…' : '保存联系方式' }}
        </button>
      </view>
    </template>
  </view>
</template>

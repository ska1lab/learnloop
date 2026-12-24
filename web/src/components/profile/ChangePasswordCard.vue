<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { AlertCircle, Eye, EyeOff, KeyRound, Loader2 } from 'lucide-vue-next'
import { changeWebPasswordApi } from '@/api/profile'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import {
  measurePassword,
  PASSWORD_MAX_UTF8_BYTES,
  PASSWORD_MIN_CODE_POINTS,
  validateNewPasswordInput,
} from '@/utils/passwordPolicy'

const router = useRouter()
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
    !submitting.value &&
    Boolean(oldPassword.value) &&
    Boolean(newPassword.value) &&
    Boolean(confirmPassword.value),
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
  if (submitting.value) return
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
    await changeWebPasswordApi({
      oldPassword: oldPassword.value,
      newPassword: newPassword.value,
    })
  } catch (err) {
    errorMessage.value =
      err instanceof Error && err.message ? err.message : '修改密码失败，请稍后重试'
    submitting.value = false
    return
  }

  clearInputs()
  try {
    const cleared = await authStore.clearSessionAfterPasswordChange(sessionSnapshot)
    if (cleared) {
      await router.replace({
        name: ROUTE_NAMES.login,
        query: { reason: 'password-changed' },
      })
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Card data-testid="change-password-card">
    <CardHeader>
      <div class="flex items-center gap-2">
        <KeyRound class="size-4 text-primary" aria-hidden="true" />
        <CardTitle class="text-base">修改登录密码</CardTitle>
      </div>
      <CardDescription>
        验证原密码后设置新密码；修改成功后全部在线设备将立即失效，需使用新密码重新登录。
      </CardDescription>
    </CardHeader>

    <CardContent>
      <form
        class="flex flex-col gap-4"
        novalidate
        data-testid="change-password-form"
        @submit.prevent="handleSubmit"
      >
        <Alert v-if="errorMessage" variant="destructive" data-testid="change-password-error">
          <AlertCircle />
          <AlertTitle>无法修改密码</AlertTitle>
          <AlertDescription>{{ errorMessage }}</AlertDescription>
        </Alert>

        <div class="flex flex-col gap-1.5">
          <Label for="profile-old-password">当前密码</Label>
          <div class="relative">
            <Input
              id="profile-old-password"
              v-model="oldPassword"
              data-testid="old-password-input"
              :type="showOldPassword ? 'text' : 'password'"
              autocomplete="current-password"
              placeholder="请输入当前登录密码"
              class="pr-10"
              :disabled="submitting"
            />
            <button
              type="button"
              class="absolute inset-y-0 right-0 flex w-9 items-center justify-center rounded-r-md text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
              :disabled="submitting"
              :aria-label="showOldPassword ? '隐藏当前密码' : '显示当前密码'"
              @click="showOldPassword = !showOldPassword"
            >
              <EyeOff v-if="showOldPassword" class="size-4" />
              <Eye v-else class="size-4" />
            </button>
          </div>
        </div>

        <div class="flex flex-col gap-1.5">
          <Label for="profile-new-password">新密码</Label>
          <div class="relative">
            <Input
              id="profile-new-password"
              v-model="newPassword"
              data-testid="new-password-input"
              :type="showNewPassword ? 'text' : 'password'"
              autocomplete="new-password"
              placeholder="至少 15 个字符，最多 72 UTF-8 字节"
              class="pr-10"
              :disabled="submitting"
            />
            <button
              type="button"
              class="absolute inset-y-0 right-0 flex w-9 items-center justify-center rounded-r-md text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
              :disabled="submitting"
              :aria-label="showNewPassword ? '隐藏新密码' : '显示新密码'"
              @click="showNewPassword = !showNewPassword"
            >
              <EyeOff v-if="showNewPassword" class="size-4" />
              <Eye v-else class="size-4" />
            </button>
          </div>
          <p class="text-[11px] text-muted-foreground" data-testid="new-password-metrics">
            当前 {{ newPasswordMetrics.codePoints }} / {{ PASSWORD_MIN_CODE_POINTS }}+ 字符 ·
            {{ newPasswordMetrics.utf8Bytes }} / {{ PASSWORD_MAX_UTF8_BYTES }} UTF-8
            字节（允许中文与空格）
          </p>
        </div>

        <div class="flex flex-col gap-1.5">
          <Label for="profile-confirm-password">确认新密码</Label>
          <div class="relative">
            <Input
              id="profile-confirm-password"
              v-model="confirmPassword"
              data-testid="confirm-password-input"
              :type="showConfirmPassword ? 'text' : 'password'"
              autocomplete="new-password"
              placeholder="请再次输入新密码"
              class="pr-10"
              :disabled="submitting"
            />
            <button
              type="button"
              class="absolute inset-y-0 right-0 flex w-9 items-center justify-center rounded-r-md text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
              :disabled="submitting"
              :aria-label="showConfirmPassword ? '隐藏确认密码' : '显示确认密码'"
              @click="showConfirmPassword = !showConfirmPassword"
            >
              <EyeOff v-if="showConfirmPassword" class="size-4" />
              <Eye v-else class="size-4" />
            </button>
          </div>
        </div>

        <div class="flex justify-end pt-1">
          <Button
            type="submit"
            size="sm"
            data-testid="change-password-submit-btn"
            :disabled="!canSubmit"
          >
            <Loader2 v-if="submitting" class="animate-spin" />
            <span>{{ submitting ? '正在修改...' : '确认修改密码' }}</span>
          </Button>
        </div>
      </form>
    </CardContent>
  </Card>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { AlertCircle, CheckCircle2, Loader2, RefreshCw, Save, Trash2 } from 'lucide-vue-next'
import { fetchWebProfileApi, updateWebProfileApi } from '@/api/profile'
import ChangePasswordCard from '@/components/profile/ChangePasswordCard.vue'
import MyDevicesCard from '@/components/profile/MyDevicesCard.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import UserAvatar from '@/components/profile/UserAvatar.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import {
  formatRoleLabel,
  formatUserTypeLabel,
  type UpdateProfilePayload,
  type UserProfile,
} from '@/types/user'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/date'
import { EMAIL_REGEX, MOBILE_REGEX } from '@/utils/validation'

type ViewState = 'idle' | 'loading' | 'ready' | 'error'

const auth = useAuthStore()

async function readProfile() {
  const epoch = auth.loginEpoch
  const previous = auth.user?.avatarUrl
  const data = await fetchWebProfileApi()
  if (epoch !== auth.loginEpoch) throw new Error('登录状态已变更，请刷新资料')
  // 管理员可代改头像。回读时同步顶部展示，但不覆盖请求期间刚上传的新版本。
  if (auth.user?.id === data.id && auth.user.avatarUrl === previous)
    auth.user.avatarUrl = data.avatarUrl
  return data
}

const viewState = ref<ViewState>('idle')
const loadError = ref('')
const profile = ref<UserProfile | null>(null)

const mobileInput = ref('')
const emailInput = ref('')

const saving = ref(false)
const formError = ref('')
const saveSuccess = ref('')

const avatarInitial = computed(() => {
  const source = (profile.value?.realName || profile.value?.username || 'U').trim()
  return source.slice(0, 1).toUpperCase()
})

const identitySummary = computed(() => {
  if (!profile.value) return '—'
  if (profile.value.userType === 'admin') return '独立管理员'
  if (profile.value.userType === 'teacher' && profile.value.roles.includes('admin')) {
    return '教师 · 兼任管理员'
  }
  return formatUserTypeLabel(profile.value.userType)
})

const normalizedMobileValue = computed(() => mobileInput.value.trim())
const normalizedEmailValue = computed(() => emailInput.value.trim())

const hasChanges = computed(() => {
  if (!profile.value) return false
  const origMobile = profile.value.mobile ?? ''
  const origEmail = profile.value.email ?? ''
  return normalizedMobileValue.value !== origMobile || normalizedEmailValue.value !== origEmail
})

function syncFormFromProfile(data: UserProfile) {
  mobileInput.value = data.mobile ?? ''
  emailInput.value = data.email ?? ''
}

async function loadProfile() {
  viewState.value = 'loading'
  loadError.value = ''
  saveSuccess.value = ''
  formError.value = ''

  try {
    const data = await readProfile()
    profile.value = data
    syncFormFromProfile(data)
    viewState.value = 'ready'
  } catch (err) {
    loadError.value =
      err instanceof Error && err.message ? err.message : '加载个人资料失败，请稍后重试'
    viewState.value = 'error'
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

function resetForm() {
  if (!profile.value) return
  syncFormFromProfile(profile.value)
  formError.value = ''
  saveSuccess.value = ''
}

async function handleSave() {
  if (!profile.value || saving.value) return
  formError.value = ''
  saveSuccess.value = ''

  const payload: UpdateProfilePayload = {}
  const origMobile = profile.value.mobile ?? ''
  const origEmail = profile.value.email ?? ''

  if (normalizedMobileValue.value !== origMobile) {
    if (normalizedMobileValue.value === '') {
      payload.mobile = null
    } else if (!MOBILE_REGEX.test(normalizedMobileValue.value)) {
      formError.value = '手机号格式不正确，请输入 11 位有效手机号'
      return
    } else {
      payload.mobile = normalizedMobileValue.value
    }
  }

  if (normalizedEmailValue.value !== origEmail) {
    if (normalizedEmailValue.value === '') {
      payload.email = null
    } else if (
      normalizedEmailValue.value.length > 254 ||
      !EMAIL_REGEX.test(normalizedEmailValue.value)
    ) {
      formError.value = '邮箱格式不正确'
      return
    } else {
      payload.email = normalizedEmailValue.value
    }
  }

  if (!('mobile' in payload) && !('email' in payload)) {
    return
  }

  saving.value = true
  try {
    await updateWebProfileApi(payload)
  } catch (err) {
    formError.value =
      err instanceof Error && err.message ? err.message : '保存个人资料失败，请稍后重试'
    saving.value = false
    return
  }

  try {
    // 保存成功后独立重新读取，避免回读失败误报为保存失败
    const latest = await readProfile()
    profile.value = latest
    syncFormFromProfile(latest)
    saveSuccess.value = '联系方式已保存，当前登录会话保持有效。'
  } catch {
    saveSuccess.value = '联系方式已保存，但重新读取最新资料失败，请点击“刷新资料”确认。'
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadProfile()
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Header -->
    <section
      class="flex flex-col justify-between gap-4 border-b border-border pb-5 sm:flex-row sm:items-end"
    >
      <div class="flex flex-col gap-1.5">
        <h1 class="text-2xl font-semibold tracking-tight text-foreground">个人中心</h1>
        <p class="max-w-2xl text-sm leading-relaxed text-muted-foreground">
          查看本人的平台身份与专属资料，并维护手机号和邮箱等可选联系方式。
        </p>
      </div>
      <Button
        variant="outline"
        size="sm"
        :disabled="viewState === 'loading' || saving"
        @click="loadProfile"
      >
        <RefreshCw :class="viewState === 'loading' ? 'animate-spin' : ''" />
        <span>刷新资料</span>
      </Button>
    </section>

    <!-- Loading -->
    <Card v-if="viewState === 'loading'" data-testid="profile-loading-state">
      <CardContent
        class="flex flex-col items-center justify-center gap-2 py-14 text-sm text-muted-foreground"
      >
        <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
        <span>正在加载个人资料...</span>
      </CardContent>
    </Card>

    <!-- Error -->
    <Alert
      v-else-if="viewState === 'error'"
      variant="destructive"
      data-testid="profile-error-state"
    >
      <AlertCircle />
      <AlertTitle>加载失败</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
        <span>{{ loadError }}</span>
        <Button variant="outline" size="sm" @click="loadProfile">重试</Button>
      </AlertDescription>
    </Alert>

    <!-- Ready -->
    <div v-else-if="viewState === 'ready' && profile" class="grid gap-6 lg:grid-cols-3">
      <div class="flex flex-col gap-6 lg:col-span-2">
        <!-- Read-only Identity & Exclusive Profile Card -->
        <Card data-testid="profile-readonly-card">
          <CardHeader>
            <div class="flex items-center gap-3.5">
              <UserAvatar
                size="size-12"
                :url="auth.user?.avatarUrl"
                :initial="avatarInitial"
                :editable="auth.user?.id === profile.id && !auth.isDevPreviewSession"
              />
              <div class="min-w-0 flex-1">
                <div class="flex flex-wrap items-center gap-2">
                  <CardTitle class="truncate text-lg">{{ profile.realName }}</CardTitle>
                  <Badge variant="accent">{{ identitySummary }}</Badge>
                </div>
                <CardDescription class="mt-0.5 font-mono text-xs">
                  登录名：{{ profile.username }}
                </CardDescription>
              </div>
            </div>
          </CardHeader>

          <CardContent class="flex flex-col gap-5">
            <Separator />

            <dl class="grid grid-cols-1 gap-4 text-sm sm:grid-cols-2">
              <div>
                <dt class="text-xs text-muted-foreground">真实姓名</dt>
                <dd class="mt-1 font-medium text-foreground">{{ profile.realName }}</dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">业务身份</dt>
                <dd class="mt-1 font-medium text-foreground">
                  {{ formatUserTypeLabel(profile.userType) }}
                </dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">学院</dt>
                <dd class="mt-1 text-foreground">{{ profile.college || '—' }}</dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">系统角色</dt>
                <dd class="mt-1 flex flex-wrap gap-1.5">
                  <Badge
                    v-for="role in profile.roles"
                    :key="role"
                    :variant="role === 'admin' ? 'accent' : 'outline'"
                    class="px-1.5 py-0 text-[11px]"
                  >
                    {{ formatRoleLabel(role) }}
                  </Badge>
                </dd>
              </div>
            </dl>

            <template v-if="profile.userType === 'teacher'">
              <Separator />
              <div class="flex flex-col gap-2" data-testid="profile-teacher-section">
                <h2 class="text-xs font-semibold text-muted-foreground">教师专属资料</h2>
                <p class="text-sm text-foreground">
                  职称：{{ profile.teacherProfile?.professionalTitle || '—' }}
                </p>
              </div>
            </template>

            <Separator />

            <dl class="grid grid-cols-1 gap-3 text-xs sm:grid-cols-3">
              <div>
                <dt class="text-muted-foreground">创建时间</dt>
                <dd class="mt-1 font-mono text-foreground">
                  {{ formatDateTime(profile.createTime) }}
                </dd>
              </div>
              <div>
                <dt class="text-muted-foreground">最近登录</dt>
                <dd class="mt-1 font-mono text-foreground">
                  {{ formatDateTime(profile.lastLoginAt) }}
                </dd>
              </div>
              <div>
                <dt class="text-muted-foreground">最近改密</dt>
                <dd class="mt-1 font-mono text-foreground">
                  {{ formatDateTime(profile.passwordChangedAt) }}
                </dd>
              </div>
            </dl>
          </CardContent>

          <CardFooter class="border-t border-border pt-4 text-xs text-muted-foreground">
            姓名、业务身份、系统角色、学院及教学专属资料由平台管理员统一维护，不可在此修改。
          </CardFooter>
        </Card>

        <MyDevicesCard />
      </div>

      <!-- Editable Contact Form & Password Change -->
      <div class="flex flex-col gap-6">
        <Card>
          <CardHeader>
            <CardTitle class="text-base">联系方式维护</CardTitle>
            <CardDescription>仅支持本人修改手机号和邮箱，可随时清空。</CardDescription>
          </CardHeader>

          <CardContent>
            <form class="flex flex-col gap-4" novalidate @submit.prevent="handleSave">
              <Alert v-if="saveSuccess" data-testid="profile-save-success">
                <CheckCircle2 />
                <AlertTitle>保存成功</AlertTitle>
                <AlertDescription>{{ saveSuccess }}</AlertDescription>
              </Alert>

              <Alert v-if="formError" variant="destructive" data-testid="profile-form-error">
                <AlertCircle />
                <AlertTitle>保存失败</AlertTitle>
                <AlertDescription>{{ formError }}</AlertDescription>
              </Alert>

              <div class="flex flex-col gap-1.5">
                <div class="flex items-center justify-between gap-2">
                  <Label for="profile-mobile">手机号（选填）</Label>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    class="h-6 px-2 text-xs text-muted-foreground"
                    data-testid="clear-mobile-btn"
                    :disabled="saving || (!mobileInput && !profile.mobile)"
                    @click="clearMobile"
                  >
                    <Trash2 class="size-3" />
                    <span>清空</span>
                  </Button>
                </div>
                <Input
                  id="profile-mobile"
                  v-model="mobileInput"
                  data-testid="profile-mobile-input"
                  type="tel"
                  placeholder="未设置（11 位手机号）"
                  :disabled="saving"
                  @input="saveSuccess = ''"
                />
              </div>

              <div class="flex flex-col gap-1.5">
                <div class="flex items-center justify-between gap-2">
                  <Label for="profile-email">邮箱（选填）</Label>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    class="h-6 px-2 text-xs text-muted-foreground"
                    data-testid="clear-email-btn"
                    :disabled="saving || (!emailInput && !profile.email)"
                    @click="clearEmail"
                  >
                    <Trash2 class="size-3" />
                    <span>清空</span>
                  </Button>
                </div>
                <Input
                  id="profile-email"
                  v-model="emailInput"
                  data-testid="profile-email-input"
                  type="email"
                  placeholder="未设置（如 name@example.edu.cn）"
                  :disabled="saving"
                  @input="saveSuccess = ''"
                />
              </div>

              <div class="flex flex-wrap items-center justify-end gap-2 pt-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="saving || !hasChanges"
                  @click="resetForm"
                >
                  撤销更改
                </Button>
                <Button
                  type="submit"
                  size="sm"
                  data-testid="profile-save-btn"
                  :disabled="saving || !hasChanges"
                >
                  <Save />
                  <span>{{ saving ? '正在保存...' : '保存联系方式' }}</span>
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        <ChangePasswordCard />
      </div>
    </div>
  </div>
</template>

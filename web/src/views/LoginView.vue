<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { AlertCircle, Eye, EyeOff, Info, Loader2, Moon, Sun } from 'lucide-vue-next'
import BrandLogo from '@/components/BrandLogo.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useAuthStore, type UserRole } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { validateNewPasswordInput } from '@/utils/passwordPolicy'
import { sanitizeRedirectPath } from '@/utils/session'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const isDevAuthEnabled = computed(() => import.meta.env.DEV && authStore.isDevAuthEnabled)
const username = ref(import.meta.env.DEV && authStore.isDevAuthEnabled ? 'teacher_demo' : '')
const password = ref(import.meta.env.DEV && authStore.isDevAuthEnabled ? 'learnloop2025' : '')
const role = ref<UserRole>('teacher')
const showPassword = ref(false)
const submitting = ref(false)
const errorMessage = ref('')
const usernameError = ref('')
const passwordError = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const passwordChangeError = ref('')
const noticeDismissed = ref(false)
const sessionNotice = computed(() => {
  if (noticeDismissed.value) return null
  if (route.query.reason === 'password-changed') {
    return {
      title: '密码已修改',
      description: '全部登录设备已下线，请使用新密码重新登录。',
      testId: 'password-changed-notice',
    }
  }
  if (route.query.reason === 'logout-all') {
    return {
      title: '已退出全部设备',
      description: '全部登录设备及旧凭据已失效，请重新登录。',
      testId: 'logout-all-notice',
    }
  }
  if (route.query.reason === 'session-revoked') {
    return {
      title: '当前设备已退出',
      description: '当前设备会话已撤销，请重新登录。',
      testId: 'session-revoked-notice',
    }
  }
  return null
})

function validateNewPasswordPolicy(): boolean {
  const err = validateNewPasswordInput(newPassword.value, confirmPassword.value)
  passwordChangeError.value = err ?? ''
  return err === null
}

async function handleRequiredPasswordSubmit() {
  if (!validateNewPasswordPolicy()) return
  submitting.value = true
  passwordChangeError.value = ''
  try {
    await authStore.completeRequiredPasswordChange(newPassword.value)
    newPassword.value = ''
    confirmPassword.value = ''
    password.value = ''
    errorMessage.value = ''
  } catch (err) {
    const message = err instanceof Error ? err.message : '修改密码失败，请重试'
    if (!authStore.requiresPasswordChange) {
      newPassword.value = ''
      confirmPassword.value = ''
      password.value = ''
      passwordChangeError.value = ''
      errorMessage.value = message
    } else {
      passwordChangeError.value = message
    }
  } finally {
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

const loopStages = [
  { step: '任务发布', note: '按课程目标与知识点组织学习任务' },
  { step: '学习执行', note: '课程级 RAG 问答与原文引用溯源' },
  { step: '评价反馈', note: '教师助手起草建议并经人工确认' },
  { step: '计划调整', note: '依据学情动态修正后续学习节奏' },
]

function selectRole(nextRole: UserRole) {
  if (!import.meta.env.DEV || !isDevAuthEnabled.value) return
  role.value = nextRole
  if (nextRole === 'teacher' && username.value === 'admin_demo') {
    username.value = 'teacher_demo'
  } else if (nextRole === 'admin' && username.value === 'teacher_demo') {
    username.value = 'admin_demo'
  }
}

function validate(): boolean {
  usernameError.value = ''
  passwordError.value = ''
  errorMessage.value = ''

  if (!username.value.trim()) {
    usernameError.value = '请输入账号或工号'
  }
  if (!password.value) {
    passwordError.value = '请输入登录密码'
  }

  return !usernameError.value && !passwordError.value
}

async function handleSubmit() {
  noticeDismissed.value = true
  if (!validate()) return
  submitting.value = true
  errorMessage.value = ''

  try {
    await authStore.login({
      username: username.value,
      password: password.value,
      ...(isDevAuthEnabled.value ? { role: role.value } : {}),
    })
    router.replace(sanitizeRedirectPath(route.query.redirect))
  } catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '登录失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="grid min-h-screen w-full bg-background lg:grid-cols-[1.12fr_0.88fr]">
    <!-- Left Brand & Pedagogical Loop Panel -->
    <section
      class="relative hidden flex-col justify-between overflow-hidden bg-[#173a38] p-10 text-[#eef5f3] lg:flex xl:p-14"
      aria-label="LearnLoop 平台简介"
    >
      <!-- Subtle architectural grid lines -->
      <div
        class="pointer-events-none absolute inset-0 opacity-[0.07]"
        style="
          background-image:
            linear-gradient(to right, #ffffff 1px, transparent 1px),
            linear-gradient(to bottom, #ffffff 1px, transparent 1px);
          background-size: 56px 56px;
        "
        aria-hidden="true"
      />

      <div class="relative z-10 flex items-center justify-between">
        <BrandLogo inverted />
        <span
          class="rounded-full border border-white/15 bg-white/8 px-3 py-1 text-xs text-white/80"
        >
          教师与管理员端
        </span>
      </div>

      <div class="relative z-10 my-auto flex max-w-lg flex-col gap-8 py-12">
        <div class="flex flex-col gap-4">
          <h1 class="text-3xl leading-[1.2] font-semibold tracking-tight text-white xl:text-[34px]">
            以课程知识库与可追溯智能体<br />支撑完整教学闭环
          </h1>
          <p class="text-[15px] leading-relaxed text-white/75">
            面向高校授课教师与平台管理员，围绕课程成员边界组织资料检索、任务起草、人工确认与学情追踪。
          </p>
        </div>

        <!-- Crisp loop diagram -->
        <div class="grid gap-3 border-t border-white/15 pt-7 sm:grid-cols-2">
          <div
            v-for="stage in loopStages"
            :key="stage.step"
            class="flex flex-col gap-1 rounded-lg border border-white/12 bg-white/[0.04] p-4"
          >
            <div class="text-sm font-medium text-white">{{ stage.step }}</div>
            <div class="text-xs leading-relaxed text-white/68">{{ stage.note }}</div>
          </div>
        </div>
      </div>

      <div
        class="relative z-10 flex items-center justify-between border-t border-white/12 pt-5 text-xs text-white/60"
      >
        <span>RAG 课程级隔离 · 师生 Agent 人工确认</span>
        <span class="font-mono">POST /api/web/auth/login</span>
      </div>
    </section>

    <!-- Right Sign-in Form Panel -->
    <main class="relative flex flex-col justify-between p-6 sm:p-10 lg:p-12">
      <div class="flex items-center justify-between">
        <BrandLogo class="lg:hidden" />
        <div class="hidden lg:block" />
        <Button
          variant="ghost"
          size="icon-sm"
          :aria-label="themeStore.mode === 'dark' ? '切换为浅色主题' : '切换为深色主题'"
          @click="themeStore.toggleTheme()"
        >
          <Sun v-if="themeStore.mode === 'dark'" />
          <Moon v-else />
        </Button>
      </div>

      <div class="mx-auto flex w-full max-w-[380px] flex-col gap-6 py-10">
        <div class="flex flex-col gap-1.5">
          <h2 class="text-2xl font-semibold tracking-tight text-foreground">登录工作台</h2>
          <p class="text-sm text-muted-foreground">使用教师或管理员账号进入课程智能教学辅助平台</p>
        </div>

        <Alert v-if="isDevAuthEnabled" variant="accent">
          <Info />
          <AlertTitle>本地开发预览模式</AlertTitle>
          <AlertDescription>
            当前启用了本地占位鉴权（<code class="font-mono text-xs">VITE_ENABLE_DEV_AUTH=true</code
            >），仅用于开发环境预览后台布局。
          </AlertDescription>
        </Alert>

        <Alert v-if="sessionNotice" variant="accent" :data-testid="sessionNotice.testId">
          <Info />
          <AlertTitle>{{ sessionNotice.title }}</AlertTitle>
          <AlertDescription>{{ sessionNotice.description }}</AlertDescription>
        </Alert>

        <Alert v-if="errorMessage" variant="destructive">
          <AlertCircle />
          <AlertTitle>无法登录</AlertTitle>
          <AlertDescription>{{ errorMessage }}</AlertDescription>
        </Alert>

        <form
          v-if="authStore.requiresPasswordChange"
          class="flex flex-col gap-4"
          novalidate
          @submit.prevent="handleRequiredPasswordSubmit"
        >
          <Alert variant="accent">
            <Info />
            <AlertTitle>请先设置新密码</AlertTitle>
            <AlertDescription>
              首次登录或密码已重置，须完成改密后重新登录。至少 15 个字符，UTF-8 编码不超过 72
              字节（允许中文与空格）。
            </AlertDescription>
          </Alert>

          <Alert v-if="passwordChangeError" variant="destructive">
            <AlertCircle />
            <AlertTitle>无法修改密码</AlertTitle>
            <AlertDescription>{{ passwordChangeError }}</AlertDescription>
          </Alert>

          <div class="flex flex-col gap-2">
            <Label for="new-password">新密码</Label>
            <Input
              id="new-password"
              v-model="newPassword"
              type="password"
              autocomplete="new-password"
              placeholder="至少 15 个字符，最多 72 UTF-8 字节"
              :disabled="submitting"
            />
          </div>

          <div class="flex flex-col gap-2">
            <Label for="confirm-new-password">确认新密码</Label>
            <Input
              id="confirm-new-password"
              v-model="confirmPassword"
              type="password"
              autocomplete="new-password"
              placeholder="请再次输入新密码"
              :disabled="submitting"
            />
          </div>

          <Button type="submit" size="lg" class="mt-1 w-full" :disabled="submitting">
            <Loader2 v-if="submitting" class="animate-spin" />
            <span>{{ submitting ? '正在保存...' : '确认修改密码' }}</span>
          </Button>
          <Button
            type="button"
            variant="outline"
            class="w-full"
            :disabled="submitting"
            @click="handleCancelPasswordChange"
          >
            取消并返回登录
          </Button>
        </form>

        <form v-else class="flex flex-col gap-4" novalidate @submit.prevent="handleSubmit">
          <!-- Dev Role Switcher -->
          <div v-if="isDevAuthEnabled" class="flex flex-col gap-2">
            <div class="flex items-center justify-between">
              <Label>预览角色</Label>
              <Badge variant="outline" class="text-[11px]">仅开发态生效</Badge>
            </div>
            <div class="grid grid-cols-2 gap-2 rounded-lg border border-border bg-muted/60 p-1">
              <button
                type="button"
                :class="[
                  'rounded-md py-1.5 text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
                  role === 'teacher'
                    ? 'bg-background text-foreground shadow-xs'
                    : 'text-muted-foreground hover:text-foreground',
                ]"
                @click="selectRole('teacher')"
              >
                授课教师
              </button>
              <button
                type="button"
                :class="[
                  'rounded-md py-1.5 text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
                  role === 'admin'
                    ? 'bg-background text-foreground shadow-xs'
                    : 'text-muted-foreground hover:text-foreground',
                ]"
                @click="selectRole('admin')"
              >
                平台管理员
              </button>
            </div>
          </div>

          <div class="flex flex-col gap-2">
            <Label for="login-username">账号</Label>
            <Input
              id="login-username"
              v-model="username"
              type="text"
              autocomplete="username"
              placeholder="请输入工号或用户名"
              :disabled="submitting"
              :aria-invalid="Boolean(usernameError)"
            />
            <p v-if="usernameError" class="text-xs text-destructive">{{ usernameError }}</p>
          </div>

          <div class="flex flex-col gap-2">
            <Label for="login-password">密码</Label>
            <div class="relative">
              <Input
                id="login-password"
                v-model="password"
                :type="showPassword ? 'text' : 'password'"
                autocomplete="current-password"
                placeholder="请输入登录密码"
                class="pr-10"
                :disabled="submitting"
                :aria-invalid="Boolean(passwordError)"
              />
              <button
                type="button"
                class="absolute inset-y-0 right-0 flex w-9 items-center justify-center rounded-r-md text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
                :disabled="submitting"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                @click="showPassword = !showPassword"
              >
                <EyeOff v-if="showPassword" class="size-4" />
                <Eye v-else class="size-4" />
              </button>
            </div>
            <p v-if="passwordError" class="text-xs text-destructive">{{ passwordError }}</p>
          </div>

          <Button type="submit" size="lg" class="mt-1 w-full" :disabled="submitting">
            <Loader2 v-if="submitting" class="animate-spin" />
            <span>{{ submitting ? '正在进入工作台...' : '进入工作台' }}</span>
          </Button>
        </form>
      </div>

      <footer
        class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground"
      >
        <span>LearnLoop Web 工程化底座</span>
        <span class="font-mono">Vue 3 / Vite / shadcn-vue</span>
      </footer>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { AlertCircle, Check, Copy, Loader2, ShieldAlert, UserPlus } from 'lucide-vue-next'
import { createSystemUserApi } from '@/api/users'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  formatUserTypeLabel,
  type CreateUserPayload,
  type CreateUserResult,
  type UserType,
} from '@/types/user'
import { isApiError } from '@/utils/request'
import { EMAIL_REGEX, MOBILE_REGEX, USERNAME_REGEX } from '@/utils/validation'

const USERNAME_EXISTS_CODE = 101001

const props = defineProps<{
  open: boolean
  canCreateAdmin: boolean
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  created: []
}>()

const userTypeOptions = computed<Array<{ value: UserType; label: string }>>(() => {
  const base: Array<{ value: UserType; label: string }> = [
    { value: 'student', label: '学生' },
    { value: 'teacher', label: '教师' },
  ]
  if (props.canCreateAdmin) {
    base.push({ value: 'admin', label: '独立管理员' })
  }
  return base
})

const form = reactive({
  userType: 'student' as UserType,
  username: '',
  realName: '',
  college: '',
  mobile: '',
  email: '',
  remark: '',
  major: '',
  grade: '',
  className: '',
  professionalTitle: '',
})

const submitting = ref(false)
const formError = ref('')
const isForbiddenError = ref(false)
const createdResult = ref<CreateUserResult | null>(null)
const createdSnapshot = ref<{ realName: string; userType: UserType } | null>(null)
const copied = ref(false)
const copyError = ref('')
let copyResetTimer: ReturnType<typeof setTimeout> | null = null
let submitSeq = 0
let unmounted = false

function clearCopyTimer() {
  if (copyResetTimer !== null) {
    clearTimeout(copyResetTimer)
    copyResetTimer = null
  }
}

function clearAllState() {
  clearCopyTimer()
  form.userType = 'student'
  form.username = ''
  form.realName = ''
  form.college = ''
  form.mobile = ''
  form.email = ''
  form.remark = ''
  form.major = ''
  form.grade = ''
  form.className = ''
  form.professionalTitle = ''
  submitting.value = false
  formError.value = ''
  isForbiddenError.value = false
  createdResult.value = null
  createdSnapshot.value = null
  copied.value = false
  copyError.value = ''
}

function handleUserTypeChange(next: UserType) {
  if (next === 'admin' && !props.canCreateAdmin) return
  if (form.userType === next) return
  form.userType = next
  formError.value = ''
  isForbiddenError.value = false
  // 切换身份时立即清空不匹配的专属字段，避免提交错配资料
  if (next !== 'student') {
    form.major = ''
    form.grade = ''
    form.className = ''
  }
  if (next !== 'teacher') {
    form.professionalTitle = ''
  }
}

function validateAndBuildPayload(): CreateUserPayload | null {
  const username = form.username.trim()
  const realName = form.realName.trim()
  const college = form.college.trim()
  const mobile = form.mobile.trim()
  const email = form.email.trim()
  const remark = form.remark.trim()

  if (!username) {
    formError.value = '请输入登录名'
    return null
  }
  if (username.length < 3 || username.length > 64) {
    formError.value = '登录名长度须在 3 到 64 个字符之间'
    return null
  }
  if (!USERNAME_REGEX.test(username) || /^\.+$/.test(username)) {
    formError.value = '登录名仅支持字母、数字、点、下划线和短横线，且不能全为点'
    return null
  }
  if (!realName) {
    formError.value = '请输入真实姓名'
    return null
  }
  if (realName.length > 64) {
    formError.value = '真实姓名长度不能超过 64 个字符'
    return null
  }
  if (college.length > 128) {
    formError.value = '学院长度不能超过 128 个字符'
    return null
  }
  if (mobile && (mobile.length > 11 || !MOBILE_REGEX.test(mobile))) {
    formError.value = '手机号格式不正确，请输入 11 位有效手机号'
    return null
  }
  if (email && (email.length > 254 || !EMAIL_REGEX.test(email))) {
    formError.value = '邮箱格式不正确'
    return null
  }
  if (remark.length > 500) {
    formError.value = '管理员备注长度不能超过 500 个字符'
    return null
  }

  const payload: CreateUserPayload = {
    username,
    realName,
    userType: form.userType,
    ...(college ? { college } : {}),
    ...(mobile ? { mobile } : {}),
    ...(email ? { email } : {}),
    ...(remark ? { remark } : {}),
  }

  if (form.userType === 'student') {
    const major = form.major.trim()
    const grade = form.grade.trim()
    const className = form.className.trim()
    if (major.length > 128 || grade.length > 32 || className.length > 128) {
      formError.value = '专业、年级或行政班级长度超出限制'
      return null
    }
    if (major || grade || className) {
      payload.studentProfile = {
        major: major || null,
        grade: grade || null,
        className: className || null,
      }
    }
  } else if (form.userType === 'teacher') {
    const professionalTitle = form.professionalTitle.trim()
    if (professionalTitle.length > 64) {
      formError.value = '职称长度不能超过 64 个字符'
      return null
    }
    if (professionalTitle) {
      payload.teacherProfile = {
        professionalTitle,
      }
    }
  }

  return payload
}

async function handleSubmit() {
  if (submitting.value) return
  formError.value = ''
  isForbiddenError.value = false

  if (form.userType === 'admin' && !props.canCreateAdmin) {
    isForbiddenError.value = true
    formError.value = '仅独立管理员可创建独立管理员账号，当前登录会话保持有效。'
    return
  }

  const payload = validateAndBuildPayload()
  if (!payload) return

  submitting.value = true
  const seq = ++submitSeq
  try {
    const result = await createSystemUserApi(payload)
    // 若面板已关闭或卸载，绝不回写一次性临时密码到内存
    if (unmounted || !props.open || seq !== submitSeq) return
    createdResult.value = result
    createdSnapshot.value = {
      realName: payload.realName,
      userType: payload.userType,
    }
    emit('created')
  } catch (err) {
    if (unmounted || !props.open || seq !== submitSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      isForbiddenError.value = true
      formError.value = err.message || '无权创建该类型账号，当前登录会话保持有效。'
    } else if (isApiError(err) && err.businessCode === USERNAME_EXISTS_CODE) {
      formError.value = err.message || '登录名已存在，请更换后重试'
    } else {
      formError.value =
        err instanceof Error && err.message ? err.message : '创建账号失败，请稍后重试'
    }
  } finally {
    if (seq === submitSeq) {
      submitting.value = false
    }
  }
}

async function copyTemporaryPassword() {
  const pwd = createdResult.value?.temporaryPassword
  if (!pwd) return
  copyError.value = ''
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(pwd)
    } else {
      throw new Error('clipboard unavailable')
    }
    copied.value = true
    clearCopyTimer()
    copyResetTimer = setTimeout(() => {
      copied.value = false
    }, 2000)
  } catch {
    copied.value = false
    copyError.value = '自动复制失败，请手动选中并复制临时密码。'
  }
}

function handleOpenChange(value: boolean) {
  // 提交请求进行中禁止关闭抽屉，防止丢失服务端一次性返回且不可再查的临时密码
  if (!value && submitting.value) {
    return
  }
  emit('update:open', value)
  if (!value) {
    submitSeq += 1
    clearAllState()
  }
}

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) {
      submitSeq += 1
      clearAllState()
    }
  },
)

watch(
  () => props.canCreateAdmin,
  (allowed) => {
    if (!allowed && form.userType === 'admin') {
      form.userType = 'student'
    }
  },
)

onBeforeUnmount(() => {
  unmounted = true
  submitSeq += 1
  clearAllState()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭创建面板"
      class="w-full max-w-lg bg-background text-foreground"
    >
      <div class="flex h-full flex-col">
        <div class="border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="flex items-center gap-2 text-base font-semibold text-foreground">
            <UserPlus class="size-4 text-primary" aria-hidden="true" />
            <span>{{ createdResult ? '账号创建成功' : '创建用户账号' }}</span>
          </SheetTitle>
          <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
            {{
              createdResult
                ? '临时密码仅在此处展示一次，请立即安全交付给用户本人。'
                : '系统将自动分配对应基础角色并生成 20 位随机临时密码，首次登录须强制改密。'
            }}
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <!-- Stage 2: One-time temporary password delivery -->
          <div
            v-if="createdResult && createdSnapshot"
            class="flex flex-col gap-5"
            data-testid="create-user-result"
          >
            <Alert variant="destructive">
              <ShieldAlert />
              <AlertTitle>请立即保存临时密码</AlertTitle>
              <AlertDescription>
                临时密码仅在本次响应中返回，服务端不保存明文；关闭此面板后将立即从内存清除且无法再次查看。
              </AlertDescription>
            </Alert>

            <dl
              class="grid grid-cols-1 gap-3 rounded-lg border border-border bg-muted/30 p-4 text-sm sm:grid-cols-2"
            >
              <div>
                <dt class="text-xs text-muted-foreground">真实姓名</dt>
                <dd class="mt-0.5 font-medium text-foreground">{{ createdSnapshot.realName }}</dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">业务身份</dt>
                <dd class="mt-0.5">
                  <Badge variant="accent">{{
                    formatUserTypeLabel(createdSnapshot.userType)
                  }}</Badge>
                </dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">登录名</dt>
                <dd class="mt-0.5 font-mono text-foreground" data-testid="created-username">
                  {{ createdResult.username }}
                </dd>
              </div>
              <div>
                <dt class="text-xs text-muted-foreground">用户 ID</dt>
                <dd class="mt-0.5 font-mono text-foreground">{{ createdResult.id }}</dd>
              </div>
            </dl>

            <div class="flex flex-col gap-2">
              <Label for="created-temp-password">一次性临时密码（20 位）</Label>
              <div class="flex items-center gap-2">
                <Input
                  id="created-temp-password"
                  :model-value="createdResult.temporaryPassword"
                  readonly
                  data-testid="created-temp-password"
                  class="font-mono text-sm tracking-wide"
                />
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  data-testid="copy-temp-password-btn"
                  @click="copyTemporaryPassword"
                >
                  <Check v-if="copied" class="text-primary" />
                  <Copy v-else />
                  <span>{{ copied ? '已复制' : '复制' }}</span>
                </Button>
              </div>
              <p v-if="copyError" class="text-xs text-destructive">{{ copyError }}</p>
            </div>

            <div class="flex justify-end pt-2">
              <Button
                type="button"
                data-testid="close-created-result-btn"
                @click="handleOpenChange(false)"
              >
                我已安全记录，关闭并清除
              </Button>
            </div>
          </div>

          <!-- Stage 1: Create user form -->
          <form
            v-else
            class="flex flex-col gap-4"
            novalidate
            data-testid="create-user-form"
            @submit.prevent="handleSubmit"
          >
            <Alert v-if="formError" variant="destructive" data-testid="create-user-error">
              <ShieldAlert v-if="isForbiddenError" />
              <AlertCircle v-else />
              <AlertTitle>{{ isForbiddenError ? '无权创建（403）' : '无法创建账号' }}</AlertTitle>
              <AlertDescription>{{ formError }}</AlertDescription>
            </Alert>

            <div class="flex flex-col gap-2">
              <Label>业务身份</Label>
              <div
                class="grid gap-2"
                :class="userTypeOptions.length === 3 ? 'grid-cols-3' : 'grid-cols-2'"
              >
                <button
                  v-for="opt in userTypeOptions"
                  :key="opt.value"
                  type="button"
                  :data-testid="`create-type-${opt.value}`"
                  :class="[
                    'rounded-md border px-3 py-2 text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
                    form.userType === opt.value
                      ? 'border-primary bg-primary/10 text-primary'
                      : 'border-input bg-background text-muted-foreground hover:text-foreground',
                  ]"
                  :disabled="submitting"
                  @click="handleUserTypeChange(opt.value)"
                >
                  {{ opt.label }}
                </button>
              </div>
              <p class="text-xs text-muted-foreground">
                业务身份创建后固定，自动绑定对应基础角色（{{ form.userType }}）。
              </p>
            </div>

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="create-username">登录名 *</Label>
                <Input
                  id="create-username"
                  v-model="form.username"
                  data-testid="create-username-input"
                  placeholder="保留前导零，如 002026001"
                  :disabled="submitting"
                />
                <span class="text-[11px] text-muted-foreground">
                  3–64 位字母、数字、.、_、-，全局忽略大小写唯一
                </span>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="create-real-name">真实姓名 *</Label>
                <Input
                  id="create-real-name"
                  v-model="form.realName"
                  data-testid="create-real-name-input"
                  placeholder="请输入真实姓名"
                  :disabled="submitting"
                />
              </div>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="create-college">学院（选填）</Label>
              <Input
                id="create-college"
                v-model="form.college"
                placeholder="如：计算机学院"
                :disabled="submitting"
              />
            </div>

            <!-- Exclusive Profile Section -->
            <template v-if="form.userType === 'student'">
              <Separator />
              <div class="flex flex-col gap-3" data-testid="create-student-section">
                <h3 class="text-xs font-semibold text-muted-foreground">学生专属资料（选填）</h3>
                <div class="grid gap-4 sm:grid-cols-3">
                  <div class="flex flex-col gap-1.5">
                    <Label for="create-major">专业</Label>
                    <Input
                      id="create-major"
                      v-model="form.major"
                      data-testid="create-major-input"
                      placeholder="如：软件工程"
                      :disabled="submitting"
                    />
                  </div>
                  <div class="flex flex-col gap-1.5">
                    <Label for="create-grade">年级</Label>
                    <Input
                      id="create-grade"
                      v-model="form.grade"
                      placeholder="如：2026"
                      :disabled="submitting"
                    />
                  </div>
                  <div class="flex flex-col gap-1.5">
                    <Label for="create-class-name">行政班级</Label>
                    <Input
                      id="create-class-name"
                      v-model="form.className"
                      placeholder="如：一班"
                      :disabled="submitting"
                    />
                  </div>
                </div>
              </div>
            </template>

            <template v-else-if="form.userType === 'teacher'">
              <Separator />
              <div class="flex flex-col gap-3" data-testid="create-teacher-section">
                <h3 class="text-xs font-semibold text-muted-foreground">教师专属资料（选填）</h3>
                <div class="flex flex-col gap-1.5">
                  <Label for="create-title">职称</Label>
                  <Input
                    id="create-title"
                    v-model="form.professionalTitle"
                    data-testid="create-title-input"
                    placeholder="如：副教授"
                    :disabled="submitting"
                  />
                </div>
              </div>
            </template>

            <template v-else>
              <Separator />
              <div
                class="rounded-md border border-border bg-muted/30 px-3 py-2 text-xs text-muted-foreground"
                data-testid="create-admin-section"
              >
                独立管理员仅授予平台管理权限，不绑定教学专属资料，亦无教学课程访问权限。
              </div>
            </template>

            <Separator />

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="create-mobile">手机号（选填）</Label>
                <Input
                  id="create-mobile"
                  v-model="form.mobile"
                  type="tel"
                  placeholder="11 位有效手机号"
                  :disabled="submitting"
                />
              </div>
              <div class="flex flex-col gap-1.5">
                <Label for="create-email">邮箱（选填）</Label>
                <Input
                  id="create-email"
                  v-model="form.email"
                  type="email"
                  placeholder="name@example.edu.cn"
                  :disabled="submitting"
                />
              </div>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="create-remark">管理员备注（选填）</Label>
              <textarea
                id="create-remark"
                v-model="form.remark"
                rows="2"
                maxlength="500"
                placeholder="仅授权范围内的管理员可见，个人中心不展示"
                :disabled="submitting"
                class="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm text-foreground shadow-xs outline-none transition-colors placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50"
              />
            </div>

            <div class="flex flex-wrap items-center justify-end gap-2 pt-2">
              <Button
                type="button"
                variant="outline"
                size="sm"
                :disabled="submitting"
                @click="handleOpenChange(false)"
              >
                取消
              </Button>
              <Button
                type="submit"
                size="sm"
                data-testid="submit-create-user-btn"
                :disabled="submitting"
              >
                <Loader2 v-if="submitting" class="animate-spin" />
                <span>{{ submitting ? '正在创建...' : '创建并生成临时密码' }}</span>
              </Button>
            </div>
          </form>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

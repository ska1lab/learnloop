<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { AlertCircle, Loader2, Pencil, ShieldAlert } from 'lucide-vue-next'
import { fetchSystemUserDetailApi, updateSystemUserApi } from '@/api/users'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { useAuthStore } from '@/stores/auth'
import {
  formatRoleLabel,
  formatUserStatusLabel,
  formatUserTypeLabel,
  type UpdateUserPayload,
  type UpdateUserStudentProfilePayload,
  type UserDetail,
} from '@/types/user'
import { isApiError } from '@/utils/request'
import {
  validateCollege,
  validateEmail,
  validateMobile,
  validateRealName,
  validateRemark,
  validateStudentProfileFields,
  validateTeacherTitle,
  validateUsername,
} from '@/utils/validation'

const USERNAME_EXISTS_CODE = 101001
const USER_NOT_FOUND_CODE = 101003

const props = withDefaults(
  defineProps<{
    open: boolean
    userId: string
    initialDetail?: UserDetail | null
  }>(),
  {
    initialDetail: null,
  },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
  updated: [payload: { userId: string; usernameChanged: boolean }]
}>()

const authStore = useAuthStore()

type LoadState = 'idle' | 'loading' | 'ready' | 'error' | 'forbidden' | 'not_found'

interface EditableSnapshot {
  username: string
  realName: string
  college: string
  mobile: string
  email: string
  remark: string
  major: string
  grade: string
  className: string
  professionalTitle: string
}

const loadState = ref<LoadState>('idle')
const loadError = ref('')
const detail = ref<UserDetail | null>(null)
const snapshot = ref<EditableSnapshot | null>(null)
const form = reactive<EditableSnapshot>({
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

const confirmUsernameChange = ref(false)
const submitting = ref(false)
const formError = ref('')
const formInfo = ref('')
const isForbiddenError = ref(false)

let loadSeq = 0
let submitSeq = 0
let unmounted = false

const isUsernameChanged = computed(() => {
  if (!snapshot.value) return false
  return form.username.trim() !== snapshot.value.username
})

const isEditingSelf = computed(() =>
  Boolean(detail.value && authStore.user?.id && detail.value.id === authStore.user.id),
)

function resetState() {
  loadState.value = 'idle'
  loadError.value = ''
  detail.value = null
  snapshot.value = null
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
  confirmUsernameChange.value = false
  submitting.value = false
  formError.value = ''
  formInfo.value = ''
  isForbiddenError.value = false
}

function hydrateFromDetail(user: UserDetail) {
  detail.value = user
  const initial: EditableSnapshot = {
    username: user.username ?? '',
    realName: user.realName ?? '',
    college: user.college ?? '',
    mobile: user.mobile ?? '',
    email: user.email ?? '',
    remark: user.remark ?? '',
    major: user.studentProfile?.major ?? '',
    grade: user.studentProfile?.grade ?? '',
    className: user.studentProfile?.className ?? '',
    professionalTitle: user.teacherProfile?.professionalTitle ?? '',
  }
  snapshot.value = initial
  Object.assign(form, initial)
  confirmUsernameChange.value = false
  formError.value = ''
  formInfo.value = ''
  isForbiddenError.value = false
  loadState.value = 'ready'
}

async function initializeForOpen() {
  resetState()
  if (!props.userId) {
    loadState.value = 'not_found'
    loadError.value = '未指定要编辑的用户。'
    return
  }
  if (props.initialDetail && props.initialDetail.id === props.userId) {
    hydrateFromDetail(props.initialDetail)
    return
  }

  loadState.value = 'loading'
  const seq = ++loadSeq
  try {
    const fetched = await fetchSystemUserDetailApi(props.userId)
    if (unmounted || !props.open || seq !== loadSeq) return
    hydrateFromDetail(fetched)
  } catch (err) {
    if (unmounted || !props.open || seq !== loadSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      loadState.value = 'forbidden'
      loadError.value = err.message || '目标账号超出当前管理范围，当前登录会话保持有效。'
      return
    }
    if (isApiError(err) && err.businessCode === USER_NOT_FOUND_CODE) {
      loadState.value = 'not_found'
      loadError.value = err.message || '用户不存在或已移除。'
      return
    }
    loadState.value = 'error'
    loadError.value =
      err instanceof Error && err.message ? err.message : '加载用户详情失败，请稍后重试'
  }
}

function toDiffOptional(
  nextRaw: string,
  prevRaw: string,
): { changed: boolean; value?: string | null } {
  const next = nextRaw.trim()
  const prev = prevRaw.trim()
  if (next === prev) {
    return { changed: false }
  }
  return { changed: true, value: next ? next : null }
}

function buildDiffPayload(): {
  payload: UpdateUserPayload
  hasChanges: boolean
  usernameChanged: boolean
} | null {
  if (!detail.value || !snapshot.value) return null
  const snap = snapshot.value

  const username = form.username.trim()
  const realName = form.realName.trim()
  const college = form.college.trim()
  const mobile = form.mobile.trim()
  const email = form.email.trim()
  const remark = form.remark.trim()

  const baseError =
    validateUsername(username) ??
    validateRealName(realName) ??
    validateCollege(college) ??
    validateMobile(mobile) ??
    validateEmail(email) ??
    validateRemark(remark)
  if (baseError) {
    formError.value = baseError
    return null
  }

  const payload: UpdateUserPayload = {}
  let hasChanges = false
  let usernameChanged = false

  if (username !== snap.username) {
    payload.username = username
    hasChanges = true
    usernameChanged = true
  }
  if (realName !== snap.realName) {
    payload.realName = realName
    hasChanges = true
  }

  const collegeDiff = toDiffOptional(college, snap.college)
  if (collegeDiff.changed) {
    payload.college = collegeDiff.value
    hasChanges = true
  }
  const mobileDiff = toDiffOptional(mobile, snap.mobile)
  if (mobileDiff.changed) {
    payload.mobile = mobileDiff.value
    hasChanges = true
  }
  const emailDiff = toDiffOptional(email, snap.email)
  if (emailDiff.changed) {
    payload.email = emailDiff.value
    hasChanges = true
  }
  const remarkDiff = toDiffOptional(remark, snap.remark)
  if (remarkDiff.changed) {
    payload.remark = remarkDiff.value
    hasChanges = true
  }

  if (detail.value.userType === 'student') {
    const stuError = validateStudentProfileFields(form.major, form.grade, form.className)
    if (stuError) {
      formError.value = stuError
      return null
    }
    const stuPatch: UpdateUserStudentProfilePayload = {}
    let stuChanged = false
    const majorDiff = toDiffOptional(form.major, snap.major)
    if (majorDiff.changed) {
      stuPatch.major = majorDiff.value
      stuChanged = true
    }
    const gradeDiff = toDiffOptional(form.grade, snap.grade)
    if (gradeDiff.changed) {
      stuPatch.grade = gradeDiff.value
      stuChanged = true
    }
    const classNameDiff = toDiffOptional(form.className, snap.className)
    if (classNameDiff.changed) {
      stuPatch.className = classNameDiff.value
      stuChanged = true
    }
    if (stuChanged) {
      payload.studentProfile = stuPatch
      hasChanges = true
    }
  } else if (detail.value.userType === 'teacher') {
    const titleError = validateTeacherTitle(form.professionalTitle)
    if (titleError) {
      formError.value = titleError
      return null
    }
    const titleDiff = toDiffOptional(form.professionalTitle, snap.professionalTitle)
    if (titleDiff.changed) {
      payload.teacherProfile = { professionalTitle: titleDiff.value }
      hasChanges = true
    }
  }

  return { payload, hasChanges, usernameChanged }
}

async function handleSubmit() {
  if (submitting.value || loadState.value !== 'ready' || !detail.value) return
  formError.value = ''
  formInfo.value = ''
  isForbiddenError.value = false

  const built = buildDiffPayload()
  if (!built) return

  if (!built.hasChanges) {
    formInfo.value = '未检测到任何字段变更，无需提交。'
    return
  }

  if (built.usernameChanged && !confirmUsernameChange.value) {
    formError.value = '修改登录名将立即撤销该用户的全部在线会话，请先勾选确认。'
    return
  }

  submitting.value = true
  const seq = ++submitSeq
  const targetId = detail.value.id
  try {
    await updateSystemUserApi(targetId, built.payload)
    if (unmounted || !props.open || seq !== submitSeq) return
    emit('updated', { userId: targetId, usernameChanged: built.usernameChanged })
    emit('update:open', false)
  } catch (err) {
    if (unmounted || !props.open || seq !== submitSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      isForbiddenError.value = true
      formError.value = err.message || '无权编辑该账号（403），当前登录会话保持有效。'
    } else if (isApiError(err) && err.businessCode === USERNAME_EXISTS_CODE) {
      formError.value = err.message || '登录名已存在，请更换后重试。'
    } else if (isApiError(err) && err.businessCode === USER_NOT_FOUND_CODE) {
      formError.value = err.message || '用户不存在或已移除。'
    } else {
      formError.value =
        err instanceof Error && err.message ? err.message : '保存用户资料失败，请稍后重试'
    }
  } finally {
    if (seq === submitSeq) {
      submitting.value = false
    }
  }
}

function handleOpenChange(value: boolean) {
  if (!value && submitting.value) {
    return
  }
  emit('update:open', value)
  if (!value) {
    loadSeq += 1
    submitSeq += 1
    resetState()
  }
}

watch(
  () => [props.open, props.userId] as const,
  ([isOpen]) => {
    if (isOpen) {
      void initializeForOpen()
    } else {
      loadSeq += 1
      submitSeq += 1
      resetState()
    }
  },
  { immediate: true },
)

watch(isUsernameChanged, (changed) => {
  if (!changed) {
    confirmUsernameChange.value = false
  }
})

onBeforeUnmount(() => {
  unmounted = true
  loadSeq += 1
  submitSeq += 1
  resetState()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭编辑面板"
      class="w-full max-w-lg bg-background text-foreground"
    >
      <div class="flex h-full flex-col">
        <div class="border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="flex items-center gap-2 text-base font-semibold text-foreground">
            <Pencil class="size-4 text-primary" aria-hidden="true" />
            <span>编辑用户资料</span>
          </SheetTitle>
          <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
            仅提交发生变更的字段；清空可选字段将显式置空，无法修改身份、密码、角色、状态或头像地址。
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <div
            v-if="loadState === 'loading'"
            class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            data-testid="edit-user-loading"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载用户资料...</span>
          </div>

          <Alert
            v-else-if="loadState === 'forbidden'"
            variant="destructive"
            data-testid="edit-user-load-forbidden"
          >
            <ShieldAlert />
            <AlertTitle>无权编辑该用户（403）</AlertTitle>
            <AlertDescription>{{ loadError }}</AlertDescription>
          </Alert>

          <Alert
            v-else-if="loadState === 'not_found'"
            variant="destructive"
            data-testid="edit-user-not-found"
          >
            <AlertCircle />
            <AlertTitle>用户不存在</AlertTitle>
            <AlertDescription>{{ loadError }}</AlertDescription>
          </Alert>

          <Alert v-else-if="loadState === 'error'" variant="destructive">
            <AlertCircle />
            <AlertTitle>加载资料失败</AlertTitle>
            <AlertDescription class="flex flex-col gap-2">
              <span>{{ loadError }}</span>
              <Button variant="outline" size="sm" class="w-fit" @click="initializeForOpen">
                重试
              </Button>
            </AlertDescription>
          </Alert>

          <form
            v-else-if="loadState === 'ready' && detail"
            class="flex flex-col gap-4"
            novalidate
            data-testid="edit-user-form"
            @submit.prevent="handleSubmit"
          >
            <!-- Read-only identity & metadata summary -->
            <div class="rounded-lg border border-border bg-muted/30 p-3 text-xs">
              <div class="flex flex-wrap items-center gap-2">
                <span class="font-mono text-muted-foreground">ID {{ detail.id }}</span>
                <Badge variant="outline">{{ formatUserTypeLabel(detail.userType) }}</Badge>
                <Badge
                  v-for="role in detail.roles"
                  :key="role"
                  :variant="role === 'admin' ? 'accent' : 'outline'"
                  class="px-1.5 py-0 text-[11px]"
                >
                  {{ formatRoleLabel(role) }}
                </Badge>
                <Badge :variant="detail.status === 'ENABLED' ? 'accent' : 'destructive'">
                  {{ formatUserStatusLabel(detail.status) }}
                </Badge>
              </div>
              <p class="mt-1.5 text-[11px] text-muted-foreground">
                业务身份、系统角色、账号状态与内部用户 ID 在此处为只读，无法通过资料接口修改。
              </p>
            </div>

            <Alert v-if="formError" variant="destructive" data-testid="edit-user-error">
              <ShieldAlert v-if="isForbiddenError" />
              <AlertCircle v-else />
              <AlertTitle>{{ isForbiddenError ? '无权编辑（403）' : '无法保存变更' }}</AlertTitle>
              <AlertDescription>{{ formError }}</AlertDescription>
            </Alert>

            <Alert v-else-if="formInfo" data-testid="edit-user-info">
              <AlertCircle />
              <AlertDescription>{{ formInfo }}</AlertDescription>
            </Alert>

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="edit-username">登录名 *</Label>
                <Input
                  id="edit-username"
                  v-model="form.username"
                  data-testid="edit-username-input"
                  placeholder="保留前导零"
                  :disabled="submitting"
                />
                <span class="text-[11px] text-muted-foreground">
                  3–64 位字母、数字、.、_、-，全局忽略大小写唯一
                </span>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="edit-real-name">真实姓名 *</Label>
                <Input
                  id="edit-real-name"
                  v-model="form.realName"
                  data-testid="edit-real-name-input"
                  placeholder="请输入真实姓名"
                  :disabled="submitting"
                />
              </div>
            </div>

            <!-- Username change risk alert -->
            <Alert
              v-if="isUsernameChanged"
              variant="destructive"
              data-testid="username-change-warning"
            >
              <ShieldAlert />
              <AlertTitle>变更登录名将撤销全部在线会话</AlertTitle>
              <AlertDescription class="flex flex-col gap-2">
                <p>
                  修改登录名会保留内部用户 ID 与已有数据关联，但会立即撤销该用户的全部 Web / Mobile
                  在线会话；
                  <template v-if="isEditingSelf">
                    您正在修改自己的登录名，提交后当前会话也会立即失效并需重新登录。
                  </template>
                  <template v-else>用户须使用新登录名重新登录。</template>
                </p>
                <label class="flex cursor-pointer items-center gap-2 text-xs font-medium">
                  <input
                    v-model="confirmUsernameChange"
                    type="checkbox"
                    data-testid="confirm-username-change-checkbox"
                    class="size-4 accent-destructive"
                    :disabled="submitting"
                  />
                  <span>我已确认修改登录名并理解全部旧会话将立即失效</span>
                </label>
              </AlertDescription>
            </Alert>

            <div class="flex flex-col gap-1.5">
              <Label for="edit-college">学院（选填，留空即清空）</Label>
              <Input
                id="edit-college"
                v-model="form.college"
                data-testid="edit-college-input"
                placeholder="如：计算机学院"
                :disabled="submitting"
              />
            </div>

            <template v-if="detail.userType === 'student'">
              <Separator />
              <div class="flex flex-col gap-3" data-testid="edit-student-section">
                <h3 class="text-xs font-semibold text-muted-foreground">
                  学生专属资料（选填，留空即清空）
                </h3>
                <div class="grid gap-4 sm:grid-cols-3">
                  <div class="flex flex-col gap-1.5">
                    <Label for="edit-major">专业</Label>
                    <Input
                      id="edit-major"
                      v-model="form.major"
                      data-testid="edit-major-input"
                      placeholder="如：软件工程"
                      :disabled="submitting"
                    />
                  </div>
                  <div class="flex flex-col gap-1.5">
                    <Label for="edit-grade">年级</Label>
                    <Input
                      id="edit-grade"
                      v-model="form.grade"
                      data-testid="edit-grade-input"
                      placeholder="如：2026"
                      :disabled="submitting"
                    />
                  </div>
                  <div class="flex flex-col gap-1.5">
                    <Label for="edit-class-name">行政班级</Label>
                    <Input
                      id="edit-class-name"
                      v-model="form.className"
                      data-testid="edit-class-name-input"
                      placeholder="如：一班"
                      :disabled="submitting"
                    />
                  </div>
                </div>
              </div>
            </template>

            <template v-else-if="detail.userType === 'teacher'">
              <Separator />
              <div class="flex flex-col gap-3" data-testid="edit-teacher-section">
                <h3 class="text-xs font-semibold text-muted-foreground">
                  教师专属资料（选填，留空即清空）
                </h3>
                <div class="flex flex-col gap-1.5">
                  <Label for="edit-title">职称</Label>
                  <Input
                    id="edit-title"
                    v-model="form.professionalTitle"
                    data-testid="edit-title-input"
                    placeholder="如：副教授"
                    :disabled="submitting"
                  />
                </div>
              </div>
            </template>

            <Separator />

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="edit-mobile">手机号（选填，留空即清空）</Label>
                <Input
                  id="edit-mobile"
                  v-model="form.mobile"
                  data-testid="edit-mobile-input"
                  type="tel"
                  placeholder="11 位有效手机号"
                  :disabled="submitting"
                />
              </div>
              <div class="flex flex-col gap-1.5">
                <Label for="edit-email">邮箱（选填，留空即清空）</Label>
                <Input
                  id="edit-email"
                  v-model="form.email"
                  data-testid="edit-email-input"
                  type="email"
                  placeholder="name@example.edu.cn"
                  :disabled="submitting"
                />
              </div>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="edit-remark">管理员备注（选填，留空即清空）</Label>
              <textarea
                id="edit-remark"
                v-model="form.remark"
                data-testid="edit-remark-input"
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
                data-testid="submit-edit-user-btn"
                :disabled="submitting || (isUsernameChanged && !confirmUsernameChange)"
              >
                <Loader2 v-if="submitting" class="animate-spin" />
                <span>{{ submitting ? '正在保存...' : '保存变更' }}</span>
              </Button>
            </div>
          </form>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

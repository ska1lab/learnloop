<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import { AlertCircle, Check, Copy, KeyRound, Loader2, PowerOff, RefreshCw } from 'lucide-vue-next'
import {
  closeCourseInvitationApi,
  fetchCourseInvitationApi,
  openCourseInvitationApi,
  resetCourseInvitationApi,
} from '@/api/courseInvitation'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useAuthStore } from '@/stores/auth'
import {
  COURSE_INVITATION_DEFAULT_VALID_SECONDS,
  COURSE_INVITATION_TTL_OPTIONS,
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  type CourseInvitationInfo,
} from '@/types/courseInvitation'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  courseName: string
  className: string
  courseStatus: 'PREPARING' | 'ONGOING' | 'ARCHIVED'
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  forbidden: [message: string]
}>()

const authStore = useAuthStore()

const loading = ref(false)
const busy = ref(false)
const errorMessage = ref('')
const info = ref<CourseInvitationInfo | null>(null)
const selectedValidSeconds = ref<number>(COURSE_INVITATION_DEFAULT_VALID_SECONDS)
const confirmClose = ref(false)

// 一次性明文：仅存组件内存，关闭弹窗、切课、切会话或卸载时立即彻底清空（含 DOM input.value）。
const plainCode = ref('')
const codeBoxRef = ref<HTMLElement | null>(null)
const copied = ref(false)
const copyError = ref('')
let copyResetTimer: ReturnType<typeof setTimeout> | null = null
let loadAbort: AbortController | null = null
let loadSeq = 0
let contextToken = 0
let disposed = false

const isOngoing = computed(() => props.courseStatus === 'ONGOING')
const invitationTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  dateStyle: 'medium',
  timeStyle: 'medium',
  hour12: false,
})

const stateLabel = computed(() => {
  if (!info.value) return loading.value ? '查询中' : '状态未知'
  if (info.value.state === 'CLOSED') return '未开启'
  if (info.value.state === 'EXPIRED') return '已过期'
  return '生效中'
})

const stateVariant = computed(() => {
  if (!info.value || info.value.state === 'CLOSED') return 'outline' as const
  if (info.value.state === 'EXPIRED') return 'destructive' as const
  return 'accent' as const
})

const canOpen = computed(
  () => isOngoing.value && info.value?.canManage && info.value.state !== 'OPEN' && !busy.value,
)
const canReset = computed(
  () =>
    isOngoing.value &&
    info.value?.canManage &&
    (info.value.state === 'OPEN' || info.value.state === 'EXPIRED') &&
    info.value.version !== null &&
    !busy.value,
)
const canClose = computed(
  () =>
    isOngoing.value &&
    info.value?.canManage &&
    info.value.state === 'OPEN' &&
    info.value.version !== null &&
    !busy.value,
)

function clearCopyTimer() {
  if (copyResetTimer !== null) {
    clearTimeout(copyResetTimer)
    copyResetTimer = null
  }
}

function clearPlainCodeDom() {
  const inputs = codeBoxRef.value?.querySelectorAll('input')
  inputs?.forEach((input) => {
    input.value = ''
    input.removeAttribute('value')
  })
}

function clearPlainCode() {
  clearPlainCodeDom()
  plainCode.value = ''
  copied.value = false
  copyError.value = ''
  clearCopyTimer()
}

function resetState() {
  contextToken += 1
  loadSeq += 1
  if (loadAbort) {
    loadAbort.abort()
    loadAbort = null
  }
  clearPlainCode()
  loading.value = false
  busy.value = false
  errorMessage.value = ''
  confirmClose.value = false
  info.value = null
  selectedValidSeconds.value = COURSE_INVITATION_DEFAULT_VALID_SECONDS
}

async function loadInvitation() {
  if (!props.open || !props.courseId) return
  if (loadAbort) {
    loadAbort.abort()
  }
  const controller = new AbortController()
  loadAbort = controller
  const seq = ++loadSeq
  const token = contextToken
  loading.value = true
  info.value = null
  errorMessage.value = ''

  try {
    const res = await fetchCourseInvitationApi(props.courseId, controller.signal)
    if (disposed || seq !== loadSeq || token !== contextToken) return
    info.value = res
  } catch (err) {
    if (disposed || seq !== loadSeq || token !== contextToken) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      closeDialog()
      emit('forbidden', err.message || '无权管理该课程邀请码')
      return
    }
    errorMessage.value = err instanceof Error && err.message ? err.message : '加载邀请码状态失败'
  } finally {
    if (!disposed && seq === loadSeq && token === contextToken) {
      loading.value = false
      if (loadAbort === controller) {
        loadAbort = null
      }
    }
  }
}

async function handleOpenInvitation() {
  if (!canOpen.value) return
  const token = contextToken
  const courseId = props.courseId
  busy.value = true
  errorMessage.value = ''
  confirmClose.value = false
  clearPlainCode()

  try {
    const res = await openCourseInvitationApi(courseId, {
      validForSeconds: selectedValidSeconds.value,
      version: info.value?.version ?? null,
    })
    if (disposed || token !== contextToken) return
    plainCode.value = res.code
    info.value = {
      courseId: res.courseId,
      state: res.state,
      codeHint: res.codeHint,
      expiresAt: res.expiresAt,
      issuedAt: res.issuedAt,
      version: res.version,
      canManage: res.canManage,
    }
  } catch (err) {
    if (disposed || token !== contextToken) return
    handleActionError(err, '开启邀请码失败')
  } finally {
    if (!disposed && token === contextToken) {
      busy.value = false
    }
  }
}

async function handleResetInvitation() {
  if (!canReset.value || info.value?.version == null) return
  const token = contextToken
  const courseId = props.courseId
  const version = info.value.version
  busy.value = true
  errorMessage.value = ''
  confirmClose.value = false
  clearPlainCode()

  try {
    const res = await resetCourseInvitationApi(courseId, {
      version,
      validForSeconds: selectedValidSeconds.value,
    })
    if (disposed || token !== contextToken) return
    plainCode.value = res.code
    info.value = {
      courseId: res.courseId,
      state: res.state,
      codeHint: res.codeHint,
      expiresAt: res.expiresAt,
      issuedAt: res.issuedAt,
      version: res.version,
      canManage: res.canManage,
    }
  } catch (err) {
    if (disposed || token !== contextToken) return
    handleActionError(err, '重置邀请码失败')
  } finally {
    if (!disposed && token === contextToken) {
      busy.value = false
    }
  }
}

async function handleConfirmClose() {
  if (!canClose.value || info.value?.version == null) return
  const token = contextToken
  const courseId = props.courseId
  const version = info.value.version
  busy.value = true
  errorMessage.value = ''
  clearPlainCode()

  try {
    const res = await closeCourseInvitationApi(courseId, version)
    if (disposed || token !== contextToken) return
    info.value = res
    confirmClose.value = false
  } catch (err) {
    if (disposed || token !== contextToken) return
    confirmClose.value = false
    handleActionError(err, '关闭邀请码失败')
  } finally {
    if (!disposed && token === contextToken) {
      busy.value = false
    }
  }
}

function handleActionError(err: unknown, fallback: string) {
  if (isApiError(err)) {
    if (err.kind === 'forbidden') {
      closeDialog()
      emit('forbidden', err.message || '无权管理该课程邀请码')
      return
    }
    if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      errorMessage.value = err.message || '邀请码状态已被其他教师修改，请刷新后核对'
      void loadInvitation()
      return
    }
    if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      errorMessage.value = err.message || '当前课程或邀请码状态不允许执行该操作'
      void loadInvitation()
      return
    }
    errorMessage.value = err.message || fallback
    return
  }
  errorMessage.value = err instanceof Error && err.message ? err.message : fallback
}

async function copyInvitationCode() {
  const code = plainCode.value
  if (!code) return
  copyError.value = ''
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(code)
    } else {
      throw new Error('clipboard unavailable')
    }
    if (disposed || !plainCode.value) return
    copied.value = true
    clearCopyTimer()
    copyResetTimer = setTimeout(() => {
      copied.value = false
    }, 2000)
  } catch {
    copied.value = false
    copyError.value = '自动复制失败，请手动选中邀请码复制。'
  }
}

function closeDialog() {
  resetState()
  emit('update:open', false)
}

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      resetState()
      void loadInvitation()
    } else {
      resetState()
    }
  },
  { immediate: true },
)

watch(
  () => [props.courseId, props.courseStatus],
  () => {
    resetState()
    if (props.open) {
      void loadInvitation()
    }
  },
)

watch(
  [() => authStore.user?.id, () => authStore.loginEpoch],
  () => {
    if (props.open) closeDialog()
  },
  { flush: 'sync' },
)

onBeforeUnmount(() => {
  disposed = true
  resetState()
})
</script>

<template>
  <DialogRoot :open="open" @update:open="!$event && closeDialog()">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex w-[min(32rem,94vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-xl border bg-background p-6 text-foreground shadow-lg"
        data-testid="course-invitation-dialog"
      >
        <div class="flex items-start justify-between gap-3">
          <div>
            <DialogTitle class="flex items-center gap-2 text-base font-semibold">
              <KeyRound class="size-4 text-primary" aria-hidden="true" />
              <span>课程邀请码</span>
            </DialogTitle>
            <DialogDescription class="mt-1 text-xs text-muted-foreground">
              当前课程：{{ courseName }}（{{ className }}）。每门进行中课程最多同时有一个有效码。
            </DialogDescription>
          </div>
          <Badge :variant="stateVariant" data-testid="invitation-state-badge">
            {{ stateLabel }}
          </Badge>
        </div>

        <Alert v-if="!isOngoing" variant="default" data-testid="invitation-non-ongoing-alert">
          <AlertCircle />
          <AlertDescription>
            {{
              courseStatus === 'PREPARING'
                ? '筹备中课程不能开启邀请码，请先开启课程后再启用。'
                : '已归档课程邀请码已失效并处于只读状态；恢复课程后不会复用旧码。'
            }}
          </AlertDescription>
        </Alert>

        <Alert v-if="errorMessage" variant="destructive" data-testid="invitation-error-alert">
          <AlertCircle />
          <AlertDescription>{{ errorMessage }}</AlertDescription>
        </Alert>

        <div
          v-if="loading"
          class="flex items-center gap-2 py-4 text-sm text-muted-foreground"
          data-testid="invitation-loading"
        >
          <Loader2 class="size-4 animate-spin" />
          <span>正在加载邀请码状态…</span>
        </div>

        <template v-else-if="info">
          <!-- 一次性明文展示区：仅开启或重置成功后出现 -->
          <div
            v-if="plainCode"
            ref="codeBoxRef"
            class="flex flex-col gap-2 rounded-lg border border-primary/35 bg-primary/5 p-3.5"
            data-testid="invitation-plain-code-panel"
          >
            <Label for="course-invitation-plain-input" class="text-xs font-medium text-foreground">
              一次性完整邀请码（仅本次显示，关闭后不可再次查看）
            </Label>
            <div class="flex items-center gap-2">
              <Input
                id="course-invitation-plain-input"
                autocomplete="off"
                :model-value="plainCode"
                readonly
                data-testid="invitation-plain-code-input"
                class="bg-background font-mono text-base font-semibold tracking-widest"
              />
              <Button
                type="button"
                variant="outline"
                size="sm"
                data-testid="invitation-copy-btn"
                @click="copyInvitationCode"
              >
                <Check v-if="copied" class="text-primary" />
                <Copy v-else />
                <span>{{ copied ? '已复制' : '复制' }}</span>
              </Button>
            </div>
            <p v-if="copyError" class="text-xs text-destructive">{{ copyError }}</p>
          </div>

          <!-- 当前状态与掩码 -->
          <dl class="grid grid-cols-2 gap-3 rounded-lg border bg-muted/25 p-3.5 text-xs">
            <div>
              <dt class="text-muted-foreground">当前掩码</dt>
              <dd
                class="mt-1 font-mono text-sm font-medium text-foreground"
                data-testid="invitation-code-hint"
              >
                {{ info?.codeHint || '—' }}
              </dd>
            </div>
            <div>
              <dt class="text-muted-foreground">到期时间（北京时间）</dt>
              <dd class="mt-1 font-mono text-foreground" data-testid="invitation-expires-at">
                {{ info.expiresAt ? invitationTime.format(new Date(info.expiresAt)) : '—' }}
              </dd>
            </div>
            <div>
              <dt class="text-muted-foreground">最近发放时间</dt>
              <dd class="mt-1 text-foreground">
                {{ info.issuedAt ? invitationTime.format(new Date(info.issuedAt)) : '—' }}
              </dd>
            </div>
            <div>
              <dt class="text-muted-foreground">当前版本</dt>
              <dd class="mt-1 font-mono text-foreground">
                {{ info?.version ?? '—' }}
              </dd>
            </div>
          </dl>

          <!-- 期限选择 -->
          <div v-if="isOngoing" class="flex flex-col gap-1.5">
            <Label for="invitation-ttl-select" class="text-xs text-muted-foreground">
              开启或重置时的有效期
            </Label>
            <select
              id="invitation-ttl-select"
              v-model.number="selectedValidSeconds"
              :disabled="busy"
              class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
              data-testid="invitation-ttl-select"
            >
              <option
                v-for="opt in COURSE_INVITATION_TTL_OPTIONS"
                :key="opt.value"
                :value="opt.value"
              >
                {{ opt.label }}
              </option>
            </select>
          </div>

          <!-- 关闭二次确认 -->
          <Alert
            v-if="confirmClose"
            variant="destructive"
            data-testid="invitation-close-confirm-box"
          >
            <AlertCircle />
            <AlertTitle>确认关闭当前邀请码？</AlertTitle>
            <AlertDescription class="flex flex-col gap-2">
              <span
                >关闭后学生将立即无法使用该邀请码预览或加入课程，再次开启将生成全新邀请码。</span
              >
              <div class="flex items-center gap-2">
                <Button
                  size="sm"
                  variant="destructive"
                  :disabled="busy"
                  data-testid="invitation-close-confirm-btn"
                  @click="handleConfirmClose"
                >
                  <Loader2 v-if="busy" class="animate-spin" />
                  <span>确认关闭</span>
                </Button>
                <Button size="sm" variant="outline" :disabled="busy" @click="confirmClose = false">
                  取消
                </Button>
              </div>
            </AlertDescription>
          </Alert>
        </template>

        <Button v-else variant="outline" @click="loadInvitation">重新查询</Button>
        <div class="flex flex-wrap items-center justify-between gap-2 border-t border-border pt-3">
          <div class="flex flex-wrap items-center gap-2">
            <Button
              v-if="canOpen"
              size="sm"
              :disabled="busy || loading"
              data-testid="invitation-open-btn"
              @click="handleOpenInvitation"
            >
              <Loader2 v-if="busy" class="animate-spin" />
              <KeyRound v-else />
              <span>{{ info?.state === 'EXPIRED' ? '重新开启' : '开启邀请码' }}</span>
            </Button>
            <Button
              v-if="canReset"
              size="sm"
              variant="secondary"
              :disabled="busy || loading"
              data-testid="invitation-reset-btn"
              @click="handleResetInvitation"
            >
              <Loader2 v-if="busy" class="animate-spin" />
              <RefreshCw v-else />
              <span>重置邀请码</span>
            </Button>
            <Button
              v-if="canClose && !confirmClose"
              size="sm"
              variant="outline"
              class="text-destructive hover:bg-destructive/10 hover:text-destructive"
              :disabled="busy || loading"
              data-testid="invitation-close-btn"
              @click="confirmClose = true"
            >
              <PowerOff />
              <span>关闭邀请码</span>
            </Button>
          </div>
          <Button variant="outline" size="sm" :disabled="busy" @click="closeDialog"> 完成 </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

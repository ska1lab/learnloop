<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { AlertCircle, AlertTriangle, Loader2, X } from 'lucide-vue-next'
import { fetchCourseTaskProgressApi, withdrawCourseTaskApi } from '@/api/courseTasks'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  COURSE_TASK_WITHDRAWN_CODE,
  formatTaskStatus,
  type CourseTaskDetail,
  type CourseTaskListItem,
  type CourseTaskProgress,
} from '@/types/courseTask'
import { isApiError } from '@/utils/request'

const MAX_REASON_LENGTH = 500

const props = defineProps<{
  open: boolean
  courseId: string
  task: CourseTaskListItem | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  withdrawn: [detail: CourseTaskDetail]
  conflict: [message: string]
}>()

const reason = ref('')
const step = ref<1 | 2>(1)
const summary = ref<CourseTaskProgress | null>(null)
const loadingSummary = ref(false)
const summaryError = ref('')
const withdrawing = ref(false)
const submitError = ref('')
let summarySeq = 0

const trimmedReason = computed(() => reason.value.trim())
const reasonTooLong = computed(() => trimmedReason.value.length > MAX_REASON_LENGTH)
const canContinue = computed(
  () =>
    Boolean(props.task && summary.value) &&
    trimmedReason.value.length > 0 &&
    !reasonTooLong.value &&
    !loadingSummary.value &&
    !summaryError.value,
)

function close() {
  if (withdrawing.value) return
  emit('update:open', false)
}

async function loadSummary() {
  const task = props.task
  if (!props.open || !props.courseId || !task) return
  const cid = props.courseId
  const tid = task.id
  const seq = ++summarySeq
  summary.value = null
  summaryError.value = ''
  loadingSummary.value = true
  try {
    const data = await fetchCourseTaskProgressApi(cid, tid, { pageNo: 1, pageSize: 1 })
    if (seq !== summarySeq || !props.open || props.courseId !== cid || props.task?.id !== tid)
      return
    summary.value = data
  } catch (err) {
    if (seq !== summarySeq || !props.open || props.courseId !== cid || props.task?.id !== tid)
      return
    summary.value = null
    summaryError.value =
      err instanceof Error && err.message ? err.message : '加载任务完成情况失败，请重试'
  } finally {
    if (seq === summarySeq) {
      loadingSummary.value = false
    }
  }
}

function goSecondStep() {
  if (!canContinue.value) return
  submitError.value = ''
  step.value = 2
}

async function executeWithdraw() {
  const task = props.task
  if (!task || withdrawing.value || step.value !== 2) return
  const message = trimmedReason.value
  if (!message) {
    step.value = 1
    submitError.value = '请填写撤回原因'
    return
  }
  if (message.length > MAX_REASON_LENGTH) {
    step.value = 1
    submitError.value = `撤回原因不能超过 ${MAX_REASON_LENGTH} 个字符`
    return
  }
  const cid = props.courseId
  const tid = task.id
  withdrawing.value = true
  submitError.value = ''
  try {
    const detail = await withdrawCourseTaskApi(cid, tid, {
      version: task.version,
      reason: message,
    })
    if (props.courseId !== cid || props.task?.id !== tid) return
    emit('withdrawn', detail)
    emit('update:open', false)
  } catch (err) {
    if (props.courseId !== cid || props.task?.id !== tid) return
    const errorMessage =
      err instanceof Error && err.message ? err.message : '撤回任务失败，请稍后重试'
    if (
      isApiError(err) &&
      (err.businessCode === COURSE_VERSION_CONFLICT_CODE ||
        err.businessCode === COURSE_TASK_WITHDRAWN_CODE ||
        err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE)
    ) {
      submitError.value = errorMessage
      emit('conflict', errorMessage)
      return
    }
    submitError.value = errorMessage
  } finally {
    withdrawing.value = false
  }
}

watch(
  () => [props.open, props.courseId, props.task?.id, props.task?.version] as const,
  ([isOpen]) => {
    if (isOpen) {
      step.value = 1
      reason.value = ''
      submitError.value = ''
      summary.value = null
      summaryError.value = ''
      void loadSummary()
    } else {
      summarySeq += 1
      step.value = 1
      reason.value = ''
      submitError.value = ''
      summary.value = null
      summaryError.value = ''
      loadingSummary.value = false
      withdrawing.value = false
    }
  },
  { immediate: true },
)
</script>

<template>
  <div
    v-if="open && task"
    class="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"
    role="dialog"
    aria-modal="true"
    aria-label="撤回已发布任务"
    data-testid="withdraw-dialog"
  >
    <div
      class="flex max-h-[90vh] w-full max-w-xl flex-col gap-4 overflow-y-auto rounded-xl border border-border bg-card p-5 text-card-foreground shadow-xl"
    >
      <div class="flex items-start justify-between gap-3 border-b border-border pb-3">
        <div class="flex flex-col gap-1">
          <h2 class="flex items-center gap-2 text-base font-semibold text-foreground">
            <AlertTriangle class="size-4 text-destructive" />
            <span>撤回已发布任务</span>
          </h2>
          <p class="text-xs text-muted-foreground">
            「{{ task.title || '未命名任务' }}」· {{ formatTaskStatus(task.status) }} · v{{
              task.version
            }}
          </p>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-7 px-2"
          :disabled="withdrawing"
          aria-label="关闭撤回弹窗"
          @click="close"
        >
          <X class="size-3.5" />
        </Button>
      </div>

      <!-- 撤回前完成情况 -->
      <div
        class="rounded-lg border border-border bg-muted/20 p-3 text-xs"
        data-testid="withdraw-summary"
      >
        <div v-if="loadingSummary" class="flex items-center gap-2 text-muted-foreground">
          <Loader2 class="size-3.5 animate-spin" />
          <span>正在统计当前完成情况…</span>
        </div>
        <div v-else-if="summaryError" class="flex flex-col gap-2">
          <Alert variant="destructive" class="p-2.5">
            <AlertCircle />
            <AlertTitle class="text-xs">无法加载完成人数</AlertTitle>
            <AlertDescription class="text-[11px]">{{ summaryError }}</AlertDescription>
          </Alert>
          <Button
            type="button"
            variant="outline"
            size="sm"
            class="h-7 w-fit text-xs"
            @click="loadSummary"
          >
            重试统计
          </Button>
        </div>
        <div v-else-if="summary" class="flex flex-col gap-1.5">
          <div class="flex flex-wrap items-center gap-2 font-medium text-foreground">
            <span data-testid="withdraw-completed-count">
              当前已有 {{ summary.completedCount }} 名学生完成
            </span>
            <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
              已分配 {{ summary.assignedCount }} 人
            </Badge>
          </div>
          <p class="text-[11px] leading-relaxed text-muted-foreground">
            撤回后：该任务将立即从学生端列表、详情、待办与知识点关联中不可见；已有的分配、完成事实与进度记录保留供教师追溯；当前统计与工作台近期截止不再计入。
            撤回后不能直接重新发布或编辑，如需重新布置请复制为新草稿后重新发布。
          </p>
        </div>
      </div>

      <Alert v-if="submitError" variant="destructive" data-testid="withdraw-error">
        <AlertCircle />
        <AlertTitle>撤回未完成</AlertTitle>
        <AlertDescription>{{ submitError }}</AlertDescription>
      </Alert>

      <!-- 第一步：填写原因 -->
      <div v-if="step === 1" class="flex flex-col gap-1.5">
        <label for="withdraw-reason" class="text-xs font-medium text-foreground">
          撤回原因（必填，去空白后最多
          {{ MAX_REASON_LENGTH }} 字符，仅教师可在任务事件中查看，不写入任务正文或安全审计）
        </label>
        <textarea
          id="withdraw-reason"
          v-model="reason"
          rows="3"
          :maxlength="MAX_REASON_LENGTH"
          placeholder="例如：任务说明存在错误，需重新布置"
          class="w-full rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          data-testid="withdraw-reason-input"
        />
        <div class="flex justify-between text-[11px] text-muted-foreground">
          <span v-if="reasonTooLong" class="text-destructive"
            >撤回原因不能超过 {{ MAX_REASON_LENGTH }} 个字符</span
          >
          <span v-else>请填写明确的撤回原因，便于后续追溯。</span>
          <span>{{ trimmedReason.length }}/{{ MAX_REASON_LENGTH }}</span>
        </div>
      </div>

      <!-- 第二步：二次确认 -->
      <div v-else class="flex flex-col gap-3" data-testid="withdraw-confirm-step">
        <div class="rounded-lg border border-destructive/40 bg-destructive/5 p-3 text-xs">
          <p class="font-medium text-foreground">请再次确认撤回该任务</p>
          <p class="mt-1 text-muted-foreground">
            当前已有
            <span class="font-semibold text-destructive">{{ summary?.completedCount ?? 0 }}</span>
            名学生完成；撤回后学生端立即不可见，教师仍可查看进度与变更记录追溯，且不可直接重新发布。
          </p>
          <p class="mt-2 whitespace-pre-wrap text-muted-foreground">
            <span class="font-medium text-foreground">撤回原因：</span>{{ trimmedReason }}
          </p>
        </div>
      </div>

      <div class="flex flex-wrap justify-end gap-2 border-t border-border pt-3">
        <Button type="button" variant="outline" size="sm" :disabled="withdrawing" @click="close">
          取消
        </Button>
        <Button
          v-if="step === 1"
          type="button"
          variant="destructive"
          size="sm"
          :disabled="!canContinue"
          data-testid="withdraw-next-btn"
          @click="goSecondStep"
        >
          <span>下一步：确认影响</span>
        </Button>
        <template v-else>
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="withdrawing"
            data-testid="withdraw-back-btn"
            @click="step = 1"
          >
            返回修改
          </Button>
          <Button
            type="button"
            variant="destructive"
            size="sm"
            :disabled="withdrawing"
            data-testid="confirm-withdraw-btn"
            @click="executeWithdraw"
          >
            <Loader2 v-if="withdrawing" class="animate-spin" />
            <span>{{ withdrawing ? '撤回中...' : '确认撤回' }}</span>
          </Button>
        </template>
      </div>
    </div>
  </div>
</template>

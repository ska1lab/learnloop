<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, AlertTriangle, CheckCircle2, Loader2, Send, Users } from 'lucide-vue-next'
import { fetchTaskPublishPreviewApi, publishCourseTaskApi } from '@/api/courseTasks'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { Separator } from '@/components/ui/separator'
import {
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  formatCourseSemester,
} from '@/types/course'
import {
  COURSE_TASK_PUBLISH_NOT_READY_CODE,
  formatTaskCompletionMode,
  formatTaskPriority,
  formatTaskRequirement,
  formatTaskType,
  type CourseTaskDetail,
  type CourseTaskPublishPreview,
} from '@/types/courseTask'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  taskId: string
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  published: [detail: CourseTaskDetail]
  conflict: [message: string]
}>()

const preview = ref<CourseTaskPublishPreview | null>(null)
const loading = ref(false)
const publishing = ref(false)
const error = ref('')

const canConfirm = computed(
  () => Boolean(preview.value?.canPublish) && !loading.value && !publishing.value,
)

let previewSeq = 0
let abortController: AbortController | null = null

function abortPreview() {
  abortController?.abort()
  abortController = null
}

async function loadPreview() {
  abortPreview()
  if (!props.open || !props.courseId || !props.taskId) return
  const cid = props.courseId
  const tid = props.taskId
  const seq = ++previewSeq
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  error.value = ''
  preview.value = null
  try {
    const data = await fetchTaskPublishPreviewApi(cid, tid, controller.signal)
    if (seq !== previewSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    preview.value = data
  } catch (err) {
    if (seq !== previewSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    if (isApiError(err) && err.kind === 'canceled') return
    error.value = err instanceof Error && err.message ? err.message : '加载发布预览失败'
  } finally {
    if (seq === previewSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

onBeforeUnmount(() => {
  abortPreview()
  previewSeq += 1
})

async function confirmPublish() {
  if (!preview.value || !canConfirm.value) return
  publishing.value = true
  error.value = ''
  try {
    const published = await publishCourseTaskApi(
      props.courseId,
      props.taskId,
      preview.value.version,
    )
    emit('update:open', false)
    emit('published', published)
  } catch (err) {
    if (isApiError(err) && err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      const msg = err.message || '任务版本已变更，请重新加载预览后再确认发布。'
      error.value = msg
      emit('conflict', msg)
    } else if (
      isApiError(err) &&
      (err.businessCode === COURSE_TASK_PUBLISH_NOT_READY_CODE ||
        err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE)
    ) {
      error.value = err.message || '当前不满足发布条件，请刷新核对。'
      await loadPreview()
    } else {
      error.value = err instanceof Error && err.message ? err.message : '确认发布失败'
    }
  } finally {
    publishing.value = false
  }
}

watch(
  () => [props.open, props.courseId, props.taskId],
  ([isOpen]) => {
    if (isOpen) {
      loadPreview()
    } else {
      abortPreview()
      previewSeq += 1
      error.value = ''
      preview.value = null
      loading.value = false
    }
  },
  { immediate: true },
)
</script>

<template>
  <Sheet :open="open" @update:open="emit('update:open', $event)">
    <SheetContent
      side="right"
      close-label="关闭发布预览"
      class="flex w-full max-w-2xl flex-col overflow-y-auto bg-card p-6 text-card-foreground sm:max-w-2xl"
    >
      <div
        class="flex flex-col gap-1.5 border-b border-border pb-4"
        data-testid="publish-preview-dialog"
      >
        <SheetTitle class="flex items-center gap-2">
          <Send class="size-4 text-primary" />
          <span>确认发布教学任务</span>
        </SheetTitle>
        <SheetDescription>
          请核对目标课程、教学班、发布范围、截止时间及全部关联知识点；确认后将立即向当前符合条件的在课学生生成个人分配。
        </SheetDescription>
      </div>

      <div v-if="loading" class="space-y-3 py-6" data-testid="publish-preview-loading">
        <div class="h-16 animate-pulse rounded-lg bg-muted/50" />
        <div class="h-24 animate-pulse rounded-lg bg-muted/40" />
      </div>

      <template v-else>
        <Alert v-if="error" variant="destructive" data-testid="publish-preview-error">
          <AlertCircle />
          <AlertTitle>无法完成发布</AlertTitle>
          <AlertDescription>{{ error }}</AlertDescription>
        </Alert>

        <div v-if="preview" class="flex flex-col gap-4 text-sm">
          <!-- Prominent course / class / scope / deadline summary -->
          <div
            class="grid gap-3 rounded-lg border border-primary/25 bg-primary/5 p-4 sm:grid-cols-2"
          >
            <div>
              <p class="text-[11px] text-muted-foreground">目标课程与教学班</p>
              <p class="mt-0.5 font-semibold text-foreground" data-testid="preview-course-target">
                {{ preview.courseName }} · {{ preview.className }}
              </p>
              <p class="text-xs text-muted-foreground">
                {{ formatCourseSemester(preview.academicYear, preview.term) }}
              </p>
            </div>
            <div>
              <p class="text-[11px] text-muted-foreground">发布范围</p>
              <p
                class="mt-0.5 flex items-center gap-1.5 font-semibold text-foreground"
                data-testid="preview-scope"
              >
                <Users class="size-4 text-primary" />
                <span>全体在课且启用学生（当前 {{ preview.eligibleStudentCount }} 人）</span>
              </p>
              <p class="text-xs text-muted-foreground">
                {{ formatTaskRequirement(preview.requirement) }} ·
                {{ formatTaskCompletionMode(preview.completionMode) }} ·
                {{ formatTaskType(preview.taskType) }} ·
                {{ formatTaskPriority(preview.priority) }}
              </p>
            </div>
            <div class="sm:col-span-2">
              <p class="text-[11px] text-muted-foreground">截止时间</p>
              <p class="mt-0.5 font-semibold text-foreground" data-testid="preview-due-at">
                {{ formatUtcToBeijingMinute(preview.dueAt) }}
              </p>
              <p v-if="preview.dueAt" class="text-[11px] text-muted-foreground">
                包含所选分钟的全部时间（下一分钟 00 秒起判逾期）。
              </p>
            </div>
          </div>

          <!-- Blocking reasons -->
          <Alert
            v-if="preview.blockingReasons.length > 0"
            variant="destructive"
            data-testid="publish-blockers"
          >
            <AlertTriangle />
            <AlertTitle>尚不满足发布条件，请先修正</AlertTitle>
            <AlertDescription>
              <ul class="mt-1 list-disc space-y-1 pl-4 text-xs">
                <li v-for="(b, idx) in preview.blockingReasons" :key="`${b.code}-${idx}`">
                  {{ b.message }}
                </li>
              </ul>
            </AlertDescription>
          </Alert>
          <Alert v-else data-testid="publish-ready-alert">
            <CheckCircle2 />
            <AlertTitle>发布校验已通过</AlertTitle>
            <AlertDescription class="text-xs">
              课程处于进行中，全部关联知识点均为有效状态。点击“确认发布”后将立即生效并记录安全审计。
            </AlertDescription>
          </Alert>

          <Separator />

          <!-- Student-facing preview -->
          <div class="flex flex-col gap-2">
            <p class="text-xs font-medium text-muted-foreground">学生可见内容预览</p>
            <h3 class="text-base font-semibold text-foreground">
              {{ preview.title || '（未填写标题）' }}
            </h3>
            <p
              class="whitespace-pre-wrap rounded-md border border-border bg-muted/20 p-3 text-xs leading-relaxed text-foreground"
            >
              {{ preview.instructions || '（未填写任务说明）' }}
            </p>
            <p v-if="preview.learningObjective" class="text-xs text-muted-foreground">
              学习目标：{{ preview.learningObjective }}
            </p>
          </div>

          <!-- Knowledge points -->
          <div class="flex flex-col gap-2">
            <p class="text-xs font-medium text-muted-foreground">
              关联知识点（{{ preview.knowledgePoints.length }}）
            </p>
            <div v-if="preview.knowledgePoints.length > 0" class="flex flex-wrap gap-1.5">
              <Badge
                v-for="kp in preview.knowledgePoints"
                :key="kp.id"
                :variant="kp.status === 'ARCHIVED' ? 'destructive' : 'outline'"
                class="text-[11px]"
              >
                {{ kp.fullPath }}{{ kp.status === 'ARCHIVED' ? '（已停用·阻断发布）' : '' }}
              </Badge>
            </div>
            <p v-else class="text-xs text-destructive">未关联任何知识点。</p>
          </div>
        </div>
      </template>

      <div
        class="mt-4 flex flex-col-reverse gap-2 border-t border-border pt-4 sm:flex-row sm:justify-end"
      >
        <Button
          type="button"
          variant="outline"
          :disabled="publishing"
          @click="emit('update:open', false)"
        >
          返回修改
        </Button>
        <Button
          type="button"
          :disabled="!canConfirm"
          data-testid="confirm-publish-btn"
          @click="confirmPublish"
        >
          <Loader2 v-if="publishing" class="animate-spin" />
          <Send v-else />
          <span>{{ publishing ? '发布中...' : '确认发布' }}</span>
        </Button>
      </div>
    </SheetContent>
  </Sheet>
</template>

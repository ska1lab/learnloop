<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { AlertCircle, History, Loader2, X } from 'lucide-vue-next'
import { fetchCourseTaskDetailApi } from '@/api/courseTasks'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  formatTaskEventType,
  formatTaskStatus,
  type CourseTaskDetail,
  type CourseTaskEvent,
} from '@/types/courseTask'
import { formatUtcToBeijingMinute } from '@/utils/date'

const props = defineProps<{
  open: boolean
  courseId: string
  taskId: string
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()

const detail = ref<CourseTaskDetail | null>(null)
const loading = ref(false)
const error = ref('')
let loadSeq = 0

const FIELD_LABELS: Record<string, string> = {
  title: '标题',
  taskType: '任务类型',
  instructions: '任务说明',
  learningObjective: '学习目标',
  estimatedMinutes: '预计时长（分钟）',
  priority: '优先级',
  requirement: '完成要求',
  dueAt: '截止时间',
  withdrawnAt: '撤回时间',
  status: '任务状态',
  completedCount: '完成人数',
  assignedCount: '分配人数',
}

const events = computed<CourseTaskEvent[]>(() => detail.value?.events ?? [])

function fieldLabel(key: string): string {
  return FIELD_LABELS[key] ?? key
}

function formatValue(key: string, value: unknown): string {
  if (value === null || value === undefined || value === '') return '（空）'
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (typeof value === 'string') {
    if (
      (key === 'dueAt' || key === 'withdrawnAt' || key === 'occurredAt') &&
      /^\d{4}-\d{2}-\d{2}T/.test(value)
    ) {
      return formatUtcToBeijingMinute(value)
    }
    if (key === 'status') return formatTaskStatus(value as never)
    return value
  }
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

function changedFields(event: CourseTaskEvent): Array<{
  key: string
  label: string
  before: string
  after: string
}> {
  const keys = new Set<string>([
    ...Object.keys(event.beforeData ?? {}),
    ...Object.keys(event.afterData ?? {}),
  ])
  return Array.from(keys).map((key) => ({
    key,
    label: fieldLabel(key),
    before: formatValue(key, event.beforeData?.[key]),
    after: formatValue(key, event.afterData?.[key]),
  }))
}

function close() {
  emit('update:open', false)
}

async function loadDetail() {
  if (!props.open || !props.courseId || !props.taskId) return
  const cid = props.courseId
  const tid = props.taskId
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  detail.value = null
  try {
    const data = await fetchCourseTaskDetailApi(cid, tid)
    if (seq !== loadSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    detail.value = data
  } catch (err) {
    if (seq !== loadSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    error.value =
      err instanceof Error && err.message ? err.message : '加载任务变更记录失败，请稍后重试'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

watch(
  () => [props.open, props.courseId, props.taskId] as const,
  ([isOpen]) => {
    if (isOpen) {
      void loadDetail()
    } else {
      loadSeq += 1
      detail.value = null
      loading.value = false
      error.value = ''
    }
  },
  { immediate: true },
)
</script>

<template>
  <div
    v-if="open"
    class="fixed inset-0 z-50 flex justify-end bg-black/40"
    role="dialog"
    aria-modal="true"
    aria-label="任务变更记录"
    data-testid="task-history-drawer"
  >
    <div
      class="flex h-full w-full max-w-2xl flex-col gap-4 overflow-y-auto border-l border-border bg-card p-5 text-card-foreground shadow-xl"
    >
      <div class="flex items-start justify-between gap-3 border-b border-border pb-3">
        <div class="flex flex-col gap-1">
          <h2 class="flex items-center gap-2 text-base font-semibold text-foreground">
            <History class="size-4 text-primary" />
            <span>任务变更记录</span>
          </h2>
          <p v-if="detail" class="text-xs text-muted-foreground">
            {{ detail.title || '未命名任务' }} · {{ formatTaskStatus(detail.status) }} · v{{
              detail.version
            }}
          </p>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-7 px-2"
          aria-label="关闭变更记录"
          @click="close"
        >
          <X class="size-3.5" />
        </Button>
      </div>

      <div
        v-if="loading"
        class="flex items-center gap-2 py-6 text-xs text-muted-foreground"
        data-testid="task-history-loading"
      >
        <Loader2 class="size-4 animate-spin" />
        <span>正在加载变更记录…</span>
      </div>

      <Alert v-else-if="error" variant="destructive" data-testid="task-history-error">
        <AlertCircle />
        <AlertTitle>加载变更记录失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ error }}</span>
          <Button type="button" variant="outline" size="sm" class="h-7 text-xs" @click="loadDetail"
            >重试</Button
          >
        </AlertDescription>
      </Alert>

      <template v-else-if="detail">
        <div
          v-if="detail.status === 'WITHDRAWN'"
          class="rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-xs"
          data-testid="task-history-withdrawn-alert"
        >
          <span class="font-medium text-foreground">任务已撤回：</span>
          <span class="text-muted-foreground">
            {{
              formatUtcToBeijingMinute(detail.withdrawnAt)
            }}；撤回后学生端不可见且不能直接重新发布，如需继续请复制为新草稿。
          </span>
        </div>

        <div
          v-if="events.length === 0"
          class="rounded-lg border border-dashed border-border py-8 text-center text-xs text-muted-foreground"
          data-testid="task-history-empty"
        >
          暂无变更记录。
        </div>

        <div v-else class="flex flex-col gap-3">
          <div
            v-for="event in events"
            :key="event.id"
            class="rounded-lg border border-border p-3 text-xs"
            :data-testid="`task-history-event-${event.id}`"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex flex-wrap items-center gap-2">
                <Badge variant="outline" class="h-5 px-2 text-[11px]">
                  {{ formatTaskEventType(event.eventType) }}
                </Badge>
                <span class="text-muted-foreground">版本 v{{ event.taskVersion }}</span>
              </div>
              <span class="text-[11px] text-muted-foreground">
                {{ formatUtcToBeijingMinute(event.occurredAt) }}
              </span>
            </div>
            <div class="mt-1.5 text-[11px] text-muted-foreground">
              操作者：{{ event.actor?.realName || '—' }}（{{ event.actor?.username || '—' }}）
            </div>
            <div
              v-if="event.reason"
              class="mt-1.5 whitespace-pre-wrap rounded-md bg-muted/40 p-2 text-[11px] text-foreground"
            >
              <span class="font-medium">原因：</span>{{ event.reason }}
            </div>
            <div v-if="changedFields(event).length > 0" class="mt-2 overflow-x-auto">
              <table class="w-full text-left text-[11px]">
                <thead class="text-muted-foreground">
                  <tr>
                    <th class="py-1 pr-2 font-medium">字段</th>
                    <th class="py-1 pr-2 font-medium">变更前</th>
                    <th class="py-1 font-medium">变更后</th>
                  </tr>
                </thead>
                <tbody class="divide-y divide-border">
                  <tr v-for="row in changedFields(event)" :key="row.key">
                    <td class="py-1 pr-2 align-top font-medium text-foreground">{{ row.label }}</td>
                    <td class="py-1 pr-2 align-top whitespace-pre-wrap text-muted-foreground">
                      {{ row.before }}
                    </td>
                    <td class="py-1 align-top whitespace-pre-wrap text-foreground">
                      {{ row.after }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

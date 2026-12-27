<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Loader2, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-vue-next'
import { fetchCourseAnalyticsStudentDetailApi } from '@/api/courseAnalytics'
import AnalyticsMetaBar from '@/components/courses/analytics/AnalyticsMetaBar.vue'
import AnalyticsRatioBar from '@/components/courses/analytics/AnalyticsRatioBar.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { COURSE_STATUS_NOT_ALLOWED_CODE } from '@/types/course'
import {
  COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE,
  formatAnalyticsAccountStatus,
  formatAnalyticsMemberStatus,
  type CourseAnalyticsStudentDetail,
} from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

type DetailErrorKind =
  'forbidden' | 'batch_unavailable' | 'course_status' | 'service_unavailable' | 'other' | null

const props = defineProps<{
  courseId: string
  userId: string | null
}>()

const emit = defineEmits<{
  close: []
  forbidden: [message: string]
}>()

const loading = ref(false)
const errorKind = ref<DetailErrorKind>(null)
const errorMessage = ref('')
const detail = ref<CourseAnalyticsStudentDetail | null>(null)

let requestSeq = 0
let abortController: AbortController | null = null

function classifyError(err: unknown): DetailErrorKind {
  if (!isApiError(err)) return 'other'
  if (err.kind === 'forbidden' || err.httpStatus === 403 || err.code === 403) return 'forbidden'
  if (err.businessCode === COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE) return 'batch_unavailable'
  if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) return 'course_status'
  if (err.kind === 'service_unavailable' || err.httpStatus === 503 || err.code === 503) {
    return 'service_unavailable'
  }
  return 'other'
}

function resetDetail() {
  abortController?.abort()
  abortController = null
  requestSeq += 1
  loading.value = false
  errorKind.value = null
  errorMessage.value = ''
  detail.value = null
}

async function loadDetail() {
  const cid = props.courseId
  const uid = props.userId
  if (!cid || !uid) return
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
  errorKind.value = null
  errorMessage.value = ''
  detail.value = null
  try {
    const res = await fetchCourseAnalyticsStudentDetailApi(cid, uid, controller.signal)
    if (seq !== requestSeq || props.userId !== uid || props.courseId !== cid) return
    detail.value = res
  } catch (err) {
    if (seq !== requestSeq || props.userId !== uid || props.courseId !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    const kind = classifyError(err)
    errorKind.value = kind
    if (kind === 'forbidden') {
      const message = err instanceof Error && err.message ? err.message : '无权访问该学生明细'
      errorMessage.value = message
      emit('forbidden', message)
      return
    }
    if (kind === 'batch_unavailable') {
      errorMessage.value = '该课程统计批次暂不可用：归档学情快照尚未接入，不展示实时值。'
    } else if (kind === 'course_status') {
      errorMessage.value = '当前课程状态不提供学情统计。'
    } else if (kind === 'service_unavailable') {
      errorMessage.value = '学情服务暂不可用，请稍后重试。'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载学生学情明细失败，请稍后重试'
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function handleOpenChange(open: boolean) {
  if (!open) {
    emit('close')
  }
}

function formatTaskTypeLabel(taskType: string | null): string {
  const map: Record<string, string> = {
    PREVIEW: '预习',
    STUDY: '学习',
    REVIEW: '复习',
    PRACTICE: '练习',
    OTHER: '其他',
  }
  return taskType ? (map[taskType] ?? taskType) : '—'
}

function formatPriorityLabel(priority: string | null): string {
  const map: Record<string, string> = { NORMAL: '普通', IMPORTANT: '重要', URGENT: '紧急' }
  return priority ? (map[priority] ?? priority) : '—'
}

const pendingTasks = computed(() => detail.value?.pendingRequiredTasks ?? [])
const recordedTasks = computed(() => detail.value?.recordedTasks ?? [])

watch(
  [() => props.courseId, () => props.userId],
  ([cid, uid]) => {
    resetDetail()
    if (cid && uid) {
      void loadDetail()
    }
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  resetDetail()
})
</script>

<template>
  <Sheet :open="props.userId !== null" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭学生明细"
      class="w-full max-w-xl bg-background text-foreground sm:w-[520px]"
    >
      <div class="flex h-full flex-col" data-testid="analytics-student-detail-sheet">
        <div class="flex flex-col gap-1 border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="text-base font-semibold">学生学情明细</SheetTitle>
          <SheetDescription class="text-xs text-muted-foreground">
            仅展示本课程任务执行与完成事实，不包含私人笔记、问答、错题或完整查看日志。
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <div
            v-if="loading"
            class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            data-testid="analytics-student-detail-loading"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载学生明细…</span>
          </div>

          <Alert
            v-else-if="errorKind && errorKind !== 'forbidden'"
            :variant="
              errorKind === 'service_unavailable' || errorKind === 'other'
                ? 'destructive'
                : 'default'
            "
            data-testid="analytics-student-detail-error"
          >
            <AlertCircle v-if="errorKind === 'service_unavailable' || errorKind === 'other'" />
            <ShieldAlert v-else />
            <AlertTitle>
              {{
                errorKind === 'batch_unavailable'
                  ? '统计批次暂不可用'
                  : errorKind === 'course_status'
                    ? '当前课程状态无学情统计'
                    : errorKind === 'service_unavailable'
                      ? '服务暂不可用'
                      : '加载失败'
              }}
            </AlertTitle>
            <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
              <span>{{ errorMessage }}</span>
              <Button
                v-if="errorKind === 'service_unavailable' || errorKind === 'other'"
                type="button"
                variant="outline"
                size="sm"
                class="h-7 text-xs"
                @click="loadDetail"
              >
                <RefreshCw class="size-3" />
                重试
              </Button>
            </AlertDescription>
          </Alert>

          <div v-else-if="detail" class="flex flex-col gap-4">
            <AnalyticsMetaBar :meta="detail.meta" />

            <div class="flex flex-wrap items-start justify-between gap-2">
              <div>
                <h3 class="text-lg font-semibold text-foreground">
                  {{ detail.realName || '—' }}
                  <span class="ml-1 text-xs font-normal text-muted-foreground">
                    {{ detail.username || detail.userId }}
                  </span>
                </h3>
                <p class="mt-0.5 text-xs text-muted-foreground">
                  {{ detail.className || '—' }}
                </p>
              </div>
              <div class="flex flex-wrap items-center gap-1">
                <Badge variant="outline">
                  {{ formatAnalyticsMemberStatus(detail.memberStatus) }}
                </Badge>
                <Badge :variant="detail.accountStatus === 'ENABLED' ? 'secondary' : 'destructive'">
                  {{ formatAnalyticsAccountStatus(detail.accountStatus) }}
                </Badge>
                <Badge
                  :variant="detail.includedInCurrentStats ? 'default' : 'outline'"
                  data-testid="analytics-student-detail-included"
                >
                  {{ detail.includedInCurrentStats ? '计入当前统计' : '未计入当前统计' }}
                </Badge>
              </div>
            </div>

            <template v-if="detail.includedInCurrentStats">
              <div class="grid gap-3 sm:grid-cols-2">
                <div class="rounded-lg border border-border bg-muted/10 p-3">
                  <p class="mb-1 text-xs text-muted-foreground">必做完成率（任务人次）</p>
                  <AnalyticsRatioBar
                    :ratio="detail.requiredCompletion"
                    unit="人次"
                    test-id="student-detail-required-ratio"
                  />
                </div>
                <div class="rounded-lg border border-border bg-muted/10 p-3">
                  <p class="mb-1 text-xs text-muted-foreground">选做 / 历史补学（单列）</p>
                  <p class="text-xs text-foreground" data-testid="student-detail-optional-history">
                    选做已完成 {{ detail.optionalCompletedCount ?? 0 }} / 已分配
                    {{ detail.optionalAssignedCount ?? 0 }} 项
                  </p>
                  <p class="mt-1 text-xs text-muted-foreground">
                    历史补学 {{ detail.historicalAssignedCount ?? 0 }} 项，不计入必做完成率与逾期
                  </p>
                </div>
              </div>

              <div v-if="detail.deadlines" class="rounded-lg border border-border p-3">
                <div class="mb-2 flex items-center justify-between gap-2">
                  <h4 class="text-sm font-medium text-foreground">已截止必做指标</h4>
                  <span class="text-[11px] text-muted-foreground">
                    到期必做人次 {{ detail.deadlines.denominator }}，截止分钟仍算按时
                  </span>
                </div>
                <div class="grid gap-3 sm:grid-cols-2">
                  <AnalyticsRatioBar
                    :ratio="detail.deadlines.onTime"
                    label="按时完成"
                    unit="人次"
                  />
                  <AnalyticsRatioBar
                    :ratio="detail.deadlines.overdueCompleted"
                    label="逾期完成"
                    unit="人次"
                  />
                  <AnalyticsRatioBar
                    :ratio="detail.deadlines.overdueIncomplete"
                    label="逾期未完成"
                    unit="人次"
                  />
                  <AnalyticsRatioBar
                    :ratio="detail.deadlines.dueCompleted"
                    label="已截止完成率"
                    unit="人次"
                  />
                </div>
              </div>

              <div class="rounded-lg border border-border">
                <div
                  class="flex items-center justify-between gap-2 border-b border-border px-3 py-2"
                >
                  <h4 class="text-sm font-medium text-foreground">待完成必做任务</h4>
                  <span class="text-[11px] text-muted-foreground"
                    >{{ pendingTasks.length }} 项</span
                  >
                </div>
                <div
                  v-if="pendingTasks.length === 0"
                  class="px-3 py-6 text-center text-xs text-muted-foreground"
                  data-testid="student-detail-pending-empty"
                >
                  暂无待完成必做任务。
                </div>
                <table
                  v-else
                  class="w-full text-left text-xs"
                  data-testid="student-detail-pending-table"
                >
                  <thead class="bg-muted/30 text-muted-foreground">
                    <tr>
                      <th class="px-3 py-2 font-medium">任务</th>
                      <th class="px-3 py-2 font-medium">类型 / 优先级</th>
                      <th class="px-3 py-2 font-medium">当前截止</th>
                      <th class="px-3 py-2 font-medium">状态</th>
                    </tr>
                  </thead>
                  <tbody class="divide-y divide-border">
                    <tr
                      v-for="task in pendingTasks"
                      :key="task.taskId"
                      :data-testid="`student-detail-pending-${task.taskId}`"
                    >
                      <td class="px-3 py-2">{{ task.title || '未命名任务' }}</td>
                      <td class="px-3 py-2 text-muted-foreground">
                        {{ formatTaskTypeLabel(task.taskType) }} ·
                        {{ formatPriorityLabel(task.priority) }}
                      </td>
                      <td class="px-3 py-2 text-muted-foreground">
                        {{ formatUtcToBeijingMinute(task.dueAt) }}
                      </td>
                      <td class="px-3 py-2">
                        <Badge v-if="task.overdue" variant="destructive">已逾期</Badge>
                        <span v-else class="text-muted-foreground">未逾期</span>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </template>

            <template v-else>
              <Alert data-testid="student-detail-historical-alert">
                <ShieldCheck />
                <AlertTitle>非当前有效学生，不计入当前统计</AlertTitle>
                <AlertDescription>
                  该成员已退出、被移除，或账号已禁用/删除。以下仅展示其已记录的分配与完成事实，不计入当前必做完成率、逾期指标或选做参与率。
                </AlertDescription>
              </Alert>

              <div class="rounded-lg border border-border">
                <div
                  class="flex items-center justify-between gap-2 border-b border-border px-3 py-2"
                >
                  <h4 class="text-sm font-medium text-foreground">已记录任务事实</h4>
                  <span class="text-[11px] text-muted-foreground"
                    >{{ recordedTasks.length }} 项</span
                  >
                </div>
                <div
                  v-if="recordedTasks.length === 0"
                  class="px-3 py-6 text-center text-xs text-muted-foreground"
                  data-testid="student-detail-recorded-empty"
                >
                  暂无已记录的任务分配事实。
                </div>
                <div v-else class="overflow-x-auto">
                  <table
                    class="w-full text-left text-xs"
                    data-testid="student-detail-recorded-table"
                  >
                    <thead class="bg-muted/30 text-muted-foreground">
                      <tr>
                        <th class="px-3 py-2 font-medium">任务</th>
                        <th class="px-3 py-2 font-medium">分配范围</th>
                        <th class="px-3 py-2 font-medium">当前截止</th>
                        <th class="px-3 py-2 font-medium">完成事实</th>
                      </tr>
                    </thead>
                    <tbody class="divide-y divide-border">
                      <tr
                        v-for="task in recordedTasks"
                        :key="task.taskId"
                        :data-testid="`student-detail-recorded-${task.taskId}`"
                      >
                        <td class="px-3 py-2">{{ task.title || '未命名任务' }}</td>
                        <td class="px-3 py-2 text-muted-foreground">
                          {{
                            task.assignmentScope === 'HISTORICAL'
                              ? '历史补学'
                              : task.assignmentScope === 'OPTIONAL'
                                ? '选做'
                                : '必做'
                          }}
                        </td>
                        <td class="px-3 py-2 text-muted-foreground">
                          {{ formatUtcToBeijingMinute(task.dueAt) }}
                        </td>
                        <td class="px-3 py-2">
                          <template v-if="task.completed">
                            <span class="text-primary">已完成</span>
                            <span
                              v-if="task.completedAt"
                              class="ml-1 text-[11px] text-muted-foreground"
                            >
                              {{ formatUtcToBeijingMinute(task.completedAt) }}
                            </span>
                          </template>
                          <span v-else class="text-muted-foreground">未完成</span>
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>
            </template>
          </div>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

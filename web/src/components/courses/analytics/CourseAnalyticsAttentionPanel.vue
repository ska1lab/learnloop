<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Eye, ListChecks, RefreshCw } from 'lucide-vue-next'
import { fetchCourseAnalyticsAttentionApi } from '@/api/courseAnalytics'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import {
  formatAnalyticsRatioPercent,
  type AnalyticsAttentionRelatedTask,
  type AnalyticsAttentionRule,
  type CourseAnalyticsAttention,
} from '@/types/courseAnalytics'
import { formatTaskPriority, formatTaskType } from '@/types/courseTask'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  snapshotId: string | null
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const loading = ref(false)
const errorMessage = ref('')
const attention = ref<CourseAnalyticsAttention | null>(null)

let requestSeq = 0
let abortController: AbortController | null = null

const summaryLine = computed(() => {
  if (!attention.value) return ''
  return `统计时点批次内当前有效学生 ${attention.value.activeStudentCount} 人，命中固定阈值线索 ${attention.value.items.length} 人；规则版本 ${attention.value.ruleVersion}。`
})

function ruleEvidence(rule: AnalyticsAttentionRule): string[] {
  const parts: string[] = []
  if (rule.overdueRequiredCount !== null && rule.overdueRequiredCount !== undefined) {
    parts.push(`逾期未完成必做 ${rule.overdueRequiredCount} 项`)
  }
  if (
    rule.dueRequiredDenominator !== null &&
    rule.dueRequiredDenominator !== undefined &&
    rule.dueCompletedCount !== null &&
    rule.dueCompletedCount !== undefined
  ) {
    parts.push(
      `已截止必做完成 ${rule.dueCompletedCount}/${rule.dueRequiredDenominator} 人次（${formatAnalyticsRatioPercent(rule.dueCompletion)}，低于 60%）`,
    )
  }
  if (rule.joinedAt) {
    parts.push(`入课时间 ${formatUtcToBeijingMinute(rule.joinedAt)}`)
  }
  if (rule.sevenDaysBeforeAsOf) {
    parts.push(`满 7 天对照时点 ${formatUtcToBeijingMinute(rule.sevenDaysBeforeAsOf)}`)
  }
  return parts
}

function taskMetaLine(task: AnalyticsAttentionRelatedTask): string {
  const parts = [formatTaskType(task.taskType), formatTaskPriority(task.priority)]
  if (task.dueAt) parts.push(`截止 ${formatUtcToBeijingMinute(task.dueAt)}`)
  else parts.push('无截止时间')
  return parts.join(' · ')
}

async function loadAttention() {
  const cid = props.courseId
  const snapshotId = props.snapshotId ?? null
  if (!cid) return
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  try {
    const res = await fetchCourseAnalyticsAttentionApi(cid, {
      snapshotId,
      signal: controller.signal,
    })
    if (seq !== requestSeq || props.courseId !== cid || (props.snapshotId ?? null) !== snapshotId) {
      return
    }
    attention.value = res
  } catch (err) {
    if (seq !== requestSeq || props.courseId !== cid || (props.snapshotId ?? null) !== snapshotId) {
      return
    }
    if (isApiError(err) && err.kind === 'canceled') return
    attention.value = null
    if (
      isApiError(err) &&
      (err.kind === 'forbidden' || err.httpStatus === 403 || err.code === 403)
    ) {
      const message = err.message || '无权查看该课程的待关注线索'
      errorMessage.value = message
      emit('forbidden', message)
      return
    }
    if (isApiError(err) && err.businessCode === 200601) {
      errorMessage.value = '该统计批次暂不可用，无法展示待关注线索。'
    } else if (isApiError(err) && err.kind === 'service_unavailable') {
      errorMessage.value = '待关注线索服务暂不可用，请稍后重试。'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载待关注线索失败，请稍后重试'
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

watch(
  [() => props.courseId, () => props.snapshotId],
  () => {
    void loadAttention()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  abortController?.abort()
  abortController = null
  requestSeq += 1
})
</script>

<template>
  <Card data-testid="analytics-attention-panel">
    <CardHeader class="pb-2">
      <div class="flex flex-wrap items-start justify-between gap-2">
        <div class="flex flex-col gap-1">
          <CardTitle class="flex items-center gap-2 text-base">
            <ListChecks class="size-4 text-primary" />
            <span>待关注线索</span>
          </CardTitle>
          <CardDescription class="text-xs">
            {{
              summaryLine
            }}仅按固定阈值列出可核对的学习行为线索，不做评价或预测；只读查询，不写提醒、不修改学生数据。
          </CardDescription>
        </div>
        <Button
          type="button"
          variant="outline"
          size="sm"
          class="h-7 text-xs"
          :disabled="loading"
          data-testid="analytics-attention-refresh"
          @click="loadAttention"
        >
          <RefreshCw :class="loading ? 'animate-spin' : 'size-3'" />
          刷新线索
        </Button>
      </div>
    </CardHeader>
    <CardContent>
      <Alert v-if="errorMessage" variant="destructive" data-testid="analytics-attention-error">
        <AlertCircle />
        <AlertTitle>加载待关注线索失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ errorMessage }}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            class="h-7 text-xs"
            @click="loadAttention"
          >
            <RefreshCw class="size-3" />
            重试
          </Button>
        </AlertDescription>
      </Alert>
      <div
        v-else-if="loading && !attention"
        class="flex items-center gap-2 py-8 text-xs text-muted-foreground"
        data-testid="analytics-attention-loading"
      >
        <RefreshCw class="size-3.5 animate-spin" />
        <span>正在加载待关注线索…</span>
      </div>
      <div
        v-else-if="attention && attention.items.length === 0"
        class="rounded-lg border border-dashed border-border py-10 text-center text-xs text-muted-foreground"
        data-testid="analytics-attention-empty"
      >
        当前批次没有命中固定阈值的学生线索。
      </div>
      <div v-else-if="attention" class="flex flex-col gap-3" data-testid="analytics-attention-list">
        <div
          v-for="item in attention.items"
          :key="item.userId"
          class="flex flex-col gap-3 rounded-lg border border-border p-3"
          :data-testid="`analytics-attention-item-${item.userId}`"
        >
          <div class="flex flex-wrap items-center gap-2">
            <span class="text-sm font-medium text-foreground">{{ item.realName || '—' }}</span>
            <span class="text-xs text-muted-foreground">
              {{ item.username || item.userId }}
              <template v-if="item.className"> · {{ item.className }}</template>
            </span>
            <Badge
              v-for="rule in item.rules"
              :key="rule.code"
              variant="outline"
              class="h-5 px-1.5 text-[10px]"
              :data-testid="`analytics-attention-rule-${item.userId}-${rule.code}`"
            >
              {{ rule.label }}
            </Badge>
          </div>
          <div class="flex flex-col gap-2">
            <div
              v-for="rule in item.rules"
              :key="rule.code"
              class="rounded-md border border-border/70 bg-muted/20 p-2.5"
              :data-rule-code="rule.code"
              :data-testid="`analytics-attention-rule-detail-${item.userId}-${rule.code}`"
            >
              <div class="flex flex-wrap items-center gap-2 text-xs font-medium text-foreground">
                <span>{{ rule.label }}</span>
                <code class="text-[10px] text-muted-foreground">{{ rule.code }}</code>
              </div>
              <p
                v-if="ruleEvidence(rule).length > 0"
                class="mt-1 text-[11px] leading-relaxed text-muted-foreground"
                :data-testid="`analytics-attention-evidence-${item.userId}-${rule.code}`"
              >
                {{ ruleEvidence(rule).join('；') }}
              </p>
              <div
                v-if="rule.relatedTasks.length > 0"
                class="mt-2 overflow-x-auto rounded border border-border/70"
              >
                <table class="w-full text-left text-[11px]">
                  <thead class="border-b border-border/70 bg-muted/30 text-muted-foreground">
                    <tr>
                      <th class="px-2 py-1.5 font-medium">相关任务</th>
                      <th class="px-2 py-1.5 font-medium">任务属性</th>
                      <th class="px-2 py-1.5 font-medium">分配时间</th>
                      <th class="px-2 py-1.5 font-medium">最近查看</th>
                      <th class="px-2 py-1.5 font-medium">线索状态</th>
                    </tr>
                  </thead>
                  <tbody class="divide-y divide-border/70">
                    <tr
                      v-for="task in rule.relatedTasks"
                      :key="task.taskId"
                      :data-testid="`analytics-attention-task-${item.userId}-${rule.code}-${task.taskId}`"
                    >
                      <td class="px-2 py-1.5 text-foreground">
                        {{ task.title || '未命名任务' }}
                      </td>
                      <td class="px-2 py-1.5 text-muted-foreground">
                        {{ taskMetaLine(task) }}
                      </td>
                      <td class="px-2 py-1.5 text-muted-foreground">
                        {{ task.assignedAt ? formatUtcToBeijingMinute(task.assignedAt) : '—' }}
                      </td>
                      <td class="px-2 py-1.5 text-muted-foreground">
                        {{
                          task.lastViewedAt ? formatUtcToBeijingMinute(task.lastViewedAt) : '未查看'
                        }}
                      </td>
                      <td class="px-2 py-1.5">
                        <Badge
                          v-if="task.overdue"
                          variant="destructive"
                          class="h-4 px-1.5 text-[10px]"
                        >
                          逾期未完成
                        </Badge>
                        <Badge v-else variant="secondary" class="h-4 px-1.5 text-[10px]">
                          <Eye class="mr-0.5 size-2.5" />
                          待完成
                        </Badge>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </div>
      </div>
    </CardContent>
  </Card>
</template>

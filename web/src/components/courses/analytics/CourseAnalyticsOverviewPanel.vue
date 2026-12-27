<script setup lang="ts">
import { computed } from 'vue'
import { AlertCircle, CheckCircle2, Clock3, Users } from 'lucide-vue-next'
import AnalyticsRatioBar from '@/components/courses/analytics/AnalyticsRatioBar.vue'
import CourseAnalyticsTrendPanel from '@/components/courses/analytics/CourseAnalyticsTrendPanel.vue'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import {
  ANALYTICS_STATUS_DISTRIBUTION_ITEMS,
  type CourseAnalyticsOverview,
} from '@/types/courseAnalytics'

const props = defineProps<{
  overview: CourseAnalyticsOverview
  courseId: string
  snapshotId: string | null
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const statusTotal = computed(() => {
  const dist = props.overview.statusDistribution
  return (
    dist.pendingIncomplete +
    dist.onTimeCompleted +
    dist.overdueCompleted +
    dist.overdueIncomplete +
    dist.noDueCompleted
  )
})

function statusWidth(count: number): number {
  if (statusTotal.value <= 0) return 0
  return Math.round((count / statusTotal.value) * 1000) / 10
}

const deadlineCards = computed(() => {
  const deadlines = props.overview.deadlines
  return [
    { key: 'onTime', label: '按时完成', ratio: deadlines.onTime },
    { key: 'overdueCompleted', label: '逾期完成', ratio: deadlines.overdueCompleted },
    { key: 'overdueIncomplete', label: '逾期未完成', ratio: deadlines.overdueIncomplete },
    { key: 'dueCompleted', label: '已截止完成率', ratio: deadlines.dueCompleted },
  ]
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="analytics-overview-panel">
    <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
      <Card data-testid="overview-active-students">
        <CardHeader class="pb-1">
          <CardDescription class="flex items-center gap-1.5 text-xs">
            <Users class="size-3.5" />
            <span>当前有效学生</span>
          </CardDescription>
        </CardHeader>
        <CardContent class="pt-1">
          <p class="text-2xl font-semibold tabular-nums">{{ overview.activeStudentCount }}</p>
          <p class="mt-0.5 text-[11px] text-muted-foreground">在课且账号启用，不含退出/移除/禁用</p>
        </CardContent>
      </Card>
      <Card data-testid="overview-published-tasks">
        <CardHeader class="pb-1">
          <CardDescription class="flex items-center gap-1.5 text-xs">
            <CheckCircle2 class="size-3.5" />
            <span>已发布任务</span>
          </CardDescription>
        </CardHeader>
        <CardContent class="pt-1">
          <p class="text-2xl font-semibold tabular-nums">{{ overview.publishedTaskCount }}</p>
          <p class="mt-0.5 text-[11px] text-muted-foreground">
            必做 {{ overview.requiredTaskCount }} · 选做
            {{ overview.optionalTaskCount }}（不含撤回）
          </p>
        </CardContent>
      </Card>
      <Card data-testid="overview-required-completion">
        <CardHeader class="pb-1">
          <CardDescription class="text-xs">必做完成率（任务人次）</CardDescription>
        </CardHeader>
        <CardContent class="pt-1">
          <AnalyticsRatioBar
            :ratio="overview.requiredCompletion"
            unit="人次"
            test-id="overview-required-ratio"
          />
        </CardContent>
      </Card>
      <Card data-testid="overview-overdue-students">
        <CardHeader class="pb-1">
          <CardDescription class="flex items-center gap-1.5 text-xs">
            <AlertCircle class="size-3.5" />
            <span>逾期未完成人数（去重）</span>
          </CardDescription>
        </CardHeader>
        <CardContent class="pt-1">
          <p class="text-2xl font-semibold tabular-nums text-destructive">
            {{ overview.deadlines.overdueStudentCount }}
          </p>
          <p class="mt-0.5 text-[11px] text-muted-foreground">至少有一项逾期未完成必做的有效学生</p>
        </CardContent>
      </Card>
    </div>

    <CourseAnalyticsTrendPanel
      :course-id="courseId"
      :snapshot-id="snapshotId"
      @forbidden="emit('forbidden', $event)"
    />

    <div class="grid gap-4 lg:grid-cols-2">
      <Card data-testid="overview-deadlines">
        <CardHeader class="pb-2">
          <CardTitle class="flex items-center gap-2 text-base">
            <Clock3 class="size-4 text-primary" />
            <span>已截止必做指标</span>
          </CardTitle>
          <CardDescription class="text-xs">
            到期必做人次
            {{
              overview.deadlines.denominator
            }}；截止分钟仍算按时，下一分钟起算逾期，按当前任务截止时间实时重算。
          </CardDescription>
        </CardHeader>
        <CardContent class="grid gap-3 sm:grid-cols-2">
          <div
            v-for="item in deadlineCards"
            :key="item.key"
            class="rounded-lg border border-border bg-muted/10 p-3"
            :data-testid="`deadline-${item.key}`"
          >
            <AnalyticsRatioBar :ratio="item.ratio" :label="item.label" unit="人次" />
          </div>
        </CardContent>
      </Card>

      <Card data-testid="overview-status-distribution">
        <CardHeader class="pb-2">
          <CardTitle class="text-base">必做任务状态分布</CardTitle>
          <CardDescription class="text-xs">
            对全部当前有效必做人次形成不重不漏的划分，合计 {{ statusTotal }} 人次。
          </CardDescription>
        </CardHeader>
        <CardContent class="flex flex-col gap-3">
          <div
            v-for="item in ANALYTICS_STATUS_DISTRIBUTION_ITEMS"
            :key="item.key"
            :data-testid="`status-dist-${item.key}`"
          >
            <div class="flex items-center justify-between gap-2 text-xs">
              <span class="text-foreground">{{ item.label }}</span>
              <span class="tabular-nums text-muted-foreground">
                {{ overview.statusDistribution[item.key] }} 人次
              </span>
            </div>
            <div class="mt-1 h-1.5 w-full overflow-hidden rounded-full bg-muted">
              <div
                class="h-full rounded-full bg-primary/80"
                :style="{ width: `${statusWidth(overview.statusDistribution[item.key])}%` }"
              />
            </div>
            <p class="mt-0.5 text-[11px] text-muted-foreground">{{ item.hint }}</p>
          </div>
        </CardContent>
      </Card>
    </div>

    <Card data-testid="overview-low-completion">
      <CardHeader class="pb-2">
        <CardTitle class="text-base">完成率较低的必做任务</CardTitle>
        <CardDescription class="text-xs">
          仅列出分母大于 0 的已发布必做任务，按完成率升序最多 5 项。
        </CardDescription>
      </CardHeader>
      <CardContent>
        <div
          v-if="overview.lowCompletionTasks.length === 0"
          class="rounded-lg border border-dashed border-border py-8 text-center text-xs text-muted-foreground"
          data-testid="overview-low-completion-empty"
        >
          暂无数据：当前没有分母大于 0 的必做任务。
        </div>
        <div v-else class="flex flex-col gap-3">
          <div
            v-for="task in overview.lowCompletionTasks"
            :key="task.taskId"
            class="flex flex-col gap-1 rounded-lg border border-border p-3 sm:flex-row sm:items-center sm:gap-4"
            :data-testid="`low-completion-task-${task.taskId}`"
          >
            <div class="flex min-w-0 flex-1 items-center gap-2">
              <Badge variant="outline" class="h-5 shrink-0 px-1.5 text-[10px]">必做</Badge>
              <span class="truncate text-sm text-foreground">{{ task.title || '未命名任务' }}</span>
            </div>
            <div class="w-full sm:w-56">
              <AnalyticsRatioBar :ratio="task.requiredCompletion" unit="人次" />
            </div>
          </div>
        </div>
      </CardContent>
    </Card>
  </div>
</template>

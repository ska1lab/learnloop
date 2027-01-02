<script setup lang="ts">
import { computed } from 'vue'
import { AlertCircle, CheckCircle2, Clock3, TrendingUp, Users } from 'lucide-vue-next'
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

function statusBarColor(key: string): string {
  switch (key) {
    case 'onTimeCompleted':
    case 'noDueCompleted':
      return 'var(--accent-green)'
    case 'overdueCompleted':
      return 'var(--accent-orange)'
    case 'overdueIncomplete':
      return 'var(--status-bad)'
    default:
      return 'var(--accent-purple)'
  }
}

const deadlineCards = computed(() => {
  const deadlines = props.overview.deadlines
  return [
    { key: 'onTime', label: '按时完成', ratio: deadlines.onTime, color: 'var(--accent-green)' },
    {
      key: 'overdueCompleted',
      label: '逾期完成',
      ratio: deadlines.overdueCompleted,
      color: 'var(--accent-orange)',
    },
    {
      key: 'overdueIncomplete',
      label: '逾期未完成',
      ratio: deadlines.overdueIncomplete,
      color: 'var(--status-bad)',
    },
    {
      key: 'dueCompleted',
      label: '已截止完成率',
      ratio: deadlines.dueCompleted,
      color: 'var(--chart-blue)',
    },
  ]
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="analytics-overview-panel">
    <!-- 4 Fintrack Stat Cards -->
    <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
      <section
        class="flex min-h-[168px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
        data-testid="overview-active-students"
      >
        <div class="flex items-center gap-1.5 text-[14px] text-[var(--ink-2)]">
          <Users
            class="size-[15px] shrink-0"
            style="color: var(--chart-blue)"
            :stroke-width="1.5"
          />
          <span>当前有效学生</span>
        </div>
        <p class="unslop-stat-num mt-3.5 text-foreground">{{ overview.activeStudentCount }}</p>
        <p class="mt-auto pt-3 text-[12px] text-muted-foreground">
          在课且账号启用，不含退出/移除/禁用
        </p>
      </section>

      <section
        class="flex min-h-[168px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
        data-testid="overview-published-tasks"
      >
        <div class="flex items-center gap-1.5 text-[14px] text-[var(--ink-2)]">
          <CheckCircle2
            class="size-[15px] shrink-0"
            style="color: var(--accent-green)"
            :stroke-width="1.5"
          />
          <span>已发布任务</span>
        </div>
        <p class="unslop-stat-num mt-3.5 text-foreground">{{ overview.publishedTaskCount }}</p>
        <p class="mt-auto pt-3 text-[12px] text-muted-foreground tabular-nums">
          必做 {{ overview.requiredTaskCount }} · 选做 {{ overview.optionalTaskCount }}（不含撤回）
        </p>
      </section>

      <section
        class="flex min-h-[168px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
        data-testid="overview-required-completion"
      >
        <div class="flex items-center gap-1.5 text-[14px] text-[var(--ink-2)]">
          <TrendingUp
            class="size-[15px] shrink-0"
            style="color: var(--accent-purple)"
            :stroke-width="1.5"
          />
          <span>必做完成率（任务人次）</span>
        </div>
        <div class="mt-3.5 flex flex-1 flex-col justify-end">
          <AnalyticsRatioBar
            :ratio="overview.requiredCompletion"
            unit="人次"
            large
            test-id="overview-required-ratio"
          />
        </div>
      </section>

      <section
        class="flex min-h-[168px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
        data-testid="overview-overdue-students"
      >
        <div class="flex items-center gap-1.5 text-[14px] text-[var(--ink-2)]">
          <AlertCircle
            class="size-[15px] shrink-0"
            style="color: var(--status-bad)"
            :stroke-width="1.5"
          />
          <span>逾期未完成人数（去重）</span>
        </div>
        <p
          class="unslop-stat-num mt-3.5"
          :class="
            overview.deadlines.overdueStudentCount > 0 ? 'text-status-bad' : 'text-foreground'
          "
        >
          {{ overview.deadlines.overdueStudentCount }}
        </p>
        <p class="mt-auto pt-3 text-[12px] text-muted-foreground">
          至少有一项逾期未完成必做的有效学生
        </p>
      </section>
    </div>

    <CourseAnalyticsTrendPanel
      :course-id="courseId"
      :snapshot-id="snapshotId"
      @forbidden="emit('forbidden', $event)"
    />

    <div class="grid gap-4 lg:grid-cols-2">
      <Card data-testid="overview-deadlines">
        <CardHeader class="pb-1">
          <CardTitle class="flex items-center gap-2 text-[15px] font-medium">
            <Clock3 class="size-4 text-muted-foreground" :stroke-width="1.5" />
            <span>已截止必做指标</span>
          </CardTitle>
          <CardDescription class="text-xs">
            到期必做人次
            {{
              overview.deadlines.denominator
            }}；截止分钟仍算按时，下一分钟起算逾期，按当前任务截止时间实时重算。
          </CardDescription>
        </CardHeader>
        <CardContent class="grid gap-2.5 sm:grid-cols-2">
          <div
            v-for="item in deadlineCards"
            :key="item.key"
            class="rounded-[10px] border border-border bg-surface-column p-3.5"
            :data-testid="`deadline-${item.key}`"
          >
            <AnalyticsRatioBar
              :ratio="item.ratio"
              :label="item.label"
              :bar-color="item.color"
              unit="人次"
            />
          </div>
        </CardContent>
      </Card>

      <Card data-testid="overview-status-distribution">
        <CardHeader class="pb-1">
          <CardTitle class="text-[15px] font-medium">必做任务状态分布</CardTitle>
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
              <span class="font-medium text-foreground">{{ item.label }}</span>
              <span class="text-muted-foreground tabular-nums">
                {{ overview.statusDistribution[item.key] }} 人次
              </span>
            </div>
            <div class="unslop-bar mt-1.5">
              <span
                class="unslop-bar-fill"
                :style="{
                  width: `${statusWidth(overview.statusDistribution[item.key])}%`,
                  '--bar-color': statusBarColor(item.key),
                }"
              />
            </div>
            <p class="mt-1 text-[11px] text-muted-foreground">{{ item.hint }}</p>
          </div>
        </CardContent>
      </Card>
    </div>

    <Card data-testid="overview-low-completion">
      <CardHeader class="pb-1">
        <CardTitle class="flex items-center gap-2 text-[15px] font-medium">
          <span>完成率较低的必做任务</span>
          <span class="unslop-count-chip">{{ overview.lowCompletionTasks.length }}</span>
        </CardTitle>
        <CardDescription class="text-xs">
          仅列出分母大于 0 的已发布必做任务，按完成率升序最多 5 项。
        </CardDescription>
      </CardHeader>
      <CardContent>
        <div
          v-if="overview.lowCompletionTasks.length === 0"
          class="rounded-[10px] border border-dashed border-border py-8 text-center text-xs text-muted-foreground"
          data-testid="overview-low-completion-empty"
        >
          暂无数据：当前没有分母大于 0 的必做任务。
        </div>
        <div v-else class="flex flex-col gap-1.5 rounded-[12px] bg-surface-column p-1.5">
          <div
            v-for="task in overview.lowCompletionTasks"
            :key="task.taskId"
            class="flex flex-col gap-1.5 rounded-[10px] border border-border bg-card p-3.5 sm:flex-row sm:items-center sm:gap-4"
            :data-testid="`low-completion-task-${task.taskId}`"
          >
            <div class="flex min-w-0 flex-1 items-center gap-2">
              <Badge variant="track">必做</Badge>
              <span class="truncate text-sm font-medium text-foreground">
                {{ task.title || '未命名任务' }}
              </span>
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

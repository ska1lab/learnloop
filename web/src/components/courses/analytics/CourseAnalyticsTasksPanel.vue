<script setup lang="ts">
import { computed } from 'vue'
import { Search } from 'lucide-vue-next'
import AnalyticsRatioBar from '@/components/courses/analytics/AnalyticsRatioBar.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import type { CourseTaskRequirement } from '@/types/courseTask'
import type { CourseAnalyticsTaskPage } from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'

const props = defineProps<{
  data: CourseAnalyticsTaskPage | null
  loading: boolean
  requirement: CourseTaskRequirement | ''
  keyword: string
}>()

const emit = defineEmits<{
  'update:requirement': [value: CourseTaskRequirement | '']
  'update:keyword': [value: string]
  search: []
  page: [pageNo: number]
}>()

const pageSize = computed(() => props.data?.pageSize ?? 20)
const totalPages = computed(() => Math.max(1, Math.ceil((props.data?.total ?? 0) / pageSize.value)))

function onRequirementChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value as CourseTaskRequirement | ''
  emit('update:requirement', value)
  emit('search')
}

function onKeywordInput(value: string | number) {
  emit('update:keyword', String(value))
}

function onSearch() {
  emit('search')
}

function goPage(next: number) {
  if (!props.data || next < 1 || next > totalPages.value || props.loading) return
  emit('page', next)
}

function formatTaskTypeLabel(taskType: string | null): string {
  const map: Record<string, string> = {
    PREVIEW: '预习',
    STUDY: '学习',
    REVIEW: '复习',
    PRACTICE: '练习',
    OTHER: '其他',
  }
  return taskType ? (map[taskType] ?? taskType) : '未选择'
}

function formatRequirementLabel(requirement: string): string {
  return requirement === 'OPTIONAL' ? '选做' : '必做'
}
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="analytics-tasks-panel">
    <Card>
      <CardHeader class="pb-2">
        <CardTitle class="text-base">任务分析</CardTitle>
        <CardDescription class="text-xs">
          仅统计已发布任务（撤回任务排除）。当前有效学生
          {{ data?.activeStudentCount ?? 0 }} 人，必做任务
          {{ data?.requiredTaskCount ?? 0 }} 项，选做任务 {{ data?.optionalTaskCount ?? 0 }} 项。
        </CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <form class="flex flex-wrap items-center gap-2" @submit.prevent="onSearch">
          <select
            :value="requirement"
            class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
            aria-label="按完成要求筛选"
            data-testid="analytics-task-requirement-filter"
            @change="onRequirementChange"
          >
            <option value="">全部要求</option>
            <option value="REQUIRED">必做</option>
            <option value="OPTIONAL">选做</option>
          </select>
          <div class="relative w-full max-w-64">
            <Search
              class="pointer-events-none absolute top-1/2 left-2.5 size-3.5 -translate-y-1/2 text-muted-foreground"
            />
            <Input
              :model-value="keyword"
              class="h-8 pl-8 text-xs"
              placeholder="按任务标题搜索"
              data-testid="analytics-task-keyword"
              @update:model-value="onKeywordInput"
            />
          </div>
          <Button type="submit" variant="outline" size="sm" class="h-8 text-xs" :disabled="loading">
            查询
          </Button>
          <span class="ml-auto text-xs text-muted-foreground" data-testid="analytics-task-total">
            共 {{ data?.total ?? 0 }} 项任务
          </span>
        </form>

        <div
          v-if="!data || data.items.length === 0"
          class="rounded-lg border border-dashed border-border py-10 text-center text-xs text-muted-foreground"
          data-testid="analytics-tasks-empty"
        >
          暂无符合条件的已发布任务。
        </div>

        <div v-else class="overflow-x-auto rounded-lg border border-border">
          <table class="w-full text-left text-xs" data-testid="analytics-tasks-table">
            <thead class="border-b border-border bg-muted/40 text-muted-foreground">
              <tr>
                <th class="px-3 py-2.5 font-medium">任务</th>
                <th class="px-3 py-2.5 font-medium">要求</th>
                <th class="px-3 py-2.5 font-medium">当前截止</th>
                <th class="px-3 py-2.5 font-medium">完成 / 参与</th>
                <th class="px-3 py-2.5 font-medium">截止指标</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-border">
              <tr
                v-for="item in data.items"
                :key="item.taskId"
                :data-testid="`analytics-task-row-${item.taskId}`"
              >
                <td class="px-3 py-2.5 align-top">
                  <div class="font-medium text-foreground">{{ item.title || '未命名任务' }}</div>
                  <div
                    class="mt-0.5 flex flex-wrap items-center gap-1 text-[11px] text-muted-foreground"
                  >
                    <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
                      {{ formatTaskTypeLabel(item.taskType) }}
                    </Badge>
                    <span v-if="item.publishedAt">
                      发布于 {{ formatUtcToBeijingMinute(item.publishedAt) }}
                    </span>
                  </div>
                  <div
                    v-if="item.historicalExcludedCount > 0"
                    class="mt-1 text-[11px] text-muted-foreground"
                    :data-testid="`analytics-task-historical-${item.taskId}`"
                  >
                    已排除历史补学 {{ item.historicalExcludedCount }} 人次
                  </div>
                </td>
                <td class="px-3 py-2.5 align-top">
                  <Badge :variant="item.requirement === 'REQUIRED' ? 'default' : 'secondary'">
                    {{ formatRequirementLabel(item.requirement) }}
                  </Badge>
                </td>
                <td class="px-3 py-2.5 align-top whitespace-nowrap text-muted-foreground">
                  {{ formatUtcToBeijingMinute(item.dueAt) }}
                </td>
                <td class="min-w-44 px-3 py-2.5 align-top">
                  <template v-if="item.requirement === 'REQUIRED'">
                    <AnalyticsRatioBar
                      :ratio="item.requiredCompletion"
                      label="必做完成率"
                      unit="人次"
                      :test-id="`analytics-task-ratio-${item.taskId}`"
                    />
                  </template>
                  <template v-else>
                    <AnalyticsRatioBar
                      :ratio="item.optionalParticipation"
                      label="选做参与率"
                      unit="人"
                      :test-id="`analytics-task-optional-${item.taskId}`"
                    />
                  </template>
                </td>
                <td class="min-w-56 px-3 py-2.5 align-top">
                  <template v-if="item.requirement === 'REQUIRED' && item.deadlines">
                    <div class="flex flex-col gap-1 text-[11px] text-muted-foreground">
                      <span data-testid="analytics-task-deadline-on-time">
                        按时完成 {{ item.deadlines.onTime.numerator }} /
                        {{ item.deadlines.onTime.denominator }}（{{
                          item.deadlines.onTime.percent === null
                            ? '暂无数据'
                            : `${Number(item.deadlines.onTime.percent).toFixed(1)}%`
                        }}）
                      </span>
                      <span data-testid="analytics-task-deadline-overdue-completed">
                        逾期完成 {{ item.deadlines.overdueCompleted.numerator }} /
                        {{ item.deadlines.overdueCompleted.denominator }}
                      </span>
                      <span data-testid="analytics-task-deadline-overdue-incomplete">
                        逾期未完成 {{ item.deadlines.overdueIncomplete.numerator }} /
                        {{ item.deadlines.overdueIncomplete.denominator }}
                      </span>
                      <span data-testid="analytics-task-deadline-overdue-students">
                        逾期未完成学生（去重）{{ item.deadlines.overdueStudentCount }} 人
                      </span>
                      <span>到期必做人次 {{ item.deadlines.denominator }}</span>
                    </div>
                  </template>
                  <span v-else class="text-[11px] text-muted-foreground">选做不计逾期指标</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <div
          v-if="data && data.total > pageSize"
          class="flex items-center justify-between text-xs text-muted-foreground"
          data-testid="analytics-tasks-pagination"
        >
          <span>共 {{ data.total }} 项任务</span>
          <div class="flex items-center gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7 text-xs"
              :disabled="(data.pageNo ?? 1) <= 1 || loading"
              @click="goPage((data.pageNo ?? 1) - 1)"
            >
              上一页
            </Button>
            <span>{{ data.pageNo }} / {{ totalPages }}</span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7 text-xs"
              :disabled="(data.pageNo ?? 1) >= totalPages || loading"
              @click="goPage((data.pageNo ?? 1) + 1)"
            >
              下一页
            </Button>
          </div>
        </div>
      </CardContent>
    </Card>
  </div>
</template>

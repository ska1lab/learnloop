<script setup lang="ts">
import { computed } from 'vue'
import { Search } from 'lucide-vue-next'
import AnalyticsRatioBar from '@/components/courses/analytics/AnalyticsRatioBar.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import {
  formatAnalyticsAccountStatus,
  formatAnalyticsCount,
  formatAnalyticsMemberStatus,
  type CourseAnalyticsStudentPage,
  type CourseAnalyticsStudentScope,
} from '@/types/courseAnalytics'

const props = defineProps<{
  data: CourseAnalyticsStudentPage | null
  loading: boolean
  scope: CourseAnalyticsStudentScope
  keyword: string
}>()

const emit = defineEmits<{
  'update:scope': [value: CourseAnalyticsStudentScope]
  'update:keyword': [value: string]
  search: []
  page: [pageNo: number]
  select: [userId: string]
}>()

const pageSize = computed(() => props.data?.pageSize ?? 20)
const totalPages = computed(() => Math.max(1, Math.ceil((props.data?.total ?? 0) / pageSize.value)))

function onScopeChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value as CourseAnalyticsStudentScope
  emit('update:scope', value)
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

function openDetail(userId: string) {
  emit('select', userId)
}
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="analytics-students-panel">
    <Card>
      <CardHeader class="pb-2">
        <CardTitle class="text-base">学生分析</CardTitle>
        <CardDescription class="text-xs">
          当前学生包含未打开任何任务的有效学生（完成率显示暂无数据）；历史成员与禁用账号单独筛选，仅展示已记录事实，不计入当前统计。当前有效学生
          {{ data?.activeStudentCount ?? 0 }} 人。
        </CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <form class="flex flex-wrap items-center gap-2" @submit.prevent="onSearch">
          <select
            :value="scope"
            class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
            aria-label="按学生范围筛选"
            data-testid="analytics-student-scope-filter"
            @change="onScopeChange"
          >
            <option value="CURRENT">当前有效学生</option>
            <option value="HISTORICAL">历史成员（不计入当前统计）</option>
          </select>
          <div class="relative w-full max-w-64">
            <Search
              class="pointer-events-none absolute top-1/2 left-2.5 size-3.5 -translate-y-1/2 text-muted-foreground"
            />
            <Input
              :model-value="keyword"
              class="h-8 pl-8 text-xs"
              placeholder="按姓名或学号搜索"
              data-testid="analytics-student-keyword"
              @update:model-value="onKeywordInput"
            />
          </div>
          <Button type="submit" variant="outline" size="sm" class="h-8 text-xs" :disabled="loading">
            查询
          </Button>
          <span class="ml-auto text-xs text-muted-foreground" data-testid="analytics-student-total">
            共 {{ data?.total ?? 0 }} 人
          </span>
        </form>

        <div
          v-if="!data || data.items.length === 0"
          class="rounded-lg border border-dashed border-border py-10 text-center text-xs text-muted-foreground"
          data-testid="analytics-students-empty"
        >
          {{ scope === 'HISTORICAL' ? '暂无历史成员记录。' : '暂无符合条件的当前有效学生。' }}
        </div>

        <div v-else class="overflow-x-auto rounded-lg border border-border">
          <table class="w-full text-left text-xs" data-testid="analytics-students-table">
            <thead class="border-b border-border bg-muted/40 text-muted-foreground">
              <tr>
                <th class="px-3 py-2.5 font-medium">学生</th>
                <th class="px-3 py-2.5 font-medium">成员 / 账号</th>
                <th class="px-3 py-2.5 font-medium">必做完成率</th>
                <th class="px-3 py-2.5 font-medium">逾期未完成</th>
                <th class="px-3 py-2.5 font-medium">选做（完成 / 分配）</th>
                <th class="px-3 py-2.5 font-medium">历史补学 / 已记录</th>
                <th class="px-3 py-2.5 font-medium">操作</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-border">
              <tr
                v-for="item in data.items"
                :key="item.userId"
                :data-testid="`analytics-student-row-${item.userId}`"
              >
                <td class="px-3 py-2.5 align-top">
                  <div class="font-medium text-foreground">{{ item.realName || '—' }}</div>
                  <div class="text-[11px] text-muted-foreground">
                    {{ item.username || item.userId }}
                    <template v-if="item.className"> · {{ item.className }}</template>
                  </div>
                </td>
                <td class="px-3 py-2.5 align-top">
                  <div class="flex flex-wrap items-center gap-1">
                    <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
                      {{ formatAnalyticsMemberStatus(item.memberStatus) }}
                    </Badge>
                    <Badge
                      :variant="item.accountStatus === 'ENABLED' ? 'secondary' : 'destructive'"
                      class="h-4 px-1.5 text-[10px]"
                    >
                      {{ formatAnalyticsAccountStatus(item.accountStatus) }}
                    </Badge>
                  </div>
                  <div
                    v-if="!item.includedInCurrentStats"
                    class="mt-1 text-[11px] text-muted-foreground"
                    :data-testid="`analytics-student-excluded-${item.userId}`"
                  >
                    未计入当前统计
                  </div>
                </td>
                <td class="min-w-40 px-3 py-2.5 align-top">
                  <AnalyticsRatioBar
                    v-if="item.includedInCurrentStats"
                    :ratio="item.requiredCompletion"
                    unit="人次"
                    :test-id="`analytics-student-ratio-${item.userId}`"
                  />
                  <span v-else class="text-muted-foreground">—</span>
                </td>
                <td class="px-3 py-2.5 align-top tabular-nums">
                  <template v-if="item.includedInCurrentStats">
                    {{ formatAnalyticsCount(item.overdueIncompleteCount) }} 项
                  </template>
                  <span v-else class="text-muted-foreground">—</span>
                </td>
                <td class="px-3 py-2.5 align-top tabular-nums">
                  <template v-if="item.includedInCurrentStats">
                    {{ formatAnalyticsCount(item.optionalCompletedCount) }} /
                    {{ formatAnalyticsCount(item.optionalAssignedCount) }}
                  </template>
                  <span v-else class="text-muted-foreground">—</span>
                </td>
                <td class="px-3 py-2.5 align-top text-[11px] text-muted-foreground tabular-nums">
                  <template v-if="item.includedInCurrentStats">
                    历史补学 {{ formatAnalyticsCount(item.historicalAssignedCount) }} 项
                  </template>
                  <template v-else>
                    已记录完成 {{ formatAnalyticsCount(item.recordedCompletedCount) }} /
                    {{ formatAnalyticsCount(item.recordedTaskCount) }} 项
                  </template>
                </td>
                <td class="px-3 py-2.5 align-top">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 text-xs"
                    :data-testid="`analytics-student-detail-${item.userId}`"
                    @click="openDetail(item.userId)"
                  >
                    查看明细
                  </Button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <div
          v-if="data && data.total > pageSize"
          class="flex items-center justify-between text-xs text-muted-foreground"
          data-testid="analytics-students-pagination"
        >
          <span>共 {{ data.total }} 人</span>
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

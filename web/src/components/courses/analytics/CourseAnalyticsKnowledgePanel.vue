<script setup lang="ts">
import AnalyticsRatioBar from '@/components/courses/analytics/AnalyticsRatioBar.vue'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { formatAnalyticsNodeType, type CourseAnalyticsKnowledgeList } from '@/types/courseAnalytics'

defineProps<{
  data: CourseAnalyticsKnowledgeList | null
}>()
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="analytics-knowledge-panel">
    <Card>
      <CardHeader class="pb-2">
        <CardTitle class="text-base">知识点分析</CardTitle>
        <CardDescription class="text-xs">
          按当前有效必做任务对统计任务完成进度；章节与课程汇总对同一学生同一任务仅计一次，同一综合任务可直接关联多个知识点。已停用但仍被引用的知识点予以保留并标记。当前有效学生
          {{ data?.activeStudentCount ?? 0 }} 人。
        </CardDescription>
      </CardHeader>
      <CardContent>
        <div
          v-if="!data || data.items.length === 0"
          class="rounded-lg border border-dashed border-border py-10 text-center text-xs text-muted-foreground"
          data-testid="analytics-knowledge-empty"
        >
          暂无知识点数据。
        </div>

        <div v-else class="overflow-x-auto rounded-lg border border-border">
          <table class="w-full text-left text-xs" data-testid="analytics-knowledge-table">
            <thead class="border-b border-border bg-muted/40 text-muted-foreground">
              <tr>
                <th class="px-3 py-2.5 font-medium">章节 / 知识点</th>
                <th class="px-3 py-2.5 font-medium">类型 / 状态</th>
                <th class="px-3 py-2.5 font-medium">关联任务（必做 / 选做）</th>
                <th class="px-3 py-2.5 font-medium">涉及学生</th>
                <th class="min-w-48 px-3 py-2.5 font-medium">必做完成率</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-border">
              <tr
                v-for="item in data.items"
                :key="item.pointId"
                :data-testid="`analytics-knowledge-row-${item.pointId}`"
              >
                <td
                  class="py-2.5 pr-3 align-top"
                  :style="{ paddingLeft: `${item.depth * 18 + 12}px` }"
                >
                  <div class="font-medium text-foreground">{{ item.name }}</div>
                  <div class="text-[11px] text-muted-foreground">{{ item.fullPath }}</div>
                </td>
                <td class="px-3 py-2.5 align-top">
                  <div class="flex flex-wrap items-center gap-1">
                    <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
                      {{ formatAnalyticsNodeType(item.nodeType) }}
                    </Badge>
                    <Badge
                      v-if="item.status === 'ARCHIVED'"
                      variant="destructive"
                      class="h-4 px-1.5 text-[10px]"
                      :data-testid="`analytics-knowledge-archived-${item.pointId}`"
                    >
                      已停用
                    </Badge>
                  </div>
                </td>
                <td class="px-3 py-2.5 align-top tabular-nums">
                  必做 {{ item.requiredTaskCount }} / 选做 {{ item.optionalTaskCount }}
                </td>
                <td class="px-3 py-2.5 align-top tabular-nums">
                  {{ item.involvedStudentCount }} 人
                </td>
                <td class="px-3 py-2.5 align-top">
                  <AnalyticsRatioBar
                    :ratio="item.requiredCompletion"
                    unit="人次"
                    :test-id="`analytics-knowledge-ratio-${item.pointId}`"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </CardContent>
    </Card>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import type { AnalyticsMeta } from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'

const props = defineProps<{
  meta: AnalyticsMeta | null
}>()

const sourceLabel = computed(() => {
  if (!props.meta) return ''
  return props.meta.source === 'LIVE' ? '实时统计 LIVE' : props.meta.source
})
</script>

<template>
  <div
    v-if="meta"
    class="flex flex-wrap items-center gap-x-4 gap-y-1 rounded-lg border border-border bg-muted/20 px-3 py-2 text-[11px] text-muted-foreground"
    data-testid="analytics-meta-bar"
  >
    <Badge variant="outline" class="h-5 px-1.5 text-[10px]">{{ sourceLabel }}</Badge>
    <span data-testid="analytics-meta-asof">
      统计时点：{{ formatUtcToBeijingMinute(meta.asOf) }}
    </span>
    <span data-testid="analytics-meta-version">口径版本：{{ meta.metricVersion }}</span>
    <span v-if="meta.snapshotId" data-testid="analytics-meta-snapshot">
      快照：{{ meta.snapshotId }}
    </span>
    <span v-else data-testid="analytics-meta-live-note">当前为实时计算，非归档冻结快照</span>
    <span class="ml-auto">仅统计账号启用且成员有效的当前学生与已发布任务</span>
  </div>
</template>

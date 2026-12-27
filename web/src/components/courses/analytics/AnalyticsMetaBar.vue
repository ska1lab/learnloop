<script setup lang="ts">
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import {
  analyticsSourceLabel,
  COURSE_ANALYTICS_SOURCE_ARCHIVE,
  COURSE_ANALYTICS_SOURCE_LIVE,
  COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE,
  type AnalyticsMeta,
} from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'

const props = defineProps<{
  meta: AnalyticsMeta | null
}>()

const sourceLabel = computed(() => {
  if (!props.meta) return ''
  if (props.meta.source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE) {
    return `升级时补建 · 采集于 ${formatUtcToBeijingMinute(props.meta.capturedAt ?? props.meta.asOf)}`
  }
  return analyticsSourceLabel(props.meta.source)
})

const isUpgradeBaseline = computed(
  () => props.meta?.source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE,
)

const isArchive = computed(() => props.meta?.source === COURSE_ANALYTICS_SOURCE_ARCHIVE)

const isLive = computed(() => props.meta?.source === COURSE_ANALYTICS_SOURCE_LIVE)
</script>

<template>
  <div
    v-if="meta"
    class="flex flex-wrap items-center gap-x-4 gap-y-1 rounded-lg border border-border bg-muted/20 px-3 py-2 text-[11px] text-muted-foreground"
    data-testid="analytics-meta-bar"
  >
    <Badge
      variant="outline"
      class="h-5 px-1.5 text-[10px]"
      :data-source="meta.source"
      data-testid="analytics-meta-source"
    >
      {{ sourceLabel }}
    </Badge>
    <span v-if="meta.sequenceNo" data-testid="analytics-meta-sequence">
      批次 #{{ meta.sequenceNo }}
    </span>
    <span data-testid="analytics-meta-asof">
      {{ isUpgradeBaseline ? '采集时点' : isArchive ? '归档统计时点' : '统计时点' }}：{{
        formatUtcToBeijingMinute(meta.asOf)
      }}
    </span>
    <span v-if="isUpgradeBaseline && meta.archivedAt" data-testid="analytics-meta-archived-at">
      原课程归档时间：{{ formatUtcToBeijingMinute(meta.archivedAt) }}
    </span>
    <span data-testid="analytics-meta-version">口径版本：{{ meta.metricVersion }}</span>
    <span v-if="meta.snapshotId" data-testid="analytics-meta-snapshot">
      快照：{{ meta.snapshotId }}
    </span>
    <span v-if="isLive" data-testid="analytics-meta-live-note">
      当前为实时计算，非归档冻结快照
    </span>
    <span v-else-if="isUpgradeBaseline" data-testid="analytics-meta-baseline-note">
      升级时补建基线：依据升级时保留的课程事实采集，不代表原始归档时点数据
    </span>
    <span v-else-if="isArchive" data-testid="analytics-meta-archive-note">
      归档冻结快照：按归档时点课程事实只读展示
    </span>
    <span class="ml-auto">仅统计账号启用且成员有效的当前学生与已发布任务</span>
  </div>
</template>

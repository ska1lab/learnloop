<script setup lang="ts">
import { computed } from 'vue'
import type { CourseAnalyticsSnapshotItem } from '@/types/courseAnalytics'
import {
  analyticsSourceLabel,
  COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE,
} from '@/types/courseAnalytics'
import { formatUtcToBeijingMinute } from '@/utils/date'

const props = defineProps<{
  snapshots: CourseAnalyticsSnapshotItem[]
  modelValue: string | null
  allowLive: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string | null]
}>()

const selectedValue = computed(() => props.modelValue ?? '')

function snapshotLabel(item: CourseAnalyticsSnapshotItem): string {
  if (item.source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE) {
    return `批次 #${item.sequenceNo} · 升级时补建 · 采集于 ${formatUtcToBeijingMinute(item.capturedAt ?? item.archivedAt)}`
  }
  return `批次 #${item.sequenceNo} · ${analyticsSourceLabel(item.source)} · 归档于 ${formatUtcToBeijingMinute(item.archivedAt ?? item.capturedAt)}`
}

function onChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  emit('update:modelValue', value || null)
}
</script>

<template>
  <div
    v-if="allowLive || snapshots.length > 0"
    class="flex flex-wrap items-center gap-2 text-xs text-muted-foreground"
  >
    <label for="analytics-snapshot-selector" class="shrink-0">数据批次</label>
    <select
      id="analytics-snapshot-selector"
      data-testid="analytics-snapshot-selector"
      class="h-7 max-w-full rounded-md border border-border bg-background px-2 text-xs text-foreground"
      :value="selectedValue"
      @change="onChange"
    >
      <option v-if="allowLive" value="">实时统计 LIVE（默认）</option>
      <option v-for="item in snapshots" :key="item.id" :value="item.id">
        {{ snapshotLabel(item) }}
      </option>
    </select>
    <span v-if="!allowLive && snapshots.length > 0" class="text-[11px] text-muted-foreground">
      归档课程默认展示最新快照批次，可切换查看本课历史批次
    </span>
  </div>
</template>

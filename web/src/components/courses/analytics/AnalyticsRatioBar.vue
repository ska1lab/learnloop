<script setup lang="ts">
import { computed } from 'vue'
import type { AnalyticsRatio } from '@/types/courseAnalytics'
import { formatAnalyticsRatioPercent } from '@/types/courseAnalytics'

const props = withDefaults(
  defineProps<{
    ratio: AnalyticsRatio | null | undefined
    label?: string
    unit?: string
    testId?: string
  }>(),
  {
    label: '',
    unit: '',
    testId: undefined,
  },
)

const percentText = computed(() => formatAnalyticsRatioPercent(props.ratio))
const percentValue = computed<number | null>(() => {
  const value = props.ratio?.percent
  if (value === null || value === undefined) return null
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : null
})
const widthPercent = computed(() => {
  if (percentValue.value === null) return 0
  return Math.min(100, Math.max(0, percentValue.value))
})
const hasData = computed(() => percentValue.value !== null)
</script>

<template>
  <div class="flex flex-col gap-1" :data-testid="testId">
    <div class="flex items-center justify-between gap-2 text-xs">
      <span v-if="label" class="truncate text-muted-foreground">{{ label }}</span>
      <span
        class="ml-auto shrink-0 font-medium tabular-nums"
        :class="hasData ? 'text-foreground' : 'text-muted-foreground'"
        data-testid="ratio-percent"
      >
        {{ percentText }}
      </span>
    </div>
    <div
      v-if="hasData"
      class="h-1.5 w-full overflow-hidden rounded-full bg-muted"
      role="progressbar"
      :aria-valuenow="widthPercent"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-label="label || '完成率'"
    >
      <div class="h-full rounded-full bg-primary" :style="{ width: `${widthPercent}%` }" />
    </div>
    <div
      v-if="ratio"
      class="text-[11px] text-muted-foreground tabular-nums"
      data-testid="ratio-count"
    >
      {{ ratio.numerator }} / {{ ratio.denominator }}<template v-if="unit"> {{ unit }}</template>
    </div>
  </div>
</template>

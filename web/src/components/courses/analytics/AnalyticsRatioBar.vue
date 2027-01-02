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
    large?: boolean
    barColor?: string
  }>(),
  {
    label: '',
    unit: '',
    testId: undefined,
    large: false,
    barColor: undefined,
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

const resolvedBarColor = computed(() => {
  if (props.barColor) return props.barColor
  if (percentValue.value === null) return 'var(--muted-foreground)'
  if (percentValue.value >= 80) return 'var(--accent-green)'
  if (percentValue.value >= 50) return 'var(--chart-blue)'
  return 'var(--accent-orange)'
})
</script>

<template>
  <div class="flex flex-col gap-1.5" :data-testid="testId">
    <div v-if="!large" class="flex items-center justify-between gap-2 text-xs">
      <span v-if="label" class="truncate text-[var(--ink-2)]">{{ label }}</span>
      <span
        class="ml-auto shrink-0 font-semibold tabular-nums"
        :class="hasData ? 'text-foreground' : 'text-muted-foreground'"
        data-testid="ratio-percent"
      >
        {{ percentText }}
      </span>
    </div>

    <div v-else class="flex flex-col gap-1">
      <span
        :class="
          hasData
            ? 'unslop-stat-num text-foreground'
            : 'text-[22px] font-semibold text-muted-foreground'
        "
        data-testid="ratio-percent"
      >
        {{ percentText }}
      </span>
      <div
        v-if="ratio"
        class="text-[12.5px] text-muted-foreground tabular-nums"
        data-testid="ratio-count"
      >
        {{ ratio.numerator }} / {{ ratio.denominator }}<template v-if="unit"> {{ unit }}</template>
      </div>
    </div>

    <div
      v-if="hasData"
      :class="['unslop-bar', large ? 'unslop-bar-lg mt-2' : '']"
      role="progressbar"
      :aria-valuenow="widthPercent"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-label="label || '完成率'"
    >
      <span
        class="unslop-bar-fill"
        :style="{
          width: `${widthPercent}%`,
          '--bar-color': resolvedBarColor,
        }"
      />
    </div>

    <div
      v-if="ratio && !large"
      class="text-[11px] text-muted-foreground tabular-nums"
      data-testid="ratio-count"
    >
      {{ ratio.numerator }} / {{ ratio.denominator }}<template v-if="unit"> {{ unit }}</template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { resolveCourseCoverPreset } from '@/types/course'

const props = withDefaults(
  defineProps<{
    coverKey?: string | null
    courseNo?: string
    compact?: boolean
  }>(),
  {
    coverKey: 'preset-emerald',
    courseNo: '',
    compact: false,
  },
)

const preset = computed(() => resolveCourseCoverPreset(props.coverKey))
</script>

<template>
  <div
    class="flex flex-col border-b border-border bg-card select-none"
    :data-cover-key="preset.key"
  >
    <!-- Refined 4px Fintrack accent strip preserving course cover preset identity -->
    <div :class="['h-1 w-full bg-gradient-to-r', preset.gradientClass]" aria-hidden="true" />
    <div
      :class="['flex items-center justify-between gap-2', compact ? 'px-3.5 py-2' : 'px-4 py-2.5']"
    >
      <slot>
        <span
          v-if="courseNo"
          class="inline-flex items-center gap-1.5 font-mono text-[12px] font-medium tracking-wide text-muted-foreground uppercase"
        >
          <span :class="['size-2 shrink-0 rounded-[2px]', preset.swatchClass]" aria-hidden="true" />
          <span>{{ courseNo }}</span>
        </span>
        <span v-else />
      </slot>
      <slot name="badge" />
    </div>
  </div>
</template>

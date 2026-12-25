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
    :class="[
      'relative overflow-hidden bg-gradient-to-br text-white select-none',
      preset.gradientClass,
      compact ? 'h-16 rounded-lg' : 'h-24 w-full',
    ]"
    :data-cover-key="preset.key"
  >
    <!-- Subtle geometric overlay -->
    <svg
      class="pointer-events-none absolute inset-0 h-full w-full"
      aria-hidden="true"
      preserveAspectRatio="none"
      viewBox="0 0 320 120"
    >
      <circle cx="280" cy="20" r="64" :fill="preset.patternColor" />
      <circle cx="235" cy="110" r="46" :fill="preset.patternColor" />
      <path d="M-20 110 L90 25 L160 125 Z" :fill="preset.patternColor" opacity="0.55" />
    </svg>

    <div
      :class="[
        'relative flex h-full items-end justify-between',
        compact ? 'px-3 py-2' : 'px-4 py-3',
      ]"
    >
      <slot>
        <span
          v-if="courseNo"
          class="inline-flex items-center rounded-md bg-black/25 px-2 py-0.5 font-mono text-[11px] font-medium tracking-wide text-white/95 backdrop-blur-[2px]"
        >
          {{ courseNo }}
        </span>
      </slot>
      <slot name="badge" />
    </div>
  </div>
</template>

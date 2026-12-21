<script setup lang="ts">
import { cn } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    compact?: boolean
    inverted?: boolean
    class?: string
  }>(),
  {
    compact: false,
    inverted: false,
  },
)
</script>

<template>
  <div :class="cn('flex items-center gap-2.5 select-none', props.class)">
    <div
      :class="
        cn(
          'flex size-8 shrink-0 items-center justify-center rounded-lg border',
          inverted
            ? 'border-white/20 bg-white/10 text-white'
            : 'border-primary/20 bg-primary text-primary-foreground',
        )
      "
    >
      <svg
        viewBox="0 0 24 24"
        fill="none"
        class="size-4.5"
        stroke="currentColor"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path d="M12 4.5a7.5 7.5 0 1 1-6.5 3.75" />
        <polyline points="4.5 5 5.5 8.5 9 7.5" />
        <circle cx="12" cy="12" r="2.25" />
      </svg>
    </div>
    <div v-if="!compact" class="flex min-w-0 flex-col">
      <span
        :class="
          cn(
            'truncate text-[15px] leading-tight font-semibold tracking-tight',
            inverted ? 'text-white' : 'text-foreground',
          )
        "
      >
        LearnLoop
      </span>
      <span
        :class="
          cn(
            'truncate text-[11px] leading-tight',
            inverted ? 'text-white/70' : 'text-muted-foreground',
          )
        "
      >
        课程智能教学平台
      </span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { AvatarFallback as RekaAvatarFallback, type AvatarFallbackProps } from 'reka-ui'
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'

const props = defineProps<AvatarFallbackProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <RekaAvatarFallback
    data-slot="avatar-fallback"
    v-bind="props"
    :class="
      cn(
        'flex size-full items-center justify-center rounded-[inherit] bg-foreground font-[var(--font-ui)] text-xs font-semibold text-background',
        props.class,
      )
    "
  >
    <slot />
  </RekaAvatarFallback>
</template>

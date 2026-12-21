<script setup lang="ts">
import { DialogTitle, type DialogTitleProps } from 'reka-ui'
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'

const props = defineProps<DialogTitleProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <DialogTitle
    data-slot="sheet-title"
    v-bind="props"
    :class="cn('text-base font-semibold text-foreground', props.class)"
  >
    <slot />
  </DialogTitle>
</template>

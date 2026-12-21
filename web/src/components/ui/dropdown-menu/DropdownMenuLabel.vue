<script setup lang="ts">
import { DropdownMenuLabel as RekaLabel, type DropdownMenuLabelProps } from 'reka-ui'
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'

const props = defineProps<DropdownMenuLabelProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <RekaLabel
    data-slot="dropdown-menu-label"
    v-bind="props"
    :class="cn('px-2 py-1.5 text-sm font-medium', props.class)"
  >
    <slot />
  </RekaLabel>
</template>

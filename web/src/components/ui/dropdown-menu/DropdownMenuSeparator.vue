<script setup lang="ts">
import { DropdownMenuSeparator as RekaSeparator, type DropdownMenuSeparatorProps } from 'reka-ui'
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'

const props = defineProps<DropdownMenuSeparatorProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <RekaSeparator
    data-slot="dropdown-menu-separator"
    v-bind="props"
    :class="cn('-mx-1 my-1 h-px bg-border', props.class)"
  />
</template>

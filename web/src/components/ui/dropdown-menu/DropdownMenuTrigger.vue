<script setup lang="ts">
import { DropdownMenuTrigger as RekaTrigger, type DropdownMenuTriggerProps } from 'reka-ui'

const props = defineProps<DropdownMenuTriggerProps>()
</script>

<template>
  <RekaTrigger data-slot="dropdown-menu-trigger" v-bind="props">
    <slot />
  </RekaTrigger>
</template>

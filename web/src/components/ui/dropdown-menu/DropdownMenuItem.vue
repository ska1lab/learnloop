<script setup lang="ts">
import {
  DropdownMenuItem as RekaItem,
  type DropdownMenuItemProps,
  useForwardProps,
} from 'reka-ui'
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'

const props = defineProps<
  DropdownMenuItemProps & {
    class?: HTMLAttributes['class']
    variant?: 'default' | 'destructive'
  }
>()
const forwarded = useForwardProps(props)
</script>

<template>
  <RekaItem
    data-slot="dropdown-menu-item"
    :data-variant="variant ?? 'default'"
    v-bind="forwarded"
    :class="
      cn(
        'relative flex cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-sm outline-none select-none data-[disabled]:pointer-events-none data-[disabled]:opacity-50 focus:bg-accent focus:text-accent-foreground data-[variant=destructive]:text-destructive data-[variant=destructive]:focus:bg-destructive/10 [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*=\'size-\'])]:size-4',
        props.class,
      )
    "
  >
    <slot />
  </RekaItem>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { getVisibleNavGroups } from '@/config/navigation'
import type { AppRouteName } from '@/config/pages'
import { cn } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'

const props = withDefaults(
  defineProps<{
    collapsed?: boolean
  }>(),
  {
    collapsed: false,
  },
)

const emit = defineEmits<{
  (e: 'navigate'): void
}>()

const route = useRoute()
const authStore = useAuthStore()
const visibleGroups = computed(() => getVisibleNavGroups(authStore.user))

function isActive(routeName: AppRouteName) {
  return route.name === routeName
}
</script>

<template>
  <nav class="flex flex-col gap-4 py-3" aria-label="主导航">
    <div v-for="group in visibleGroups" :key="group.label" class="flex flex-col gap-1 px-2.5">
      <p v-if="!props.collapsed" class="px-2.5 pb-1 text-xs font-medium text-muted-foreground">
        {{ group.label }}
      </p>
      <div v-else class="mx-auto my-1 h-px w-6 bg-sidebar-border" aria-hidden="true" />
      <RouterLink
        v-for="item in group.items"
        :key="item.routeName"
        :to="{ name: item.routeName }"
        :title="props.collapsed ? item.label : undefined"
        :aria-current="isActive(item.routeName) ? 'page' : undefined"
        :class="
          cn(
            'group flex items-center gap-2.5 rounded-md text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
            props.collapsed ? 'justify-center px-0 py-2' : 'px-2.5 py-2',
            isActive(item.routeName)
              ? 'bg-sidebar-accent text-sidebar-accent-foreground'
              : 'text-sidebar-foreground/80 hover:bg-sidebar-accent/70 hover:text-sidebar-accent-foreground',
          )
        "
        @click="emit('navigate')"
      >
        <component :is="item.icon" class="size-4 shrink-0" />
        <span v-if="!props.collapsed" class="truncate">{{ item.label }}</span>
      </RouterLink>
    </div>
  </nav>
</template>

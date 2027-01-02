<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { usePermission } from '@/composables/usePermission'
import { getVisibleNavGroups, type NavItem, type NavTileTone } from '@/config/navigation'
import { ROUTE_NAMES, type AppRouteName } from '@/config/pages'
import { cn } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'

const props = withDefaults(
  defineProps<{
    collapsed?: boolean
    horizontal?: boolean
  }>(),
  {
    collapsed: false,
    horizontal: false,
  },
)

const emit = defineEmits<{
  (e: 'navigate'): void
}>()

const route = useRoute()
const authStore = useAuthStore()
const { isIndependentAdmin } = usePermission()

const visibleGroups = computed(() => getVisibleNavGroups(authStore.user))
const flatItems = computed(() => visibleGroups.value.flatMap((group) => group.items))

const COURSE_CHILD_ROUTES: ReadonlySet<string> = new Set([
  ROUTE_NAMES.courseWorkspace,
  ROUTE_NAMES.courseOverview,
  ROUTE_NAMES.courseMembers,
  ROUTE_NAMES.courseKnowledge,
  ROUTE_NAMES.courseMaterials,
  ROUTE_NAMES.courseQa,
  ROUTE_NAMES.courseTasks,
  ROUTE_NAMES.courseTaskNew,
  ROUTE_NAMES.courseTaskEdit,
  ROUTE_NAMES.courseTaskProgress,
  ROUTE_NAMES.courseAnalytics,
  ROUTE_NAMES.courseSettings,
])

function isActive(routeName: AppRouteName) {
  if (route.name === routeName) return true
  if (routeName === ROUTE_NAMES.courses && typeof route.name === 'string') {
    return COURSE_CHILD_ROUTES.has(route.name)
  }
  return false
}

function resolveTileTone(item: NavItem): NavTileTone | null {
  if (isIndependentAdmin.value) {
    return item.adminTile ?? null
  }
  return item.tile ?? null
}

function tileToneClass(tone: NavTileTone): string {
  return `unslop-tile unslop-tile-${tone}`
}
</script>

<template>
  <!-- Horizontal scrolling strip for narrow viewports (< 900px) -->
  <nav
    v-if="props.horizontal"
    class="flex items-center gap-1 overflow-x-auto px-4 py-2"
    aria-label="快捷主导航"
  >
    <RouterLink
      v-for="item in flatItems"
      :key="item.routeName"
      :to="{ name: item.routeName }"
      :aria-current="isActive(item.routeName) ? 'page' : undefined"
      :class="
        cn(
          'inline-flex h-[34px] shrink-0 items-center gap-2 rounded-[6px] px-2.5 text-[14px] font-medium whitespace-nowrap transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
          isActive(item.routeName)
            ? 'unslop-nav-active text-foreground'
            : 'text-foreground/85 hover:bg-foreground/[0.04] hover:text-foreground',
        )
      "
      @click="emit('navigate')"
    >
      <span v-if="resolveTileTone(item)" :class="tileToneClass(resolveTileTone(item)!)">
        <component :is="item.icon" class="size-3.5 text-white" :stroke-width="1.75" />
      </span>
      <component
        :is="item.icon"
        v-else
        :class="
          cn(
            'size-[18px] shrink-0',
            isActive(item.routeName) ? 'text-foreground' : 'text-muted-foreground',
          )
        "
        :stroke-width="1.5"
      />
      <span>{{ item.label }}</span>
    </RouterLink>
  </nav>

  <!-- Vertical desktop / drawer sidebar navigation -->
  <nav v-else class="flex flex-col" aria-label="主导航">
    <div
      v-for="(group, groupIndex) in visibleGroups"
      :key="group.label"
      :class="cn('flex flex-col gap-0.5', props.collapsed ? 'px-2 py-1.5' : 'px-5')"
    >
      <p
        v-if="!props.collapsed && groupIndex > 0"
        class="px-2 pt-5 pb-1.5 text-[13px] font-medium text-[var(--ink-2)]"
      >
        {{ group.label }}
      </p>
      <div
        v-else-if="props.collapsed && groupIndex > 0"
        class="mx-auto my-1.5 h-px w-6 bg-border"
        aria-hidden="true"
      />
      <RouterLink
        v-for="item in group.items"
        :key="item.routeName"
        :to="{ name: item.routeName }"
        :title="props.collapsed ? item.label : undefined"
        :aria-current="isActive(item.routeName) ? 'page' : undefined"
        :class="
          cn(
            'group flex h-[34px] items-center gap-2 rounded-[6px] text-[14.5px] font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
            props.collapsed ? 'justify-center px-0' : 'px-2',
            isActive(item.routeName)
              ? 'unslop-nav-active text-foreground'
              : 'text-foreground/90 hover:bg-foreground/[0.035] hover:text-foreground',
          )
        "
        @click="emit('navigate')"
      >
        <span
          v-if="resolveTileTone(item)"
          :class="tileToneClass(resolveTileTone(item)!)"
          aria-hidden="true"
        >
          <component :is="item.icon" class="size-3.5 text-white" :stroke-width="1.75" />
        </span>
        <component
          :is="item.icon"
          v-else
          :class="
            cn(
              'size-[18px] shrink-0 transition-colors',
              isActive(item.routeName)
                ? 'text-foreground'
                : 'text-muted-foreground group-hover:text-foreground',
            )
          "
          :stroke-width="1.5"
          aria-hidden="true"
        />
        <span v-if="!props.collapsed" class="truncate">{{ item.label }}</span>
      </RouterLink>
    </div>
  </nav>
</template>

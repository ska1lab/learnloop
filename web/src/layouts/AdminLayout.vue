<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  ChevronsUpDown,
  LogOut,
  Menu,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  Sun,
  UserRound,
  X,
} from 'lucide-vue-next'
import BrandLogo from '@/components/BrandLogo.vue'
import SidebarNav from '@/components/SidebarNav.vue'
import UserAvatar from '@/components/profile/UserAvatar.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { formatIdentityLabel, getVisibleNavGroups } from '@/config/navigation'
import { ROUTE_NAMES, type AppRouteName } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const collapsed = ref(false)
const mobileMenuOpen = ref(false)
const loggingOut = ref(false)
const logoutError = ref('')

const searchInputRef = ref<HTMLInputElement | null>(null)
const searchQuery = ref('')
const searchOpen = ref(false)
const activeSearchIndex = ref(0)

const pageTitle = computed(() => route.meta.title || '工作台')
const pageGroup = computed(() => route.meta.group)

const displayName = computed(
  () =>
    authStore.user?.realName || authStore.user?.displayName || authStore.user?.username || '用户',
)
const roleLabel = computed(() => formatIdentityLabel(authStore.user))
const avatarInitial = computed(() => {
  const name = displayName.value.trim() || 'U'
  return name.slice(0, 1).toUpperCase()
})

interface QuickJumpItem {
  routeName: AppRouteName
  label: string
  group: string
}

const searchableEntries = computed<QuickJumpItem[]>(() => {
  const navEntries = getVisibleNavGroups(authStore.user).flatMap((group) =>
    group.items.map((item) => ({
      routeName: item.routeName,
      label: item.label,
      group: group.label,
    })),
  )
  return [
    ...navEntries,
    {
      routeName: ROUTE_NAMES.profile,
      label: '个人中心',
      group: '个人设置',
    },
  ]
})

const filteredEntries = computed(() => {
  const q = searchQuery.value.trim().toLowerCase()
  if (!q) return searchableEntries.value.slice(0, 8)
  return searchableEntries.value.filter(
    (entry) => entry.label.toLowerCase().includes(q) || entry.group.toLowerCase().includes(q),
  )
})

function handleSelectEntry(routeName: AppRouteName) {
  searchQuery.value = ''
  searchOpen.value = false
  activeSearchIndex.value = 0
  searchInputRef.value?.blur()
  void router.push({ name: routeName })
}

function handleSearchKeydown(event: KeyboardEvent) {
  const list = filteredEntries.value
  if (event.key === 'Escape') {
    searchOpen.value = false
    searchInputRef.value?.blur()
    return
  }
  if (!list.length) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    searchOpen.value = true
    activeSearchIndex.value = (activeSearchIndex.value + 1) % list.length
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    searchOpen.value = true
    activeSearchIndex.value = (activeSearchIndex.value - 1 + list.length) % list.length
  } else if (event.key === 'Enter') {
    event.preventDefault()
    const target = list[activeSearchIndex.value] ?? list[0]
    if (target) handleSelectEntry(target.routeName)
  }
}

function handleGlobalKeydown(event: KeyboardEvent) {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    searchInputRef.value?.focus()
    searchOpen.value = true
  }
}

function handleSearchBlur() {
  window.setTimeout(() => {
    searchOpen.value = false
  }, 150)
}

onMounted(() => {
  if (typeof window !== 'undefined') {
    window.addEventListener('keydown', handleGlobalKeydown)
  }
})

onBeforeUnmount(() => {
  if (typeof window !== 'undefined') {
    window.removeEventListener('keydown', handleGlobalKeydown)
  }
})

async function handleLogout() {
  if (loggingOut.value) return
  logoutError.value = ''
  loggingOut.value = true
  try {
    const loggedOut = await authStore.logout()
    if (loggedOut) {
      router.replace({ name: ROUTE_NAMES.login })
    }
  } catch (error) {
    logoutError.value =
      error instanceof Error && error.message ? error.message : '退出登录失败，请检查网络连接后重试'
  } finally {
    loggingOut.value = false
  }
}
</script>

<template>
  <div class="flex min-h-screen w-full bg-background text-foreground">
    <!-- Desktop Sidebar (268px Fintrack warm-to-cool tint, no heavy border) -->
    <aside
      :class="[
        'unslop-sidebar sticky top-0 hidden h-screen shrink-0 flex-col text-sidebar-foreground transition-[width] duration-200 dark:border-r dark:border-sidebar-border lg:flex',
        collapsed ? 'w-16' : 'w-[268px]',
      ]"
    >
      <div
        :class="[
          'flex h-14 shrink-0 items-center',
          collapsed ? 'justify-center px-2' : 'justify-between px-5',
        ]"
      >
        <RouterLink
          :to="{ name: ROUTE_NAMES.dashboard }"
          class="min-w-0 rounded-[6px] outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <BrandLogo :compact="collapsed" />
        </RouterLink>
      </div>

      <div class="flex-1 overflow-y-auto pt-1 pb-4">
        <SidebarNav :collapsed="collapsed" />
      </div>

      <!-- Bottom Fintrack Account Card -->
      <div :class="['mt-auto shrink-0', collapsed ? 'p-2' : 'px-5 pt-3 pb-5']">
        <DropdownMenu>
          <DropdownMenuTrigger as-child>
            <button
              type="button"
              :title="collapsed ? `${displayName} · ${roleLabel}` : undefined"
              data-testid="sidebar-account-trigger"
              :class="[
                'unslop-account-card flex w-full cursor-pointer items-center text-left transition-colors outline-none hover:border-[var(--line-deep)] focus-visible:ring-2 focus-visible:ring-ring',
                collapsed ? 'justify-center p-1.5' : 'gap-2.5 p-2',
              ]"
            >
              <UserAvatar
                size="size-8 rounded-[4px]"
                :url="authStore.user?.avatarUrl"
                :initial="avatarInitial"
              />
              <div v-if="!collapsed" class="flex min-w-0 flex-1 flex-col">
                <span class="truncate text-[14px] leading-tight font-medium text-foreground">
                  {{ displayName }}
                </span>
                <span class="truncate text-[12px] leading-tight text-muted-foreground">
                  {{ roleLabel }}
                </span>
              </div>
              <ChevronsUpDown
                v-if="!collapsed"
                class="size-4 shrink-0 text-muted-foreground"
                :stroke-width="1.5"
                aria-hidden="true"
              />
            </button>
          </DropdownMenuTrigger>
          <DropdownMenuContent :side="collapsed ? 'right' : 'top'" align="start" class="w-56">
            <DropdownMenuLabel class="flex flex-col gap-0.5">
              <span class="truncate font-medium text-foreground">
                {{ authStore.user?.displayName || displayName }}
              </span>
              <span class="text-xs font-normal text-muted-foreground">
                当前身份：{{ roleLabel }}
              </span>
            </DropdownMenuLabel>
            <DropdownMenuSeparator />
            <DropdownMenuGroup>
              <DropdownMenuItem @select="router.push({ name: ROUTE_NAMES.profile })">
                <UserRound />
                <span>个人中心</span>
              </DropdownMenuItem>
              <DropdownMenuItem @select="themeStore.toggleTheme()">
                <Sun v-if="themeStore.mode === 'dark'" />
                <Moon v-else />
                <span>{{ themeStore.mode === 'dark' ? '切换至浅色模式' : '切换至深色模式' }}</span>
              </DropdownMenuItem>
            </DropdownMenuGroup>
            <DropdownMenuSeparator />
            <DropdownMenuGroup>
              <DropdownMenuItem variant="destructive" :disabled="loggingOut" @select="handleLogout">
                <LogOut />
                <span>{{ loggingOut ? '正在退出...' : '退出登录' }}</span>
              </DropdownMenuItem>
            </DropdownMenuGroup>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>
    </aside>

    <!-- Mobile Navigation Drawer -->
    <Sheet v-model:open="mobileMenuOpen">
      <SheetContent side="left" class="unslop-sidebar flex flex-col p-0">
        <div class="flex h-14 items-center px-5">
          <SheetTitle class="sr-only">平台导航菜单</SheetTitle>
          <SheetDescription class="sr-only">选择要访问的教师与管理员端模块</SheetDescription>
          <RouterLink :to="{ name: ROUTE_NAMES.dashboard }" @click="mobileMenuOpen = false">
            <BrandLogo />
          </RouterLink>
        </div>
        <div class="flex-1 overflow-y-auto pt-1 pb-4">
          <SidebarNav @navigate="mobileMenuOpen = false" />
        </div>
        <div class="mt-auto border-t border-border/60 px-5 py-4">
          <div class="unslop-account-card flex items-center gap-2.5 p-2">
            <UserAvatar
              size="size-8 rounded-[4px]"
              :url="authStore.user?.avatarUrl"
              :initial="avatarInitial"
            />
            <div class="flex min-w-0 flex-1 flex-col">
              <span class="truncate text-sm font-medium text-foreground">{{ displayName }}</span>
              <span class="truncate text-xs text-muted-foreground">{{ roleLabel }}</span>
            </div>
          </div>
        </div>
      </SheetContent>
    </Sheet>

    <!-- Main Column -->
    <div class="flex min-w-0 flex-1 flex-col">
      <!-- Top Bar (56px Fintrack top bar) -->
      <header
        class="sticky top-0 z-20 flex min-h-14 shrink-0 flex-wrap items-center gap-3 border-b border-border bg-background/95 px-4 py-2 font-[var(--font-ui)] backdrop-blur-sm sm:px-6"
      >
        <div class="flex min-w-0 items-center gap-2">
          <!-- Narrow viewport drawer trigger -->
          <Button
            variant="ghost"
            size="icon-sm"
            class="lg:hidden"
            aria-label="打开导航菜单"
            @click="mobileMenuOpen = true"
          >
            <Menu :stroke-width="1.5" />
          </Button>

          <!-- Desktop sidebar collapse trigger -->
          <Button
            variant="ghost"
            size="icon-sm"
            class="hidden lg:inline-flex"
            :aria-label="collapsed ? '展开侧边栏' : '折叠侧边栏'"
            @click="collapsed = !collapsed"
          >
            <PanelLeftOpen v-if="collapsed" :stroke-width="1.5" />
            <PanelLeftClose v-else :stroke-width="1.5" />
          </Button>

          <nav aria-label="面包屑" class="flex min-w-0 items-center gap-2 text-[13px]">
            <span
              v-if="pageGroup && pageGroup !== pageTitle"
              class="hidden truncate text-muted-foreground sm:inline"
            >
              {{ pageGroup }}
            </span>
            <span
              v-if="pageGroup && pageGroup !== pageTitle"
              class="hidden text-muted-foreground/60 sm:inline"
              >/</span
            >
            <span class="truncate font-medium text-foreground">{{ pageTitle }}</span>
          </nav>
        </div>

        <!-- Permission-filtered quick-jump search (borderless filled field) -->
        <div class="relative order-3 w-full sm:order-none sm:ml-auto sm:w-[264px]">
          <div
            class="flex h-8 items-center gap-1.5 rounded-[6px] bg-surface-field pr-1.5 pl-2.5 transition-shadow focus-within:ring-2 focus-within:ring-ring"
          >
            <Search class="size-3.5 shrink-0 text-muted-foreground" :stroke-width="1.5" />
            <input
              ref="searchInputRef"
              v-model="searchQuery"
              type="text"
              role="combobox"
              aria-label="快捷跳转页面"
              :aria-expanded="searchOpen"
              placeholder="跳转功能页面…"
              data-testid="topbar-quick-search"
              class="min-w-0 flex-1 bg-transparent text-[12.5px] text-foreground outline-none placeholder:text-[var(--ink-2)]/75"
              @focus="searchOpen = true"
              @blur="handleSearchBlur"
              @input="activeSearchIndex = 0"
              @keydown="handleSearchKeydown"
            />
            <kbd
              class="hidden shrink-0 rounded-[4px] bg-card px-1.5 py-0.5 font-[var(--font-ui)] text-[10px] leading-none font-medium text-muted-foreground sm:inline"
            >
              Ctrl K
            </kbd>
          </div>

          <div
            v-if="searchOpen"
            role="listbox"
            class="absolute top-[calc(100%+6px)] right-0 left-0 z-30 overflow-hidden rounded-[8px] border border-border bg-popover p-1 shadow-sm"
          >
            <div
              v-if="filteredEntries.length === 0"
              class="px-2.5 py-3 text-center text-xs text-muted-foreground"
            >
              无匹配的已授权页面
            </div>
            <button
              v-for="(entry, idx) in filteredEntries"
              :key="entry.routeName"
              type="button"
              role="option"
              :aria-selected="idx === activeSearchIndex"
              :class="[
                'flex w-full cursor-pointer items-center justify-between gap-2 rounded-[6px] px-2.5 py-1.5 text-left text-[13px] transition-colors',
                idx === activeSearchIndex
                  ? 'bg-surface-active font-medium text-foreground'
                  : 'text-foreground hover:bg-surface-column',
              ]"
              @mousedown.prevent="handleSelectEntry(entry.routeName)"
            >
              <span class="truncate">{{ entry.label }}</span>
              <span class="shrink-0 text-[11px] text-muted-foreground">{{ entry.group }}</span>
            </button>
          </div>
        </div>

        <div class="ml-auto flex items-center gap-1 sm:ml-0">
          <Button
            variant="ghost"
            size="icon-sm"
            :aria-label="themeStore.mode === 'dark' ? '切换为浅色主题' : '切换为深色主题'"
            @click="themeStore.toggleTheme()"
          >
            <Sun v-if="themeStore.mode === 'dark'" :stroke-width="1.5" />
            <Moon v-else :stroke-width="1.5" />
          </Button>

          <!-- Compact account menu on narrow viewports where sidebar is hidden -->
          <DropdownMenu>
            <DropdownMenuTrigger as-child>
              <Button
                variant="ghost"
                size="icon-sm"
                class="lg:hidden"
                :aria-label="`账号菜单：${displayName}`"
              >
                <UserAvatar
                  size="size-6 rounded-[4px]"
                  :url="authStore.user?.avatarUrl"
                  :initial="avatarInitial"
                />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" class="w-56">
              <DropdownMenuLabel class="flex flex-col gap-0.5">
                <span class="truncate font-medium text-foreground">
                  {{ authStore.user?.displayName || displayName }}
                </span>
                <span class="text-xs font-normal text-muted-foreground">
                  当前身份：{{ roleLabel }}
                </span>
              </DropdownMenuLabel>
              <DropdownMenuSeparator />
              <DropdownMenuGroup>
                <DropdownMenuItem @select="router.push({ name: ROUTE_NAMES.profile })">
                  <UserRound />
                  <span>个人中心</span>
                </DropdownMenuItem>
                <DropdownMenuItem @select="themeStore.toggleTheme()">
                  <Sun v-if="themeStore.mode === 'dark'" />
                  <Moon v-else />
                  <span>{{
                    themeStore.mode === 'dark' ? '切换至浅色模式' : '切换至深色模式'
                  }}</span>
                </DropdownMenuItem>
              </DropdownMenuGroup>
              <DropdownMenuSeparator />
              <DropdownMenuGroup>
                <DropdownMenuItem
                  variant="destructive"
                  :disabled="loggingOut"
                  @select="handleLogout"
                >
                  <LogOut />
                  <span>{{ loggingOut ? '正在退出...' : '退出登录' }}</span>
                </DropdownMenuItem>
              </DropdownMenuGroup>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </header>

      <!-- Responsive horizontal nav row below desktop (never hide navigation) -->
      <div class="unslop-sidebar border-b border-border lg:hidden">
        <SidebarNav horizontal />
      </div>

      <!-- Route Content -->
      <main class="flex-1 px-4 py-5 sm:px-6">
        <div class="mx-auto flex w-full max-w-[1280px] flex-col gap-5">
          <Alert v-if="logoutError" variant="destructive" class="relative pr-10">
            <AlertCircle />
            <AlertTitle>退出登录失败</AlertTitle>
            <AlertDescription>{{ logoutError }}（当前登录状态已保留，未退出会话）</AlertDescription>
            <Button
              variant="ghost"
              size="icon-sm"
              class="absolute top-2.5 right-2.5"
              aria-label="关闭错误提示"
              @click="logoutError = ''"
            >
              <X class="size-4" />
            </Button>
          </Alert>
          <RouterView />
        </div>
      </main>
    </div>
  </div>
</template>

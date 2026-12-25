<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  ChevronDown,
  LogOut,
  Menu,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Sun,
  UserRound,
  X,
} from 'lucide-vue-next'
import BrandLogo from '@/components/BrandLogo.vue'
import SidebarNav from '@/components/SidebarNav.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import UserAvatar from '@/components/profile/UserAvatar.vue'
import { Badge } from '@/components/ui/badge'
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
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { formatIdentityLabel } from '@/config/navigation'
import { ROUTE_NAMES } from '@/config/pages'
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

const pageTitle = computed(() => route.meta.title || '工作台')
const pageGroup = computed(() => route.meta.group)

const displayName = computed(
  () =>
    authStore.user?.realName || authStore.user?.displayName || authStore.user?.username || '用户',
)
const roleLabel = computed(() => formatIdentityLabel(authStore.user, authStore.isDevPreviewSession))
const avatarInitial = computed(() => {
  const name = displayName.value.trim() || 'U'
  return name.slice(0, 1).toUpperCase()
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
    <!-- Desktop Sidebar -->
    <aside
      :class="[
        'sticky top-0 hidden h-screen shrink-0 flex-col border-r border-sidebar-border bg-sidebar text-sidebar-foreground transition-[width] duration-200 md:flex',
        collapsed ? 'w-16' : 'w-60',
      ]"
    >
      <div
        :class="[
          'flex h-14 shrink-0 items-center border-b border-sidebar-border px-3',
          collapsed ? 'justify-center' : 'justify-between',
        ]"
      >
        <RouterLink
          :to="{ name: ROUTE_NAMES.dashboard }"
          class="min-w-0 outline-none focus-visible:ring-2 focus-visible:ring-ring rounded-md"
        >
          <BrandLogo :compact="collapsed" />
        </RouterLink>
      </div>

      <div class="flex-1 overflow-y-auto">
        <SidebarNav :collapsed="collapsed" />
      </div>

      <div v-if="!collapsed" class="border-t border-sidebar-border px-4 py-3">
        <div class="flex items-center justify-between text-xs text-muted-foreground">
          <span>工程化底座阶段</span>
          <Badge variant="outline" class="font-mono text-[11px]">v0.1</Badge>
        </div>
      </div>
    </aside>

    <!-- Mobile Navigation Drawer -->
    <Sheet v-model:open="mobileMenuOpen">
      <SheetContent side="left" class="p-0">
        <div class="flex h-14 items-center border-b border-sidebar-border px-4">
          <SheetTitle class="sr-only">平台导航菜单</SheetTitle>
          <SheetDescription class="sr-only">选择要访问的教师与管理员端模块</SheetDescription>
          <RouterLink :to="{ name: ROUTE_NAMES.dashboard }" @click="mobileMenuOpen = false">
            <BrandLogo />
          </RouterLink>
        </div>
        <div class="flex-1 overflow-y-auto">
          <SidebarNav @navigate="mobileMenuOpen = false" />
        </div>
      </SheetContent>
    </Sheet>

    <!-- Main Column -->
    <div class="flex min-w-0 flex-1 flex-col">
      <!-- Top Header -->
      <header
        class="sticky top-0 z-20 flex h-14 shrink-0 items-center justify-between gap-4 border-b border-border bg-background/90 px-4 backdrop-blur-sm sm:px-6"
      >
        <div class="flex min-w-0 items-center gap-2.5">
          <!-- Mobile menu trigger -->
          <Button
            variant="ghost"
            size="icon-sm"
            class="md:hidden"
            aria-label="打开导航菜单"
            @click="mobileMenuOpen = true"
          >
            <Menu />
          </Button>

          <!-- Desktop sidebar collapse trigger -->
          <Button
            variant="ghost"
            size="icon-sm"
            class="hidden md:inline-flex"
            :aria-label="collapsed ? '展开侧边栏' : '折叠侧边栏'"
            @click="collapsed = !collapsed"
          >
            <PanelLeftOpen v-if="collapsed" />
            <PanelLeftClose v-else />
          </Button>

          <Separator orientation="vertical" class="hidden h-5 sm:block" />

          <nav aria-label="面包屑" class="flex min-w-0 items-center gap-2 text-sm">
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

        <div class="flex items-center gap-2">
          <Button
            variant="ghost"
            size="icon-sm"
            :aria-label="themeStore.mode === 'dark' ? '切换为浅色主题' : '切换为深色主题'"
            @click="themeStore.toggleTheme()"
          >
            <Sun v-if="themeStore.mode === 'dark'" />
            <Moon v-else />
          </Button>

          <DropdownMenu>
            <DropdownMenuTrigger as-child>
              <Button variant="ghost" size="sm" class="h-9 gap-2 px-2">
                <UserAvatar
                  size="size-7"
                  :url="authStore.user?.avatarUrl"
                  :initial="avatarInitial"
                />
                <span class="hidden max-w-36 truncate text-sm font-medium sm:inline">
                  {{ displayName }}
                </span>
                <Badge variant="accent" class="hidden sm:inline-flex">{{ roleLabel }}</Badge>
                <ChevronDown class="size-3.5 text-muted-foreground" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" class="w-56">
              <DropdownMenuLabel class="flex flex-col gap-1">
                <span class="truncate font-medium text-foreground">
                  {{ authStore.user?.displayName || '未命名用户' }}
                </span>
                <span class="flex items-center gap-1.5 text-xs font-normal text-muted-foreground">
                  当前身份：
                  <Badge variant="outline" class="px-1.5 py-0 text-[11px]">{{ roleLabel }}</Badge>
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

      <!-- Route Content -->
      <main class="flex-1 p-4 sm:p-6 lg:p-8">
        <div class="mx-auto flex w-full max-w-6xl flex-col gap-4">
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

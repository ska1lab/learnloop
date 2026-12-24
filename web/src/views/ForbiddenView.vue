<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ShieldAlert, Undo2 } from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { formatIdentityLabel } from '@/config/navigation'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const identityLabel = computed(() =>
  formatIdentityLabel(authStore.user, authStore.isDevPreviewSession),
)
const attemptedPath = computed(() => {
  const from = route.query.from
  return typeof from === 'string' && from.trim() ? from.trim() : route.fullPath
})

function goBack() {
  if (typeof window.history.state?.back === 'string') {
    router.back()
    return
  }
  void router.push({ name: ROUTE_NAMES.dashboard })
}
</script>

<template>
  <div class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <div class="flex flex-wrap items-center gap-2">
        <h1 class="text-2xl font-semibold tracking-tight text-foreground">
          {{ route.meta.title || '无权访问' }}
        </h1>
        <Badge variant="destructive" class="font-mono">403</Badge>
      </div>
      <p v-if="route.meta.group" class="text-sm text-muted-foreground">
        所属分组：{{ route.meta.group }}
      </p>
    </div>

    <Card class="max-w-2xl">
      <CardHeader>
        <div
          class="flex size-10 items-center justify-center rounded-lg bg-destructive/12 text-destructive"
        >
          <ShieldAlert class="size-5" aria-hidden="true" />
        </div>
        <CardTitle class="mt-2 text-base">没有权限访问该页面</CardTitle>
        <CardDescription>
          当前账号身份（{{ identityLabel }}）不具备访问目标页面的权限，您的当前登录会话仍保持有效。
        </CardDescription>
      </CardHeader>

      <CardContent class="flex flex-col gap-3">
        <div class="flex flex-col gap-1 rounded-lg border border-border bg-muted/40 p-3">
          <span class="text-xs font-medium text-muted-foreground">目标请求路径</span>
          <code class="break-all font-mono text-xs text-foreground">{{ attemptedPath }}</code>
        </div>
      </CardContent>

      <CardFooter class="flex flex-wrap gap-2 border-t border-border pt-4">
        <Button as-child size="sm">
          <RouterLink :to="{ name: ROUTE_NAMES.dashboard }">
            <ArrowLeft />
            <span>返回工作台</span>
          </RouterLink>
        </Button>
        <Button variant="outline" size="sm" @click="goBack">
          <Undo2 />
          <span>返回上一页</span>
        </Button>
      </CardFooter>
    </Card>
  </div>
</template>

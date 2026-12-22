<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, FileQuestion, Undo2 } from 'lucide-vue-next'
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
import { ROUTE_NAMES } from '@/config/pages'

const route = useRoute()
const router = useRouter()

function goBack() {
  if (window.history.length > 1) {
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
          {{ route.meta.title || '页面未找到' }}
        </h1>
        <Badge variant="outline" class="font-mono">404</Badge>
      </div>
      <p v-if="route.meta.group" class="text-sm text-muted-foreground">
        所属分组：{{ route.meta.group }}
      </p>
    </div>

    <Card class="max-w-2xl">
      <CardHeader>
        <div class="flex size-10 items-center justify-center rounded-lg bg-accent text-primary">
          <FileQuestion class="size-5" aria-hidden="true" />
        </div>
        <CardTitle class="mt-2 text-base">无法访问当前地址</CardTitle>
        <CardDescription>
          请求的页面不存在、路径可能已变更，或链接拼写有误。请核对地址后重试，或返回工作台继续操作。
        </CardDescription>
      </CardHeader>

      <CardContent>
        <div class="flex flex-col gap-1 rounded-lg border border-border bg-muted/40 p-3">
          <span class="text-xs font-medium text-muted-foreground">当前请求路径</span>
          <code class="break-all font-mono text-xs text-foreground">{{ route.fullPath }}</code>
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

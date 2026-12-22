<script setup lang="ts">
import { useRoute } from 'vue-router'
import { ArrowLeft, Construction, ShieldAlert } from 'lucide-vue-next'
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
</script>

<template>
  <div class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <div class="flex items-center gap-2">
        <h1 class="text-2xl font-semibold tracking-tight text-foreground">
          {{ route.meta.title || '功能模块' }}
        </h1>
        <Badge variant="outline">待开发</Badge>
      </div>
      <p v-if="route.meta.group" class="text-sm text-muted-foreground">
        所属分组：{{ route.meta.group }}
      </p>
    </div>

    <Card class="max-w-2xl">
      <CardHeader>
        <div class="flex size-10 items-center justify-center rounded-lg bg-accent text-primary">
          <Construction class="size-5" />
        </div>
        <CardTitle class="mt-2 text-base">模块尚未进入业务开发</CardTitle>
        <CardDescription>
          {{
            route.meta.summary ||
            '该路由为后台导航占位视图，将在对应后端表结构与接口契约落地后逐步实现。'
          }}
        </CardDescription>
      </CardHeader>

      <CardContent class="flex flex-col gap-3">
        <div
          v-if="route.meta.apiPrefix"
          class="flex flex-col gap-1 rounded-lg border border-border bg-muted/40 p-3"
        >
          <span class="text-xs font-medium text-muted-foreground">规划接口前缀</span>
          <code class="font-mono text-xs text-foreground">{{ route.meta.apiPrefix }}</code>
        </div>
        <div
          v-if="route.meta.constraint"
          class="flex items-start gap-2.5 rounded-lg border border-primary/20 bg-accent/50 p-3"
        >
          <ShieldAlert class="mt-0.5 size-4 shrink-0 text-primary" />
          <div class="flex flex-col gap-0.5">
            <span class="text-xs font-medium text-foreground">设计硬约束</span>
            <span class="text-xs leading-relaxed text-muted-foreground">{{
              route.meta.constraint
            }}</span>
          </div>
        </div>
      </CardContent>

      <CardFooter class="border-t border-border pt-4">
        <Button as-child variant="outline" size="sm">
          <RouterLink :to="{ name: ROUTE_NAMES.dashboard }">
            <ArrowLeft />
            <span>返回工作台</span>
          </RouterLink>
        </Button>
      </CardFooter>
    </Card>
  </div>
</template>

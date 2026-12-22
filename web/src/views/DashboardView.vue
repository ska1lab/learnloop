<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  BookOpen,
  Bot,
  CheckCircle2,
  FileSearch,
  RefreshCw,
  Server,
  ShieldCheck,
  Smartphone,
  WifiOff,
} from 'lucide-vue-next'
import { fetchHealth, isValidHealthPayload } from '@/api/health'
import { isApiError } from '@/utils/request'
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
import { useAuthStore } from '@/stores/auth'

type HealthState = 'idle' | 'loading' | 'ok' | 'error'

const authStore = useAuthStore()

const healthState = ref<HealthState>('idle')
const healthSummary = ref('')
const healthLatency = ref<number | null>(null)
const healthPayload = ref<string>('')
const checkedAt = ref('')

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 12) return '早上好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const roleText = computed(() => (authStore.user?.role === 'admin' ? '平台管理员' : '授课教师'))

const stackCards = [
  {
    name: '统一后端',
    path: 'backend/',
    status: '底座就绪',
    variant: 'accent' as const,
    detail:
      'Spring Boot 4.1.2、JDK 21、MyBatis-Plus、PostgreSQL + pgvector 与无状态 Bearer Token 鉴权骨架。',
    icon: Server,
  },
  {
    name: '教师与管理员端',
    path: 'web/',
    status: '当前脚手架',
    variant: 'default' as const,
    detail: 'Vue 3、Vite、TypeScript、Pinia、Vue Router、Tailwind CSS v4 与 shadcn-vue 基础布局。',
    icon: BookOpen,
  },
  {
    name: '学生端',
    path: 'mobile/',
    status: '待开发',
    variant: 'outline' as const,
    detail: '规划采用 UniApp 对接 /api/mobile/**，支持课程学习任务、问答引用与学习计划确认。',
    icon: Smartphone,
  },
]

const upcomingModules = [
  {
    title: '课程管理',
    to: '/courses',
    description: '课程、成员关系与学习任务管理（双重权限校验）。',
    icon: BookOpen,
  },
  {
    title: '知识库与 RAG',
    to: '/rag-sandbox',
    description: '课程级 pgvector 向量检索、原文引用与拒答验证。',
    icon: FileSearch,
  },
  {
    title: '智能体工作流',
    to: '/agent/approvals',
    description: '教师助手草稿与人工确认状态流转队列。',
    icon: Bot,
  },
  {
    title: '系统与审计',
    to: '/system/audit',
    description: '用户角色配置、权限拒绝记录与关键操作留痕。',
    icon: ShieldCheck,
  },
]

async function checkBackendHealth() {
  healthState.value = 'loading'
  const start = performance.now()
  try {
    const res = await fetchHealth()
    healthLatency.value = Math.round(performance.now() - start)
    if (!isValidHealthPayload(res.data)) {
      healthState.value = 'error'
      healthSummary.value = '健康检查响应数据格式异常'
      healthPayload.value = ''
      checkedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
      return
    }
    healthState.value = 'ok'
    healthSummary.value = `code: ${res.code}，服务响应正常`
    healthPayload.value = JSON.stringify(res.data, null, 2)
    checkedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (err) {
    healthLatency.value = Math.round(performance.now() - start)
    if (isApiError(err) && err.kind === 'canceled') {
      healthState.value = 'idle'
      healthSummary.value = '健康检查请求已取消'
      healthPayload.value = ''
      checkedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
      return
    }
    healthState.value = 'error'
    healthSummary.value = err instanceof Error ? err.message : '无法连接后端健康检查接口'
    healthPayload.value = ''
    checkedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  }
}

onMounted(() => {
  checkBackendHealth()
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Greeting Header -->
    <section
      class="flex flex-col justify-between gap-4 border-b border-border pb-5 sm:flex-row sm:items-end"
    >
      <div class="flex flex-col gap-1.5">
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-2xl font-semibold tracking-tight text-foreground">
            {{ greeting }}，{{ authStore.user?.username || '用户' }}
          </h1>
          <Badge variant="accent">{{ roleText }}</Badge>
        </div>
        <p class="max-w-2xl text-sm leading-relaxed text-muted-foreground">
          当前处于工程化底座阶段。此页面仅展示真实后端连通状态与三端结构，不包含模拟教学统计数据。
        </p>
      </div>
      <Badge variant="outline" class="font-mono text-xs">
        API Contract: CommonResult&lt;T&gt;
      </Badge>
    </section>

    <!-- Backend Health Card -->
    <Card>
      <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div class="flex flex-col gap-1">
          <div class="flex items-center gap-2">
            <CardTitle>后端连通性检查</CardTitle>
            <Badge v-if="healthState === 'ok'" variant="accent">
              <CheckCircle2 />
              已连接
            </Badge>
            <Badge v-else-if="healthState === 'error'" variant="destructive">
              <WifiOff />
              未连接
            </Badge>
            <Badge v-else-if="healthState === 'loading'" variant="secondary">检测中</Badge>
            <Badge v-else variant="secondary">待检测</Badge>
          </div>
          <CardDescription>
            通过 Vite 代理请求
            <code class="font-mono text-xs text-foreground">GET /api/health</code>（目标端口
            <code class="font-mono text-xs">127.0.0.1:8080</code>）
          </CardDescription>
        </div>
        <Button
          variant="outline"
          size="sm"
          :disabled="healthState === 'loading'"
          @click="checkBackendHealth"
        >
          <RefreshCw :class="healthState === 'loading' ? 'animate-spin' : ''" />
          <span>重新检测</span>
        </Button>
      </CardHeader>

      <CardContent class="flex flex-col gap-3">
        <div class="rounded-lg border border-border bg-muted/40 px-4 py-3 text-sm">
          <p class="font-medium text-foreground">
            {{ healthSummary || '正在发起健康检查请求...' }}
          </p>
          <p v-if="healthState === 'error'" class="mt-1 text-xs text-muted-foreground">
            如需联调，请先在仓库根目录启动后端服务（参考 README 快速启动说明），然后点击“重新检测”。
          </p>
        </div>
        <pre
          v-if="healthPayload"
          class="overflow-x-auto rounded-lg border border-border bg-muted/50 p-3 font-mono text-xs leading-relaxed text-foreground"
          >{{ healthPayload }}</pre>
      </CardContent>

      <CardFooter class="justify-between border-t border-border pt-4 text-xs text-muted-foreground">
        <span>最近检测：{{ checkedAt || '—' }}</span>
        <span class="font-mono">{{ healthLatency !== null ? `${healthLatency} ms` : '—' }}</span>
      </CardFooter>
    </Card>

    <!-- Three-End Collaboration -->
    <section class="flex flex-col gap-3">
      <h2 class="text-base font-semibold tracking-tight text-foreground">三端架构分工</h2>
      <div class="grid gap-4 md:grid-cols-3">
        <Card v-for="item in stackCards" :key="item.path" class="gap-3 py-4">
          <CardHeader class="px-4">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 text-foreground">
                <component :is="item.icon" class="size-4 text-primary" />
                <CardTitle class="text-sm">{{ item.name }}</CardTitle>
              </div>
              <Badge :variant="item.variant">{{ item.status }}</Badge>
            </div>
            <CardDescription class="font-mono text-xs">{{ item.path }}</CardDescription>
          </CardHeader>
          <CardContent class="px-4">
            <p class="text-sm leading-relaxed text-muted-foreground">{{ item.detail }}</p>
          </CardContent>
        </Card>
      </div>
    </section>

    <!-- Upcoming Modules -->
    <section class="flex flex-col gap-3">
      <h2 class="text-base font-semibold tracking-tight text-foreground">待开发模块入口</h2>
      <div class="grid gap-3 sm:grid-cols-2">
        <RouterLink
          v-for="mod in upcomingModules"
          :key="mod.to"
          :to="mod.to"
          class="group flex items-start gap-3.5 rounded-xl border border-border bg-card p-4 transition-colors outline-none hover:border-primary/40 hover:bg-accent/40 focus-visible:ring-2 focus-visible:ring-ring"
        >
          <div
            class="flex size-9 shrink-0 items-center justify-center rounded-lg bg-accent text-primary"
          >
            <component :is="mod.icon" class="size-4" />
          </div>
          <div class="flex min-w-0 flex-col gap-1">
            <div class="flex items-center gap-2">
              <span class="text-sm font-medium text-foreground">{{ mod.title }}</span>
              <Badge variant="outline" class="px-1.5 py-0 text-[11px]">待开发</Badge>
            </div>
            <p class="text-xs leading-relaxed text-muted-foreground">{{ mod.description }}</p>
          </div>
        </RouterLink>
      </div>
    </section>
  </div>
</template>

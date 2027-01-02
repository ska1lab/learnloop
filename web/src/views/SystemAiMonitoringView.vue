<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  Activity,
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Cpu,
  Loader2,
  RefreshCw,
  ShieldAlert,
} from 'lucide-vue-next'
import { fetchAiRuntimeOverviewApi, triggerAdminCourseRebuildApi } from '@/api/aiMonitoring'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { usePermission } from '@/composables/usePermission'
import { useAuthStore } from '@/stores/auth'
import type { AiRuntimeOverview } from '@/types/aiMonitoring'
import { formatDateTime } from '@/utils/date'
import { createQaIdempotencyKey } from '@/utils/qa'
import { isApiError } from '@/utils/request'

const PURPOSE_LABELS: Record<string, string> = {
  EMBEDDING: '向量化',
  ANSWER_GENERATION: '回答生成',
  CITATION_REPAIR: '引用修正',
  RETRIEVAL_DIAGNOSTIC: '检索诊断',
  ADMIN_CONNECTIVITY_TEST: '连通性测试',
  AGENT_GENERATION: '助手生成',
  AGENT_TOOL_RETRIEVAL: '助手工具检索',
}

const authStore = useAuthStore()
const { hasPermission, isIndependentAdmin } = usePermission()

const canQuery = computed(
  () => isIndependentAdmin.value && hasPermission('system:ai-monitoring:query'),
)
const canRebuild = computed(
  () => isIndependentAdmin.value && hasPermission('system:ai-monitoring:rebuild'),
)

const loading = ref(false)
const forbidden = ref(false)
const error = ref('')
const actionError = ref('')
const notice = ref('')
const overview = ref<AiRuntimeOverview | null>(null)
const rebuildingCourseId = ref('')
const confirmCourseId = ref('')
const manualCourseId = ref('')
const manualConfirmCourseId = ref('')

let seq = 0
let abortController: AbortController | null = null

function formatMs(value: number | null): string {
  if (value === null || value === undefined || Number.isNaN(value)) return '暂无数据'
  return `${Math.round(value)} ms`
}

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  seq += 1
}

const authIdentityKey = computed(() =>
  [
    authStore.user?.id ?? '',
    authStore.loginEpoch,
    authStore.user?.userType ?? '',
    [...(authStore.user?.roles ?? [])].sort().join(','),
    [...(authStore.user?.permissions ?? [])].sort().join(','),
  ].join('|'),
)
let unmounted = false

async function loadOverview() {
  if (!canQuery.value) {
    abortInFlight()
    forbidden.value = true
    overview.value = null
    error.value = ''
    confirmCourseId.value = ''
    rebuildingCourseId.value = ''
    actionError.value = ''
    notice.value = ''
    return
  }
  abortInFlight()
  const mySeq = seq
  const stamp = authIdentityKey.value
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  error.value = ''
  forbidden.value = false
  try {
    const data = await fetchAiRuntimeOverviewApi(controller.signal)
    if (unmounted || mySeq !== seq || stamp !== authIdentityKey.value) return
    overview.value = data
  } catch (err) {
    if (unmounted || mySeq !== seq || stamp !== authIdentityKey.value || controller.signal.aborted)
      return
    overview.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      forbidden.value = true
      confirmCourseId.value = ''
      actionError.value = ''
      notice.value = ''
      error.value = err.message || '仅独立管理员可查看 AI 运行概览'
      return
    }
    error.value = isApiError(err) ? err.message : '加载运行概览失败，请稍后重试'
  } finally {
    if (!unmounted && mySeq === seq) {
      loading.value = false
      abortController = null
    }
  }
}

function resetActionState() {
  confirmCourseId.value = ''
  manualCourseId.value = ''
  manualConfirmCourseId.value = ''
  rebuildingCourseId.value = ''
  actionError.value = ''
  notice.value = ''
}

function requestManualRebuild() {
  actionError.value = ''
  notice.value = ''
  const trimmed = manualCourseId.value.trim()
  if (!/^[1-9]\d*$/.test(trimmed)) {
    actionError.value = '请输入有效的课程 ID（正整数）。'
    return
  }
  manualConfirmCourseId.value = trimmed
}

async function confirmRebuild(courseId: string) {
  if (!canRebuild.value || rebuildingCourseId.value) return
  const stamp = authIdentityKey.value
  rebuildingCourseId.value = courseId
  actionError.value = ''
  notice.value = ''
  try {
    const result = await triggerAdminCourseRebuildApi(courseId, createQaIdempotencyKey())
    if (unmounted || stamp !== authIdentityKey.value) return
    confirmCourseId.value = ''
    manualConfirmCourseId.value = ''
    if (manualCourseId.value.trim() === courseId) manualCourseId.value = ''
    notice.value = `已为课程 ${courseId} 提交 ${result.enqueuedCount} 个维护性重建任务。`
    await loadOverview()
  } catch (err) {
    if (unmounted || stamp !== authIdentityKey.value) return
    if (isApiError(err) && err.kind === 'forbidden') {
      abortInFlight()
      forbidden.value = true
      overview.value = null
      resetActionState()
      error.value = err.message || '无权触发维护性重建'
      return
    }
    actionError.value = isApiError(err) ? err.message : '触发维护性重建失败'
  } finally {
    if (!unmounted && stamp === authIdentityKey.value && rebuildingCourseId.value === courseId) {
      rebuildingCourseId.value = ''
    }
  }
}

watch(authIdentityKey, () => {
  abortInFlight()
  overview.value = null
  error.value = ''
  resetActionState()
  void loadOverview()
})

onMounted(() => {
  void loadOverview()
})

onBeforeUnmount(() => {
  unmounted = true
  abortInFlight()
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="ai-monitoring-page">
    <section class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
          AI 运行概览
        </h1>
        <p class="text-[14px] text-[var(--ink-2)]">
          仅独立管理员可见；展示生效模型掩码、当日调用/耗时/重试/用量、索引队列与脱敏异常，不含任何教学正文或个人问答。
        </p>
      </div>
      <Button
        v-if="canQuery && !forbidden"
        type="button"
        variant="ghost"
        size="sm"
        :disabled="loading"
        data-testid="ai-monitoring-refresh-btn"
        @click="loadOverview"
      >
        <Loader2 v-if="loading" class="size-3.5 animate-spin" />
        <RefreshCw v-else class="size-3.5" :stroke-width="1.5" />
        <span>刷新</span>
      </Button>
    </section>

    <Alert v-if="forbidden" variant="destructive" data-testid="ai-monitoring-forbidden">
      <ShieldAlert class="size-4" />
      <AlertTitle>无权访问</AlertTitle>
      <AlertDescription>仅独立管理员可查看 AI 运行概览与触发维护性重建。</AlertDescription>
    </Alert>

    <template v-else>
      <Alert v-if="error" variant="destructive" data-testid="ai-monitoring-error">
        <AlertCircle class="size-4" />
        <AlertTitle>加载失败</AlertTitle>
        <AlertDescription>{{ error }}</AlertDescription>
      </Alert>

      <Alert v-if="actionError" variant="destructive" data-testid="ai-monitoring-action-error">
        <AlertCircle class="size-4" />
        <AlertTitle>操作失败</AlertTitle>
        <AlertDescription>{{ actionError }}</AlertDescription>
      </Alert>

      <Alert v-if="notice" data-testid="ai-monitoring-notice">
        <CheckCircle2 class="size-4" />
        <AlertTitle>操作已受理</AlertTitle>
        <AlertDescription>{{ notice }}</AlertDescription>
      </Alert>

      <div v-if="loading && !overview" class="flex flex-col gap-4">
        <div class="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
          <Skeleton v-for="n in 4" :key="n" class="h-[164px] rounded-[16px]" />
        </div>
        <Skeleton class="h-44 rounded-[10px]" />
      </div>

      <template v-else-if="overview">
        <div
          v-if="overview.alerts.length > 0"
          class="flex flex-col gap-2"
          data-testid="ai-monitoring-alerts"
        >
          <Alert
            v-for="alert in overview.alerts"
            :key="alert.code"
            :variant="alert.severity === 'CRITICAL' ? 'destructive' : 'default'"
          >
            <AlertTriangle class="size-4" />
            <AlertTitle>{{ alert.message }}</AlertTitle>
            <AlertDescription>{{ alert.recommendation }}</AlertDescription>
          </Alert>
        </div>

        <!-- 4 Fintrack Stat Cards -->
        <div class="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
          <section
            class="flex min-h-[164px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
          >
            <div class="flex items-center justify-between gap-2 text-[14px] text-[var(--ink-2)]">
              <span>全局运行状态</span>
            </div>
            <div class="mt-4" data-testid="ai-monitoring-global-state">
              <Badge
                :variant="overview.globalDisabled ? 'bad' : 'ok'"
                class="px-2 py-1 text-[13px]"
              >
                {{ overview.globalDisabled ? '已全局停用' : '正常运行' }}
              </Badge>
            </div>
            <p class="mt-auto pt-3 text-[12px] text-muted-foreground tabular-nums">
              统计日期：{{ overview.date }}（{{ overview.timezone }}）
            </p>
          </section>

          <section
            class="flex min-h-[164px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
          >
            <div class="flex items-center justify-between gap-2 text-[14px] text-[var(--ink-2)]">
              <span>当日调用与重试</span>
              <span
                v-if="overview.todayTotalCalls > 0"
                class="rounded-[5px] bg-surface-chip px-1.5 py-0.5 text-[11px] font-medium text-foreground tabular-nums"
              >
                {{ Math.round((overview.todaySuccessCalls / overview.todayTotalCalls) * 100) }}%
                成功
              </span>
            </div>
            <div
              class="unslop-stat-num mt-3.5 text-foreground"
              data-testid="ai-monitoring-total-calls"
            >
              {{ overview.todayTotalCalls }}
            </div>
            <p class="mt-1 text-[12px] text-muted-foreground tabular-nums">
              成功 {{ overview.todaySuccessCalls }} · 失败 {{ overview.todayFailureCalls }} · 重试
              {{ overview.todayTotalRetries }}
            </p>
            <div v-if="overview.todayTotalCalls > 0" class="mt-auto pt-3">
              <div class="unslop-bar">
                <span
                  class="unslop-bar-fill"
                  :style="{
                    width: `${Math.round((overview.todaySuccessCalls / overview.todayTotalCalls) * 100)}%`,
                    '--bar-color':
                      overview.todayFailureCalls > 0
                        ? 'var(--accent-orange)'
                        : 'var(--accent-green)',
                  }"
                />
              </div>
            </div>
          </section>

          <section
            class="flex min-h-[164px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
          >
            <div class="text-[14px] text-[var(--ink-2)]">当日耗时（平均 / P95）</div>
            <div
              class="mt-3.5 text-[24px] leading-snug font-semibold tracking-tight text-foreground tabular-nums"
            >
              {{ formatMs(overview.todayAvgDurationMs) }} /
              {{ formatMs(overview.todayP95DurationMs) }}
            </div>
            <p class="mt-auto pt-3 text-[12px] text-muted-foreground">基于脱敏调用明细计算</p>
          </section>

          <section
            class="flex min-h-[164px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
          >
            <div class="text-[14px] text-[var(--ink-2)]">供应商 Token 用量</div>
            <div
              class="mt-3.5 text-[26px] leading-snug font-semibold tracking-tight text-foreground tabular-nums"
              data-testid="ai-monitoring-token-usage"
            >
              <template v-if="overview.tokenUsage.usageProvided">
                {{ overview.tokenUsage.totalTokens ?? '未提供' }}
              </template>
              <template v-else>未提供</template>
            </div>
            <p class="mt-auto pt-3 text-[12px] text-muted-foreground tabular-nums">
              <template v-if="overview.tokenUsage.usageProvided">
                输入 {{ overview.tokenUsage.inputTokens ?? '未提供' }} · 输出
                {{ overview.tokenUsage.outputTokens ?? '未提供' }}（缺项
                {{ overview.tokenUsage.missingCalls }}）
              </template>
              <template v-else>供应商未返回 token 用量</template>
            </p>
          </section>
        </div>

        <div class="grid gap-4 md:grid-cols-2">
          <Card>
            <CardHeader class="pb-2">
              <CardTitle class="flex items-center gap-2 text-sm">
                <Cpu class="size-4" />
                <span>生效 Chat 模型</span>
              </CardTitle>
            </CardHeader>
            <CardContent
              class="text-xs text-muted-foreground"
              data-testid="ai-monitoring-chat-model"
            >
              <template v-if="overview.activeChatModel">
                <p class="font-medium text-foreground">
                  {{ overview.activeChatModel.name }}（v{{ overview.activeChatModel.versionNo }}）
                </p>
                <p class="mt-1">
                  {{ overview.activeChatModel.provider }} · {{ overview.activeChatModel.modelName }}
                </p>
                <p class="mt-1">
                  凭据：{{
                    overview.activeChatModel.credentialMask ||
                    (overview.activeChatModel.credentialPresent ? '****' : '免密')
                  }}
                </p>
              </template>
              <p v-else>暂未启用</p>
            </CardContent>
          </Card>

          <Card>
            <CardHeader class="pb-2">
              <CardTitle class="flex items-center gap-2 text-sm">
                <Activity class="size-4" />
                <span>生效 Embedding 模型</span>
              </CardTitle>
            </CardHeader>
            <CardContent
              class="text-xs text-muted-foreground"
              data-testid="ai-monitoring-embedding-model"
            >
              <template v-if="overview.activeEmbeddingModel">
                <p class="font-medium text-foreground">
                  {{ overview.activeEmbeddingModel.name }}（v{{
                    overview.activeEmbeddingModel.versionNo
                  }}）
                </p>
                <p class="mt-1">
                  {{ overview.activeEmbeddingModel.provider }} ·
                  {{ overview.activeEmbeddingModel.modelName }} ·
                  {{ overview.activeEmbeddingModel.dimensions ?? '-' }} 维
                </p>
                <p class="mt-1">
                  凭据：{{
                    overview.activeEmbeddingModel.credentialMask ||
                    (overview.activeEmbeddingModel.credentialPresent ? '****' : '免密')
                  }}
                </p>
              </template>
              <p v-else>暂未启用</p>
            </CardContent>
          </Card>
        </div>

        <Card>
          <CardHeader class="pb-2">
            <CardTitle class="text-[15px] font-medium">按调用用途统计</CardTitle>
          </CardHeader>
          <CardContent class="p-0">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead class="pl-5">用途</TableHead>
                  <TableHead class="text-right">次数</TableHead>
                  <TableHead class="text-right">成功/失败</TableHead>
                  <TableHead class="text-right">重试</TableHead>
                  <TableHead class="text-right">平均/P95</TableHead>
                  <TableHead class="pr-5 text-right">总 Token</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="row in overview.purposeStats" :key="row.purpose">
                  <TableCell class="pl-5 font-medium">
                    {{ PURPOSE_LABELS[row.purpose] || row.purpose }}
                  </TableCell>
                  <TableCell class="text-right tabular-nums">{{ row.totalCalls }}</TableCell>
                  <TableCell class="text-right tabular-nums">
                    {{ row.successCalls }} / {{ row.failureCalls }}
                  </TableCell>
                  <TableCell class="text-right tabular-nums">{{ row.totalRetries }}</TableCell>
                  <TableCell class="text-right tabular-nums">
                    {{ formatMs(row.avgDurationMs) }} / {{ formatMs(row.p95DurationMs) }}
                  </TableCell>
                  <TableCell class="pr-5 text-right tabular-nums">
                    {{ row.reportedTokenCalls > 0 ? (row.totalTokens ?? '未提供') : '未提供' }}
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </CardContent>
        </Card>

        <div class="grid gap-4 lg:grid-cols-2">
          <Card>
            <CardHeader class="pb-2">
              <CardTitle class="text-[15px] font-medium">索引任务队列</CardTitle>
            </CardHeader>
            <CardContent class="grid grid-cols-3 gap-2 text-xs">
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">待处理</p>
                <p class="mt-1 text-[20px] font-semibold text-foreground tabular-nums">
                  {{ overview.indexQueue.pendingCount }}
                </p>
              </div>
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">阻塞等待</p>
                <p class="mt-1 text-[20px] font-semibold text-foreground tabular-nums">
                  {{ overview.indexQueue.blockedCount }}
                </p>
              </div>
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">执行中</p>
                <p class="mt-1 text-[20px] font-semibold text-foreground tabular-nums">
                  {{ overview.indexQueue.runningCount }}
                </p>
              </div>
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">等待重试</p>
                <p class="mt-1 text-[20px] font-semibold text-status-wait tabular-nums">
                  {{ overview.indexQueue.retryWaitCount }}
                </p>
              </div>
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">累计失败</p>
                <p class="mt-1 text-[20px] font-semibold text-status-bad tabular-nums">
                  {{ overview.indexQueue.failedCount }}
                </p>
              </div>
              <div class="rounded-[10px] border border-border bg-surface-column p-3">
                <p class="text-muted-foreground">今日成功</p>
                <p class="mt-1 text-[20px] font-semibold text-status-ok tabular-nums">
                  {{ overview.indexQueue.todaySucceededCount }}
                </p>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle class="text-sm">当日失败分类</CardTitle>
            </CardHeader>
            <CardContent class="text-xs">
              <p v-if="overview.failureCounts.length === 0" class="text-muted-foreground">
                今日无失败调用记录。
              </p>
              <div v-else class="flex flex-col gap-1.5">
                <div
                  v-for="item in overview.failureCounts"
                  :key="item.failureCategory"
                  class="flex items-center justify-between rounded-md bg-muted/40 px-2.5 py-1.5"
                >
                  <span class="font-mono">{{ item.failureCategory }}</span>
                  <span class="font-semibold">{{ item.count }}</span>
                </div>
              </div>
            </CardContent>
          </Card>
        </div>

        <Card data-testid="ai-monitoring-rebuild-courses">
          <CardHeader>
            <CardTitle class="text-sm">
              待重建课程（共
              {{ overview.rebuildCourseTotalCount ?? overview.rebuildCourses.length }}
              门，最小标识）
            </CardTitle>
            <CardDescription
              >仅展示课程编号、状态与目标计数，不包含资料名称或教学内容。</CardDescription
            >
          </CardHeader>
          <CardContent class="flex flex-col gap-3 text-xs">
            <Alert v-if="overview.rebuildCoursesTruncated" data-testid="ai-rebuild-truncated-alert">
              <AlertTriangle class="size-4" />
              <AlertTitle>待重建课程列表已截断</AlertTitle>
              <AlertDescription>
                当前共 {{ overview.rebuildCourseTotalCount }} 门课程待重建，列表仅展示前
                {{ overview.rebuildCourses.length }}
                门。处理完当前批次后将自动显示后续课程，也可在下方输入课程 ID 手动触发维护性重建。
              </AlertDescription>
            </Alert>
            <div
              v-if="canRebuild"
              class="flex flex-wrap items-center gap-2 rounded-lg border border-dashed border-border p-3"
              data-testid="ai-rebuild-manual-panel"
            >
              <Input
                v-model="manualCourseId"
                class="h-8 w-44 text-xs"
                placeholder="输入课程 ID 手动重建"
                data-testid="ai-rebuild-manual-input"
              />
              <template v-if="manualConfirmCourseId">
                <span class="text-muted-foreground">
                  确认重建课程 {{ manualConfirmCourseId }}？
                </span>
                <Button
                  type="button"
                  size="sm"
                  :disabled="rebuildingCourseId === manualConfirmCourseId"
                  data-testid="ai-rebuild-manual-confirm"
                  @click="confirmRebuild(manualConfirmCourseId)"
                >
                  {{ rebuildingCourseId === manualConfirmCourseId ? '提交中…' : '确认重建' }}
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  data-testid="ai-rebuild-manual-cancel"
                  @click="manualConfirmCourseId = ''"
                >
                  取消
                </Button>
              </template>
              <Button
                v-else
                type="button"
                size="sm"
                variant="outline"
                :disabled="rebuildingCourseId !== ''"
                data-testid="ai-rebuild-manual-btn"
                @click="requestManualRebuild"
              >
                按 ID 触发维护性重建
              </Button>
            </div>
            <p v-if="overview.rebuildCourses.length === 0" class="text-muted-foreground">
              当前无待重建课程。
            </p>
            <div v-else class="flex flex-col gap-2">
              <div
                v-for="course in overview.rebuildCourses"
                :key="course.courseId"
                class="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border p-3"
                :data-testid="`ai-rebuild-course-${course.courseId}`"
              >
                <div class="flex flex-wrap items-center gap-2">
                  <span class="font-mono font-medium text-foreground">{{ course.courseNo }}</span>
                  <Badge variant="outline">{{ course.courseStatus }}</Badge>
                  <span class="text-muted-foreground">
                    目标 {{ course.totalTargets }}（待处理 {{ course.pendingTargets }} / 就绪
                    {{ course.readyTargets }} / 失败 {{ course.failedTargets }} / 已排除
                    {{ course.excludedTargets }}）
                  </span>
                </div>
                <div v-if="canRebuild" class="flex items-center gap-2">
                  <template v-if="confirmCourseId === course.courseId">
                    <Button
                      type="button"
                      size="sm"
                      :disabled="rebuildingCourseId === course.courseId"
                      :data-testid="`ai-rebuild-confirm-${course.courseId}`"
                      @click="confirmRebuild(course.courseId)"
                    >
                      {{ rebuildingCourseId === course.courseId ? '提交中…' : '确认重建' }}
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      :data-testid="`ai-rebuild-cancel-${course.courseId}`"
                      @click="confirmCourseId = ''"
                    >
                      取消
                    </Button>
                  </template>
                  <Button
                    v-else
                    type="button"
                    size="sm"
                    variant="outline"
                    :disabled="rebuildingCourseId !== ''"
                    :data-testid="`ai-rebuild-btn-${course.courseId}`"
                    @click="confirmCourseId = course.courseId"
                  >
                    触发维护性重建
                  </Button>
                </div>
              </div>
            </div>
          </CardContent>
        </Card>

        <div class="grid gap-4 lg:grid-cols-2">
          <Card>
            <CardHeader>
              <CardTitle class="text-sm">近期脱敏异常</CardTitle>
            </CardHeader>
            <CardContent class="text-xs">
              <p v-if="overview.recentFailures.length === 0" class="text-muted-foreground">
                暂无记录。
              </p>
              <div v-else class="flex flex-col gap-1.5">
                <div
                  v-for="(item, index) in overview.recentFailures"
                  :key="`${item.traceId}-${item.startedAt}-${item.purpose}-${index}`"
                  class="rounded-md border border-border/70 p-2"
                >
                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <span class="font-medium text-foreground">
                      {{ PURPOSE_LABELS[item.purpose] || item.purpose }} ·
                      {{ item.failureCategory }}
                    </span>
                    <span class="text-muted-foreground">{{ formatDateTime(item.startedAt) }}</span>
                  </div>
                  <p class="mt-0.5 text-muted-foreground">
                    HTTP {{ item.httpStatus ?? '-' }} · 重试 {{ item.retryCount }} ·
                    {{ item.durationMs }} ms · trace {{ item.traceId }}
                  </p>
                </div>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle class="text-sm">近期模型配置变更</CardTitle>
            </CardHeader>
            <CardContent class="text-xs">
              <p v-if="overview.recentConfigChanges.length === 0" class="text-muted-foreground">
                暂无记录。
              </p>
              <div v-else class="flex flex-col gap-1.5">
                <div
                  v-for="item in overview.recentConfigChanges"
                  :key="item.eventId"
                  class="rounded-md border border-border/70 p-2"
                >
                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <span class="font-mono font-medium text-foreground">{{ item.eventType }}</span>
                    <span class="text-muted-foreground">{{ formatDateTime(item.occurredAt) }}</span>
                  </div>
                  <p class="mt-0.5 text-muted-foreground">
                    结果 {{ item.result }}
                    <template v-if="item.modelType"> · {{ item.modelType }}</template>
                    <template v-if="item.versionNo"> · v{{ item.versionNo }}</template>
                  </p>
                </div>
              </div>
            </CardContent>
          </Card>
        </div>
      </template>
    </template>
  </div>
</template>

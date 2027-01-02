<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  AlertCircle,
  ChevronLeft,
  ChevronRight,
  Eye,
  Loader2,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-vue-next'
import { fetchSystemAuditLogsApi } from '@/api/audit'
import AuditLogDetailSheet from '@/components/audit/AuditLogDetailSheet.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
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
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { usePermission } from '@/composables/usePermission'
import { useAuthStore } from '@/stores/auth'
import {
  ALL_AUDIT_EVENT_TYPES,
  DUAL_ROLE_TEACHER_AUDIT_EVENT_TYPES,
  formatAuditEventTypeLabel,
  formatAuditResultLabel,
  type AuditEventType,
  type AuditLogSummary,
  type AuditResult,
} from '@/types/audit'
import { formatUserTypeLabel } from '@/types/user'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

type ViewState = 'idle' | 'loading' | 'ready' | 'empty' | 'error' | 'forbidden'

const auth = useAuthStore()
const { hasPermission, isDualRoleTeacher, managementScopeText } = usePermission()

const canListAudit = computed(() => hasPermission('system:audit:list'))
const canQueryAudit = computed(() => hasPermission('system:audit:query'))

const eventTypeOptions = computed(() =>
  isDualRoleTeacher.value ? DUAL_ROLE_TEACHER_AUDIT_EVENT_TYPES : ALL_AUDIT_EVENT_TYPES,
)

const viewState = ref<ViewState>('idle')
const errorMessage = ref('')
const filterError = ref('')

const logs = ref<AuditLogSummary[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 10

const filters = reactive<{
  actorKeyword: string
  actorUserId: string
  targetKeyword: string
  targetUserId: string
  eventType: '' | AuditEventType
  result: '' | AuditResult
  occurredFrom: string
  occurredTo: string
}>({
  actorKeyword: '',
  actorUserId: '',
  targetKeyword: '',
  targetUserId: '',
  eventType: '',
  result: '',
  occurredFrom: '',
  occurredTo: '',
})

const selectedAuditId = ref<string | null>(null)
let listRequestSeq = 0

// 切换账号或重新登录后，关闭旧会话打开的详情抽屉并清空旧列表防止串号
watch([() => auth.user?.id, () => auth.loginEpoch], () => {
  listRequestSeq++
  selectedAuditId.value = null
  logs.value = []
  total.value = 0
  if (viewState.value !== 'forbidden') {
    viewState.value = 'idle'
  }
})

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

function toIsoUtc(localValue: string, endOfMinute = false): string | undefined {
  const trimmed = localValue.trim()
  if (!trimmed) return undefined
  const date = new Date(trimmed)
  if (Number.isNaN(date.getTime())) return undefined
  if (endOfMinute && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(trimmed)) {
    date.setSeconds(59, 999)
  }
  return date.toISOString()
}

function validateFilters(): boolean {
  filterError.value = ''
  const actorUserId = filters.actorUserId.trim()
  if (actorUserId && !/^[1-9]\d*$/.test(actorUserId)) {
    filterError.value = '操作者用户 ID 必须为正整数'
    return false
  }
  const targetUserId = filters.targetUserId.trim()
  if (targetUserId && !/^[1-9]\d*$/.test(targetUserId)) {
    filterError.value = '目标用户 ID 必须为正整数'
    return false
  }
  const fromIso = toIsoUtc(filters.occurredFrom)
  const toIso = toIsoUtc(filters.occurredTo, true)
  if (filters.occurredFrom.trim() && !fromIso) {
    filterError.value = '发生开始时间格式不正确'
    return false
  }
  if (filters.occurredTo.trim() && !toIso) {
    filterError.value = '发生结束时间格式不正确'
    return false
  }
  if (fromIso && toIso && fromIso > toIso) {
    filterError.value = '发生开始时间不能晚于结束时间'
    return false
  }
  return true
}

async function loadAuditLogs() {
  if (!canListAudit.value) {
    viewState.value = 'forbidden'
    errorMessage.value = '当前账号缺少安全审计查询权限（system:audit:list）。'
    return
  }
  if (!validateFilters()) {
    return
  }
  const seq = ++listRequestSeq
  viewState.value = 'loading'
  errorMessage.value = ''
  try {
    const res = await fetchSystemAuditLogsApi({
      pageNo: pageNo.value,
      pageSize,
      actorKeyword: filters.actorKeyword.trim() || undefined,
      actorUserId: filters.actorUserId.trim() || undefined,
      targetKeyword: filters.targetKeyword.trim() || undefined,
      targetUserId: filters.targetUserId.trim() || undefined,
      eventType: filters.eventType || undefined,
      result: filters.result || undefined,
      occurredFrom: toIsoUtc(filters.occurredFrom),
      occurredTo: toIsoUtc(filters.occurredTo, true),
    })
    if (seq !== listRequestSeq) return
    logs.value = res.list
    total.value = res.total
    viewState.value = res.list.length > 0 ? 'ready' : 'empty'
  } catch (err) {
    if (seq !== listRequestSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      viewState.value = 'forbidden'
      errorMessage.value = '无权查询安全审计日志，当前登录状态已保留。'
      return
    }
    viewState.value = 'error'
    errorMessage.value =
      err instanceof Error && err.message ? err.message : '加载安全审计日志失败，请稍后重试'
  }
}

function handleSearch() {
  pageNo.value = 1
  void loadAuditLogs()
}

function handleReset() {
  filters.actorKeyword = ''
  filters.actorUserId = ''
  filters.targetKeyword = ''
  filters.targetUserId = ''
  filters.eventType = ''
  filters.result = ''
  filters.occurredFrom = ''
  filters.occurredTo = ''
  filterError.value = ''
  pageNo.value = 1
  void loadAuditLogs()
}

function goPage(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value || nextPage === pageNo.value) return
  pageNo.value = nextPage
  void loadAuditLogs()
}

function openDetail(id: string) {
  if (!canQueryAudit.value) return
  selectedAuditId.value = id
}

function closeDetail() {
  selectedAuditId.value = null
}

onMounted(() => {
  void loadAuditLogs()
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Header -->
    <section class="flex flex-col justify-between gap-4 sm:flex-row sm:items-start">
      <div class="flex flex-col gap-1">
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
            审计日志
          </h1>
          <Badge variant="secondary" data-testid="audit-scope-badge">{{
            managementScopeText
          }}</Badge>
        </div>
        <p class="max-w-2xl text-[14px] text-[var(--ink-2)]">
          只读追溯管理范围内的安全操作与异常事件，按操作者、目标用户和事件类型共同隔离，不提供编辑、删除和导出功能。
        </p>
      </div>
      <Button
        variant="ghost"
        size="sm"
        data-testid="audit-refresh-btn"
        :disabled="viewState === 'loading'"
        @click="loadAuditLogs"
      >
        <RefreshCw :class="viewState === 'loading' ? 'animate-spin' : ''" :stroke-width="1.5" />
        <span>刷新</span>
      </Button>
    </section>

    <!-- Forbidden -->
    <Alert v-if="viewState === 'forbidden'" variant="destructive" data-testid="audit-forbidden">
      <ShieldAlert />
      <AlertTitle>无权访问</AlertTitle>
      <AlertDescription>{{ errorMessage }}</AlertDescription>
    </Alert>

    <template v-else>
      <!-- Filters -->
      <Card>
        <CardContent class="pt-5">
          <form
            class="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4"
            novalidate
            data-testid="audit-filter-form"
            @submit.prevent="handleSearch"
          >
            <div class="flex flex-col gap-1.5">
              <Label for="audit-actor-keyword">操作者关键词</Label>
              <Input
                id="audit-actor-keyword"
                v-model="filters.actorKeyword"
                data-testid="audit-filter-actor-keyword"
                placeholder="登录名或姓名"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-actor-id">操作者 ID</Label>
              <Input
                id="audit-actor-id"
                v-model="filters.actorUserId"
                data-testid="audit-filter-actor-id"
                placeholder="精确用户 ID"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-target-keyword">目标用户关键词</Label>
              <Input
                id="audit-target-keyword"
                v-model="filters.targetKeyword"
                data-testid="audit-filter-target-keyword"
                placeholder="登录名或姓名"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-target-id">目标用户 ID</Label>
              <Input
                id="audit-target-id"
                v-model="filters.targetUserId"
                data-testid="audit-filter-target-id"
                placeholder="精确用户 ID"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-event-type">事件类型</Label>
              <select
                id="audit-event-type"
                v-model="filters.eventType"
                data-testid="audit-filter-event-type"
                class="flex h-[38px] w-full rounded-[8px] border border-border bg-card px-3 py-1 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
              >
                <option value="">全部可见事件</option>
                <option v-for="opt in eventTypeOptions" :key="opt.value" :value="opt.value">
                  {{ opt.label }}（{{ opt.value }}）
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-result">执行结果</Label>
              <select
                id="audit-result"
                v-model="filters.result"
                data-testid="audit-filter-result"
                class="flex h-[38px] w-full rounded-[8px] border border-border bg-card px-3 py-1 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
              >
                <option value="">全部结果</option>
                <option value="SUCCESS">成功</option>
                <option value="FAILURE">失败</option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-occurred-from">发生开始时间</Label>
              <Input
                id="audit-occurred-from"
                v-model="filters.occurredFrom"
                data-testid="audit-filter-from"
                type="datetime-local"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="audit-occurred-to">发生结束时间</Label>
              <Input
                id="audit-occurred-to"
                v-model="filters.occurredTo"
                data-testid="audit-filter-to"
                type="datetime-local"
              />
            </div>

            <div
              class="flex flex-wrap items-center justify-between gap-2 sm:col-span-2 lg:col-span-4"
            >
              <p
                v-if="filterError"
                class="text-xs text-destructive"
                data-testid="audit-filter-error"
              >
                {{ filterError }}
              </p>
              <span v-else class="text-xs text-muted-foreground">
                先限定管理范围再统计总数与分页；IP 与详情均已脱敏，绝不返回密码、令牌或摘要。
              </span>
              <div class="flex items-center gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  data-testid="audit-filter-reset"
                  @click="handleReset"
                >
                  <RotateCcw />
                  <span>重置</span>
                </Button>
                <Button type="submit" size="sm" data-testid="audit-filter-submit">
                  <Search />
                  <span>查询</span>
                </Button>
              </div>
            </div>
          </form>
        </CardContent>
      </Card>

      <!-- Audit Table Card -->
      <Card>
        <CardHeader class="pb-3">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div>
              <CardTitle class="text-base">安全审计记录</CardTitle>
              <CardDescription>共 {{ total }} 条可见范围内的审计记录</CardDescription>
            </div>
            <Badge v-if="!canQueryAudit" variant="outline" data-testid="audit-list-only-badge">
              仅列表查看（无详情权限）
            </Badge>
          </div>
        </CardHeader>

        <CardContent>
          <div
            v-if="viewState === 'loading'"
            class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            data-testid="audit-loading"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载审计日志...</span>
          </div>

          <Alert v-else-if="viewState === 'error'" variant="destructive" data-testid="audit-error">
            <AlertCircle />
            <AlertTitle>加载失败</AlertTitle>
            <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
              <span>{{ errorMessage }}</span>
              <Button variant="outline" size="sm" @click="loadAuditLogs">重试</Button>
            </AlertDescription>
          </Alert>

          <div
            v-else-if="viewState === 'empty'"
            class="flex flex-col items-center justify-center gap-2 rounded-lg border border-dashed border-border py-12 text-sm text-muted-foreground"
            data-testid="audit-empty"
          >
            <ShieldCheck class="size-6 opacity-50" aria-hidden="true" />
            <span>当前筛选条件下暂无可见安全审计记录</span>
          </div>

          <div v-else-if="viewState === 'ready'" class="overflow-x-auto" data-testid="audit-table">
            <table class="w-full min-w-[880px] border-collapse text-left text-sm">
              <thead>
                <tr class="border-b border-border text-xs text-muted-foreground">
                  <th class="py-2.5 pr-3 font-medium">发生时间</th>
                  <th class="px-3 py-2.5 font-medium">事件类型</th>
                  <th class="px-3 py-2.5 font-medium">结果</th>
                  <th class="px-3 py-2.5 font-medium">操作者</th>
                  <th class="px-3 py-2.5 font-medium">目标用户</th>
                  <th class="px-3 py-2.5 font-medium">终端 / 脱敏 IP</th>
                  <th class="px-3 py-2.5 font-medium">原因码</th>
                  <th class="py-2.5 pl-3 text-right font-medium">操作</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-border">
                <tr
                  v-for="item in logs"
                  :key="item.id"
                  :data-testid="`audit-row-${item.id}`"
                  class="hover:bg-muted/30"
                >
                  <td class="py-3 pr-3 font-mono text-xs text-foreground">
                    {{ formatDateTime(item.occurredAt) }}
                  </td>
                  <td class="px-3 py-3">
                    <div class="font-medium text-foreground">
                      {{ formatAuditEventTypeLabel(item.eventType) }}
                    </div>
                    <div class="mt-0.5 font-mono text-[11px] text-muted-foreground">
                      {{ item.eventType }}
                    </div>
                  </td>
                  <td class="px-3 py-3">
                    <Badge :variant="item.result === 'SUCCESS' ? 'ok' : 'bad'">
                      {{ formatAuditResultLabel(item.result) }}
                    </Badge>
                  </td>
                  <td class="px-3 py-3">
                    <template v-if="item.actorUserId || item.actorUsername || item.actorRealName">
                      <div class="flex flex-wrap items-center gap-1.5">
                        <span class="font-medium text-foreground">
                          {{ item.actorRealName || item.actorUsername || '未知用户' }}
                        </span>
                        <Badge
                          v-if="item.actorUserType"
                          variant="outline"
                          class="px-1.5 py-0 text-[11px]"
                        >
                          {{ formatUserTypeLabel(item.actorUserType) }}
                        </Badge>
                      </div>
                      <div class="mt-0.5 font-mono text-[11px] text-muted-foreground">
                        {{ item.actorUsername || '—' }} · ID {{ item.actorUserId || '—' }}
                      </div>
                    </template>
                    <span v-else class="text-xs text-muted-foreground">系统 / 匿名</span>
                  </td>
                  <td class="px-3 py-3">
                    <template
                      v-if="item.targetUserId || item.targetUsername || item.targetRealName"
                    >
                      <div class="flex flex-wrap items-center gap-1.5">
                        <span class="font-medium text-foreground">
                          {{ item.targetRealName || item.targetUsername || '未知用户' }}
                        </span>
                        <Badge
                          v-if="item.targetUserType"
                          variant="outline"
                          class="px-1.5 py-0 text-[11px]"
                        >
                          {{ formatUserTypeLabel(item.targetUserType) }}
                        </Badge>
                      </div>
                      <div class="mt-0.5 font-mono text-[11px] text-muted-foreground">
                        {{ item.targetUsername || '—' }} · ID {{ item.targetUserId || '—' }}
                      </div>
                    </template>
                    <span v-else class="text-xs text-muted-foreground">—</span>
                  </td>
                  <td class="px-3 py-3">
                    <div class="text-xs text-foreground">{{ item.clientType || '—' }}</div>
                    <div class="mt-0.5 font-mono text-[11px] text-muted-foreground">
                      {{ item.maskedIp || '—' }}
                    </div>
                  </td>
                  <td class="px-3 py-3 font-mono text-xs text-muted-foreground">
                    {{ item.reasonCode || '—' }}
                  </td>
                  <td class="py-3 pl-3 text-right">
                    <Button
                      v-if="canQueryAudit"
                      variant="outline"
                      size="sm"
                      :data-testid="`audit-view-detail-${item.id}`"
                      @click="openDetail(item.id)"
                    >
                      <Eye />
                      <span>查看详情</span>
                    </Button>
                    <span v-else class="text-xs text-muted-foreground">—</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </CardContent>

        <CardFooter
          v-if="viewState === 'ready' || total > 0"
          class="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4 text-xs text-muted-foreground"
        >
          <span data-testid="audit-total"
            >共 {{ total }} 条 · 第 {{ pageNo }} / {{ totalPages }} 页</span
          >
          <div class="flex items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              data-testid="audit-prev-page"
              :disabled="pageNo <= 1 || viewState === 'loading'"
              @click="goPage(pageNo - 1)"
            >
              <ChevronLeft />
              <span>上一页</span>
            </Button>
            <Button
              variant="outline"
              size="sm"
              data-testid="audit-next-page"
              :disabled="pageNo >= totalPages || viewState === 'loading'"
              @click="goPage(pageNo + 1)"
            >
              <span>下一页</span>
              <ChevronRight />
            </Button>
          </div>
        </CardFooter>
      </Card>
    </template>

    <AuditLogDetailSheet :audit-id="selectedAuditId" @close="closeDetail" />
  </div>
</template>

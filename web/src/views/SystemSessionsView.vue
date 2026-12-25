<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  AlertCircle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Loader2,
  LogOut,
  MonitorSmartphone,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
} from 'lucide-vue-next'
import { fetchSystemSessionsApi } from '@/api/sessions'
import ForceLogoutDialog from '@/components/sessions/ForceLogoutDialog.vue'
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
import type { SessionClientType, SystemSessionItem } from '@/types/session'
import { formatRoleLabel, formatUserTypeLabel } from '@/types/user'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

type ViewState = 'idle' | 'loading' | 'ready' | 'empty' | 'error' | 'forbidden'

const route = useRoute()
const auth = useAuthStore()
const { hasPermission, managementScopeText } = usePermission()

const canListSessions = computed(() => hasPermission('system:session:list'))
const canRevokeSessions = computed(() => hasPermission('system:session:revoke'))

const viewState = ref<ViewState>('idle')
const errorMessage = ref('')
const filterError = ref('')
const actionSuccess = ref('')

const sessions = ref<SystemSessionItem[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 10

const filters = reactive<{
  keyword: string
  userId: string
  clientType: '' | SessionClientType
  loginFrom: string
  loginTo: string
}>({
  keyword: '',
  userId: typeof route.query.userId === 'string' ? route.query.userId : '',
  clientType: '',
  loginFrom: '',
  loginTo: '',
})

const dialogState = ref<{ mode: 'single' | 'all-user'; target: SystemSessionItem } | null>(null)

// 切换账号或重新登录后，关闭旧会话发起的危险操作弹窗
watch([() => auth.user?.id, () => auth.loginEpoch], () => {
  dialogState.value = null
})

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

function toIsoUtc(localValue: string): string | undefined {
  const trimmed = localValue.trim()
  if (!trimmed) return undefined
  const date = new Date(trimmed)
  if (Number.isNaN(date.getTime())) return undefined
  return date.toISOString()
}

function validateFilters(): boolean {
  filterError.value = ''
  const userId = filters.userId.trim()
  if (userId && !/^[1-9]\d*$/.test(userId)) {
    filterError.value = '用户 ID 必须为正整数'
    return false
  }
  const fromIso = toIsoUtc(filters.loginFrom)
  const toIso = toIsoUtc(filters.loginTo)
  if (filters.loginFrom.trim() && !fromIso) {
    filterError.value = '登录开始时间格式不正确'
    return false
  }
  if (filters.loginTo.trim() && !toIso) {
    filterError.value = '登录结束时间格式不正确'
    return false
  }
  if (fromIso && toIso && fromIso > toIso) {
    filterError.value = '登录开始时间不能晚于结束时间'
    return false
  }
  return true
}

async function loadSessions() {
  if (!canListSessions.value) {
    viewState.value = 'forbidden'
    errorMessage.value = '当前账号缺少在线会话查询权限（system:session:list）。'
    return
  }
  if (!validateFilters()) {
    return
  }
  viewState.value = 'loading'
  errorMessage.value = ''
  try {
    const res = await fetchSystemSessionsApi({
      pageNo: pageNo.value,
      pageSize,
      userId: filters.userId.trim() || undefined,
      keyword: filters.keyword.trim() || undefined,
      clientType: filters.clientType || undefined,
      loginFrom: toIsoUtc(filters.loginFrom),
      loginTo: toIsoUtc(filters.loginTo),
    })
    sessions.value = res.list
    total.value = res.total
    viewState.value = res.list.length > 0 ? 'ready' : 'empty'
  } catch (err) {
    if (isApiError(err) && err.kind === 'forbidden') {
      viewState.value = 'forbidden'
      errorMessage.value = '无权查询在线会话，当前登录状态已保留。'
      return
    }
    viewState.value = 'error'
    errorMessage.value =
      err instanceof Error && err.message ? err.message : '加载在线会话列表失败，请稍后重试'
  }
}

function handleSearch() {
  actionSuccess.value = ''
  pageNo.value = 1
  void loadSessions()
}

function handleReset() {
  filters.keyword = ''
  filters.userId = ''
  filters.clientType = ''
  filters.loginFrom = ''
  filters.loginTo = ''
  filterError.value = ''
  actionSuccess.value = ''
  pageNo.value = 1
  void loadSessions()
}

function goPage(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value || nextPage === pageNo.value) return
  pageNo.value = nextPage
  void loadSessions()
}

function openForceLogout(mode: 'single' | 'all-user', target: SystemSessionItem) {
  if (!canRevokeSessions.value || !auth.user?.id || target.userId === auth.user.id) return
  actionSuccess.value = ''
  dialogState.value = { mode, target }
}

function handleDialogClose(completed: boolean) {
  const mode = dialogState.value?.mode
  dialogState.value = null
  if (completed) {
    actionSuccess.value =
      mode === 'all-user'
        ? '已强制下线目标用户的全部有效会话，其他用户不受影响。'
        : '已强制下线选定会话，其他设备及其他用户不受影响。'
    void loadSessions()
  }
}

onMounted(() => {
  void loadSessions()
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Header -->
    <section
      class="flex flex-col justify-between gap-4 border-b border-border pb-5 sm:flex-row sm:items-end"
    >
      <div class="flex flex-col gap-1.5">
        <div class="flex flex-wrap items-center gap-2.5">
          <h1 class="text-2xl font-semibold tracking-tight text-foreground">在线会话</h1>
          <Badge variant="accent" data-testid="session-scope-badge">{{
            managementScopeText
          }}</Badge>
        </div>
        <p class="max-w-2xl text-sm leading-relaxed text-muted-foreground">
          按用户、终端和登录时间筛选管理范围内的有效会话，并支持单会话或整用户强制下线。
        </p>
      </div>
      <Button
        variant="outline"
        size="sm"
        data-testid="sessions-refresh-btn"
        :disabled="viewState === 'loading'"
        @click="loadSessions"
      >
        <RefreshCw :class="viewState === 'loading' ? 'animate-spin' : ''" />
        <span>刷新</span>
      </Button>
    </section>

    <!-- Forbidden -->
    <Alert v-if="viewState === 'forbidden'" variant="destructive" data-testid="sessions-forbidden">
      <ShieldAlert />
      <AlertTitle>无权访问</AlertTitle>
      <AlertDescription>{{ errorMessage }}</AlertDescription>
    </Alert>

    <template v-else>
      <!-- Filters -->
      <Card>
        <CardContent class="pt-5">
          <form
            class="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5"
            novalidate
            data-testid="sessions-filter-form"
            @submit.prevent="handleSearch"
          >
            <div class="flex flex-col gap-1.5">
              <Label for="session-keyword">用户关键词</Label>
              <Input
                id="session-keyword"
                v-model="filters.keyword"
                data-testid="session-filter-keyword"
                placeholder="登录名或姓名"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="session-user-id">用户 ID</Label>
              <Input
                id="session-user-id"
                v-model="filters.userId"
                data-testid="session-filter-userid"
                placeholder="精确用户 ID"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="session-client-type">终端类型</Label>
              <select
                id="session-client-type"
                v-model="filters.clientType"
                data-testid="session-filter-client"
                class="flex h-9 w-full rounded-md border border-input bg-background px-3 py-1 text-sm text-foreground shadow-xs focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                <option value="">全部终端</option>
                <option value="Web">Web</option>
                <option value="Mobile">Mobile</option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="session-login-from">登录开始时间</Label>
              <Input
                id="session-login-from"
                v-model="filters.loginFrom"
                data-testid="session-filter-from"
                type="datetime-local"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="session-login-to">登录结束时间</Label>
              <Input
                id="session-login-to"
                v-model="filters.loginTo"
                data-testid="session-filter-to"
                type="datetime-local"
              />
            </div>

            <div
              class="flex flex-wrap items-center justify-between gap-2 sm:col-span-2 lg:col-span-5"
            >
              <p
                v-if="filterError"
                class="text-xs text-destructive"
                data-testid="session-filter-error"
              >
                {{ filterError }}
              </p>
              <span v-else class="text-xs text-muted-foreground">
                列表仅展示未撤销且未过期的脱敏会话，绝不返回令牌或摘要。
              </span>
              <div class="flex items-center gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  data-testid="session-filter-reset"
                  @click="handleReset"
                >
                  <RotateCcw />
                  <span>重置</span>
                </Button>
                <Button type="submit" size="sm" data-testid="session-filter-submit">
                  <Search />
                  <span>查询</span>
                </Button>
              </div>
            </div>
          </form>
        </CardContent>
      </Card>

      <Alert v-if="actionSuccess" data-testid="sessions-action-success">
        <CheckCircle2 />
        <AlertTitle>操作成功</AlertTitle>
        <AlertDescription>{{ actionSuccess }}</AlertDescription>
      </Alert>

      <!-- Session Table Card -->
      <Card>
        <CardHeader class="pb-3">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div>
              <CardTitle class="text-base">有效会话列表</CardTitle>
              <CardDescription>共 {{ total }} 条管理范围内的有效会话</CardDescription>
            </div>
            <Badge
              v-if="!canRevokeSessions"
              variant="outline"
              data-testid="sessions-readonly-badge"
            >
              仅查看（无强制下线权限）
            </Badge>
          </div>
        </CardHeader>

        <CardContent>
          <div
            v-if="viewState === 'loading'"
            class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            data-testid="sessions-loading"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载在线会话...</span>
          </div>

          <Alert
            v-else-if="viewState === 'error'"
            variant="destructive"
            data-testid="sessions-error"
          >
            <AlertCircle />
            <AlertTitle>加载失败</AlertTitle>
            <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
              <span>{{ errorMessage }}</span>
              <Button variant="outline" size="sm" @click="loadSessions">重试</Button>
            </AlertDescription>
          </Alert>

          <div
            v-else-if="viewState === 'empty'"
            class="flex flex-col items-center justify-center gap-2 rounded-lg border border-dashed border-border py-12 text-sm text-muted-foreground"
            data-testid="sessions-empty"
          >
            <MonitorSmartphone class="size-6 opacity-50" aria-hidden="true" />
            <span>当前筛选条件下暂无有效在线会话</span>
          </div>

          <div
            v-else-if="viewState === 'ready'"
            class="overflow-x-auto"
            data-testid="sessions-table"
          >
            <table class="w-full min-w-[820px] border-collapse text-left text-sm">
              <thead>
                <tr class="border-b border-border text-xs text-muted-foreground">
                  <th class="py-2.5 pr-3 font-medium">用户</th>
                  <th class="px-3 py-2.5 font-medium">终端 / 设备</th>
                  <th class="px-3 py-2.5 font-medium">脱敏 IP</th>
                  <th class="px-3 py-2.5 font-medium">登录时间</th>
                  <th class="px-3 py-2.5 font-medium">最近活动</th>
                  <th class="px-3 py-2.5 font-medium">到期时间</th>
                  <th class="py-2.5 pl-3 text-right font-medium">操作</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-border">
                <tr
                  v-for="item in sessions"
                  :key="item.id"
                  :data-testid="`session-row-${item.id}`"
                  class="hover:bg-muted/30"
                >
                  <td class="py-3 pr-3">
                    <div class="flex flex-wrap items-center gap-1.5">
                      <span class="font-medium text-foreground">{{ item.realName }}</span>
                      <Badge variant="outline" class="px-1.5 py-0 text-[11px]">
                        {{ formatUserTypeLabel(item.userType) }}
                      </Badge>
                      <Badge
                        v-for="role in item.roles"
                        :key="role"
                        :variant="role === 'admin' ? 'accent' : 'outline'"
                        class="px-1.5 py-0 text-[11px]"
                      >
                        {{ formatRoleLabel(role) }}
                      </Badge>
                      <Badge v-if="item.current" variant="accent" class="px-1.5 py-0 text-[11px]">
                        当前会话
                      </Badge>
                    </div>
                    <div class="mt-0.5 font-mono text-xs text-muted-foreground">
                      {{ item.username }} · ID {{ item.userId }}
                    </div>
                  </td>
                  <td class="px-3 py-3">
                    <div class="flex items-center gap-1.5">
                      <Badge variant="outline" class="px-1.5 py-0 text-[11px]">
                        {{ item.clientType }}
                      </Badge>
                      <span class="text-foreground">{{ item.deviceInfo }}</span>
                    </div>
                    <div class="mt-0.5 font-mono text-[11px] text-muted-foreground">
                      会话 #{{ item.id }}
                    </div>
                  </td>
                  <td class="px-3 py-3 font-mono text-xs text-foreground">
                    {{ item.maskedIp || '—' }}
                  </td>
                  <td class="px-3 py-3 font-mono text-xs text-foreground">
                    {{ formatDateTime(item.loginAt) }}
                  </td>
                  <td class="px-3 py-3 font-mono text-xs text-foreground">
                    {{ formatDateTime(item.lastActiveAt) }}
                  </td>
                  <td class="px-3 py-3 font-mono text-xs text-foreground">
                    {{ formatDateTime(item.expiresAt) }}
                  </td>
                  <td class="py-3 pl-3 text-right">
                    <span
                      v-if="item.userId === auth.user?.id"
                      class="text-xs text-muted-foreground"
                      :data-testid="`session-self-note-${item.id}`"
                    >
                      本人会话（请至个人中心）
                    </span>
                    <div
                      v-else-if="canRevokeSessions"
                      class="inline-flex flex-wrap items-center justify-end gap-1.5"
                    >
                      <Button
                        variant="outline"
                        size="sm"
                        :data-testid="`force-logout-single-${item.id}`"
                        @click="openForceLogout('single', item)"
                      >
                        <LogOut />
                        <span>下线会话</span>
                      </Button>
                      <Button
                        variant="destructive"
                        size="sm"
                        :data-testid="`force-logout-all-${item.id}`"
                        @click="openForceLogout('all-user', item)"
                      >
                        <span>下线全部</span>
                      </Button>
                    </div>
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
          <span data-testid="sessions-total"
            >共 {{ total }} 条 · 第 {{ pageNo }} / {{ totalPages }} 页</span
          >
          <div class="flex items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              data-testid="sessions-prev-page"
              :disabled="pageNo <= 1 || viewState === 'loading'"
              @click="goPage(pageNo - 1)"
            >
              <ChevronLeft />
              <span>上一页</span>
            </Button>
            <Button
              variant="outline"
              size="sm"
              data-testid="sessions-next-page"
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

    <ForceLogoutDialog
      v-if="dialogState"
      :mode="dialogState.mode"
      :target="dialogState.target"
      @close="handleDialogClose"
    />
  </div>
</template>

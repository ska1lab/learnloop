<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import {
  AlertCircle,
  CheckCircle2,
  Laptop,
  Loader2,
  LogOut,
  RefreshCw,
  Smartphone,
} from 'lucide-vue-next'
import { logoutAllWebApi } from '@/api/auth'
import { fetchWebMySessionsApi, revokeWebMySessionApi } from '@/api/profile'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import type { MySessionItem } from '@/types/session'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

type LoadState = 'idle' | 'loading' | 'ready' | 'empty' | 'error'

const router = useRouter()
const authStore = useAuthStore()

const loadState = ref<LoadState>('idle')
const loadError = ref('')
const sessions = ref<MySessionItem[]>([])

const actionSuccess = ref('')

const confirmSingleTarget = ref<MySessionItem | null>(null)
const confirmLogoutAllOpen = ref(false)
const submitting = ref(false)
const dialogError = ref('')
let disposed = false

const isPreview = computed(() => authStore.isDevPreviewSession)

// 账号或登录代际变化时关闭旧弹窗，防止误操作新会话
watch([() => authStore.user?.id, () => authStore.loginEpoch], () => {
  confirmSingleTarget.value = null
  confirmLogoutAllOpen.value = false
  dialogError.value = ''
})

onBeforeUnmount(() => {
  disposed = true
})

async function loadSessions() {
  if (isPreview.value) {
    sessions.value = []
    loadState.value = 'empty'
    loadError.value = ''
    return
  }
  loadState.value = 'loading'
  loadError.value = ''
  try {
    const list = await fetchWebMySessionsApi()
    if (disposed) return
    sessions.value = list
    loadState.value = list.length > 0 ? 'ready' : 'empty'
  } catch (err) {
    if (disposed) return
    loadError.value =
      err instanceof Error && err.message ? err.message : '加载登录设备列表失败，请稍后重试'
    loadState.value = 'error'
  }
}

function openRevokeSingle(item: MySessionItem) {
  if (submitting.value || isPreview.value) return
  dialogError.value = ''
  actionSuccess.value = ''
  confirmSingleTarget.value = item
}

function closeSingleDialog() {
  if (submitting.value) return
  confirmSingleTarget.value = null
  dialogError.value = ''
}

function openLogoutAll() {
  if (submitting.value || isPreview.value) return
  dialogError.value = ''
  actionSuccess.value = ''
  confirmLogoutAllOpen.value = true
}

function closeLogoutAllDialog() {
  if (submitting.value) return
  confirmLogoutAllOpen.value = false
  dialogError.value = ''
}

function resolveErrorMessage(err: unknown, fallback: string): string {
  if (isApiError(err) && err.kind === 'forbidden') {
    return '无权操作该会话，请刷新列表后重试。'
  }
  if (isApiError(err) && err.message) {
    return err.message
  }
  return err instanceof Error && err.message ? err.message : fallback
}

async function confirmRevokeSingle() {
  const target = confirmSingleTarget.value
  if (!target || submitting.value) return
  submitting.value = true
  dialogError.value = ''
  const isCurrent =
    target.current || (Boolean(authStore.sessionId) && target.id === authStore.sessionId)
  const snapshot = {
    loginEpoch: authStore.loginEpoch,
    sessionId: authStore.sessionId,
  }

  try {
    await revokeWebMySessionApi(target.id)
  } catch (err) {
    if (disposed) return
    dialogError.value = resolveErrorMessage(err, '退出该设备失败，请稍后重试')
    submitting.value = false
    return
  }

  if (disposed) {
    submitting.value = false
    return
  }

  confirmSingleTarget.value = null
  if (isCurrent) {
    try {
      const cleared = await authStore.clearLocalSessionAfterRevoke(snapshot)
      if (cleared && !disposed) {
        await router.replace({
          name: ROUTE_NAMES.login,
          query: { reason: 'session-revoked' },
        })
      }
    } finally {
      submitting.value = false
    }
    return
  }

  submitting.value = false
  actionSuccess.value = '已退出选定设备，当前设备及其他未选中设备保持有效。'
  await loadSessions()
}

async function confirmLogoutAll() {
  if (submitting.value) return
  submitting.value = true
  dialogError.value = ''
  const snapshot = {
    loginEpoch: authStore.loginEpoch,
    sessionId: authStore.sessionId,
  }

  try {
    await logoutAllWebApi()
  } catch (err) {
    if (disposed) return
    dialogError.value = resolveErrorMessage(err, '退出全部设备失败，请稍后重试')
    submitting.value = false
    return
  }

  if (disposed) {
    submitting.value = false
    return
  }

  confirmLogoutAllOpen.value = false
  try {
    const cleared = await authStore.clearLocalSessionAfterRevoke(snapshot)
    if (cleared && !disposed) {
      await router.replace({
        name: ROUTE_NAMES.login,
        query: { reason: 'logout-all' },
      })
    }
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void loadSessions()
})
</script>

<template>
  <Card data-testid="my-devices-card">
    <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
      <div class="flex flex-col gap-1">
        <CardTitle class="text-base">登录设备</CardTitle>
        <CardDescription>
          仅展示本人当前有效的登录会话。可退出指定设备或一键退出全部设备。
        </CardDescription>
      </div>
      <div class="flex shrink-0 flex-wrap items-center gap-2">
        <Button
          variant="outline"
          size="sm"
          data-testid="my-devices-refresh-btn"
          :disabled="loadState === 'loading' || submitting || isPreview"
          @click="loadSessions"
        >
          <RefreshCw :class="loadState === 'loading' ? 'animate-spin' : ''" />
          <span>刷新</span>
        </Button>
        <Button
          variant="destructive"
          size="sm"
          data-testid="logout-all-btn"
          :disabled="loadState === 'loading' || submitting || isPreview || sessions.length === 0"
          @click="openLogoutAll"
        >
          <LogOut />
          <span>退出全部设备</span>
        </Button>
      </div>
    </CardHeader>

    <CardContent class="flex flex-col gap-4">
      <Alert v-if="isPreview" variant="accent" data-testid="my-devices-preview-notice">
        <AlertCircle />
        <AlertTitle>开发预览模式</AlertTitle>
        <AlertDescription>预览模式不读取或管理真实登录设备，请使用正式账号登录。</AlertDescription>
      </Alert>

      <Alert v-if="actionSuccess" data-testid="my-devices-success">
        <CheckCircle2 />
        <AlertTitle>操作成功</AlertTitle>
        <AlertDescription>{{ actionSuccess }}</AlertDescription>
      </Alert>

      <div
        v-if="loadState === 'loading'"
        class="flex items-center justify-center gap-2 py-8 text-sm text-muted-foreground"
        data-testid="my-devices-loading"
      >
        <Loader2 class="size-4 animate-spin text-primary" aria-hidden="true" />
        <span>正在加载登录设备...</span>
      </div>

      <Alert v-else-if="loadState === 'error'" variant="destructive" data-testid="my-devices-error">
        <AlertCircle />
        <AlertTitle>加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
          <span>{{ loadError }}</span>
          <Button variant="outline" size="sm" @click="loadSessions">重试</Button>
        </AlertDescription>
      </Alert>

      <div
        v-else-if="loadState === 'empty' && !isPreview"
        class="rounded-lg border border-dashed border-border py-8 text-center text-sm text-muted-foreground"
        data-testid="my-devices-empty"
      >
        暂无有效登录设备记录。
      </div>

      <ul
        v-else-if="loadState === 'ready'"
        class="flex flex-col gap-3"
        data-testid="my-devices-list"
      >
        <li
          v-for="item in sessions"
          :key="item.id"
          class="flex flex-col justify-between gap-3 rounded-lg border border-border p-4 sm:flex-row sm:items-center"
          :data-testid="`my-device-item-${item.id}`"
        >
          <div class="flex min-w-0 flex-1 items-start gap-3">
            <div
              class="flex size-9 shrink-0 items-center justify-center rounded-lg bg-muted text-foreground"
            >
              <Smartphone v-if="item.clientType === 'Mobile'" class="size-4" aria-hidden="true" />
              <Laptop v-else class="size-4" aria-hidden="true" />
            </div>
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-2">
                <span class="truncate text-sm font-medium text-foreground">
                  {{ item.deviceInfo }}
                </span>
                <Badge variant="outline" class="px-1.5 py-0 text-[11px]">
                  {{ item.clientType }}
                </Badge>
                <Badge
                  v-if="item.current"
                  variant="accent"
                  class="px-1.5 py-0 text-[11px]"
                  :data-testid="`current-device-badge-${item.id}`"
                >
                  当前设备
                </Badge>
              </div>
              <dl
                class="mt-2 grid grid-cols-1 gap-x-4 gap-y-1 text-xs text-muted-foreground sm:grid-cols-2"
              >
                <div>
                  <dt class="inline">来源 IP：</dt>
                  <dd class="inline font-mono text-foreground">{{ item.maskedIp || '—' }}</dd>
                </div>
                <div>
                  <dt class="inline">登录时间：</dt>
                  <dd class="inline font-mono text-foreground">
                    {{ formatDateTime(item.loginAt) }}
                  </dd>
                </div>
                <div>
                  <dt class="inline">最近活动：</dt>
                  <dd class="inline font-mono text-foreground">
                    {{ formatDateTime(item.lastActiveAt) }}
                  </dd>
                </div>
                <div>
                  <dt class="inline">到期时间：</dt>
                  <dd class="inline font-mono text-foreground">
                    {{ formatDateTime(item.expiresAt) }}
                  </dd>
                </div>
              </dl>
            </div>
          </div>

          <Button
            :variant="item.current ? 'outline' : 'destructive'"
            size="sm"
            class="shrink-0"
            :data-testid="`revoke-device-btn-${item.id}`"
            :disabled="submitting"
            @click="openRevokeSingle(item)"
          >
            {{ item.current ? '退出当前设备' : '退出该设备' }}
          </Button>
        </li>
      </ul>
    </CardContent>
  </Card>

  <!-- 单设备退出确认弹窗 -->
  <DialogRoot :open="Boolean(confirmSingleTarget)" @update:open="!$event && closeSingleDialog()">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(28rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
        data-testid="revoke-single-dialog"
      >
        <DialogTitle class="text-lg font-semibold">
          {{ confirmSingleTarget?.current ? '确认退出当前设备？' : '确认退出该设备？' }}
        </DialogTitle>
        <DialogDescription v-if="confirmSingleTarget" class="text-sm text-muted-foreground">
          {{ confirmSingleTarget.deviceInfo }} · {{ confirmSingleTarget.clientType }} ·
          {{ confirmSingleTarget.maskedIp || '—' }}
        </DialogDescription>

        <p
          v-if="dialogError"
          role="alert"
          class="text-sm text-destructive"
          data-testid="revoke-single-error"
        >
          {{ dialogError }}
        </p>
        <p v-else-if="confirmSingleTarget?.current" class="text-sm text-muted-foreground">
          退出后当前浏览器的访问与刷新凭据将立即失效，并返回登录页面。其他设备不受影响。
        </p>
        <p v-else class="text-sm text-muted-foreground">
          该设备的访问令牌与刷新令牌将立即失效，其他未选中的有效设备保持登录状态。
        </p>

        <div class="flex justify-end gap-2">
          <Button variant="outline" :disabled="submitting" @click="closeSingleDialog">
            {{ dialogError ? '关闭' : '取消' }}
          </Button>
          <Button
            v-if="!dialogError"
            variant="destructive"
            data-testid="revoke-single-confirm"
            :disabled="submitting"
            @click="confirmRevokeSingle"
          >
            {{ submitting ? '正在退出…' : '确认退出' }}
          </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>

  <!-- 退出全部设备确认弹窗 -->
  <DialogRoot :open="confirmLogoutAllOpen" @update:open="!$event && closeLogoutAllDialog()">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(28rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
        data-testid="logout-all-dialog"
      >
        <DialogTitle class="text-lg font-semibold">确认退出全部设备？</DialogTitle>
        <DialogDescription class="text-sm text-muted-foreground">
          此操作将立即撤销本账号在所有设备上的有效会话与旧凭据（包括当前设备与未过期受限凭据），需重新登录才能继续使用。
        </DialogDescription>

        <p
          v-if="dialogError"
          role="alert"
          class="text-sm text-destructive"
          data-testid="logout-all-error"
        >
          {{ dialogError }}
        </p>

        <div class="flex justify-end gap-2">
          <Button variant="outline" :disabled="submitting" @click="closeLogoutAllDialog">
            {{ dialogError ? '关闭' : '取消' }}
          </Button>
          <Button
            v-if="!dialogError"
            variant="destructive"
            data-testid="logout-all-confirm"
            :disabled="submitting"
            @click="confirmLogoutAll"
          >
            {{ submitting ? '正在退出…' : '确认退出全部' }}
          </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

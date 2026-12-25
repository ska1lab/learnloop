<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { AlertCircle, Loader2, ShieldAlert } from 'lucide-vue-next'
import { fetchSystemAuditLogDetailApi } from '@/api/audit'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  formatAuditEventTypeLabel,
  formatAuditResultLabel,
  type AuditLogDetail,
} from '@/types/audit'
import { formatUserTypeLabel } from '@/types/user'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  auditId: string | null
}>()

const emit = defineEmits<{
  close: []
}>()

const loading = ref(false)
const errorMessage = ref('')
const forbidden = ref(false)
const detail = ref<AuditLogDetail | null>(null)

const detailEntries = computed(() => {
  if (!detail.value || !detail.value.detail) return []
  return Object.entries(detail.value.detail).map(([key, value]) => ({
    key,
    value: value === null ? '—' : String(value),
  }))
})

let requestSeq = 0

async function loadDetail(id: string) {
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  forbidden.value = false
  detail.value = null
  try {
    const res = await fetchSystemAuditLogDetailApi(id)
    if (seq !== requestSeq) return
    detail.value = res
  } catch (err) {
    if (seq !== requestSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      forbidden.value = true
      errorMessage.value = '无权查看该审计事件详情，当前登录状态已保留。'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载审计详情失败，请稍后重试'
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

watch(
  () => props.auditId,
  (id) => {
    if (id) {
      void loadDetail(id)
    } else {
      requestSeq++
      detail.value = null
      errorMessage.value = ''
      forbidden.value = false
      loading.value = false
    }
  },
  { immediate: true },
)

function handleOpenChange(open: boolean) {
  if (!open) {
    emit('close')
  }
}

function handleRetry() {
  if (props.auditId) {
    void loadDetail(props.auditId)
  }
}

function formatParty(
  realName: string | null,
  username: string | null,
  userType: string | null,
  userId: string | null,
): string {
  if (!userId && !username && !realName) {
    return '系统 / 匿名'
  }
  const name = realName || username || '未知用户'
  const metaParts: string[] = []
  if (username) metaParts.push(username)
  if (userType) metaParts.push(formatUserTypeLabel(userType))
  if (userId) metaParts.push(`ID ${userId}`)
  return metaParts.length > 0 ? `${name}（${metaParts.join(' · ')}）` : name
}
</script>

<template>
  <Sheet :open="props.auditId !== null" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭详情"
      class="w-full max-w-lg bg-background text-foreground sm:w-[480px]"
    >
      <div class="flex h-full flex-col" data-testid="audit-detail-sheet">
        <div class="flex flex-col gap-1 border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="text-base font-semibold">审计事件详情</SheetTitle>
          <SheetDescription class="text-xs text-muted-foreground">
            只读脱敏视图，不展示原始 IP、密码、令牌或凭据摘要。
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <div
            v-if="loading"
            class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            data-testid="audit-detail-loading"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载审计详情...</span>
          </div>

          <Alert v-else-if="forbidden" variant="destructive" data-testid="audit-detail-forbidden">
            <ShieldAlert />
            <AlertTitle>无权查看</AlertTitle>
            <AlertDescription>{{ errorMessage }}</AlertDescription>
          </Alert>

          <Alert v-else-if="errorMessage" variant="destructive" data-testid="audit-detail-error">
            <AlertCircle />
            <AlertTitle>加载失败</AlertTitle>
            <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
              <span>{{ errorMessage }}</span>
              <Button variant="outline" size="sm" @click="handleRetry">重试</Button>
            </AlertDescription>
          </Alert>

          <div v-else-if="detail" class="flex flex-col gap-5" data-testid="audit-detail-content">
            <div class="flex flex-wrap items-center gap-2">
              <Badge variant="outline">{{ formatAuditEventTypeLabel(detail.eventType) }}</Badge>
              <Badge :variant="detail.result === 'SUCCESS' ? 'accent' : 'destructive'">
                {{ formatAuditResultLabel(detail.result) }}
              </Badge>
              <span class="font-mono text-xs text-muted-foreground">{{ detail.eventType }}</span>
            </div>

            <dl class="grid grid-cols-1 gap-3 text-sm">
              <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                <dt class="text-xs text-muted-foreground">事件 ID / 记录 ID</dt>
                <dd class="mt-0.5 break-all font-mono text-xs text-foreground">
                  {{ detail.eventId }}（#{{ detail.id }}）
                </dd>
              </div>
              <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                <dt class="text-xs text-muted-foreground">发生时间</dt>
                <dd class="mt-0.5 font-mono text-xs text-foreground">
                  {{ formatDateTime(detail.occurredAt) }}
                </dd>
              </div>
              <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                <dt class="text-xs text-muted-foreground">操作者</dt>
                <dd class="mt-0.5 text-xs text-foreground">
                  {{
                    formatParty(
                      detail.actorRealName,
                      detail.actorUsername,
                      detail.actorUserType,
                      detail.actorUserId,
                    )
                  }}
                </dd>
              </div>
              <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                <dt class="text-xs text-muted-foreground">目标用户</dt>
                <dd class="mt-0.5 text-xs text-foreground">
                  {{
                    detail.targetUserId || detail.targetUsername || detail.targetRealName
                      ? formatParty(
                          detail.targetRealName,
                          detail.targetUsername,
                          detail.targetUserType,
                          detail.targetUserId,
                        )
                      : '—'
                  }}
                </dd>
              </div>
              <div class="grid grid-cols-2 gap-3">
                <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                  <dt class="text-xs text-muted-foreground">终端 / 会话</dt>
                  <dd class="mt-0.5 font-mono text-xs text-foreground">
                    {{ detail.clientType || '—'
                    }}{{ detail.sessionId ? ` · #${detail.sessionId}` : '' }}
                  </dd>
                </div>
                <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                  <dt class="text-xs text-muted-foreground">脱敏 IP</dt>
                  <dd class="mt-0.5 font-mono text-xs text-foreground">
                    {{ detail.maskedIp || '—' }}
                  </dd>
                </div>
              </div>
              <div class="rounded-md border border-border bg-muted/20 px-3 py-2">
                <dt class="text-xs text-muted-foreground">原因编码</dt>
                <dd class="mt-0.5 font-mono text-xs text-foreground">
                  {{ detail.reasonCode || '—' }}
                </dd>
              </div>
            </dl>

            <div class="flex flex-col gap-2">
              <h3 class="text-xs font-medium text-muted-foreground">扩展详情（已脱敏白名单）</h3>
              <div
                v-if="detailEntries.length === 0"
                class="rounded-md border border-dashed border-border px-3 py-4 text-center text-xs text-muted-foreground"
              >
                无附加脱敏详情字段
              </div>
              <dl
                v-else
                class="divide-y divide-border rounded-md border border-border bg-muted/10 text-xs"
                data-testid="audit-detail-extra"
              >
                <div
                  v-for="entry in detailEntries"
                  :key="entry.key"
                  class="flex items-start justify-between gap-4 px-3 py-2"
                >
                  <dt class="shrink-0 font-mono text-muted-foreground">{{ entry.key }}</dt>
                  <dd class="break-all text-right font-mono text-foreground">{{ entry.value }}</dd>
                </div>
              </dl>
            </div>
          </div>
        </div>

        <div class="flex items-center justify-end border-t border-border px-6 py-3">
          <Button
            variant="outline"
            size="sm"
            data-testid="audit-detail-close"
            @click="emit('close')"
          >
            关闭
          </Button>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

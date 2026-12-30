<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Check, Loader2, RefreshCw, Sparkles, X } from 'lucide-vue-next'
import {
  confirmClassSummaryDraftApi,
  fetchClassSummaryStateApi,
  generateClassSummaryDraftApi,
  regenerateClassSummaryDraftApi,
  rejectClassSummaryDraftApi,
} from '@/api/agent'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Label } from '@/components/ui/label'
import { usePermission } from '@/composables/usePermission'
import {
  AGENT_DISABLED_CODE,
  AGENT_DRAFT_ALREADY_DECIDED_CODE,
  AGENT_DRAFT_EXPIRED_CODE,
  AGENT_DRAFT_INVALIDATED_CODE,
  AGENT_DRAFT_STATE_CONFLICT_CODE,
  CLASS_SUMMARY_GENERATE_PERMISSION,
  type ClassSummaryDraft,
  type ClassSummaryLatest,
} from '@/types/agent'
import { isApiError } from '@/utils/request'

const props = defineProps<{ courseId: string }>()
const emit = defineEmits<{ forbidden: [message: string] }>()

const { hasPermission } = usePermission()
const canUseSummary = computed(
  () => hasPermission(CLASS_SUMMARY_GENERATE_PERMISSION) && hasPermission('course:analytics:query'),
)

const latest = ref<ClassSummaryLatest | null>(null)
const pendingDraft = ref<ClassSummaryDraft | null>(null)
const editSummary = ref('')
const loading = ref(false)
const generating = ref(false)
const confirming = ref(false)
const rejecting = ref(false)
const regenerating = ref(false)
const error = ref('')
const notice = ref('')
let epoch = 0

const busy = computed(
  () => generating.value || confirming.value || rejecting.value || regenerating.value,
)
const canConfirm = computed(
  () => Boolean(pendingDraft.value?.id) && editSummary.value.trim().length > 0 && !busy.value,
)
const staleDraftCodes = [
  AGENT_DRAFT_INVALIDATED_CODE,
  AGENT_DRAFT_STATE_CONFLICT_CODE,
  AGENT_DRAFT_EXPIRED_CODE,
  AGENT_DRAFT_ALREADY_DECIDED_CODE,
  AGENT_DISABLED_CODE,
]

function reset() {
  latest.value = null
  pendingDraft.value = null
  editSummary.value = ''
  error.value = ''
  notice.value = ''
}

function errorMessage(err: unknown, fallback: string): string {
  if (isApiError(err)) return err.message || fallback
  return err instanceof Error && err.message ? err.message : fallback
}

function applyPending(draft: ClassSummaryDraft | null) {
  pendingDraft.value = draft
  editSummary.value = draft?.originalSummary ?? ''
}

async function load() {
  const cid = props.courseId
  if (!cid || !canUseSummary.value) return
  const token = ++epoch
  loading.value = true
  error.value = ''
  try {
    const state = await fetchClassSummaryStateApi(cid)
    if (token !== epoch || props.courseId !== cid) return
    latest.value = state.latest
    applyPending(state.pendingDraft)
  } catch (err) {
    if (token !== epoch || props.courseId !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      emit('forbidden', err.message || '无权查看班级学情摘要')
      return
    }
    error.value = errorMessage(err, '加载班级学情摘要失败，请稍后重试')
  } finally {
    if (token === epoch) loading.value = false
  }
}

function handleDraftError(err: unknown, fallback: string) {
  const message = errorMessage(err, fallback)
  if (isApiError(err) && err.businessCode != null && staleDraftCodes.includes(err.businessCode)) {
    if (err.businessCode === AGENT_DISABLED_CODE) {
      error.value = message || '课程智能助手功能当前已停用'
      return
    }
    applyPending(null)
    error.value = message || '草案已失效，请重新生成'
    return
  }
  error.value = message
}

async function generate() {
  const cid = props.courseId
  if (!cid || !canUseSummary.value || busy.value) return
  generating.value = true
  error.value = ''
  notice.value = ''
  try {
    const draft = await generateClassSummaryDraftApi(cid)
    if (props.courseId !== cid) return
    applyPending(draft)
    notice.value = '已生成待确认摘要草案；确认前不会改变最近结果。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '生成班级学情摘要失败，请稍后重试')
  } finally {
    generating.value = false
  }
}

async function confirmDraft() {
  const draft = pendingDraft.value
  const cid = props.courseId
  const summary = editSummary.value.trim()
  if (!draft?.id || !cid || !summary || busy.value) return
  confirming.value = true
  error.value = ''
  notice.value = ''
  try {
    const result = await confirmClassSummaryDraftApi(cid, draft.id, { summary })
    if (props.courseId !== cid) return
    latest.value = {
      draftId: result.draftId,
      summary: result.summary ?? summary,
      modified: result.modified,
      decidedAt: result.decidedAt,
      asOf: draft.asOf,
      metricVersion: draft.metricVersion,
      source: draft.source,
    }
    applyPending(null)
    notice.value = '已确认并采纳为最近班级摘要；仅本课教师可见，不向学生发布。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '确认摘要失败，请重新核对')
  } finally {
    confirming.value = false
  }
}

async function rejectDraft() {
  const draft = pendingDraft.value
  const cid = props.courseId
  if (!draft?.id || !cid || busy.value) return
  rejecting.value = true
  error.value = ''
  notice.value = ''
  try {
    await rejectClassSummaryDraftApi(cid, draft.id)
    if (props.courseId !== cid) return
    applyPending(null)
    notice.value = '已拒绝该摘要草案，最近结果未发生变更。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '拒绝摘要失败，请稍后重试')
  } finally {
    rejecting.value = false
  }
}

async function regenerateDraft() {
  const draft = pendingDraft.value
  const cid = props.courseId
  if (!draft?.id || !cid || busy.value) return
  regenerating.value = true
  error.value = ''
  notice.value = ''
  try {
    const next = await regenerateClassSummaryDraftApi(cid, draft.id)
    if (props.courseId !== cid) return
    applyPending(next)
    notice.value = '已使旧草案失效并重新生成新草案，请重新核对。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '重新生成摘要失败，请稍后重试')
  } finally {
    regenerating.value = false
  }
}

watch(
  () => props.courseId,
  () => {
    epoch += 1
    reset()
    void load()
  },
  { immediate: true },
)

watch(canUseSummary, (allowed) => {
  if (!allowed) return
  void load()
})

onBeforeUnmount(() => {
  epoch += 1
})
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="analytics-summary-panel">
    <Card>
      <CardHeader class="pb-2">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <CardTitle class="flex items-center gap-2 text-base">
              <Sparkles class="size-4 text-primary" />
              <span>班级学情摘要</span>
            </CardTitle>
            <CardDescription class="mt-1 text-xs">
              仅取 M2
              本课班级聚合统计（不含学生个人、计划共享进度、问答或私人记录），确认后仅本课教师可见最近结果。
            </CardDescription>
          </div>
          <Button
            type="button"
            size="sm"
            :disabled="!canUseSummary || busy"
            data-testid="class-summary-generate"
            @click="generate"
          >
            <Loader2 v-if="generating" class="animate-spin" />
            <Sparkles v-else />
            <span>{{
              generating ? '生成中...' : pendingDraft ? '重新发起生成' : '生成摘要草案'
            }}</span>
          </Button>
        </div>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <Alert v-if="!canUseSummary" data-testid="class-summary-no-permission">
          <AlertDescription
            >当前账号缺少班级摘要生成或学情查询权限，无法生成或确认摘要。</AlertDescription
          >
        </Alert>
        <Alert v-if="error" variant="destructive" data-testid="class-summary-error">
          <AlertCircle />
          <AlertTitle>摘要操作未完成</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ error }}</span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7 text-xs"
              :disabled="loading || busy"
              @click="load"
            >
              <RefreshCw />
              <span>刷新</span>
            </Button>
          </AlertDescription>
        </Alert>
        <Alert v-if="notice" variant="accent" data-testid="class-summary-notice">
          <AlertDescription>{{ notice }}</AlertDescription>
        </Alert>
        <div
          v-if="loading"
          class="rounded-lg border border-border bg-muted/30 px-4 py-3 text-sm text-muted-foreground"
          data-testid="class-summary-loading"
        >
          正在加载班级摘要…
        </div>
        <div
          v-else-if="canUseSummary && !latest"
          class="rounded-lg border border-dashed border-border py-6 text-center text-xs text-muted-foreground"
          data-testid="class-summary-empty"
        >
          暂无已采纳的班级摘要；生成草案并确认后在此显示最近结果。
        </div>
        <div
          v-if="latest"
          class="rounded-lg border border-border p-4"
          data-testid="class-summary-latest"
        >
          <div class="mb-2 flex flex-wrap items-center gap-2">
            <Badge variant="secondary" class="h-5 text-[10px]">最近已采纳摘要</Badge>
            <Badge v-if="latest.modified" variant="outline" class="h-5 text-[10px]"
              >教师编辑后采纳</Badge
            >
            <span class="text-[11px] text-muted-foreground">
              口径 {{ latest.metricVersion || '—' }} · 统计时间 {{ latest.asOf || '—' }}
              <template v-if="latest.decidedAt"> · 采纳于 {{ latest.decidedAt }}</template>
            </span>
          </div>
          <p class="whitespace-pre-wrap text-sm leading-relaxed text-foreground">
            {{ latest.summary }}
          </p>
        </div>
        <div
          v-if="pendingDraft"
          class="flex flex-col gap-3 rounded-lg border border-primary/25 bg-primary/5 p-4"
          data-testid="class-summary-draft"
        >
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex flex-wrap items-center gap-2">
              <Badge
                variant="outline"
                class="h-5 text-[10px]"
                data-testid="class-summary-draft-status"
              >
                {{ pendingDraft.status }}
              </Badge>
              <span class="text-[11px] text-muted-foreground">
                口径 {{ pendingDraft.metricVersion || '—' }} · 统计时间
                {{ pendingDraft.asOf || '—' }} · 有效期至 {{ pendingDraft.expiresAt }}
              </span>
            </div>
            <span class="text-[11px] text-muted-foreground">{{ pendingDraft.impact }}</span>
          </div>
          <Label for="class-summary-edit">摘要正文（可编辑后确认）</Label>
          <textarea
            id="class-summary-edit"
            v-model="editSummary"
            rows="7"
            maxlength="5000"
            class="min-h-32 rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground"
            data-testid="class-summary-draft-input"
            :disabled="busy"
          />
          <div class="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              size="sm"
              :disabled="!canConfirm"
              data-testid="class-summary-confirm"
              @click="confirmDraft"
            >
              <Loader2 v-if="confirming" class="animate-spin" />
              <Check v-else />
              <span>{{ confirming ? '确认中...' : '确认并采纳摘要' }}</span>
            </Button>
            <Button
              type="button"
              size="sm"
              variant="outline"
              :disabled="busy"
              data-testid="class-summary-reject"
              @click="rejectDraft"
            >
              <Loader2 v-if="rejecting" class="animate-spin" />
              <X v-else />
              <span>拒绝</span>
            </Button>
            <Button
              type="button"
              size="sm"
              variant="outline"
              :disabled="busy"
              data-testid="class-summary-regenerate"
              @click="regenerateDraft"
            >
              <Loader2 v-if="regenerating" class="animate-spin" />
              <RefreshCw v-else />
              <span>重新生成</span>
            </Button>
          </div>
          <p class="text-[11px] text-muted-foreground">
            确认或重新生成将复核教师成员、课程开关、有效期与 M2
            聚合统计是否变化；失效草案不能覆盖最近结果。
          </p>
        </div>
      </CardContent>
    </Card>
  </div>
</template>

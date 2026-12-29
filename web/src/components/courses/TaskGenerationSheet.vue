<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { AlertCircle, Check, FileText, Loader2, RefreshCw, Sparkles, X } from 'lucide-vue-next'
import {
  confirmAgentDraftApi,
  generateAgentTaskDraftApi,
  regenerateAgentTaskDraftApi,
  rejectAgentDraftApi,
} from '@/api/agent'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { Label } from '@/components/ui/label'
import type { AgentDraft } from '@/types/agent'
import type { CourseTaskDetail } from '@/types/courseTask'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  pointOptions: Array<{ id: string; name: string; fullPath: string; status: string }>
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  created: [task: CourseTaskDetail]
}>()

const pointId = ref('')
const requirement = ref('')
const draft = ref<AgentDraft | null>(null)
const editTitle = ref('')
const editInstructions = ref('')
const generating = ref(false)
const confirming = ref(false)
const rejecting = ref(false)
const regenerating = ref(false)
const error = ref('')
const message = ref('')

const activePoints = computed(() => props.pointOptions.filter((p) => p.status === 'ACTIVE'))
const busy = computed(
  () => generating.value || confirming.value || rejecting.value || regenerating.value,
)
const canGenerate = computed(
  () => Boolean(pointId.value) && requirement.value.trim().length > 0 && !busy.value,
)
const canDecide = computed(
  () =>
    Boolean(draft.value) &&
    draft.value?.status === 'PENDING' &&
    editTitle.value.trim().length > 0 &&
    editInstructions.value.trim().length > 0 &&
    !busy.value,
)

function resetAll() {
  pointId.value = ''
  requirement.value = ''
  draft.value = null
  editTitle.value = ''
  editInstructions.value = ''
  error.value = ''
  message.value = ''
}

function applyDraft(next: AgentDraft) {
  draft.value = next
  editTitle.value = next.originalTitle ?? ''
  editInstructions.value = next.originalInstructions ?? ''
}

function errorText(err: unknown, fallback: string): string {
  if (isApiError(err)) {
    return err.message || fallback
  }
  return err instanceof Error && err.message ? err.message : fallback
}

const INVALIDATED_DRAFT_CODES = [400402, 400403, 400404, 400405]

function handleDraftError(err: unknown, fallback: string) {
  const message = errorText(err, fallback)
  if (
    draft.value &&
    isApiError(err) &&
    err.kind === 'business' &&
    err.businessCode != null &&
    INVALIDATED_DRAFT_CODES.includes(err.businessCode)
  ) {
    draft.value = {
      ...draft.value,
      status: 'INVALIDATED',
      invalidatedReason: message,
    }
  }
  error.value = message
}

async function generate() {
  if (!canGenerate.value) return
  const cid = props.courseId
  generating.value = true
  error.value = ''
  message.value = ''
  try {
    const next = await generateAgentTaskDraftApi(cid, {
      pointId: pointId.value,
      requirement: requirement.value.trim(),
    })
    if (props.courseId !== cid) return
    applyDraft(next)
  } catch (err) {
    if (props.courseId !== cid) return
    error.value = errorText(err, '生成任务草案失败，请稍后重试或使用手动创建')
  } finally {
    generating.value = false
  }
}

async function confirmDraft() {
  if (!draft.value || !canDecide.value) return
  const cid = props.courseId
  const draftId = draft.value.id
  confirming.value = true
  error.value = ''
  message.value = ''
  try {
    const result = await confirmAgentDraftApi(cid, draftId, {
      title: editTitle.value.trim(),
      instructions: editInstructions.value.trim(),
    })
    if (props.courseId !== cid) return
    message.value = '已确认并创建任务草稿；该草稿尚未发布，学生暂不可见。'
    if (result.task) {
      emit('created', result.task)
    }
    emit('update:open', false)
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '确认草案失败，请重新核对')
  } finally {
    confirming.value = false
  }
}

async function rejectDraft() {
  if (!draft.value || busy.value) return
  const cid = props.courseId
  const draftId = draft.value.id
  rejecting.value = true
  error.value = ''
  message.value = ''
  try {
    await rejectAgentDraftApi(cid, draftId)
    if (props.courseId !== cid) return
    draft.value = null
    editTitle.value = ''
    editInstructions.value = ''
    message.value = '已拒绝该草案，正式任务数据未发生变更。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '拒绝草案失败，请稍后重试')
  } finally {
    rejecting.value = false
  }
}

async function regenerate() {
  if (!draft.value || busy.value) return
  const cid = props.courseId
  const draftId = draft.value.id
  regenerating.value = true
  error.value = ''
  message.value = ''
  try {
    const next = await regenerateAgentTaskDraftApi(cid, draftId)
    if (props.courseId !== cid) return
    applyDraft(next)
    message.value = '已使旧草案失效并重新生成新草案，请重新核对。'
  } catch (err) {
    if (props.courseId !== cid) return
    handleDraftError(err, '重新生成失败，请稍后重试')
  } finally {
    regenerating.value = false
  }
}

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) {
      resetAll()
    }
  },
)

watch(
  () => props.courseId,
  (nextId, previousId) => {
    if (nextId !== previousId) {
      resetAll()
    }
  },
)
</script>

<template>
  <Sheet :open="open" @update:open="emit('update:open', $event)">
    <SheetContent
      side="right"
      close-label="关闭 AI 任务生成"
      class="flex w-full max-w-2xl flex-col overflow-y-auto bg-card p-6 text-card-foreground sm:max-w-2xl"
    >
      <div
        class="flex flex-col gap-1.5 border-b border-border pb-4"
        data-testid="task-generation-sheet"
      >
        <SheetTitle class="flex items-center gap-2">
          <Sparkles class="size-4 text-primary" />
          <span>AI 生成任务草稿</span>
        </SheetTitle>
        <SheetDescription>
          选择本课知识点并输入要求，系统仅检索学生可见资料生成待确认草案；确认前不创建任务，确认后仅创建草稿，需另行发布。
        </SheetDescription>
      </div>

      <Alert v-if="error" variant="destructive" class="mt-4" data-testid="task-gen-error">
        <AlertCircle />
        <AlertTitle>生成或确认未完成</AlertTitle>
        <AlertDescription>{{ error }}</AlertDescription>
      </Alert>

      <Alert v-if="message" class="mt-4" data-testid="task-gen-message">
        <AlertDescription>{{ message }}</AlertDescription>
      </Alert>

      <div class="mt-4 flex flex-col gap-3 text-sm">
        <div class="flex flex-col gap-1.5">
          <Label for="task-gen-point">知识点</Label>
          <select
            id="task-gen-point"
            v-model="pointId"
            class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground"
            data-testid="task-gen-point-select"
            :disabled="busy"
          >
            <option value="">请选择知识点</option>
            <option v-for="p in activePoints" :key="p.id" :value="p.id">{{ p.fullPath }}</option>
          </select>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="task-gen-requirement">任务要求</Label>
          <textarea
            id="task-gen-requirement"
            v-model="requirement"
            rows="3"
            maxlength="2000"
            placeholder="例如：围绕核心概念设计一份预习任务，说明关键步骤与易错点"
            class="min-h-20 rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground"
            data-testid="task-gen-requirement-input"
            :disabled="busy"
          />
        </div>
        <div class="flex items-center gap-2">
          <Button
            type="button"
            size="sm"
            :disabled="!canGenerate"
            data-testid="task-gen-generate-btn"
            @click="generate"
          >
            <Loader2 v-if="generating" class="animate-spin" />
            <Sparkles v-else />
            <span>{{ generating ? '生成中...' : draft ? '重新发起生成' : '生成草案' }}</span>
          </Button>
          <span class="text-xs text-muted-foreground">
            仅使用本课学生可见资料；证据不足时将拒绝生成。
          </span>
        </div>
      </div>

      <template v-if="draft">
        <div
          class="mt-6 flex flex-col gap-4 border-t border-border pt-4"
          data-testid="task-gen-preview"
        >
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <Badge variant="outline" data-testid="task-gen-draft-status">{{
                draft.status
              }}</Badge>
              <span class="text-xs text-muted-foreground">
                知识点：{{ draft.pointFullPath || draft.pointName }}
              </span>
            </div>
            <span class="text-xs text-muted-foreground"> 有效期至 {{ draft.expiresAt }} </span>
          </div>

          <div
            class="rounded-lg border border-primary/25 bg-primary/5 p-3 text-xs text-muted-foreground"
          >
            <p class="font-medium text-foreground">影响范围与可见对象</p>
            <p class="mt-1">{{ draft.impact }}</p>
            <p class="mt-1" data-testid="task-gen-audience">
              资料受众：{{
                draft.audience === 'STUDENT' ? '本课学生可见资料（ALL_COURSE）' : draft.audience
              }}；发布前学生不可见，需另行发布后向本课学生公开。
            </p>
          </div>

          <p
            v-if="draft.invalidatedReason"
            class="rounded-md border border-destructive/40 bg-destructive/5 p-3 text-xs text-destructive"
            data-testid="task-gen-invalidated-reason"
          >
            草案已失效：{{ draft.invalidatedReason }}
          </p>

          <div class="flex flex-col gap-1.5">
            <Label for="task-gen-title">任务标题（可编辑）</Label>
            <input
              id="task-gen-title"
              v-model="editTitle"
              maxlength="200"
              class="h-9 rounded-md border border-input bg-background px-3 text-sm text-foreground"
              data-testid="task-gen-title-input"
              :disabled="busy"
            />
          </div>
          <div class="flex flex-col gap-1.5">
            <Label for="task-gen-instructions">任务说明与要求（可编辑）</Label>
            <textarea
              id="task-gen-instructions"
              v-model="editInstructions"
              rows="5"
              maxlength="5000"
              class="min-h-28 rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground"
              data-testid="task-gen-instructions-input"
              :disabled="busy"
            />
          </div>

          <div class="flex flex-col gap-2">
            <p class="flex items-center gap-1.5 text-sm font-medium text-foreground">
              <FileText class="size-4 text-primary" />
              <span>原文出处（{{ draft.evidence.length }}）</span>
            </p>
            <div
              v-for="ev in draft.evidence"
              :key="`${draft.id}-${ev.rank}`"
              class="rounded-lg border border-border p-3 text-xs"
              :data-testid="`task-gen-evidence-${ev.rank}`"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <span class="font-medium text-foreground">
                  [{{ ev.rank }}] {{ ev.materialName }}（版本 v{{ ev.versionNo }}）
                </span>
                <Badge v-if="ev.cited" variant="secondary" class="h-4 px-1.5 text-[10px]"
                  >已引用</Badge
                >
              </div>
              <p class="mt-1 text-muted-foreground">位置：{{ ev.displayLocation }}</p>
              <p class="mt-1 whitespace-pre-wrap text-foreground/90">{{ ev.snippet }}</p>
            </div>
          </div>

          <div class="flex flex-wrap items-center gap-2 border-t border-border pt-4">
            <Button
              type="button"
              size="sm"
              :disabled="!canDecide"
              data-testid="task-gen-confirm-btn"
              @click="confirmDraft"
            >
              <Loader2 v-if="confirming" class="animate-spin" />
              <Check v-else />
              <span>{{ confirming ? '确认中...' : '确认创建任务草稿' }}</span>
            </Button>
            <Button
              type="button"
              variant="outline"
              size="sm"
              :disabled="busy || draft.status !== 'PENDING'"
              data-testid="task-gen-regenerate-btn"
              @click="regenerate"
            >
              <Loader2 v-if="regenerating" class="animate-spin" />
              <RefreshCw v-else />
              <span>{{ regenerating ? '重新生成中...' : '重新生成' }}</span>
            </Button>
            <Button
              type="button"
              variant="outline"
              size="sm"
              :disabled="busy || draft.status !== 'PENDING'"
              data-testid="task-gen-reject-btn"
              @click="rejectDraft"
            >
              <Loader2 v-if="rejecting" class="animate-spin" />
              <X v-else />
              <span>{{ rejecting ? '拒绝中...' : '拒绝' }}</span>
            </Button>
          </div>
        </div>
      </template>
    </SheetContent>
  </Sheet>
</template>

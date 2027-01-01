<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { AlertCircle, CheckCircle2, Loader2, RefreshCw, Sparkles, X } from 'lucide-vue-next'
import {
  confirmAgentFeedbackDraftApi,
  generateAgentFeedbackDraftApi,
  regenerateAgentFeedbackDraftApi,
  rejectAgentFeedbackDraftApi,
} from '@/api/agent'
import {
  correctTaskEvaluationApi,
  fetchTaskSubmissionDetailApi,
  fetchTaskSubmissionsApi,
  publishTaskEvaluationApi,
} from '@/api/courseTasks'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { usePermission } from '@/composables/usePermission'
import { COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  COURSE_TASK_EVALUATION_ALREADY_EXISTS_CODE,
  COURSE_TASK_SUBMISSION_ALREADY_EXISTS_CODE,
  type CourseTaskEvaluation,
  type CourseTaskSubmissionDetail,
  type CourseTaskSubmissionPage,
  type CourseTaskSubmissionStatus,
} from '@/types/courseTask'
import {
  AGENT_DRAFT_EXPIRED_CODE,
  AGENT_DRAFT_INVALIDATED_CODE,
  AGENT_DRAFT_STATE_CONFLICT_CODE,
} from '@/types/agent'
import type { AgentDraft, AgentFeedbackDecision } from '@/types/agent'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = withDefaults(
  defineProps<{
    open: boolean
    courseId: string
    taskId: string
    initialStatus?: '' | CourseTaskSubmissionStatus
  }>(),
  {
    initialStatus: '',
  },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()

const { hasPermission } = usePermission()

const statusFilter = ref<'' | CourseTaskSubmissionStatus>(props.initialStatus)
const pageNo = ref(1)
const pageSize = 10
const page = ref<CourseTaskSubmissionPage | null>(null)
const loadingList = ref(false)
const listError = ref('')

const selectedSubmissionId = ref('')
const detail = ref<CourseTaskSubmissionDetail | null>(null)
const loadingDetail = ref(false)
const detailError = ref('')

const scoreInput = ref('')
const feedbackInput = ref('')
const aiDraft = ref<AgentDraft | null>(null)
const aiBusy = ref(false)
const saving = ref(false)
const actionError = ref('')
const actionMessage = ref('')

let listSeq = 0
let detailSeq = 0

const canUseAi = computed(
  () =>
    hasPermission('course:agent:feedback:generate') &&
    hasPermission('course:task:grade') &&
    Boolean(detail.value) &&
    !detail.value?.readOnly,
)
const hasPublishedEvaluation = computed(() => Boolean(detail.value?.evaluation))
const pendingAiDraft = computed(() =>
  aiDraft.value && aiDraft.value.status === 'PENDING' ? aiDraft.value : null,
)
const canSubmit = computed(
  () => Boolean(detail.value) && !detail.value?.readOnly && !saving.value && !aiBusy.value,
)
const totalPages = computed(() => {
  const total = page.value?.total ?? 0
  return Math.max(1, Math.ceil(total / pageSize))
})

const statusTabs: Array<{ value: '' | CourseTaskSubmissionStatus; label: string }> = [
  { value: '', label: '全部' },
  { value: 'UNSUBMITTED', label: '未提交' },
  { value: 'SUBMITTED', label: '已提交' },
  { value: 'EVALUATED', label: '已评价' },
]

function resetState() {
  listSeq += 1
  detailSeq += 1
  statusFilter.value = props.initialStatus
  pageNo.value = 1
  page.value = null
  loadingList.value = false
  listError.value = ''
  selectedSubmissionId.value = ''
  detail.value = null
  loadingDetail.value = false
  detailError.value = ''
  scoreInput.value = ''
  feedbackInput.value = ''
  aiDraft.value = null
  aiBusy.value = false
  saving.value = false
  actionError.value = ''
  actionMessage.value = ''
}

function statusLabel(status: CourseTaskSubmissionStatus): string {
  if (status === 'EVALUATED') return '已评价'
  if (status === 'SUBMITTED') return '已提交'
  return '未提交'
}

function errorText(err: unknown, fallback: string): string {
  if (isApiError(err) && err.message) return err.message
  return err instanceof Error && err.message ? err.message : fallback
}

async function loadList() {
  if (!props.open || !props.courseId || !props.taskId) return
  const seq = ++listSeq
  const cid = props.courseId
  const tid = props.taskId
  loadingList.value = true
  listError.value = ''
  try {
    const result = await fetchTaskSubmissionsApi(cid, tid, {
      pageNo: pageNo.value,
      pageSize,
      status: statusFilter.value,
    })
    if (seq !== listSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    page.value = result
  } catch (err) {
    if (seq !== listSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    listError.value = errorText(err, '加载提交列表失败')
  } finally {
    if (seq === listSeq) loadingList.value = false
  }
}

function selectFilter(value: '' | CourseTaskSubmissionStatus) {
  if (statusFilter.value === value) return
  statusFilter.value = value
  pageNo.value = 1
  void loadList()
}

function changePage(next: number) {
  if (next < 1 || next > totalPages.value || next === pageNo.value) return
  pageNo.value = next
  void loadList()
}

function applyDetail(data: CourseTaskSubmissionDetail) {
  detail.value = data
  selectedSubmissionId.value = data.submissionId
  scoreInput.value = data.evaluation ? String(data.evaluation.score) : ''
  feedbackInput.value = data.evaluation?.feedback ?? ''
  aiDraft.value = null
  actionError.value = ''
  actionMessage.value = ''
}

async function openSubmission(submissionId: string) {
  if (!submissionId || loadingDetail.value || aiBusy.value || saving.value) return
  const seq = ++detailSeq
  const cid = props.courseId
  const tid = props.taskId
  loadingDetail.value = true
  detailError.value = ''
  actionError.value = ''
  actionMessage.value = ''
  detail.value = null
  selectedSubmissionId.value = submissionId
  try {
    const data = await fetchTaskSubmissionDetailApi(cid, tid, submissionId)
    if (seq !== detailSeq || !props.open || props.courseId !== cid || props.taskId !== tid) return
    applyDetail(data)
  } catch (err) {
    if (seq !== detailSeq) return
    detailError.value = errorText(err, '加载单份作答失败')
  } finally {
    if (seq === detailSeq) loadingDetail.value = false
  }
}

function parseScore(): { ok: boolean; value: number; error?: string } {
  const raw = scoreInput.value.trim()
  if (!/^\d+$/.test(raw)) {
    return { ok: false, value: 0, error: '分数须为 0～100 的整数。' }
  }
  const value = Number(raw)
  if (!Number.isInteger(value) || value < 0 || value > 100) {
    return { ok: false, value: 0, error: '分数须为 0～100 的整数。' }
  }
  return { ok: true, value }
}

function handleBusinessError(err: unknown, fallback: string) {
  if (isApiError(err) && err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
    actionError.value = err.message || '评价已被其他教师修改，请刷新后核对。'
    if (detail.value) void refreshSelected()
    void loadList()
    return
  }
  if (isApiError(err) && err.businessCode === COURSE_TASK_EVALUATION_ALREADY_EXISTS_CODE) {
    actionError.value = err.message || '该作答已发布评价，请刷新后使用修正操作。'
    if (detail.value) void refreshSelected()
    return
  }
  if (
    isApiError(err) &&
    (err.businessCode === AGENT_DRAFT_INVALIDATED_CODE ||
      err.businessCode === AGENT_DRAFT_EXPIRED_CODE ||
      err.businessCode === AGENT_DRAFT_STATE_CONFLICT_CODE)
  ) {
    aiDraft.value = null
    actionError.value = err.message || '反馈草案已失效，请重新生成或直接手写反馈。'
    return
  }
  if (isApiError(err) && err.businessCode === COURSE_TASK_SUBMISSION_ALREADY_EXISTS_CODE) {
    actionError.value = err.message || '提交状态已变化，请刷新列表。'
    void loadList()
    return
  }
  actionError.value = errorText(err, fallback)
}

function isSameSubmissionSelected(submissionId: string): boolean {
  return selectedSubmissionId.value === submissionId && detail.value?.submissionId === submissionId
}

async function refreshSelected() {
  const id = selectedSubmissionId.value
  if (!id) return
  const seq = ++detailSeq
  try {
    const data = await fetchTaskSubmissionDetailApi(props.courseId, props.taskId, id)
    if (seq !== detailSeq || selectedSubmissionId.value !== id) return
    detail.value = data
    scoreInput.value = data.evaluation ? String(data.evaluation.score) : scoreInput.value
    feedbackInput.value = data.evaluation?.feedback ?? feedbackInput.value
  } catch (err) {
    if (seq === detailSeq) detailError.value = errorText(err, '刷新单份作答失败')
  }
}

async function submitEvaluation() {
  const current = detail.value
  if (!current || !canSubmit.value) return
  const parsed = parseScore()
  if (!parsed.ok) {
    actionError.value = parsed.error ?? '分数格式不正确。'
    return
  }
  const feedback = feedbackInput.value.trim()
  if (!feedback) {
    actionError.value = '请填写评价反馈。'
    return
  }
  actionError.value = ''
  actionMessage.value = ''
  saving.value = true
  const cid = props.courseId
  const tid = props.taskId
  const submissionId = current.submissionId
  const draftId = pendingAiDraft.value?.id ?? null
  try {
    let evaluation: CourseTaskEvaluation
    let message: string
    if (draftId) {
      const decision: AgentFeedbackDecision = await confirmAgentFeedbackDraftApi(cid, draftId, {
        score: parsed.value,
        feedback,
      })
      if (!decision.evaluation) {
        throw new Error('评价结果缺失，请刷新核对。')
      }
      evaluation = decision.evaluation
      message = `已确认发布评价（v${evaluation.version}）。`
    } else if (current.evaluation) {
      evaluation = await correctTaskEvaluationApi(cid, tid, submissionId, current.evaluation.id, {
        version: current.evaluation.version,
        score: parsed.value,
        feedback,
      })
      message = `已修正评价（v${evaluation.version}），并记录审计；提交与完成时间保持不变。`
    } else {
      evaluation = await publishTaskEvaluationApi(cid, tid, submissionId, {
        score: parsed.value,
        feedback,
      })
      message = `评价已发布（v${evaluation.version}），仅该学生本人可见。`
    }
    if (props.courseId !== cid || props.taskId !== tid) return
    if (!isSameSubmissionSelected(submissionId)) {
      void loadList()
      return
    }
    if (draftId) aiDraft.value = null
    detail.value = { ...current, evaluation }
    scoreInput.value = String(evaluation.score)
    feedbackInput.value = evaluation.feedback
    actionMessage.value = message
    void loadList()
  } catch (err) {
    if (props.courseId !== cid || props.taskId !== tid) return
    if (!isSameSubmissionSelected(submissionId)) {
      void loadList()
      return
    }
    handleBusinessError(err, '保存评价失败，请重试')
  } finally {
    saving.value = false
  }
}

async function generateAiFeedback() {
  const current = detail.value
  if (!current || !canUseAi.value || aiBusy.value) return
  const cid = props.courseId
  const tid = props.taskId
  const submissionId = current.submissionId
  aiBusy.value = true
  actionError.value = ''
  actionMessage.value = ''
  try {
    const draft = await generateAgentFeedbackDraftApi(cid, {
      taskId: tid,
      submissionId,
    })
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    aiDraft.value = draft
    feedbackInput.value = draft.originalFeedback ?? feedbackInput.value
    actionMessage.value = 'AI 已生成文字反馈草案；请核对修改并手动填写分数后确认发布。'
  } catch (err) {
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    handleBusinessError(err, '生成 AI 反馈失败，可直接手写反馈与评分')
  } finally {
    aiBusy.value = false
  }
}

async function regenerateAiFeedback() {
  const draft = pendingAiDraft.value
  const current = detail.value
  if (!draft || !current || aiBusy.value) return
  const cid = props.courseId
  const tid = props.taskId
  const submissionId = current.submissionId
  aiBusy.value = true
  actionError.value = ''
  actionMessage.value = ''
  try {
    const next = await regenerateAgentFeedbackDraftApi(cid, draft.id)
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    aiDraft.value = next
    feedbackInput.value = next.originalFeedback ?? feedbackInput.value
    actionMessage.value = '已重新生成反馈草案，请核对后确认。'
  } catch (err) {
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    handleBusinessError(err, '重新生成反馈失败，可直接手写反馈与评分')
  } finally {
    aiBusy.value = false
  }
}

async function rejectAiFeedback() {
  const draft = pendingAiDraft.value
  const current = detail.value
  if (!draft || !current || aiBusy.value) return
  const cid = props.courseId
  const tid = props.taskId
  const submissionId = current.submissionId
  aiBusy.value = true
  actionError.value = ''
  actionMessage.value = ''
  try {
    await rejectAgentFeedbackDraftApi(cid, draft.id)
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    aiDraft.value = null
    actionMessage.value = '已拒绝该反馈草案，未修改正式评价。'
  } catch (err) {
    if (props.courseId !== cid || props.taskId !== tid || !isSameSubmissionSelected(submissionId)) {
      return
    }
    handleBusinessError(err, '拒绝反馈草案失败，可直接手写反馈与评分')
  } finally {
    aiBusy.value = false
  }
}

watch(
  () => [props.open, props.courseId, props.taskId],
  ([isOpen]) => {
    if (isOpen) {
      resetState()
      void loadList()
    } else {
      resetState()
    }
  },
  { immediate: true },
)
</script>

<template>
  <Sheet :open="open" @update:open="emit('update:open', $event)">
    <SheetContent
      side="right"
      close-label="关闭作业批改"
      class="flex w-full max-w-4xl flex-col overflow-y-auto bg-card p-6 text-card-foreground sm:max-w-4xl"
    >
      <div class="flex flex-col gap-1.5 border-b border-border pb-4">
        <SheetTitle class="flex items-center gap-2">
          <Sparkles class="size-4 text-primary" />
          <span>逐份批改与人工评价</span>
        </SheetTitle>
        <SheetDescription>
          按学生逐份查看本人作答；AI 只生成文字反馈草案，不参与给分。教师手工填写 0～100
          分并确认发布，修正已发布评价会留下审计且不改变提交/完成时间。
        </SheetDescription>
      </div>

      <div
        v-if="page"
        class="mt-4 flex flex-wrap items-center gap-2 text-xs text-muted-foreground"
        data-testid="grading-counts"
      >
        <Badge variant="outline">已分配 {{ page.assignedCount }}</Badge>
        <Badge variant="secondary">未提交 {{ page.unsubmittedCount }}</Badge>
        <Badge>已提交 {{ page.submittedCount }}</Badge>
        <Badge variant="default">已评价 {{ page.evaluatedCount }}</Badge>
        <span v-if="page.readOnly">当前为只读查看</span>
      </div>

      <div class="mt-3 flex flex-wrap items-center gap-1.5">
        <Button
          v-for="tab in statusTabs"
          :key="tab.value || 'ALL'"
          type="button"
          size="sm"
          :variant="statusFilter === tab.value ? 'default' : 'outline'"
          :data-testid="`grading-filter-${tab.value || 'ALL'}`"
          @click="selectFilter(tab.value)"
        >
          {{ tab.label }}
        </Button>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          :disabled="loadingList"
          data-testid="grading-refresh-btn"
          @click="loadList"
        >
          <RefreshCw :class="{ 'animate-spin': loadingList }" class="size-3" />
          <span>刷新</span>
        </Button>
      </div>

      <Alert v-if="listError" variant="destructive" class="mt-3">
        <AlertCircle />
        <AlertTitle>加载列表失败</AlertTitle>
        <AlertDescription>{{ listError }}</AlertDescription>
      </Alert>

      <div class="mt-4 grid gap-4 lg:grid-cols-2">
        <div class="flex flex-col gap-2" data-testid="grading-list">
          <div v-if="loadingList && !page" class="space-y-2">
            <div class="h-16 animate-pulse rounded-lg bg-muted/50" />
            <div class="h-16 animate-pulse rounded-lg bg-muted/40" />
          </div>
          <div
            v-else-if="page && page.items.length === 0"
            class="rounded-lg border border-dashed border-border p-4 text-xs text-muted-foreground"
          >
            当前筛选条件下没有学生记录。
          </div>
          <div
            v-for="item in page?.items ?? []"
            :key="item.studentId"
            class="rounded-lg border p-3 text-xs"
            :class="
              selectedSubmissionId === item.submissionId
                ? 'border-primary bg-primary/5'
                : 'border-border'
            "
            :data-testid="`grading-student-${item.studentId}`"
          >
            <div class="flex items-center justify-between gap-2">
              <div>
                <p class="font-medium text-foreground">
                  {{ item.realName || item.username || `学生 ${item.studentId}` }}
                </p>
                <p class="mt-0.5 text-muted-foreground">
                  {{ item.username || item.studentId }} · {{ statusLabel(item.status) }}
                  <template v-if="item.score !== null"> · {{ item.score }} 分</template>
                  <template v-if="item.overdue"> · 逾期</template>
                </p>
                <p v-if="item.submittedAt" class="mt-0.5 text-muted-foreground">
                  提交时间：{{ formatUtcToBeijingMinute(item.submittedAt) }}
                </p>
              </div>
              <Button
                v-if="item.submissionId"
                type="button"
                size="sm"
                variant="outline"
                :disabled="loadingDetail || aiBusy || saving"
                :data-testid="`grading-open-${item.studentId}`"
                @click="openSubmission(item.submissionId)"
              >
                {{ item.status === 'EVALUATED' ? '查看/修正' : '批改' }}
              </Button>
              <span v-else class="text-muted-foreground">未提交</span>
            </div>
          </div>
          <div
            v-if="page && totalPages > 1"
            class="flex items-center justify-between gap-2 text-xs text-muted-foreground"
          >
            <Button
              type="button"
              size="sm"
              variant="outline"
              :disabled="pageNo <= 1 || loadingList"
              data-testid="grading-prev-page-btn"
              @click="changePage(pageNo - 1)"
            >
              上一页
            </Button>
            <span>第 {{ pageNo }} / {{ totalPages }} 页</span>
            <Button
              type="button"
              size="sm"
              variant="outline"
              :disabled="pageNo >= totalPages || loadingList"
              data-testid="grading-next-page-btn"
              @click="changePage(pageNo + 1)"
            >
              下一页
            </Button>
          </div>
        </div>

        <div class="rounded-lg border border-border p-4" data-testid="grading-submission-detail">
          <div v-if="loadingDetail" class="space-y-3">
            <div class="h-5 w-1/2 animate-pulse rounded bg-muted/50" />
            <div class="h-24 animate-pulse rounded bg-muted/40" />
          </div>
          <Alert v-else-if="detailError" variant="destructive">
            <AlertCircle />
            <AlertTitle>加载作答失败</AlertTitle>
            <AlertDescription>{{ detailError }}</AlertDescription>
          </Alert>
          <div v-else-if="!detail" class="py-8 text-center text-xs text-muted-foreground">
            请选择左侧已提交学生查看作答并批改。
          </div>
          <div v-else class="flex flex-col gap-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div>
                <p class="text-sm font-semibold text-foreground">
                  {{ detail.realName || detail.username || `学生 ${detail.studentId}` }}
                </p>
                <p class="text-xs text-muted-foreground">
                  {{ detail.username || detail.studentId }}
                  <template v-if="detail.submittedAt">
                    · 提交于 {{ formatUtcToBeijingMinute(detail.submittedAt) }}
                  </template>
                  <template v-if="detail.completedAt">
                    · 完成于 {{ formatUtcToBeijingMinute(detail.completedAt) }}
                  </template>
                </p>
              </div>
              <Badge :variant="hasPublishedEvaluation ? 'default' : 'secondary'">
                {{ hasPublishedEvaluation ? '已评价' : '已提交' }}
              </Badge>
            </div>

            <div
              v-if="detail.readOnly"
              class="rounded-md bg-muted/40 px-3 py-2 text-xs text-muted-foreground"
            >
              任务已撤回或课程已归档，当前仅支持只读查看，不能发布或修正评价。
            </div>

            <div>
              <p class="mb-1 text-xs font-medium text-muted-foreground">任务说明</p>
              <p class="whitespace-pre-wrap rounded-md bg-muted/20 p-3 text-xs leading-relaxed">
                {{ detail.taskInstructions || '（无）' }}
              </p>
            </div>

            <div>
              <p class="mb-1 text-xs font-medium text-muted-foreground">学生作答（仅此一份）</p>
              <p
                class="whitespace-pre-wrap rounded-md border border-border p-3 text-xs leading-relaxed"
                data-testid="grading-answer-content"
              >
                {{ detail.content }}
              </p>
            </div>

            <Alert v-if="actionError" variant="destructive" data-testid="grading-action-error">
              <AlertCircle />
              <AlertTitle>操作未完成</AlertTitle>
              <AlertDescription>{{ actionError }}</AlertDescription>
            </Alert>
            <Alert v-if="actionMessage" data-testid="grading-action-message">
              <CheckCircle2 />
              <AlertDescription>{{ actionMessage }}</AlertDescription>
            </Alert>

            <div class="flex flex-col gap-1.5">
              <Label for="grading-score">人工评分（0～100 整数，必填）</Label>
              <Input
                id="grading-score"
                v-model="scoreInput"
                type="number"
                min="0"
                max="100"
                step="1"
                :disabled="saving || detail.readOnly"
                placeholder="例如：88"
                data-testid="grading-score-input"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="grading-feedback">评价反馈（纯文本，必填）</Label>
              <textarea
                id="grading-feedback"
                v-model="feedbackInput"
                rows="5"
                maxlength="5000"
                :disabled="saving || detail.readOnly"
                placeholder="可手写反馈，或生成 AI 文字反馈草案后编辑；不会由模型给分。"
                class="w-full rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
                data-testid="grading-feedback-input"
              />
            </div>

            <div v-if="canUseAi && !hasPublishedEvaluation" class="flex flex-wrap gap-2">
              <Button
                v-if="!pendingAiDraft"
                type="button"
                variant="outline"
                size="sm"
                :disabled="aiBusy || saving || detail.readOnly"
                data-testid="grading-ai-generate-btn"
                @click="generateAiFeedback"
              >
                <Loader2 v-if="aiBusy" class="size-3 animate-spin" />
                <Sparkles v-else class="size-3" />
                <span>{{ aiBusy ? '生成中...' : 'AI 生成反馈草案' }}</span>
              </Button>
              <template v-else>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="aiBusy || saving || detail.readOnly"
                  data-testid="grading-ai-regenerate-btn"
                  @click="regenerateAiFeedback"
                >
                  <Loader2 v-if="aiBusy" class="size-3 animate-spin" />
                  <RefreshCw v-else class="size-3" />
                  <span>重新生成</span>
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="aiBusy || saving || detail.readOnly"
                  data-testid="grading-ai-reject-btn"
                  @click="rejectAiFeedback"
                >
                  <X class="size-3" />
                  <span>拒绝草案</span>
                </Button>
              </template>
            </div>

            <div
              v-if="pendingAiDraft && pendingAiDraft.evidence.length > 0"
              class="rounded-md border border-border bg-muted/20 p-3 text-xs"
              data-testid="grading-ai-evidence"
            >
              <p class="mb-1 font-medium text-muted-foreground">
                AI 反馈草案依据（学生可见资料，仅供参考）
              </p>
              <div v-for="ev in pendingAiDraft.evidence" :key="ev.chunkId" class="mb-1.5 last:mb-0">
                <p class="text-foreground">
                  [{{ ev.rank }}] {{ ev.materialName }} · {{ ev.displayLocation }}
                  <Badge v-if="ev.cited" variant="outline" class="ml-1 text-[10px]">已引用</Badge>
                </p>
                <p class="mt-0.5 text-muted-foreground">{{ ev.snippet }}</p>
              </div>
            </div>

            <p v-if="hasPublishedEvaluation" class="text-xs text-muted-foreground">
              当前已发布评价 v{{ detail.evaluation?.version }}，发布时间
              {{
                formatUtcToBeijingMinute(detail.evaluation?.publishedAt)
              }}。修正将递增版本并记录审计， 不改变提交时间、完成时间与任务完成状态。
            </p>

            <div class="flex flex-wrap gap-2">
              <Button
                type="button"
                :disabled="!canSubmit || detail.readOnly"
                data-testid="grading-submit-btn"
                @click="submitEvaluation"
              >
                <Loader2 v-if="saving" class="size-3 animate-spin" />
                <span>
                  {{
                    saving
                      ? '提交中...'
                      : pendingAiDraft
                        ? '确认发布 AI 反馈评价'
                        : hasPublishedEvaluation
                          ? '保存评价修正'
                          : '发布人工评价'
                  }}
                </span>
              </Button>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                :disabled="saving || aiBusy"
                data-testid="grading-close-detail-btn"
                @click="
                  () => {
                    detail = null
                    selectedSubmissionId = ''
                    actionError = ''
                    actionMessage = ''
                  }
                "
              >
                关闭详情
              </Button>
            </div>
          </div>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

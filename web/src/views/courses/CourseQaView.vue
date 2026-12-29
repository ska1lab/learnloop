<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  CheckCircle2,
  Loader2,
  MessageCircleQuestion,
  Plus,
  RefreshCw,
  Search,
  ShieldAlert,
  Trash2,
} from 'lucide-vue-next'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMaterialsApi } from '@/api/materials'
import {
  cancelQaTurnApi,
  createQaConversationApi,
  deleteQaConversationApi,
  fetchQaConversationApi,
  fetchQaTurnApi,
  listQaConversationsApi,
  renameQaConversationApi,
  submitQaFeedbackApi,
  submitQaTurnApi,
  withdrawQaFeedbackApi,
} from '@/api/qa'
import CourseQaQualityPanel from '@/components/qa/CourseQaQualityPanel.vue'
import QaCitationDrawer from '@/components/qa/QaCitationDrawer.vue'
import QaRetrievalDiagnosticPanel from '@/components/qa/QaRetrievalDiagnosticPanel.vue'
import QaScopePicker from '@/components/qa/QaScopePicker.vue'
import QaTurnCard from '@/components/qa/QaTurnCard.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { usePermission } from '@/composables/usePermission'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import { flattenKnowledgeTree, type KnowledgeTreeNode } from '@/types/courseKnowledge'
import type { MaterialListItem } from '@/types/material'
import type {
  QaCitationVO,
  QaConversationDetail,
  QaConversationSummary,
  QaFeedbackSubmitPayload,
  QaScope,
  QaTurnVO,
} from '@/types/qa'
import { formatDateTime } from '@/utils/date'
import {
  buildQaCopyText,
  createQaIdempotencyKey,
  describeQaError,
  isActiveQaTurn,
  normalizeQaScope,
  qaPollDelayMs,
  qaScopeLabel,
  validateQaQuestion,
  validateQaScope,
} from '@/utils/qa'
import { isApiError } from '@/utils/request'

const route = useRoute()
const router = useRouter()
const courseContext = useCourseContextStore()
const authStore = useAuthStore()
const { hasPermission } = usePermission()

const authIdentityKey = computed(
  () =>
    `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}:${authStore.isAuthenticated ? 'in' : 'out'}`,
)
const permissionsKey = computed(() => [...(authStore.user?.permissions ?? [])].sort().join(','))
let lastPermissionsKey = permissionsKey.value
const courseId = computed(() => String(route.params.courseId ?? ''))
const course = computed(() => courseContext.currentCourse)
const canList = computed(() => hasPermission('course:qa:list'))
const canQuery = computed(() => hasPermission('course:qa:query'))
const canAsk = computed(() => hasPermission('course:qa:ask'))
const canDelete = computed(() => hasPermission('course:qa:delete'))
const canUpdate = computed(() => hasPermission('course:qa:update'))
const canCancel = computed(() => hasPermission('course:qa:cancel'))
const canDiagnose = computed(() => hasPermission('course:rag:test'))
const canFeedback = computed(() => hasPermission('course:qa:feedback'))
const canQuality = computed(
  () => authStore.user?.userType === 'teacher' && hasPermission('course:qa:quality'),
)
const canPreviewMaterial = computed(() => hasPermission('course:material:query'))
const defaultQaTab = (): 'chat' | 'quality' =>
  canQuality.value && !canList.value && !canAsk.value && !canDiagnose.value ? 'quality' : 'chat'
const activeTab = ref<'chat' | 'quality'>(defaultQaTab())
const feedbackBusyTurnId = ref('')
let feedbackOpSeq = 0

const conversations = ref<QaConversationSummary[]>([])
const listLoading = ref(false)
const listError = ref('')
const keyword = ref('')
const pageNo = ref(1)
const pageSize = 20
const total = ref(0)

const materials = ref<MaterialListItem[]>([])
const knowledgePoints = ref<KnowledgeTreeNode[]>([])
const optionsLoading = ref(false)
const optionsError = ref('')

const activeConversation = ref<QaConversationSummary | null>(null)
const turns = ref<QaTurnVO[]>([])
const activeLoading = ref(false)
const activeError = ref('')
const forbidden = ref(false)
const forbiddenMessage = ref('')
const actionError = ref('')
const notice = ref('')
const question = ref('')
const pendingScope = ref<QaScope>({ type: 'ALL_COURSE' })
const submitting = ref(false)
const busyTurnId = ref('')
const selectedCitation = ref<{ turn: QaTurnVO; citation: QaCitationVO } | null>(null)
const historyGuardId = ref('')

let listSeq = 0
let activeSeq = 0
let optionSeq = 0
let submitSeq = 0
let turnRevision = 0
let restrictionSeq = 0
let pollTimer: ReturnType<typeof setTimeout> | null = null
let pollSeq = 0
let activeAbort: AbortController | null = null
let unmounted = false

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const knowledgeNames = computed(() =>
  Object.fromEntries(
    knowledgePoints.value
      .filter((node) => node.nodeType === 'POINT')
      .map((node) => [node.id, node.name]),
  ),
)
const materialOptions = computed(() =>
  materials.value.filter(
    (item) => !item.deleted && item.currentVersion && item.currentVersion.indexStatus === 'READY',
  ),
)
const knowledgeOptions = computed(() =>
  knowledgePoints.value.filter((node) => node.nodeType === 'POINT' && node.status === 'ACTIVE'),
)
const canSubmit = computed(() => {
  if (submitting.value || forbidden.value || !canAsk.value) return false
  if (historyGuardId.value) return false
  if (validateQaQuestion(question.value)) return false
  if (!activeConversation.value && validateQaScope(pendingScope.value)) return false
  return true
})
const activeTurn = computed(() => turns.value.find((turn) => isActiveQaTurn(turn)) ?? null)
const lastTurn = computed(() => turns.value[turns.value.length - 1] ?? null)

const createKeyState = ref<{ fingerprint: string; key: string } | null>(null)
interface PendingFollowUp {
  question: string
  key: string
  priorTurnIds: Set<string>
  acceptedTurnId?: string
}
const pendingFollowUps = new Map<string, PendingFollowUp>()
const followUpId = (course: string, conversation: string) => `${course}:${conversation}`

function isNonEmptyString(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0
}

function isTurnForConversation(
  turn: QaTurnVO | null | undefined,
  targetCourse: string,
  targetConversation: string,
): boolean {
  return (
    Boolean(turn) &&
    isNonEmptyString(turn?.id) &&
    turn?.courseId === targetCourse &&
    turn?.conversationId === targetConversation
  )
}

function isConversationDetailFor(
  detail: QaConversationDetail | null | undefined,
  targetCourse: string,
  targetConversation: string,
): detail is QaConversationDetail {
  if (!detail || !detail.conversation || !Array.isArray(detail.turns)) return false
  return (
    isNonEmptyString(detail.conversation.id) &&
    detail.conversation.id === targetConversation &&
    detail.turns.every((turn) => isTurnForConversation(turn, targetCourse, targetConversation))
  )
}

function isTurnForRequest(
  turn: QaTurnVO | null | undefined,
  targetCourse: string,
  targetConversation: string,
  targetTurn: string,
): boolean {
  return isTurnForConversation(turn, targetCourse, targetConversation) && turn?.id === targetTurn
}

function conversationScope(item: QaConversationSummary): QaScope {
  if (item.scopeType === 'MATERIALS') {
    return { type: 'MATERIALS', materialIds: item.materialIds }
  }
  if (item.scopeType === 'KNOWLEDGE_POINT') {
    return { type: 'KNOWLEDGE_POINT', knowledgePointId: item.scopeKnowledgePointId ?? '' }
  }
  return { type: 'ALL_COURSE' }
}

function historyScopeLabel(item: QaConversationSummary): string {
  return qaScopeLabel(conversationScope(item), knowledgeNames.value)
}

function readRouteConversationId(): string {
  const queryValue = (route as { query?: Record<string, unknown> }).query?.conversationId
  if (typeof queryValue === 'string' && queryValue.trim()) return queryValue.trim()
  if (typeof window === 'undefined') return ''
  return new URLSearchParams(window.location.search).get('conversationId')?.trim() ?? ''
}

function syncConversationQuery(conversationId: string | null) {
  const rawQuery = (route as { query?: Record<string, unknown> }).query ?? {}
  const current = typeof rawQuery.conversationId === 'string' ? rawQuery.conversationId : ''
  if (conversationId && current === conversationId) return
  if (!conversationId && !current) return
  const query: Record<string, string | string[]> = {
    ...(rawQuery as Record<string, string | string[]>),
  }
  if (conversationId) query.conversationId = conversationId
  else delete query.conversationId
  const path =
    typeof (route as { path?: unknown }).path === 'string'
      ? (route as { path: string }).path
      : typeof window !== 'undefined'
        ? window.location.pathname
        : ''
  if (!path) return
  void router.replace({ path, query })
}

function clearPoll() {
  if (pollTimer !== null) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  pollSeq += 1
}

function abortActive() {
  if (activeAbort) {
    activeAbort.abort()
    activeAbort = null
  }
  activeSeq += 1
}

function handleForbidden(message?: string) {
  forbidden.value = true
  createKeyState.value = null
  for (const id of pendingFollowUps.keys()) {
    if (id.startsWith(`${courseId.value}:`)) pendingFollowUps.delete(id)
  }
  forbiddenMessage.value = message || '无权访问该课程问答，或已不再是该课程成员（403）'
  listSeq += 1
  optionSeq += 1
  resetInFlightState()
  conversations.value = []
  total.value = 0
  materials.value = []
  knowledgePoints.value = []
  activeConversation.value = null
  turns.value = []
  selectedCitation.value = null
  historyGuardId.value = ''
  feedbackBusyTurnId.value = ''
  activeTab.value = defaultQaTab()
  listLoading.value = false
  optionsLoading.value = false
  activeLoading.value = false
  syncConversationQuery(null)
}

function resetInFlightState() {
  clearPoll()
  abortActive()
  submitSeq += 1
  turnRevision += 1
  restrictionSeq += 1
  submitting.value = false
  busyTurnId.value = ''
  activeLoading.value = false
  activeError.value = ''
}

function maskQaTurn(turn: QaTurnVO, message = '部分依据当前不可访问，已隐藏回答内容'): QaTurnVO {
  const permanent = turn.protectionReason === 'PURGED'
  return {
    ...turn,
    protectedContent: true,
    protectionReason: permanent ? 'PURGED' : (turn.protectionReason ?? 'RESTRICTED'),
    protectionMessage: turn.protectionMessage || message,
    answerText: null,
    feedback: null,
    citations: turn.citations.map((citation) => ({
      number: citation.number,
      versionNo: citation.versionNo,
      masked: true,
    })),
  }
}

function preserveQaProtection(current: QaTurnVO | undefined, updated: QaTurnVO): QaTurnVO {
  if (!current?.protectedContent) return updated
  if (current.protectionReason === 'PURGED') {
    return maskQaTurn(
      { ...updated, protectionReason: 'PURGED', protectionMessage: current.protectionMessage },
      current.protectionMessage || '资料已永久清理，回答内容受保护',
    )
  }
  if (!updated.protectedContent) {
    return maskQaTurn(
      {
        ...updated,
        protectionReason: current.protectionReason,
        protectionMessage: current.protectionMessage,
      },
      current.protectionMessage || '部分依据当前不可访问，已隐藏回答内容',
    )
  }
  return updated
}

function failClosedTurns(message = '部分依据当前不可访问，已隐藏回答内容') {
  turns.value = turns.value.map((turn) => maskQaTurn(turn, message))
  selectedCitation.value = null
  turnRevision += 1
}

function startRestrictionRevalidation() {
  const targetCourse = courseId.value
  const targetConversation = activeConversation.value?.id
  const contextSeq = activeSeq
  const authStamp = authIdentityKey.value
  const token = ++restrictionSeq
  const baseTurnIds = new Set(turns.value.map((turn) => turn.id))
  const baseStatusById = new Map(
    turns.value.map((turn) => [turn.id, turn.executionStatus] as const),
  )
  const permanentById = new Map(
    turns.value
      .filter((turn) => turn.protectionReason === 'PURGED')
      .map((turn) => [turn.id, turn] as const),
  )
  // 300408 已确认引用受限时立即本地遮罩，不能等待复核请求返回。
  clearPoll()
  failClosedTurns()
  if (!targetCourse || !targetConversation) return
  if (!canQuery.value) {
    // 缺少 query 权限时不得自动请求会话详情（否则会触发 403 并误清整课数据）。
    activeError.value = '受限内容已隐藏，当前账号没有查看会话详情的权限'
    return
  }
  void (async () => {
    try {
      const detail = await fetchQaConversationApi(targetCourse, targetConversation)
      if (
        unmounted ||
        token !== restrictionSeq ||
        contextSeq !== activeSeq ||
        authStamp !== authIdentityKey.value ||
        courseId.value !== targetCourse ||
        activeConversation.value?.id !== targetConversation
      )
        return
      if (!isConversationDetailFor(detail, targetCourse, targetConversation)) {
        failClosedTurns()
        activeError.value = '服务端返回的会话数据与当前课程或会话不一致'
        return
      }
      const serverIds = new Set(detail.turns.map((turn) => turn.id))
      const currentById = new Map(turns.value.map((turn) => [turn.id, turn] as const))
      const merged = detail.turns.map((turn) => {
        const current = currentById.get(turn.id)
        const permanent = permanentById.get(turn.id)
        const purged =
          permanent || current?.protectionReason === 'PURGED' || turn.protectionReason === 'PURGED'
        let mergedTurn = turn
        // 较旧的 GENERATING/PENDING 快照不得回滚本端已更新的终态，也不得解除活动态下的本地保护。
        const changedTerminalDuringRevalidation =
          current !== undefined &&
          !isActiveQaTurn(current) &&
          baseStatusById.get(turn.id) !== current.executionStatus &&
          turn.executionStatus !== current.executionStatus
        if (
          current &&
          ((!isActiveQaTurn(current) && isActiveQaTurn(turn)) || changedTerminalDuringRevalidation)
        ) {
          mergedTurn = current
        }
        if (purged) {
          const message =
            permanent?.protectionMessage ||
            (turn.protectionReason === 'PURGED' ? turn.protectionMessage : undefined) ||
            (current?.protectionReason === 'PURGED' ? current.protectionMessage : undefined) ||
            '资料已永久清理，回答内容受保护'
          mergedTurn = maskQaTurn(
            {
              ...mergedTurn,
              protectionReason: 'PURGED',
              protectionMessage: message,
            },
            message,
          )
        }
        return mergedTurn
      })
      for (const turn of turns.value) {
        if (!serverIds.has(turn.id)) {
          merged.push(baseTurnIds.has(turn.id) ? maskQaTurn(turn) : turn)
        }
      }
      activeConversation.value = detail.conversation
      turns.value = merged
      activeError.value = ''
      const running = merged.find((turn) => isActiveQaTurn(turn))
      if (running && !busyTurnId.value) schedulePoll(running)
    } catch (err) {
      if (
        unmounted ||
        token !== restrictionSeq ||
        contextSeq !== activeSeq ||
        authStamp !== authIdentityKey.value ||
        courseId.value !== targetCourse ||
        activeConversation.value?.id !== targetConversation
      )
        return
      if (isApiError(err) && err.kind === 'forbidden') {
        handleForbidden(err.message)
        return
      }
      failClosedTurns()
      activeError.value = '依据权限已变化，受限内容已隐藏，请稍后重试刷新'
    }
  })()
}

function handleCitationRestricted() {
  selectedCitation.value = null
  startRestrictionRevalidation()
}

function replaceTurn(updated: QaTurnVO) {
  const index = turns.value.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    const current = turns.value[index]
    const safe = preserveQaProtection(current, updated)
    turns.value.splice(index, 1, safe)
    if (selectedCitation.value?.turn.id === safe.id) {
      const citation =
        safe.citations.find((c) => c.number === selectedCitation.value?.citation.number) ?? null
      if (!citation || citation.masked || safe.protectedContent) {
        selectedCitation.value = null
      }
    }
    return
  }
  turns.value.push(updated)
}

function applyProtectedTurn(updated: QaTurnVO, stale: boolean) {
  const current = turns.value.find((item) => item.id === updated.id)
  if (!current) return
  // 权限结论仍有效，但迟到的状态不得覆盖更新的轮次。
  const base = stale || (!isActiveQaTurn(current) && isActiveQaTurn(updated)) ? current : updated
  replaceTurn(
    maskQaTurn({
      ...base,
      protectionReason: updated.protectionReason,
      protectionMessage: updated.protectionMessage,
    }),
  )
  startRestrictionRevalidation()
}

function schedulePoll(turn: QaTurnVO, attempt = 0) {
  if (!canQuery.value) {
    clearPoll()
    return
  }
  if (
    turn.executionStatus === 'PENDING' ||
    turn.executionStatus === 'RETRIEVING' ||
    turn.executionStatus === 'GENERATING' ||
    turn.executionStatus === 'VALIDATING'
  ) {
    clearPoll()
    const seq = pollSeq
    const targetCourse = courseId.value
    const targetConversation = activeConversation.value?.id
    const authStamp = authIdentityKey.value
    const contextSeq = activeSeq
    if (!targetConversation) return
    const isCurrent = () =>
      !unmounted &&
      contextSeq === activeSeq &&
      authStamp === authIdentityKey.value &&
      courseId.value === targetCourse &&
      activeConversation.value?.id === targetConversation
    pollTimer = setTimeout(async () => {
      pollTimer = null
      if (!isCurrent() || seq !== pollSeq) return
      try {
        const updated = await fetchQaTurnApi(targetCourse, targetConversation, turn.id)
        if (!isCurrent()) return
        if (!isTurnForRequest(updated, targetCourse, targetConversation, turn.id)) {
          if (seq === pollSeq) activeError.value = '服务端返回的轮次数据与当前课程或会话不一致'
          return
        }
        if (updated.protectedContent) {
          applyProtectedTurn(updated, seq !== pollSeq)
          return
        }
        if (seq !== pollSeq) return
        activeError.value = ''
        replaceTurn(updated)
        if (isActiveQaTurn(updated)) {
          schedulePoll(updated, attempt + 1)
        } else {
          void loadConversations(false)
        }
      } catch (err) {
        if (!isCurrent()) return
        if (isApiError(err) && err.kind === 'forbidden') {
          handleForbidden(err.message)
          return
        }
        if (seq !== pollSeq || (isApiError(err) && err.kind === 'canceled')) return
        activeError.value = describeQaError(err, '刷新问答状态失败，请稍后重试')
        const transient =
          isApiError(err) &&
          ['network', 'timeout', 'service_unavailable', 'http', 'invalid_response'].includes(
            err.kind,
          )
        if (transient) {
          const current = turns.value.find((item) => item.id === turn.id)
          if (current && isActiveQaTurn(current)) {
            schedulePoll(current, attempt + 1)
          }
        }
      }
    }, qaPollDelayMs(attempt))
  }
}

async function loadConversations(showLoading = true) {
  if (!courseId.value || forbidden.value || !canList.value) return
  const seq = ++listSeq
  const targetCourse = courseId.value
  const authStamp = authIdentityKey.value
  if (showLoading) listLoading.value = true
  listError.value = ''
  try {
    const res = await listQaConversationsApi(targetCourse, {
      keyword: keyword.value.trim() || undefined,
      pageNo: pageNo.value,
      pageSize,
    })
    if (
      seq !== listSeq ||
      forbidden.value ||
      authStamp !== authIdentityKey.value ||
      courseId.value !== targetCourse
    )
      return
    if (!res || !Array.isArray(res.list) || res.list.some((item) => !isNonEmptyString(item?.id))) {
      listError.value = '服务端返回的会话列表数据异常'
      return
    }
    conversations.value = res.list
    total.value = res.total
  } catch (err) {
    if (seq !== listSeq || authStamp !== authIdentityKey.value || courseId.value !== targetCourse)
      return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    listError.value = describeQaError(err, '加载问答历史失败')
  } finally {
    if (seq === listSeq) listLoading.value = false
  }
}

function searchHistory() {
  pageNo.value = 1
  void loadConversations()
}

function prevHistoryPage() {
  if (pageNo.value <= 1) return
  pageNo.value -= 1
  void loadConversations()
}

function nextHistoryPage() {
  if (pageNo.value >= totalPages.value) return
  pageNo.value += 1
  void loadConversations()
}

async function loadOptions() {
  if (!courseId.value || forbidden.value) return
  const seq = ++optionSeq
  const targetCourse = courseId.value
  const authStamp = authIdentityKey.value
  const canListMaterials = hasPermission('course:material:list')
  const canListKnowledge = hasPermission('course:knowledge:list')
  const isCurrent = () =>
    seq === optionSeq &&
    authStamp === authIdentityKey.value &&
    courseId.value === targetCourse &&
    !forbidden.value &&
    !unmounted
  const handleOptionForbidden = (err: unknown) => {
    if (!isCurrent()) return
    handleForbidden(isApiError(err) ? err.message : undefined)
  }
  optionsLoading.value = true
  optionsError.value = ''
  try {
    const fetchAllMaterials = async (): Promise<MaterialListItem[]> => {
      const all: MaterialListItem[] = []
      const seen = new Set<string>()
      let page = 1
      while (isCurrent()) {
        const res = await fetchMaterialsApi(targetCourse, {
          view: 'all',
          pageNo: page,
          pageSize: 100,
        })
        if (!isCurrent()) return all
        if (!Array.isArray(res?.list)) throw new Error('资料列表响应格式异常')
        for (const item of res.list) {
          if (!item?.id || seen.has(item.id)) continue
          seen.add(item.id)
          all.push(item)
        }
        if (res.list.length === 0 || all.length >= res.total) break
        const totalPages = Math.max(1, Math.ceil(res.total / 100))
        if (page >= totalPages) break
        page += 1
      }
      return all
    }
    // 缺少辅助资料/知识点权限时跳过对应接口，不把权限缺口误判为整课失权。
    const materialTask = canListMaterials
      ? fetchAllMaterials().then(
          (value) => ({ status: 'fulfilled' as const, value }),
          (reason) => {
            if (isApiError(reason) && reason.kind === 'forbidden') handleOptionForbidden(reason)
            return { status: 'rejected' as const, reason }
          },
        )
      : Promise.resolve({ status: 'fulfilled' as const, value: [] as MaterialListItem[] })
    const treeTask = canListKnowledge
      ? fetchKnowledgeTreeApi(targetCourse, { includeArchived: true }).then(
          (value) => ({ status: 'fulfilled' as const, value }),
          (reason) => {
            if (isApiError(reason) && reason.kind === 'forbidden') handleOptionForbidden(reason)
            return { status: 'rejected' as const, reason }
          },
        )
      : Promise.resolve({ status: 'fulfilled' as const, value: null })
    const [materialOutcome, treeOutcome] = await Promise.all([materialTask, treeTask])
    if (!isCurrent()) return
    if (materialOutcome.status === 'rejected') throw materialOutcome.reason
    if (treeOutcome.status === 'rejected') throw treeOutcome.reason
    materials.value = materialOutcome.value
    knowledgePoints.value = treeOutcome.value ? flattenKnowledgeTree(treeOutcome.value.nodes) : []
  } catch (err) {
    if (!isCurrent()) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    materials.value = []
    knowledgePoints.value = []
    optionsError.value = describeQaError(err, '加载提问范围选项失败')
  } finally {
    if (seq === optionSeq) optionsLoading.value = false
  }
}

async function openConversation(item: QaConversationSummary) {
  if (!canQuery.value) {
    actionError.value = '当前账号没有查看问答详情的权限'
    return
  }
  if (activeLoading.value && historyGuardId.value === item.id) return
  clearPoll()
  abortActive()
  restrictionSeq += 1
  turnRevision += 1
  historyGuardId.value = item.id
  const seq = activeSeq
  const targetCourse = courseId.value
  const authStamp = authIdentityKey.value
  const controller = new AbortController()
  activeAbort = controller
  submitting.value = false
  busyTurnId.value = ''
  submitSeq += 1
  activeConversation.value = { ...item }
  turns.value = []
  selectedCitation.value = null
  activeError.value = ''
  actionError.value = ''
  notice.value = ''
  activeLoading.value = true
  try {
    const detail = await fetchQaConversationApi(targetCourse, item.id, controller.signal)
    if (
      unmounted ||
      seq !== activeSeq ||
      authStamp !== authIdentityKey.value ||
      courseId.value !== targetCourse
    )
      return
    if (!isConversationDetailFor(detail, targetCourse, item.id)) {
      activeConversation.value = null
      turns.value = []
      activeError.value = '服务端返回的会话数据与当前课程或会话不一致'
      return
    }
    const id = followUpId(targetCourse, item.id)
    const pending = pendingFollowUps.get(id)
    if (
      pending &&
      detail.turns.some((turn) =>
        pending.acceptedTurnId
          ? turn.id === pending.acceptedTurnId
          : turn.question === pending.question && !pending.priorTurnIds.has(turn.id),
      )
    ) {
      pendingFollowUps.delete(id)
      if (question.value.trim() === pending.question) question.value = ''
    }
    historyGuardId.value = ''
    activeConversation.value = detail.conversation
    turns.value = detail.turns
    pendingScope.value =
      detail.conversation.scopeType === 'MATERIALS'
        ? { type: 'MATERIALS', materialIds: detail.conversation.materialIds }
        : detail.conversation.scopeType === 'KNOWLEDGE_POINT'
          ? {
              type: 'KNOWLEDGE_POINT',
              knowledgePointId: detail.conversation.scopeKnowledgePointId ?? '',
            }
          : { type: 'ALL_COURSE' }
    syncConversationQuery(detail.conversation.id)
    const running = detail.turns.find((turn) => isActiveQaTurn(turn))
    if (running) schedulePoll(running)
  } catch (err) {
    if (unmounted || seq !== activeSeq || authStamp !== authIdentityKey.value) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    // 保留 historyGuardId，使重试能重新请求原会话详情而不是退回新建会话。
    activeConversation.value = null
    turns.value = []
    activeError.value = describeQaError(err, '加载会话内容失败')
  } finally {
    if (seq === activeSeq) {
      activeLoading.value = false
      if (activeAbort === controller) activeAbort = null
    }
  }
}

function startNewConversation() {
  if (!canAsk.value) return
  resetInFlightState()
  historyGuardId.value = ''
  syncConversationQuery(null)
  activeConversation.value = null
  turns.value = []
  selectedCitation.value = null
  activeError.value = ''
  actionError.value = ''
  notice.value = ''
  pendingScope.value = { type: 'ALL_COURSE' }
  question.value = ''
  createKeyState.value = null
}

async function submitQuestion(retry = false) {
  if (historyGuardId.value) {
    actionError.value = '历史会话尚未加载成功，请稍后重试刷新'
    return
  }
  if (!canSubmit.value) return
  const validation = validateQaQuestion(question.value)
  if (validation) {
    actionError.value = validation
    return
  }
  if (!activeConversation.value) {
    const scopeError = validateQaScope(pendingScope.value)
    if (scopeError) {
      actionError.value = scopeError
      return
    }
  }
  const targetCourse = courseId.value
  const targetConversationId = activeConversation.value?.id ?? ''
  const contextSeq = activeSeq
  const authStamp = authIdentityKey.value
  const seq = ++submitSeq
  const trimmed = question.value.trim()
  submitting.value = true
  actionError.value = ''
  notice.value = ''
  selectedCitation.value = null
  try {
    if (!targetConversationId) {
      const scope = normalizeQaScope(pendingScope.value)
      const fingerprint = JSON.stringify({ scope, question: trimmed })
      const key =
        createKeyState.value?.fingerprint === fingerprint
          ? createKeyState.value.key
          : createQaIdempotencyKey('qa-create')
      createKeyState.value = { fingerprint, key }
      const started = await createQaConversationApi(targetCourse, { question: trimmed, scope }, key)
      if (
        unmounted ||
        courseId.value !== targetCourse ||
        activeSeq !== contextSeq ||
        authStamp !== authIdentityKey.value
      )
        return
      if (
        !isNonEmptyString(started?.conversation?.id) ||
        !isTurnForConversation(started?.turn, targetCourse, started.conversation.id)
      ) {
        actionError.value = '服务端返回的会话数据与当前课程不一致'
        return
      }
      createKeyState.value = null
      activeConversation.value = started.conversation
      turns.value = [started.turn]
      syncConversationQuery(started.conversation.id)
      question.value = ''
      notice.value = '已创建会话并提交问题'
      void loadConversations(false)
      if (started.turn.protectedContent) {
        startRestrictionRevalidation()
      } else if (isActiveQaTurn(started.turn)) {
        schedulePoll(started.turn)
      }
    } else {
      const conversationId = targetConversationId
      const id = followUpId(targetCourse, conversationId)
      const previous = pendingFollowUps.get(id)
      const request: PendingFollowUp =
        !retry && previous?.question === trimmed
          ? previous
          : {
              question: trimmed,
              key: createQaIdempotencyKey('qa-turn'),
              priorTurnIds: new Set(turns.value.map((turn) => turn.id)),
            }
      pendingFollowUps.set(id, request)
      const created = await submitQaTurnApi(targetCourse, conversationId, trimmed, request.key)
      const valid = isTurnForConversation(created, targetCourse, conversationId)
      if (valid && pendingFollowUps.get(id) === request) request.acceptedTurnId = created.id
      if (
        unmounted ||
        courseId.value !== targetCourse ||
        activeSeq !== contextSeq ||
        authStamp !== authIdentityKey.value ||
        activeConversation.value?.id !== conversationId
      )
        return
      if (!valid) {
        actionError.value = '服务端返回的轮次数据与当前课程或会话不一致'
        return
      }
      pendingFollowUps.delete(id)
      replaceTurn(created)
      question.value = ''
      notice.value = '已提交追问'
      void loadConversations(false)
      if (created.protectedContent) {
        startRestrictionRevalidation()
      } else if (isActiveQaTurn(created)) {
        schedulePoll(created)
      }
    }
  } catch (err) {
    if (
      unmounted ||
      courseId.value !== targetCourse ||
      activeSeq !== contextSeq ||
      authStamp !== authIdentityKey.value
    )
      return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    actionError.value = describeQaError(err, '提交问题失败')
  } finally {
    if (!unmounted && seq === submitSeq) submitting.value = false
  }
}

async function stopTurn(turn: QaTurnVO) {
  if (!activeConversation.value || !canCancel.value || busyTurnId.value) return
  if (!turns.value.some((item) => item.id === turn.id)) return
  const targetCourse = courseId.value
  const targetConversation = activeConversation.value.id
  const targetTurn = turn.id
  const authStamp = authIdentityKey.value
  const contextSeq = activeSeq
  const isCurrent = () =>
    !unmounted &&
    contextSeq === activeSeq &&
    authStamp === authIdentityKey.value &&
    courseId.value === targetCourse &&
    activeConversation.value?.id === targetConversation
  clearPoll()
  busyTurnId.value = targetTurn
  actionError.value = ''
  try {
    const updated = await cancelQaTurnApi(targetCourse, targetConversation, targetTurn)
    if (!isCurrent()) return
    if (!isTurnForRequest(updated, targetCourse, targetConversation, targetTurn)) {
      actionError.value = '服务端返回的轮次数据与当前课程或会话不一致'
      return
    }
    clearPoll()
    turnRevision += 1
    replaceTurn(updated)
    notice.value = '已请求停止当前问答'
    if (updated.protectedContent) startRestrictionRevalidation()
  } catch (err) {
    if (!isCurrent()) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    actionError.value = describeQaError(err, '停止问答失败')
    const current = turns.value.find((item) => item.id === targetTurn)
    if (current && isActiveQaTurn(current)) schedulePoll(current, 1)
  } finally {
    if (isCurrent() && busyTurnId.value === targetTurn) busyTurnId.value = ''
  }
}

async function retryLastTurn() {
  const target = lastTurn.value
  if (!target || !activeConversation.value || submitting.value || historyGuardId.value) return
  question.value = target.question
  await nextTick()
  await submitQuestion(true)
}

async function removeConversation(item: QaConversationSummary) {
  if (!canDelete.value) return
  const confirmed =
    typeof window === 'undefined' || typeof window.confirm !== 'function'
      ? true
      : window.confirm(`确认删除会话「${item.title}」？删除后该会话问答将不可继续查看。`)
  if (!confirmed) return
  const targetCourse = courseId.value
  const authStamp = authIdentityKey.value
  actionError.value = ''
  try {
    await deleteQaConversationApi(targetCourse, item.id)
    if (unmounted || authStamp !== authIdentityKey.value) return
    pendingFollowUps.delete(followUpId(targetCourse, item.id))
    if (courseId.value !== targetCourse) return
    if (
      activeConversation.value?.id === item.id ||
      turns.value.some((turn) => turn.conversationId === item.id)
    ) {
      clearPoll()
      abortActive()
      activeConversation.value = null
      turns.value = []
      selectedCitation.value = null
      syncConversationQuery(null)
    }
    notice.value = '会话已删除'
    void loadConversations(false)
  } catch (err) {
    if (unmounted || authStamp !== authIdentityKey.value || courseId.value !== targetCourse) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    actionError.value = describeQaError(err, '删除会话失败')
  }
}

async function renameConversation(item: QaConversationSummary) {
  if (!canUpdate.value) return
  const title =
    typeof window === 'undefined' || typeof window.prompt !== 'function'
      ? item.title
      : window.prompt('输入新的会话标题（1–50 字）', item.title)
  if (!title || !title.trim() || title.trim() === item.title) return
  if (title.trim().length > 50) {
    actionError.value = '会话标题不能超过 50 个字符'
    return
  }
  const targetCourse = courseId.value
  const authStamp = authIdentityKey.value
  try {
    const updated = await renameQaConversationApi(targetCourse, item.id, title.trim())
    if (unmounted || authStamp !== authIdentityKey.value || courseId.value !== targetCourse) return
    if (!isNonEmptyString(updated?.id) || updated.id !== item.id) {
      actionError.value = '服务端返回的会话数据与当前会话不一致'
      return
    }
    if (activeConversation.value?.id === item.id) activeConversation.value = updated
    void loadConversations(false)
  } catch (err) {
    if (unmounted || authStamp !== authIdentityKey.value || courseId.value !== targetCourse) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    actionError.value = describeQaError(err, '重命名会话失败')
  }
}

async function copyTurn(turn: QaTurnVO, withSources: boolean) {
  const targetConversationId = activeConversation.value?.id
  if (!targetConversationId || !canQuery.value || !turns.value.some((item) => item.id === turn.id))
    return
  const targetCourse = courseId.value
  const revision = turnRevision
  const contextSeq = activeSeq
  const authStamp = authIdentityKey.value
  const isCurrent = () =>
    !unmounted &&
    contextSeq === activeSeq &&
    authStamp === authIdentityKey.value &&
    courseId.value === targetCourse &&
    activeConversation.value?.id === targetConversationId
  actionError.value = ''
  try {
    // 复制前重新拉取轮次，按当前权限复核是否仍可查看正文。
    const latest = await fetchQaTurnApi(targetCourse, targetConversationId, turn.id)
    if (!isCurrent()) return
    if (!isTurnForRequest(latest, targetCourse, targetConversationId, turn.id)) {
      if (revision === turnRevision)
        actionError.value = '服务端返回的轮次数据与当前课程或会话不一致'
      return
    }
    if (latest.protectedContent) {
      applyProtectedTurn(latest, revision !== turnRevision)
      actionError.value = '当前回答受保护，无法复制'
      return
    }
    if (revision !== turnRevision) return
    const existing = turns.value.find((item) => item.id === latest.id)
    const safe = preserveQaProtection(existing, latest)
    replaceTurn(safe)
    if (safe.protectedContent || !safe.answerText) {
      if (safe.protectedContent) startRestrictionRevalidation()
      actionError.value = safe.protectedContent
        ? '当前回答受保护，无法复制'
        : '当前回答没有可复制的内容'
      return
    }
    const text = buildQaCopyText(safe, withSources)
    if (!text) {
      actionError.value = '当前回答没有可复制的内容'
      return
    }
    if (typeof navigator === 'undefined' || !navigator.clipboard?.writeText) {
      actionError.value = '当前环境不支持剪贴板，请手动复制'
      return
    }
    await navigator.clipboard.writeText(text)
    if (isCurrent() && revision === turnRevision) notice.value = '已复制到剪贴板'
  } catch (err) {
    if (!isCurrent()) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    if (revision === turnRevision) actionError.value = describeQaError(err, '复制失败，请重试')
  }
}

async function selectCitation(turn: QaTurnVO, citation: QaCitationVO) {
  if (!canQuery.value) return
  selectedCitation.value = { turn, citation }
}

function refreshActive() {
  if (historyGuardId.value) {
    return openConversation({ id: historyGuardId.value } as QaConversationSummary)
  }
  if (activeConversation.value) {
    return openConversation(activeConversation.value)
  }
  return loadConversations()
}

function resetLocalForIdentityChange() {
  listSeq += 1
  optionSeq += 1
  clearPoll()
  abortActive()
  resetInFlightState()
  forbidden.value = false
  forbiddenMessage.value = ''
  activeConversation.value = null
  turns.value = []
  conversations.value = []
  materials.value = []
  knowledgePoints.value = []
  selectedCitation.value = null
  pendingScope.value = { type: 'ALL_COURSE' }
  question.value = ''
  keyword.value = ''
  pageNo.value = 1
  total.value = 0
  listError.value = ''
  listLoading.value = false
  optionsLoading.value = false
  actionError.value = ''
  notice.value = ''
  optionsError.value = ''
  historyGuardId.value = ''
  createKeyState.value = null
  feedbackBusyTurnId.value = ''
  activeTab.value = defaultQaTab()
  pendingFollowUps.clear()
  syncConversationQuery(null)
}

watch(
  authIdentityKey,
  () => {
    lastPermissionsKey = permissionsKey.value
    resetLocalForIdentityChange()
    if (!courseId.value || !authStore.isAuthenticated) return
    void loadConversations()
    if (canAsk.value || canDiagnose.value) void loadOptions()
  },
  { flush: 'sync' },
)

watch(
  permissionsKey,
  (nextKey) => {
    if (nextKey === lastPermissionsKey) return
    const previousKey = lastPermissionsKey
    lastPermissionsKey = nextKey
    const next = new Set(nextKey.split(',').filter(Boolean))
    const lost = previousKey
      .split(',')
      .filter(Boolean)
      .some((item) => !next.has(item))
    if (!lost) return
    resetLocalForIdentityChange()
    if (!courseId.value || !authStore.isAuthenticated) return
    void loadConversations()
    if (canAsk.value || canDiagnose.value) void loadOptions()
  },
  { flush: 'sync' },
)

watch(
  courseId,
  () => {
    unmounted = false
    forbidden.value = false
    forbiddenMessage.value = ''
    activeConversation.value = null
    turns.value = []
    conversations.value = []
    materials.value = []
    knowledgePoints.value = []
    selectedCitation.value = null
    pendingScope.value = { type: 'ALL_COURSE' }
    question.value = ''
    keyword.value = ''
    pageNo.value = 1
    actionError.value = ''
    notice.value = ''
    optionsError.value = ''
    historyGuardId.value = ''
    createKeyState.value = null
    feedbackBusyTurnId.value = ''
    if (!canQuality.value && activeTab.value === 'quality') activeTab.value = 'chat'
    resetInFlightState()
    if (!courseId.value) return
    void loadConversations()
    if (canAsk.value || canDiagnose.value) void loadOptions()
    const restoreId = readRouteConversationId()
    if (restoreId) {
      void openConversation({ id: restoreId } as QaConversationSummary)
    } else {
      syncConversationQuery(null)
    }
  },
  { immediate: true },
)

watch(
  () => (route as { query?: Record<string, unknown> }).query?.conversationId,
  (next, previous) => {
    if (next === previous || !courseId.value) return
    const nextId = typeof next === 'string' ? next.trim() : ''
    if (!nextId) {
      if (activeConversation.value) startNewConversation()
      return
    }
    if (activeConversation.value?.id !== nextId) {
      void openConversation({ id: nextId } as QaConversationSummary)
    }
  },
)

async function handleFeedbackSubmit(turn: QaTurnVO, payload: QaFeedbackSubmitPayload) {
  if (!canFeedback.value || !activeConversation.value || !courseId.value) return
  if (feedbackBusyTurnId.value) return
  const targetCourse = courseId.value
  const targetConversation = activeConversation.value.id
  const authStamp = authIdentityKey.value
  const contextSeq = activeSeq
  const revision = turnRevision
  const opSeq = ++feedbackOpSeq
  const isCurrentConversation = () =>
    !unmounted &&
    authStamp === authIdentityKey.value &&
    courseId.value === targetCourse &&
    contextSeq === activeSeq &&
    activeConversation.value?.id === targetConversation
  feedbackBusyTurnId.value = turn.id
  actionError.value = ''
  notice.value = ''
  try {
    const saved = await submitQaFeedbackApi(targetCourse, targetConversation, turn.id, payload)
    if (!isCurrentConversation() || revision !== turnRevision) return
    const target = turns.value.find((item) => item.id === turn.id)
    if (!target || target.protectedContent) return
    turnRevision += 1
    turns.value = turns.value.map((item) =>
      item.id === turn.id && !item.protectedContent ? { ...item, feedback: saved } : item,
    )
    notice.value = '反馈已保存，感谢你的评价。'
  } catch (err) {
    if (!isCurrentConversation()) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    if (isApiError(err) && err.businessCode === 300501) {
      turnRevision += 1
      turns.value = turns.value.map((item) =>
        item.id === turn.id ? maskQaTurn(item, '该轮次当前不可评价或依据已受限，已重新校验') : item,
      )
      startRestrictionRevalidation()
      return
    }
    actionError.value = describeQaError(err, '提交反馈失败')
  } finally {
    if (
      authStamp === authIdentityKey.value &&
      opSeq === feedbackOpSeq &&
      feedbackBusyTurnId.value === turn.id
    ) {
      feedbackBusyTurnId.value = ''
    }
  }
}

async function handleFeedbackWithdraw(turn: QaTurnVO) {
  if (!canFeedback.value || !activeConversation.value || !courseId.value) return
  if (feedbackBusyTurnId.value) return
  const targetCourse = courseId.value
  const targetConversation = activeConversation.value.id
  const authStamp = authIdentityKey.value
  const contextSeq = activeSeq
  const revision = turnRevision
  const opSeq = ++feedbackOpSeq
  const isCurrentConversation = () =>
    !unmounted &&
    authStamp === authIdentityKey.value &&
    courseId.value === targetCourse &&
    contextSeq === activeSeq &&
    activeConversation.value?.id === targetConversation
  feedbackBusyTurnId.value = turn.id
  actionError.value = ''
  notice.value = ''
  try {
    await withdrawQaFeedbackApi(targetCourse, targetConversation, turn.id)
    if (!isCurrentConversation() || revision !== turnRevision) return
    turnRevision += 1
    turns.value = turns.value.map((item) =>
      item.id === turn.id ? { ...item, feedback: null } : item,
    )
    notice.value = '反馈已撤回。'
  } catch (err) {
    if (!isCurrentConversation()) return
    if (isApiError(err) && err.kind === 'forbidden') {
      handleForbidden(err.message)
      return
    }
    if (isApiError(err) && err.businessCode === 300501) {
      turnRevision += 1
      turns.value = turns.value.map((item) =>
        item.id === turn.id ? maskQaTurn(item, '该轮次当前不可评价或依据已受限，已重新校验') : item,
      )
      startRestrictionRevalidation()
      return
    }
    actionError.value = describeQaError(err, '撤回反馈失败')
  } finally {
    if (
      authStamp === authIdentityKey.value &&
      opSeq === feedbackOpSeq &&
      feedbackBusyTurnId.value === turn.id
    ) {
      feedbackBusyTurnId.value = ''
    }
  }
}

onBeforeUnmount(() => {
  unmounted = true
  clearPoll()
  abortActive()
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="course-qa-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div>
        <h1 class="flex items-center gap-2 text-xl font-semibold tracking-tight text-foreground">
          <MessageCircleQuestion class="size-5 text-primary" />
          <span>课程问答</span>
        </h1>
        <p class="mt-1 text-sm text-muted-foreground">
          基于当前课程资料授权检索与引用追溯；会话内固定提问范围，历史引用按当前权限实时展示。
        </p>
      </div>
      <div v-if="canQuality" class="flex items-center gap-2" data-testid="qa-view-tabs">
        <Button
          type="button"
          size="sm"
          :variant="activeTab === 'chat' ? 'default' : 'outline'"
          data-testid="qa-tab-chat"
          @click="activeTab = 'chat'"
        >
          问答对话
        </Button>
        <Button
          type="button"
          size="sm"
          :variant="activeTab === 'quality' ? 'default' : 'outline'"
          data-testid="qa-tab-quality"
          @click="activeTab = 'quality'"
        >
          质量汇总
        </Button>
      </div>
      <div class="flex flex-wrap gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          data-testid="qa-refresh-btn"
          @click="refreshActive"
        >
          <RefreshCw />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canAsk"
          type="button"
          size="sm"
          :disabled="submitting"
          data-testid="qa-new-btn"
          @click="startNewConversation"
        >
          <Plus />
          <span>新建会话</span>
        </Button>
      </div>
    </div>

    <Alert v-if="forbidden" variant="destructive" data-testid="qa-forbidden-alert">
      <ShieldAlert />
      <AlertTitle>无权访问课程问答（403）</AlertTitle>
      <AlertDescription
        >{{ forbiddenMessage }}；受限数据已清空，当前登录会话保持有效。</AlertDescription
      >
    </Alert>

    <template v-else>
      <Alert v-if="actionError" variant="destructive" data-testid="qa-action-error">
        <AlertCircle />
        <AlertTitle>操作失败</AlertTitle>
        <AlertDescription>{{ actionError }}</AlertDescription>
      </Alert>
      <Alert
        v-if="notice"
        class="border-emerald-500/40 bg-emerald-500/10 text-emerald-900 dark:text-emerald-200"
        data-testid="qa-notice"
      >
        <CheckCircle2 />
        <AlertTitle>提示</AlertTitle>
        <AlertDescription>{{ notice }}</AlertDescription>
      </Alert>

      <CourseQaQualityPanel
        v-if="activeTab === 'quality' && canQuality"
        :course-id="courseId"
        @forbidden="handleForbidden"
      />

      <div v-else class="grid gap-4" :class="{ 'lg:grid-cols-[280px_minmax(0,1fr)]': canList }">
        <aside
          v-if="canList"
          class="flex flex-col gap-3 rounded-xl border border-border bg-card p-3"
          data-testid="qa-history-panel"
        >
          <div class="flex items-center gap-2">
            <Input
              v-model="keyword"
              placeholder="搜索历史会话..."
              maxlength="100"
              class="h-8 text-xs"
              data-testid="qa-history-search"
              @keyup.enter="searchHistory"
            />
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-8"
              data-testid="qa-history-search-btn"
              @click="searchHistory"
            >
              <Search />
            </Button>
          </div>
          <p v-if="listError" class="text-xs text-destructive" data-testid="qa-history-error">
            {{ listError }}
            <button type="button" class="ml-1 underline" @click="loadConversations()">重试</button>
          </p>
          <p v-if="listLoading && conversations.length === 0" class="text-xs text-muted-foreground">
            正在加载历史会话…
          </p>
          <p
            v-else-if="conversations.length === 0 && !listError"
            class="text-xs text-muted-foreground"
            data-testid="qa-history-empty"
          >
            暂无历史会话
          </p>
          <ul v-else class="flex flex-col gap-1.5">
            <li
              v-for="item in conversations"
              :key="item.id"
              :data-testid="`qa-history-item-${item.id}`"
            >
              <div
                class="flex flex-col gap-1 rounded-lg border p-2.5"
                :class="
                  activeConversation?.id === item.id
                    ? 'border-primary bg-primary/5'
                    : 'border-border'
                "
              >
                <button
                  v-if="canQuery"
                  type="button"
                  class="text-left text-xs font-medium text-foreground"
                  data-testid="qa-history-open"
                  @click="openConversation(item)"
                >
                  {{ item.title }}
                </button>
                <span v-else class="text-left text-xs font-medium text-foreground">
                  {{ item.title }}
                </span>
                <div class="flex flex-wrap items-center gap-1 text-[10px] text-muted-foreground">
                  <Badge variant="outline" class="h-4 px-1 text-[10px]">{{
                    historyScopeLabel(item)
                  }}</Badge>
                  <span>{{ item.turnCount }} 轮</span>
                  <span v-if="item.lastTurnAt">{{ formatDateTime(item.lastTurnAt) }}</span>
                </div>
                <div class="flex flex-wrap gap-1.5">
                  <button
                    v-if="canUpdate"
                    type="button"
                    class="text-[11px] text-primary underline"
                    data-testid="qa-history-rename"
                    @click="renameConversation(item)"
                  >
                    重命名
                  </button>
                  <button
                    v-if="canDelete"
                    type="button"
                    class="text-[11px] text-destructive underline"
                    :data-testid="`qa-history-delete-${item.id}`"
                    @click="removeConversation(item)"
                  >
                    <Trash2 class="inline size-3" /> 删除
                  </button>
                </div>
              </div>
            </li>
          </ul>
          <div
            v-if="total > pageSize"
            class="flex items-center justify-between text-[11px] text-muted-foreground"
          >
            <button
              type="button"
              class="underline disabled:opacity-50"
              :disabled="pageNo <= 1"
              @click="prevHistoryPage"
            >
              上一页
            </button>
            <span>{{ pageNo }} / {{ totalPages }}</span>
            <button
              type="button"
              class="underline disabled:opacity-50"
              :disabled="pageNo >= totalPages"
              @click="nextHistoryPage"
            >
              下一页
            </button>
          </div>
        </aside>

        <main class="flex min-w-0 flex-col gap-4">
          <section
            class="flex flex-col gap-3 rounded-xl border border-border bg-card p-4"
            data-testid="qa-composer"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h2 class="text-sm font-semibold text-foreground">
                {{ activeConversation ? activeConversation.title : '新建课程问答会话' }}
              </h2>
              <Badge v-if="activeConversation" variant="outline" data-testid="qa-active-scope">
                {{ historyScopeLabel(activeConversation) }}
              </Badge>
            </div>

            <QaScopePicker
              v-if="!activeConversation && !historyGuardId"
              v-model="pendingScope"
              :materials="materialOptions"
              :knowledge-points="knowledgeOptions"
              :disabled="submitting || optionsLoading"
            />
            <p v-if="optionsError" class="text-xs text-destructive" data-testid="qa-options-error">
              {{ optionsError }}
              <button type="button" class="ml-1 underline" @click="loadOptions">重试</button>
            </p>
            <p v-else class="text-xs text-muted-foreground" data-testid="qa-scope-fixed-hint">
              当前会话的提问范围已固定；如需更换范围请新建会话。追问将复用会话前文并重新校验当前权限。
            </p>

            <label class="flex flex-col gap-1 text-xs text-muted-foreground">
              <span>问题（最多 2000 字）</span>
              <textarea
                v-model="question"
                rows="3"
                maxlength="2000"
                class="rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground"
                placeholder="输入你想问的课程问题..."
                data-testid="qa-question-input"
                @keydown.ctrl.enter.prevent="submitQuestion()"
              />
            </label>

            <div class="flex flex-wrap items-center gap-2">
              <Button
                type="button"
                size="sm"
                :disabled="!canSubmit"
                data-testid="qa-send-btn"
                @click="submitQuestion()"
              >
                <Loader2 v-if="submitting" class="size-3.5 animate-spin" />
                <span>{{
                  submitting ? '提交中…' : activeConversation ? '发送追问' : '开始提问'
                }}</span>
              </Button>
              <span
                v-if="activeTurn && activeTurn.id"
                class="text-xs text-muted-foreground"
                data-testid="qa-active-turn-hint"
              >
                当前轮次处理中…
              </span>
              <span
                v-if="!canAsk"
                class="text-xs text-muted-foreground"
                data-testid="qa-no-ask-permission"
              >
                当前账号没有提问权限（只读查看）
              </span>
            </div>
          </section>

          <Alert v-if="activeError" variant="destructive" data-testid="qa-active-error">
            <AlertCircle />
            <AlertTitle>加载会话失败</AlertTitle>
            <AlertDescription class="flex items-center justify-between gap-2">
              <span>{{ activeError }}</span>
              <Button
                type="button"
                variant="outline"
                size="sm"
                data-testid="qa-active-error-retry"
                @click="refreshActive"
                >重试</Button
              >
            </AlertDescription>
          </Alert>

          <div
            v-if="activeLoading && turns.length === 0"
            class="rounded-xl border border-border bg-card p-6 text-sm text-muted-foreground"
            data-testid="qa-turn-loading"
          >
            正在加载会话与历史轮次…
          </div>

          <div
            v-else-if="turns.length === 0"
            class="rounded-xl border border-dashed border-border p-8 text-center text-sm text-muted-foreground"
            data-testid="qa-turn-empty"
          >
            <template v-if="activeConversation">该会话暂无问答记录。</template>
            <template v-else>选择提问范围并输入问题，开始可追溯的课程问答。</template>
          </div>

          <div v-else class="flex flex-col gap-3" data-testid="qa-turn-list">
            <QaTurnCard
              v-for="(turn, index) in turns"
              :key="turn.id"
              :turn="turn"
              :can-retry="canAsk && index === turns.length - 1 && !isActiveQaTurn(turn)"
              :can-stop="canCancel"
              :can-copy="canQuery"
              :can-feedback="canFeedback"
              :feedback-busy="feedbackBusyTurnId === turn.id"
              :busy="busyTurnId === turn.id || submitting"
              @citation="selectCitation(turn, $event)"
              @copy="copyTurn(turn, $event)"
              @feedback-submit="handleFeedbackSubmit(turn, $event)"
              @feedback-withdraw="handleFeedbackWithdraw(turn)"
              @retry="retryLastTurn"
              @stop="stopTurn(turn)"
            />
          </div>

          <QaCitationDrawer
            v-if="selectedCitation"
            :open="Boolean(selectedCitation)"
            :course-id="courseId"
            :conversation-id="selectedCitation.turn.conversationId"
            :turn-id="selectedCitation.turn.id"
            :citation="selectedCitation.citation"
            :can-preview-material="canPreviewMaterial"
            @close="selectedCitation = null"
            @forbidden="handleForbidden"
            @restricted="handleCitationRestricted"
          />

          <QaRetrievalDiagnosticPanel
            v-if="canDiagnose"
            :course-id="courseId"
            :materials="materialOptions"
            :knowledge-points="knowledgeOptions"
            @forbidden="handleForbidden"
          />

          <p
            v-if="course?.status === 'ARCHIVED'"
            class="text-xs text-muted-foreground"
            data-testid="qa-archived-hint"
          >
            课程已归档：仍可进行只读复习问答与查看历史，不可修改课程教学内容。
          </p>
        </main>
      </div>
    </template>
  </div>
</template>

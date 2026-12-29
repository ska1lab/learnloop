<script setup lang="ts">
import type {
  MobileQaCitation,
  MobileQaFeedbackPayload,
  MobileQaScope,
  MobileQaScopeType,
  MobileQaTurn,
} from '@/api/qa'
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import QaCitationSheet from '@/components/QaCitationSheet.vue'
import QaTurnCard from '@/components/QaTurnCard.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'
import {
  buildMobileQaCopyText,
  describeMobileQaError,
  isActiveMobileQaTurn,
  mobileQaPollDelayMs,
  mobileQaScopeLabel,
  validateMobileQaQuestion,
  validateMobileQaScope,
} from '@/utils/qaFormat'
import {
  mobileQaAuthKey,
  mobileQaPermissionsKey,
  mobileQaPermissionsLost,
} from '@/utils/qaStorage'

definePage({
  style: {
    navigationBarTitleText: '课程问答',
  },
})

const qaStore = useMobileQaStore()
const authStore = useAuthStore()
const route = useRoute()
const router = useRouter()
const routePath = route.path

const canAsk = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:ask'))
const canCancel = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:cancel'))
const canQuery = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:query'))
const canFeedback = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:feedback'))
const canPreviewMaterial = computed(() =>
  (authStore.user?.permissions ?? []).includes('course:material:query'),
)
const authIdentityKey = computed(() =>
  mobileQaAuthKey(authStore.user, authStore.loginEpoch, Boolean(authStore.accessToken)),
)
const permissionsKey = computed(() => mobileQaPermissionsKey(authStore.user))

const courseId = ref('')
const conversationId = ref('')
const scope = ref<MobileQaScope>({ type: 'ALL_COURSE' })
const knowledgePointName = ref('')
const question = ref('')
const copyError = ref('')
const selectedCitation = ref<{ turn: MobileQaTurn, citation: MobileQaCitation } | null>(null)
const localActionError = ref('')
const historyLoaded = ref(false)
const historyFailed = ref(false)
const historyLoading = ref(false)

let pollTimer: ReturnType<typeof setTimeout> | null = null
let pollSeq = 0
let visible = false
let restoredScrollY = 0
let contextEpoch = 0
let refreshSeq = 0

const activeConversation = computed(() => {
  const current = qaStore.activeConversation
  if (
    !current
    || !current.id
    || !courseId.value
    || current.id !== conversationId.value
    || qaStore.courseId !== courseId.value
  ) {
    return null
  }
  return current
})
const turns = computed(() => {
  const currentCourse = courseId.value
  const currentConversation = conversationId.value
  if (!currentCourse || !currentConversation)
    return []
  if (qaStore.courseId !== currentCourse)
    return []
  const current = qaStore.activeConversation
  if (!current || current.id !== currentConversation)
    return []
  return qaStore.turns.filter(turn =>
    Boolean(turn.id)
    && turn.courseId === currentCourse
    && turn.conversationId === currentConversation,
  )
})
const lastTurn = computed(() => turns.value[turns.value.length - 1] ?? null)
const canSubmit = computed(() => {
  if (!canAsk.value || qaStore.submitting || qaStore.forbidden || !courseId.value)
    return false
  if (conversationId.value && (historyLoading.value || !historyLoaded.value || historyFailed.value))
    return false
  if (validateMobileQaQuestion(question.value))
    return false
  if (!conversationId.value && validateMobileQaScope(scope.value))
    return false
  return true
})
const displayScopeLabel = computed(() => {
  if (activeConversation.value) {
    return mobileQaScopeLabel(
      {
        type: activeConversation.value.scopeType,
        materialIds: activeConversation.value.materialIds,
        knowledgePointId: activeConversation.value.scopeKnowledgePointId ?? undefined,
      },
      knowledgePointName.value || undefined,
    )
  }
  return mobileQaScopeLabel(scope.value, knowledgePointName.value || undefined)
})
const activeTurn = computed(() => turns.value.find(turn => isActiveMobileQaTurn(turn)) ?? null)
const citationNeedsDismiss = computed(() => {
  const selected = selectedCitation.value
  if (!selected)
    return false
  const current = turns.value.find(turn => turn.id === selected.turn.id)
  if (!current || current.protectedContent)
    return true
  const citation = current.citations.find(item =>
    (selected.citation.id && item.id === selected.citation.id)
    || item.number === selected.citation.number,
  )
  return !citation || Boolean(citation.masked) || !citation.id
})

function readOption(value: unknown): string {
  if (typeof value !== 'string')
    return ''
  try {
    return decodeURIComponent(value).trim()
  }
  catch {
    return value.trim()
  }
}

function parseScope(options: Record<string, unknown>): MobileQaScope {
  const type = readOption(options.scopeType) as MobileQaScopeType
  if (type === 'MATERIALS') {
    const ids = readOption(options.materialIds).split(',').map(item => item.trim()).filter(Boolean)
    return { type: 'MATERIALS', materialIds: Array.from(new Set(ids)) }
  }
  if (type === 'KNOWLEDGE_POINT') {
    return { type: 'KNOWLEDGE_POINT', knowledgePointId: readOption(options.knowledgePointId) }
  }
  return { type: 'ALL_COURSE' }
}

function clearPoll() {
  if (pollTimer !== null) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  pollSeq += 1
}

function updateConversationQuery(nextConversationId: string) {
  conversationId.value = nextConversationId
  const nextQuery: Record<string, string | string[]> = {
    ...(route.query as Record<string, string | string[]>),
    courseId: courseId.value,
    conversationId: nextConversationId,
  }
  delete nextQuery.fresh
  delete nextQuery.materialName
  void router.replace({ path: routePath, query: nextQuery })
}

function schedulePoll(turn: MobileQaTurn, attempt = 0) {
  if (
    !visible
    || !canQuery.value
    || qaStore.restrictionRevalidating
    || turn.protectedContent
    || !isActiveMobileQaTurn(turn)
    || !courseId.value
    || !conversationId.value
  ) {
    return
  }
  clearPoll()
  const seq = pollSeq
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  const lifecycleCurrent = () =>
    visible
    && canQuery.value
    && context === contextEpoch
    && authStamp === authIdentityKey.value
    && courseId.value === targetCourse
    && conversationId.value === targetConversation
  pollTimer = setTimeout(async () => {
    pollTimer = null
    if (!lifecycleCurrent() || seq !== pollSeq)
      return
    const updated = await qaStore.refreshTurn(
      targetCourse,
      targetConversation,
      turn.id,
      () => lifecycleCurrent() && seq === pollSeq,
      lifecycleCurrent,
    )
    if (!lifecycleCurrent() || seq !== pollSeq)
      return
    if (qaStore.forbidden || updated?.protectedContent || qaStore.restrictionRevalidating) {
      clearPoll()
      return
    }
    if (updated && isActiveMobileQaTurn(updated)) {
      schedulePoll(updated, attempt + 1)
    }
    else if (!updated && qaStore.lastRefreshTransient && !qaStore.forbidden) {
      const current = qaStore.turns.find(item => item.id === turn.id)
      if (current && isActiveMobileQaTurn(current))
        schedulePoll(current, attempt + 1)
    }
  }, mobileQaPollDelayMs(attempt))
}

async function refresh() {
  const targetCourse = courseId.value
  if (!targetCourse)
    return
  if (qaStore.forbidden && qaStore.forbiddenCourseId !== targetCourse) {
    qaStore.clearForbidden()
  }
  const targetConversation = conversationId.value
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  const seq = ++refreshSeq
  const isCurrent = () =>
    visible
    && seq === refreshSeq
    && context === contextEpoch
    && authStamp === authIdentityKey.value
    && courseId.value === targetCourse
    && conversationId.value === targetConversation
  if (targetConversation) {
    if (!canQuery.value) {
      if (!isCurrent())
        return
      if (
        qaStore.courseId === targetCourse
        && qaStore.activeConversation?.id === targetConversation
        && historyLoaded.value
      ) {
        // 仅 ask 权限创建/追问的会话没有 query 权限恢复详情，但保留已返回的合法会话状态。
        historyLoading.value = false
        historyFailed.value = false
        return
      }
      historyLoaded.value = false
      historyFailed.value = true
      historyLoading.value = false
      qaStore.activeError = '当前账号没有查看会话详情的权限'
      return
    }
    clearPoll()
    historyLoading.value = true
    historyFailed.value = false
    const loaded = await qaStore.openConversation(
      targetCourse,
      targetConversation,
      isCurrent,
      (confirmedQuestion) => {
        if (question.value.trim() === confirmedQuestion)
          question.value = ''
      },
    )
    if (!isCurrent())
      return
    historyLoading.value = false
    historyLoaded.value = loaded
    if (!loaded) {
      historyFailed.value = true
      clearPoll()
      return
    }
    const running = qaStore.turns.find(turn => isActiveMobileQaTurn(turn))
    if (running)
      schedulePoll(running)
    return
  }
  if (!isCurrent())
    return
  historyLoaded.value = false
  historyFailed.value = false
  historyLoading.value = false
  if (qaStore.courseId !== targetCourse) {
    qaStore.setCourse(targetCourse)
    qaStore.startNewConversation(scope.value)
  }
  else if (!qaStore.activeConversation) {
    // 重新显示同一新建表单时保留未完成提交的幂等键，避免重复创建。
    qaStore.startNewConversation(scope.value, true)
  }
}

function applyQuery(options: Record<string, unknown>): boolean {
  const nextCourse = readOption(options.courseId)
  const nextConversation = readOption(options.conversationId)
  if (nextCourse === courseId.value && nextConversation === conversationId.value) {
    if (nextCourse) {
      scope.value = parseScope(options)
      knowledgePointName.value = readOption(options.knowledgePointName)
    }
    return false
  }
  contextEpoch += 1
  refreshSeq += 1
  clearPoll()
  conversationId.value = nextConversation
  courseId.value = nextCourse
  scope.value = parseScope(options)
  knowledgePointName.value = readOption(options.knowledgePointName)
  question.value = ''
  localActionError.value = ''
  copyError.value = ''
  selectedCitation.value = null
  historyLoaded.value = false
  historyFailed.value = false
  historyLoading.value = Boolean(nextConversation)
  if (!nextConversation) {
    const preserveExistingKeys = qaStore.courseId === nextCourse
    if (!preserveExistingKeys)
      qaStore.setCourse(nextCourse)
    qaStore.startNewConversation(scope.value, preserveExistingKeys)
  }
  return true
}

async function onRouteReady() {
  await refresh()
}

function isPageLifecycleCurrent(context: number, authStamp: string): boolean {
  return context === contextEpoch
    && authStamp === authIdentityKey.value
    && visible
}

function isActionCurrent(
  context: number,
  authStamp: string,
  targetCourse: string,
  targetConversation: string,
): boolean {
  return isPageLifecycleCurrent(context, authStamp)
    && courseId.value === targetCourse
    && conversationId.value === targetConversation
}

async function sendQuestion(retry = false) {
  if (!canSubmit.value)
    return
  localActionError.value = ''
  copyError.value = ''
  const validation = validateMobileQaQuestion(question.value)
  if (validation) {
    localActionError.value = validation
    return
  }
  if (!canAsk.value) {
    localActionError.value = '当前账号没有提问权限'
    return
  }
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const targetQuestion = question.value.trim()
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  let turn: MobileQaTurn | null = null
  if (targetConversation) {
    if (!historyLoaded.value || historyFailed.value || !activeConversation.value) {
      localActionError.value = '历史会话尚未加载成功，请重试后再提问'
      return
    }
    const lifecycleGuard = () => isPageLifecycleCurrent(context, authStamp)
    turn = await qaStore.submitFollowUp(targetCourse, targetQuestion, lifecycleGuard, retry)
    if (!turn)
      return
    if (!isActionCurrent(context, authStamp, targetCourse, targetConversation))
      return
  }
  else {
    const scopeError = validateMobileQaScope(scope.value)
    if (scopeError) {
      localActionError.value = scopeError
      return
    }
    const lifecycleGuard = () => isPageLifecycleCurrent(context, authStamp)
    turn = await qaStore.createConversation(targetCourse, targetQuestion, scope.value, lifecycleGuard)
    if (!turn)
      return
    const created = qaStore.activeConversation
    if (
      !isActionCurrent(context, authStamp, targetCourse, '')
      || qaStore.courseId !== targetCourse
      || !created?.id
      || !turn.id
      || created.id !== turn.conversationId
      || turn.courseId !== targetCourse
    ) {
      return
    }
    // 首问创建成功即视为当前会话已就绪，无需重新进入或刷新页面即可继续追问/重试。
    historyLoaded.value = true
    historyFailed.value = false
    historyLoading.value = false
    updateConversationQuery(created.id)
  }
  if (
    turn
    && context === contextEpoch
    && authStamp === authIdentityKey.value
    && visible
    && courseId.value === targetCourse
    && conversationId.value === (targetConversation || turn.conversationId || qaStore.activeConversation?.id)
  ) {
    question.value = ''
    schedulePoll(turn)
  }
}

function isCurrentTurn(turn: MobileQaTurn): boolean {
  return turns.value.some(item => item.id === turn.id)
}

async function handleFeedbackSubmit(turn: MobileQaTurn, payload: MobileQaFeedbackPayload) {
  if (!canFeedback.value || !courseId.value || !conversationId.value || !isCurrentTurn(turn))
    return
  const context = contextEpoch
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const isActive = () =>
    visible && context === contextEpoch && courseId.value === targetCourse && conversationId.value === targetConversation
  await qaStore.submitFeedback(targetCourse, targetConversation, turn.id, payload, isActive)
}

async function handleFeedbackWithdraw(turn: MobileQaTurn) {
  if (!canFeedback.value || !courseId.value || !conversationId.value || !isCurrentTurn(turn))
    return
  const context = contextEpoch
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const isActive = () =>
    visible && context === contextEpoch && courseId.value === targetCourse && conversationId.value === targetConversation
  await qaStore.withdrawFeedback(targetCourse, targetConversation, turn.id, isActive)
}

async function stopTurn(turn: MobileQaTurn) {
  if (!courseId.value || !canCancel.value || qaStore.busyTurnId || !isCurrentTurn(turn))
    return
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  clearPoll()
  const seq = refreshSeq
  const isCurrent = () =>
    seq === refreshSeq && isActionCurrent(context, authStamp, targetCourse, targetConversation)
  await qaStore.stopTurn(targetCourse, turn.id, isCurrent)
  if (!isCurrent())
    return
  const running = activeTurn.value
  if (running && !qaStore.forbidden)
    schedulePoll(running, 1)
}

async function retryLastTurn() {
  const target = lastTurn.value
  if (!target || qaStore.submitting || !canAsk.value)
    return
  if (conversationId.value && (!historyLoaded.value || historyFailed.value || !activeConversation.value))
    return
  question.value = target.question
  await nextTick()
  await sendQuestion(true)
}

async function copyTurn(turn: MobileQaTurn, withSources: boolean) {
  if (!canQuery.value || !isCurrentTurn(turn))
    return
  copyError.value = ''
  qaStore.notice = ''
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  if (!targetCourse || !targetConversation)
    return
  const latest = await qaStore.refreshTurn(
    targetCourse,
    targetConversation,
    turn.id,
    () => isActionCurrent(context, authStamp, targetCourse, targetConversation),
    () => isPageLifecycleCurrent(context, authStamp),
  )
  if (!isActionCurrent(context, authStamp, targetCourse, targetConversation))
    return
  if (!latest) {
    copyError.value = qaStore.activeError || '复核当前回答失败，请重试'
    return
  }
  if (latest.protectedContent || !latest.answerText) {
    if (latest.protectedContent)
      dismissCitationForProtection()
    copyError.value = latest.protectedContent ? '当前回答受保护，无法复制' : '当前回答没有可复制的内容'
    return
  }
  const text = buildMobileQaCopyText(latest, withSources)
  if (!text) {
    copyError.value = '当前回答没有可复制的内容'
    return
  }
  const hasUniClipboard = typeof uni.setClipboardData === 'function'
  const hasNavigatorClipboard = typeof navigator !== 'undefined' && Boolean(navigator.clipboard?.writeText)
  if (!hasUniClipboard && !hasNavigatorClipboard) {
    copyError.value = '当前环境不支持剪贴板，请手动复制'
    return
  }
  try {
    if (hasUniClipboard) {
      await new Promise<void>((resolve, reject) => {
        uni.setClipboardData({
          data: text,
          success: () => resolve(),
          fail: err => reject(err),
        })
      })
    }
    else {
      await navigator.clipboard.writeText(text)
    }
    if (!isActionCurrent(context, authStamp, targetCourse, targetConversation))
      return
    qaStore.notice = '已复制到剪贴板'
  }
  catch (err) {
    if (!isActionCurrent(context, authStamp, targetCourse, targetConversation))
      return
    copyError.value = describeMobileQaError(err, '复制失败，请重试')
  }
}

function handleCitationForbidden(message?: string) {
  selectedCitation.value = null
  clearPoll()
  qaStore.handleForbidden(message, courseId.value)
}

function handleCitationRestricted() {
  const targetCourse = courseId.value
  const targetConversation = conversationId.value
  const context = contextEpoch
  const authStamp = authIdentityKey.value
  dismissCitationForProtection()
  clearPoll()
  // revalidateAfterRestriction 在第一个 await 前同步遮罩当前正文/引用/复制入口。
  return qaStore.revalidateAfterRestriction(
    targetCourse,
    targetConversation,
    () => isActionCurrent(context, authStamp, targetCourse, targetConversation),
  )
}

watch(() => qaStore.restrictionRevalidating, (revalidating) => {
  if (revalidating) {
    clearPoll()
    return
  }
  const running = activeTurn.value
  if (running && !qaStore.busyTurnId && !qaStore.forbidden && !qaStore.activeError)
    schedulePoll(running)
})

function openCitation(turn: MobileQaTurn, citation: MobileQaCitation) {
  if (!canQuery.value || turn.protectedContent || citation.masked || !citation.id || !isCurrentTurn(turn))
    return
  restoredScrollY = typeof window !== 'undefined' && typeof window.scrollY === 'number' ? window.scrollY : 0
  selectedCitation.value = { turn, citation }
}

function restoreScrollAfterCitation() {
  const context = contextEpoch
  void nextTick(() => {
    if (!visible || context !== contextEpoch)
      return
    if (typeof window !== 'undefined' && typeof window.scrollTo === 'function') {
      window.scrollTo(0, restoredScrollY)
    }
    else if (typeof uni.pageScrollTo === 'function') {
      uni.pageScrollTo({ scrollTop: restoredScrollY, duration: 0 })
    }
  })
}

function closeCitation() {
  selectedCitation.value = null
  restoreScrollAfterCitation()
}

function dismissCitationForProtection() {
  if (!selectedCitation.value)
    return
  selectedCitation.value = null
  restoreScrollAfterCitation()
}

watch(citationNeedsDismiss, (invalid) => {
  if (invalid)
    dismissCitationForProtection()
})

function invalidatePageContext() {
  visible = false
  contextEpoch += 1
  refreshSeq += 1
  clearPoll()
  selectedCitation.value = null
  copyError.value = ''
  localActionError.value = ''
}

function goHub() {
  invalidatePageContext()
  uni.switchTab({ url: '/pages/qa/index' })
}

function goBack() {
  invalidatePageContext()
  uni.navigateBack({
    fail() {
      goHub()
    },
  })
}

function resetForIdentityChange() {
  contextEpoch += 1
  refreshSeq += 1
  clearPoll()
  selectedCitation.value = null
  question.value = ''
  copyError.value = ''
  localActionError.value = ''
  historyLoaded.value = false
  historyFailed.value = false
  historyLoading.value = false
  scope.value = { type: 'ALL_COURSE' }
  knowledgePointName.value = ''
  courseId.value = ''
  conversationId.value = ''
  qaStore.reset()
}

watch(authIdentityKey, (nextKey, previousKey) => {
  if (nextKey === previousKey)
    return
  resetForIdentityChange()
}, { flush: 'sync' })

watch(permissionsKey, (nextKey, previousKey) => {
  if (mobileQaPermissionsLost(previousKey, nextKey))
    resetForIdentityChange()
}, { flush: 'sync' })

// #ifdef H5
function removeLegacyMaterialName() {
  if (!('materialName' in route.query))
    return
  const query = { ...route.query }
  delete query.materialName
  void router.replace({ path: routePath, query })
}

watch(() => route.query, async (query) => {
  if (!visible || route.path !== routePath)
    return
  removeLegacyMaterialName()
  if (applyQuery(query as Record<string, unknown>)) {
    await onRouteReady()
  }
}, { flush: 'post' })
// #endif

onLoad((options) => {
  applyQuery((options ?? {}) as Record<string, unknown>)
})

onShow(() => {
  visible = true
  // #ifdef H5
  if (route.path === routePath) {
    removeLegacyMaterialName()
    applyQuery(route.query as Record<string, unknown>)
  }
  // #endif
  void onRouteReady()
})

onHide(() => {
  invalidatePageContext()
})

onUnload(() => {
  invalidatePageContext()
})

defineExpose({
  sendQuestion,
  stopTurn,
  retryLastTurn,
  copyTurn,
  openCitation,
  closeCitation,
  handleCitationForbidden,
  handleCitationRestricted,
  refresh,
  qaStore,
  courseId,
  conversationId,
  scope,
  question,
  turns,
  activeConversation,
  displayScopeLabel,
  canSubmit,
  activeTurn,
  selectedCitation,
  localActionError,
  copyError,
  historyLoaded,
  historyFailed,
  historyLoading,
  canPreviewMaterial,
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-4" data-testid="qa-chat-page">
    <view class="mb-3 flex items-center justify-between gap-2">
      <button class="m-0 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" data-testid="qa-chat-back-btn" @click="goBack">
        返回
      </button>
      <view class="min-w-0 flex-1 text-center text-15px text-[#17211f] font-600">
        课程问答
      </view>
      <button class="m-0 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" data-testid="qa-chat-hub-btn" @click="goHub">
        历史
      </button>
    </view>

    <view v-if="qaStore.forbidden" class="ll-card p-5" data-testid="qa-chat-forbidden">
      <view class="text-16px text-[#b43e32] font-600">
        无法访问该课程问答（403）
      </view>
      <view class="mt-2 text-13px text-[#5a6663] leading-relaxed">
        {{ qaStore.forbiddenMessage }}；本课程问答缓存已清空，登录会话保持有效，其他课程不受影响。
      </view>
      <button class="m-0 mt-4 h-40px w-full rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500" @click="goHub">
        返回答疑首页
      </button>
    </view>

    <template v-else>
      <view class="ll-card mb-3 p-4" data-testid="qa-chat-scope">
        <view class="text-11px text-[#5a6663]">
          当前提问范围（会话内固定）
        </view>
        <view class="mt-1 text-13px text-[#17211f] font-600">
          {{ displayScopeLabel }}
        </view>
        <view v-if="activeConversation" class="mt-1 text-11px text-[#5a6663]">
          {{ activeConversation.title }} · 共 {{ activeConversation.turnCount }} 轮
        </view>
        <view v-else class="mt-1 text-11px text-[#5a6663]">
          首次提问后将创建会话；后续追问沿用当前范围并重新校验权限。
        </view>
      </view>

      <view v-if="conversationId && historyLoading" class="ll-card mb-3 p-5 text-center text-12px text-[#5a6663]" data-testid="qa-chat-loading">
        正在加载会话与历史轮次…
      </view>

      <view v-else-if="conversationId && historyFailed" class="mb-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-chat-history-failed">
        <view>{{ qaStore.activeError || '历史会话加载失败，未创建新会话' }}</view>
        <button class="m-0 mt-2 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" @click="refresh">
          重试
        </button>
      </view>

      <view v-else-if="qaStore.activeError" class="mb-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-chat-error">
        <view>{{ qaStore.activeError }}</view>
        <button class="m-0 mt-2 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" @click="refresh">
          重试
        </button>
      </view>

      <view v-if="qaStore.actionError || localActionError || copyError" class="mb-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-chat-action-error">
        {{ localActionError || copyError || qaStore.actionError }}
      </view>
      <view v-if="qaStore.notice" class="mb-3 rounded-10px bg-[#e4eeeb] px-3 py-2.5 text-12px text-[#1f5e5b]" data-testid="qa-chat-notice">
        {{ qaStore.notice }}
      </view>

      <view v-if="turns.length === 0" class="ll-card mb-3 px-4 py-8 text-center text-12px text-[#5a6663]" data-testid="qa-chat-empty">
        输入问题开始可追溯的课程问答；无足够资料依据时会明确拒答。
      </view>
      <view v-else data-testid="qa-chat-turn-list">
        <QaTurnCard
          v-for="(turn, index) in turns"
          :key="turn.id"
          :turn="turn"
          :can-retry="canAsk && index === turns.length - 1 && !isActiveMobileQaTurn(turn)"
          :can-stop="canCancel && Boolean(activeTurn && activeTurn.id === turn.id)"
          :can-copy="canQuery"
          :can-feedback="canFeedback"
          :busy="qaStore.busyTurnId === turn.id || qaStore.submitting"
          @citation="openCitation(turn, $event)"
          @copy="copyTurn(turn, $event)"
          @feedback-submit="handleFeedbackSubmit(turn, $event)"
          @feedback-withdraw="handleFeedbackWithdraw(turn)"
          @retry="retryLastTurn"
          @stop="stopTurn(turn)"
        />
      </view>

      <view class="ll-card p-3">
        <textarea
          v-model="question"
          class="h-76px w-full rounded-10px bg-[#f7f8f6] p-3 text-13px text-[#17211f]"
          :maxlength="2000"
          placeholder="输入你的课程问题（最多 2000 字）..."
          data-testid="qa-chat-question-input"
        />
        <view class="mt-2 flex items-center gap-2">
          <button
            class="m-0 h-40px flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
            :disabled="!canSubmit"
            data-testid="qa-chat-send-btn"
            @click="sendQuestion()"
          >
            {{ qaStore.submitting ? '提交中…' : activeConversation ? '发送追问' : '开始提问' }}
          </button>
          <button
            v-if="activeTurn && canCancel"
            class="m-0 h-40px border border-[#cfd8d4] rounded-10px bg-white px-3 text-13px text-[#17211f]"
            :disabled="qaStore.busyTurnId === activeTurn.id"
            data-testid="qa-chat-stop-btn-bottom"
            @click="stopTurn(activeTurn)"
          >
            停止
          </button>
        </view>
      </view>

      <QaCitationSheet
        :open="Boolean(selectedCitation)"
        :course-id="courseId"
        :conversation-id="conversationId"
        :turn-id="selectedCitation?.turn.id ?? ''"
        :citation="selectedCitation?.citation ?? null"
        :can-preview-material="canPreviewMaterial"
        @close="closeCitation"
        @forbidden="handleCitationForbidden"
        @restricted="handleCitationRestricted"
      />
    </template>
  </view>
</template>

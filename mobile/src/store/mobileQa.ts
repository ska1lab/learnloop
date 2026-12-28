import type { MobileQaConversationSummary, MobileQaScope, MobileQaTurn } from '@/api/qa'
import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import {
  cancelMobileQaTurnApi,
  createMobileQaConversationApi,
  deleteMobileQaConversationApi,
  fetchMobileQaConversationApi,
  fetchMobileQaTurnApi,
  listMobileQaConversationsApi,
  renameMobileQaConversationApi,
  submitMobileQaTurnApi,
} from '@/api/qa'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import {
  createMobileQaIdempotencyKey,
  describeMobileQaError,
  isActiveMobileQaTurn,
  normalizeMobileQaScope,
  validateMobileQaQuestion,
  validateMobileQaScope,
} from '@/utils/qaFormat'

function isForbiddenError(error: unknown): boolean {
  return isMobileApiError(error) && (error.statusCode === 403 || error.code === 403)
}

export const useMobileQaStore = defineStore('mobileQa', () => {
  const courseId = ref('')
  const conversations = ref<MobileQaConversationSummary[]>([])
  const keyword = ref('')
  const pageNo = ref(1)
  const pageSize = ref(20)
  const total = ref(0)
  const listLoading = ref(false)
  const listError = ref('')

  const activeConversation = ref<MobileQaConversationSummary | null>(null)
  const turns = ref<MobileQaTurn[]>([])
  const activeLoading = ref(false)
  const activeError = ref('')
  const lastRefreshTransient = ref(false)
  const submitting = ref(false)
  const busyTurnId = ref('')
  const actionError = ref('')
  const notice = ref('')

  const forbidden = ref(false)
  const forbiddenMessage = ref('')
  const forbiddenCourseId = ref('')
  const pendingScope = ref<MobileQaScope>({ type: 'ALL_COURSE' })

  let listSeq = 0
  let activeSeq = 0
  let submitSeq = 0
  let turnEpoch = 0
  let createKeyState: { fingerprint: string, key: string } | null = null
  let turnKeyState: { fingerprint: string, key: string } | null = null

  const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
  const activeTurn = computed(() => turns.value.find(turn => isActiveMobileQaTurn(turn)) ?? null)
  const lastTurn = computed(() => turns.value[turns.value.length - 1] ?? null)

  function clearKeys() {
    createKeyState = null
    turnKeyState = null
  }

  function clearActive() {
    activeSeq += 1
    submitSeq += 1
    turnEpoch += 1
    activeConversation.value = null
    turns.value = []
    activeError.value = ''
    activeLoading.value = false
    busyTurnId.value = ''
    submitting.value = false
    clearKeys()
  }

  function clearForbidden() {
    forbidden.value = false
    forbiddenMessage.value = ''
    forbiddenCourseId.value = ''
  }

  function clearCourseCache(targetCourseId?: string) {
    const target = targetCourseId?.trim()
    if (target && courseId.value && courseId.value !== target)
      return
    listSeq += 1
    conversations.value = []
    total.value = 0
    pageNo.value = 1
    listError.value = ''
    listLoading.value = false
    actionError.value = ''
    notice.value = ''
    clearActive()
  }

  function handleForbidden(message?: string, targetCourseId?: string) {
    forbidden.value = true
    forbiddenMessage.value = message || '无权访问该课程问答，或已不再是该课程成员（403）'
    forbiddenCourseId.value = targetCourseId || courseId.value
    clearCourseCache(targetCourseId || courseId.value)
  }

  function setCourse(nextCourseId: string) {
    const cid = nextCourseId.trim()
    if (courseId.value === cid && forbiddenCourseId.value !== cid) {
      forbidden.value = false
      forbiddenMessage.value = ''
      return
    }
    listSeq += 1
    clearActive()
    courseId.value = cid
    conversations.value = []
    keyword.value = ''
    pageNo.value = 1
    total.value = 0
    listError.value = ''
    listLoading.value = false
    activeError.value = ''
    actionError.value = ''
    notice.value = ''
    pendingScope.value = { type: 'ALL_COURSE' }
    clearForbidden()
  }

  function startNewConversation(scope: MobileQaScope = { type: 'ALL_COURSE' }) {
    clearActive()
    pendingScope.value = normalizeMobileQaScope(scope)
    actionError.value = ''
    notice.value = ''
  }

  function replaceTurn(updated: MobileQaTurn) {
    const index = turns.value.findIndex(item => item.id === updated.id)
    if (index >= 0) {
      turns.value.splice(index, 1, updated)
    }
    else {
      turns.value.push(updated)
    }
  }

  async function loadConversations(cid = courseId.value): Promise<MobileQaConversationSummary[] | null> {
    const targetCourse = cid.trim()
    if (!targetCourse)
      return null
    if (forbidden.value && forbiddenCourseId.value === targetCourse)
      return null
    if (courseId.value !== targetCourse)
      setCourse(targetCourse)
    const seq = ++listSeq
    listLoading.value = true
    listError.value = ''
    try {
      const res = await listMobileQaConversationsApi(targetCourse, {
        keyword: keyword.value.trim() || undefined,
        pageNo: pageNo.value,
        pageSize: pageSize.value,
      })
      if (seq !== listSeq || courseId.value !== targetCourse)
        return null
      conversations.value = pageNo.value > 1
        ? [...conversations.value, ...res.list.filter(item => !conversations.value.some(existing => existing.id === item.id))]
        : res.list
      total.value = res.total
      return res.list
    }
    catch (err) {
      if (seq !== listSeq || courseId.value !== targetCourse)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      if (isMobileApiError(err) && err.type === 'canceled')
        return null
      if (pageNo.value > 1) {
        pageNo.value -= 1
      }
      else {
        conversations.value = []
        total.value = 0
      }
      listError.value = describeMobileQaError(err, '加载问答历史失败')
      return null
    }
    finally {
      if (seq === listSeq)
        listLoading.value = false
    }
  }

  async function openConversation(cid: string, conversationId: string): Promise<boolean> {
    const targetCourse = cid.trim()
    if (!targetCourse || !conversationId)
      return false
    if (courseId.value !== targetCourse)
      setCourse(targetCourse)
    const seq = ++activeSeq
    submitSeq += 1
    turnEpoch += 1
    submitting.value = false
    busyTurnId.value = ''
    clearKeys()
    activeConversation.value = { id: conversationId } as MobileQaConversationSummary
    turns.value = []
    activeError.value = ''
    actionError.value = ''
    notice.value = ''
    activeLoading.value = true
    try {
      const detail = await fetchMobileQaConversationApi(targetCourse, conversationId)
      if (seq !== activeSeq || courseId.value !== targetCourse)
        return false
      activeConversation.value = detail.conversation
      turns.value = detail.turns
      pendingScope.value
        = detail.conversation.scopeType === 'MATERIALS'
          ? { type: 'MATERIALS', materialIds: detail.conversation.materialIds ?? [] }
          : detail.conversation.scopeType === 'KNOWLEDGE_POINT'
            ? { type: 'KNOWLEDGE_POINT', knowledgePointId: detail.conversation.scopeKnowledgePointId ?? '' }
            : { type: 'ALL_COURSE' }
      return true
    }
    catch (err) {
      if (seq !== activeSeq || courseId.value !== targetCourse)
        return false
      if (isMobileApiError(err) && err.type === 'canceled')
        return false
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      activeConversation.value = null
      activeError.value = describeMobileQaError(err, '加载会话内容失败')
      return false
    }
    finally {
      if (seq === activeSeq)
        activeLoading.value = false
    }
  }

  async function createConversation(
    cid: string,
    question: string,
    scope: MobileQaScope,
  ): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const validation = validateMobileQaQuestion(question) || validateMobileQaScope(scope)
    if (!targetCourse || validation) {
      actionError.value = validation || '无效的课程标识'
      return null
    }
    if (submitting.value)
      return null
    const trimmed = question.trim()
    const normalized = normalizeMobileQaScope(scope)
    const seq = ++submitSeq
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const fingerprint = JSON.stringify({ targetCourse, scope: normalized, question: trimmed })
      const key = createKeyState?.fingerprint === fingerprint ? createKeyState.key : createMobileQaIdempotencyKey('qa-create')
      createKeyState = { fingerprint, key }
      const started = await createMobileQaConversationApi(targetCourse, { question: trimmed, scope: normalized }, key)
      if (courseId.value !== targetCourse || seq !== submitSeq)
        return null
      createKeyState = null
      turnKeyState = null
      activeConversation.value = started.conversation
      pendingScope.value = normalized
      turns.value = [started.turn]
      notice.value = '已创建会话并提交问题'
      return started.turn
    }
    catch (err) {
      if (courseId.value !== targetCourse || seq !== submitSeq)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '提交问题失败')
      return null
    }
    finally {
      if (seq === submitSeq)
        submitting.value = false
    }
  }

  async function submitFollowUp(cid: string, question: string): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const conversation = activeConversation.value
    if (!targetCourse || !conversation?.id)
      return null
    const validation = validateMobileQaQuestion(question)
    if (validation) {
      actionError.value = validation
      return null
    }
    if (submitting.value)
      return null
    const trimmed = question.trim()
    const seq = ++submitSeq
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const fingerprint = `${targetCourse}:${conversation.id}:${trimmed}`
      const key = turnKeyState?.fingerprint === fingerprint ? turnKeyState.key : createMobileQaIdempotencyKey('qa-turn')
      turnKeyState = { fingerprint, key }
      const created = await submitMobileQaTurnApi(targetCourse, conversation.id, trimmed, key)
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversation.id || seq !== submitSeq)
        return null
      turnKeyState = null
      replaceTurn(created)
      notice.value = '已提交追问'
      return created
    }
    catch (err) {
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversation.id || seq !== submitSeq)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '提交追问失败')
      return null
    }
    finally {
      if (seq === submitSeq)
        submitting.value = false
    }
  }

  async function refreshTurn(cid: string, conversationId: string, turnId: string): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const epoch = turnEpoch
    lastRefreshTransient.value = false
    try {
      const updated = await fetchMobileQaTurnApi(targetCourse, conversationId, turnId)
      if (
        epoch !== turnEpoch
        || courseId.value !== targetCourse
        || activeConversation.value?.id !== conversationId
        || !turns.value.some(item => item.id === turnId)
      ) {
        return null
      }
      activeError.value = ''
      replaceTurn(updated)
      return updated
    }
    catch (err) {
      if (
        epoch !== turnEpoch
        || courseId.value !== targetCourse
        || activeConversation.value?.id !== conversationId
      ) {
        return null
      }
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      if (!(isMobileApiError(err) && err.type === 'canceled')) {
        activeError.value = describeMobileQaError(err, '刷新问答状态失败')
        lastRefreshTransient.value = isMobileApiError(err)
          && ['network', 'timeout', 'service_unavailable', 'http', 'invalid_response'].includes(err.type)
      }
      return null
    }
  }

  async function stopTurn(cid: string, turnId: string): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const conversation = activeConversation.value
    if (!targetCourse || !conversation?.id || busyTurnId.value)
      return null
    busyTurnId.value = turnId
    actionError.value = ''
    try {
      const updated = await cancelMobileQaTurnApi(targetCourse, conversation.id, turnId)
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversation.id)
        return null
      turnEpoch += 1
      replaceTurn(updated)
      notice.value = '已请求停止当前问答'
      return updated
    }
    catch (err) {
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversation.id)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '停止问答失败')
      return null
    }
    finally {
      if (courseId.value === targetCourse && activeConversation.value?.id === conversation.id)
        busyTurnId.value = ''
    }
  }

  async function deleteConversation(cid: string, conversationId: string): Promise<boolean> {
    const targetCourse = cid.trim()
    if (!targetCourse || !conversationId)
      return false
    actionError.value = ''
    try {
      await deleteMobileQaConversationApi(targetCourse, conversationId)
      if (courseId.value !== targetCourse)
        return true
      if (activeConversation.value?.id === conversationId)
        clearActive()
      conversations.value = conversations.value.filter(item => item.id !== conversationId)
      total.value = Math.max(0, total.value - 1)
      notice.value = '会话已删除'
      return true
    }
    catch (err) {
      if (courseId.value !== targetCourse)
        return false
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      actionError.value = describeMobileQaError(err, '删除会话失败')
      return false
    }
  }

  function failClosedTurns(message = '部分依据当前不可访问，已隐藏回答内容') {
    turns.value = turns.value.map(turn => ({
      ...turn,
      protectedContent: true,
      protectionReason: turn.protectionReason ?? 'RESTRICTED',
      protectionMessage: turn.protectionMessage || message,
      answerText: null,
      citations: turn.citations.map(citation => ({
        number: citation.number,
        versionNo: citation.versionNo,
        masked: true,
      })),
    }))
    activeError.value = '依据权限已变化，受限内容已隐藏，请稍后重试刷新'
  }

  async function revalidateAfterRestriction(cid: string, conversationId: string): Promise<boolean> {
    const targetCourse = cid.trim()
    if (!targetCourse || !conversationId)
      return false
    const contextSeq = activeSeq
    const epoch = ++turnEpoch
    try {
      const detail = await fetchMobileQaConversationApi(targetCourse, conversationId)
      if (
        epoch !== turnEpoch
        || contextSeq !== activeSeq
        || courseId.value !== targetCourse
        || activeConversation.value?.id !== conversationId
      ) {
        return false
      }
      activeConversation.value = detail.conversation
      turns.value = detail.turns
      activeError.value = ''
      pendingScope.value
        = detail.conversation.scopeType === 'MATERIALS'
          ? { type: 'MATERIALS', materialIds: detail.conversation.materialIds ?? [] }
          : detail.conversation.scopeType === 'KNOWLEDGE_POINT'
            ? { type: 'KNOWLEDGE_POINT', knowledgePointId: detail.conversation.scopeKnowledgePointId ?? '' }
            : { type: 'ALL_COURSE' }
      return true
    }
    catch (err) {
      if (
        epoch !== turnEpoch
        || contextSeq !== activeSeq
        || courseId.value !== targetCourse
        || activeConversation.value?.id !== conversationId
      ) {
        return false
      }
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      failClosedTurns()
      return false
    }
  }

  async function renameConversation(
    cid: string,
    conversationId: string,
    title: string,
  ): Promise<boolean> {
    const targetCourse = cid.trim()
    const trimmed = title.trim()
    if (!targetCourse || !conversationId || trimmed.length < 1 || trimmed.length > 50) {
      actionError.value = '会话标题需为 1–50 个字符'
      return false
    }
    if (courseId.value !== targetCourse && courseId.value)
      return false
    actionError.value = ''
    try {
      const updated = await renameMobileQaConversationApi(targetCourse, conversationId, trimmed)
      if (courseId.value !== targetCourse)
        return false
      conversations.value = conversations.value.map(item =>
        item.id === conversationId ? updated : item,
      )
      if (activeConversation.value?.id === conversationId)
        activeConversation.value = updated
      notice.value = '会话已重命名'
      return true
    }
    catch (err) {
      if (courseId.value !== targetCourse)
        return false
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      actionError.value = describeMobileQaError(err, '重命名会话失败')
      return false
    }
  }

  function reset() {
    try {
      uni.removeStorageSync('learnloop-mobile-qa-course')
    }
    catch {
      // 忽略本地清理失败
    }
    listSeq += 1
    clearActive()
    courseId.value = ''
    conversations.value = []
    keyword.value = ''
    pageNo.value = 1
    total.value = 0
    listLoading.value = false
    listError.value = ''
    actionError.value = ''
    notice.value = ''
    pendingScope.value = { type: 'ALL_COURSE' }
    clearForbidden()
  }

  const authStore = useAuthStore()
  watch(
    () => authStore.loginEpoch,
    () => {
      reset()
    },
  )
  watch(
    () => authStore.accessToken,
    (nextToken, previousToken) => {
      if (!nextToken || (previousToken && !nextToken))
        reset()
    },
  )
  watch(
    () => authStore.user?.id ?? authStore.user?.username ?? '',
    () => {
      reset()
    },
  )

  return {
    courseId,
    conversations,
    keyword,
    pageNo,
    pageSize,
    total,
    totalPages,
    listLoading,
    listError,
    activeConversation,
    turns,
    activeLoading,
    activeError,
    lastRefreshTransient,
    activeTurn,
    lastTurn,
    submitting,
    busyTurnId,
    actionError,
    notice,
    forbidden,
    forbiddenMessage,
    forbiddenCourseId,
    pendingScope,
    setCourse,
    startNewConversation,
    loadConversations,
    openConversation,
    createConversation,
    submitFollowUp,
    refreshTurn,
    stopTurn,
    deleteConversation,
    renameConversation,
    revalidateAfterRestriction,
    clearCourseCache,
    clearForbidden,
    handleForbidden,
    reset,
  }
})

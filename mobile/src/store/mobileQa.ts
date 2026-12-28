import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  cancelMobileQaTurnApi,
  createMobileQaConversationApi,
  deleteMobileQaConversationApi,
  fetchMobileQaConversationApi,
  fetchMobileQaTurnApi,
  listMobileQaConversationsApi,

  submitMobileQaTurnApi,
} from '@/api/qa'
import type { MobileQaConversationSummary, MobileQaScope, MobileQaTurn } from '@/api/qa'
import { isMobileApiError } from '@/http/tools/enum'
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
    activeConversation.value = null
    turns.value = []
    activeError.value = ''
    activeLoading.value = false
    busyTurnId.value = ''
    clearKeys()
  }

  function clearForbidden() {
    forbidden.value = false
    forbiddenMessage.value = ''
    forbiddenCourseId.value = ''
  }

  function clearCourseCache(targetCourseId?: string) {
    if (targetCourseId && forbiddenCourseId.value && forbiddenCourseId.value !== targetCourseId) {
      // 仅清理目标课程缓存，其他课程不受影响
      if (courseId.value === targetCourseId) {
        conversations.value = []
        total.value = 0
        listError.value = ''
        clearActive()
      }
      return
    }
    if (targetCourseId && courseId.value && courseId.value !== targetCourseId)
      return
    listSeq += 1
    conversations.value = []
    total.value = 0
    pageNo.value = 1
    listError.value = ''
    listLoading.value = false
    actionError.value = ''
    notice.value = ''
    submissionErrorReset()
    clearActive()
    if (targetCourseId) {
      forbiddenCourseId.value = targetCourseId
    }
  }

  function submissionErrorReset() {
    actionError.value = ''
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
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const fingerprint = JSON.stringify({ targetCourse, scope: normalized, question: trimmed })
      const key = createKeyState?.fingerprint === fingerprint ? createKeyState.key : createMobileQaIdempotencyKey('qa-create')
      createKeyState = { fingerprint, key }
      const started = await createMobileQaConversationApi(targetCourse, { question: trimmed, scope: normalized }, key)
      if (courseId.value !== targetCourse)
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
      if (courseId.value !== targetCourse)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '提交问题失败')
      return null
    }
    finally {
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
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const fingerprint = `${targetCourse}:${conversation.id}:${trimmed}`
      const key = turnKeyState?.fingerprint === fingerprint ? turnKeyState.key : createMobileQaIdempotencyKey('qa-turn')
      turnKeyState = { fingerprint, key }
      const created = await submitMobileQaTurnApi(targetCourse, conversation.id, trimmed, key)
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversation.id)
        return null
      turnKeyState = null
      replaceTurn(created)
      notice.value = '已提交追问'
      return created
    }
    catch (err) {
      if (courseId.value !== targetCourse)
        return null
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '提交追问失败')
      return null
    }
    finally {
      submitting.value = false
    }
  }

  async function refreshTurn(cid: string, conversationId: string, turnId: string): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    try {
      const updated = await fetchMobileQaTurnApi(targetCourse, conversationId, turnId)
      if (courseId.value !== targetCourse || activeConversation.value?.id !== conversationId)
        return null
      replaceTurn(updated)
      return updated
    }
    catch (err) {
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      if (!(isMobileApiError(err) && err.type === 'canceled')) {
        activeError.value = describeMobileQaError(err, '刷新问答状态失败')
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
      replaceTurn(updated)
      notice.value = '已请求停止当前问答'
      return updated
    }
    catch (err) {
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '停止问答失败')
      return null
    }
    finally {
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
      if (isForbiddenError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      actionError.value = describeMobileQaError(err, '删除会话失败')
      return false
    }
  }

  function reset() {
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
    clearCourseCache,
    clearForbidden,
    handleForbidden,
    reset,
  }
})

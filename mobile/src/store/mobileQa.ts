import type {
  MobileQaConversationDetail,
  MobileQaConversationSummary,
  MobileQaFeedbackPayload,
  MobileQaScope,
  MobileQaTurn,
} from '@/api/qa'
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
  submitMobileQaFeedbackApi,
  submitMobileQaTurnApi,
  withdrawMobileQaFeedbackApi,
} from '@/api/qa'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import {
  createMobileQaIdempotencyKey,
  describeMobileQaError,
  isActiveMobileQaTurn,
  isForbiddenMobileQaError,
  normalizeMobileQaScope,
  validateMobileQaQuestion,
  validateMobileQaScope,
} from '@/utils/qaFormat'
import {
  clearLegacyMobileQaLastCourse,
  clearMobileQaLastCourse,
  mobileQaAuthKey,
  mobileQaIdentity,
  mobileQaPermissionsKey,
  mobileQaPermissionsLost,
} from '@/utils/qaStorage'

export const useMobileQaStore = defineStore('mobileQa', () => {
  const authStore = useAuthStore()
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
  const restrictionRevalidating = ref(false)

  let listSeq = 0
  let activeSeq = 0
  let submitSeq = 0
  let turnEpoch = 0
  let restrictSeq = 0
  let feedbackOpSeq = 0
  let createKeyState: { fingerprint: string, key: string } | null = null
  interface PendingFollowUp {
    question: string
    key: string
    priorTurnIds: Set<string>
    acceptedTurnId?: string
  }
  // 仅在本次登录的内存中保留未确认提交，切换会话不等于确认提交。
  const pendingFollowUps = new Map<string, PendingFollowUp>()
  const followUpId = (course: string, conversation: string) => `${course}:${conversation}`

  function authKey(): string {
    return mobileQaAuthKey(authStore.user, authStore.loginEpoch, Boolean(authStore.accessToken))
  }

  function permissionsKey(): string {
    return mobileQaPermissionsKey(authStore.user)
  }

  function isSameContext(stamp: string, targetCourse: string): boolean {
    return stamp === authKey() && courseId.value === targetCourse
  }

  function isNonEmptyString(value: unknown): value is string {
    return typeof value === 'string' && value.trim().length > 0
  }

  function isTurnForConversation(turn: MobileQaTurn, targetCourse: string, targetConversation: string): boolean {
    return isNonEmptyString(turn?.id)
      && turn.courseId === targetCourse
      && turn.conversationId === targetConversation
  }

  function isConversationDetailFor(
    detail: MobileQaConversationDetail,
    targetCourse: string,
    targetConversation: string,
  ): boolean {
    return Boolean(detail)
      && isNonEmptyString(detail.conversation?.id)
      && detail.conversation.id === targetConversation
      && Array.isArray(detail.turns)
      && detail.turns.every(turn => isTurnForConversation(turn, targetCourse, targetConversation))
  }

  function isTurnForRequest(
    turn: MobileQaTurn,
    targetCourse: string,
    targetConversation: string,
    targetTurn: string,
  ): boolean {
    return isTurnForConversation(turn, targetCourse, targetConversation) && turn.id === targetTurn
  }

  function maskTurn(turn: MobileQaTurn, message = '部分依据当前不可访问，已隐藏回答内容'): MobileQaTurn {
    const permanent = turn.protectionReason === 'PURGED'
    return {
      ...turn,
      protectedContent: true,
      protectionReason: permanent ? 'PURGED' : (turn.protectionReason ?? 'RESTRICTED'),
      protectionMessage: turn.protectionMessage || message,
      answerText: null,
      feedback: null,
      citations: turn.citations.map(citation => ({
        number: citation.number,
        versionNo: citation.versionNo,
        masked: true,
      })),
    }
  }

  function preserveProtection(current: MobileQaTurn | undefined, updated: MobileQaTurn): MobileQaTurn {
    if (!current?.protectedContent)
      return updated
    if (current.protectionReason === 'PURGED') {
      return maskTurn(
        { ...updated, protectionReason: 'PURGED', protectionMessage: current.protectionMessage },
        current.protectionMessage || '资料已永久清理，回答内容受保护',
      )
    }
    if (!updated.protectedContent) {
      return maskTurn(
        { ...updated, protectionReason: current.protectionReason, protectionMessage: current.protectionMessage },
        current.protectionMessage || '部分依据当前不可访问，已隐藏回答内容',
      )
    }
    return updated
  }

  const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
  const activeTurn = computed(() => turns.value.find(turn => isActiveMobileQaTurn(turn)) ?? null)
  const lastTurn = computed(() => turns.value[turns.value.length - 1] ?? null)

  function invalidateRestrictionRevalidation() {
    restrictSeq += 1
    restrictionRevalidating.value = false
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
    invalidateRestrictionRevalidation()
    createKeyState = null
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
    const prefix = `${target || courseId.value}:`
    for (const id of Array.from(pendingFollowUps.keys())) {
      if (id.startsWith(prefix))
        pendingFollowUps.delete(id)
    }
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

  function startNewConversation(
    scope: MobileQaScope = { type: 'ALL_COURSE' },
    preserveKeys = false,
  ) {
    const savedCreateKey = createKeyState
    clearActive()
    if (preserveKeys)
      createKeyState = savedCreateKey
    pendingScope.value = normalizeMobileQaScope(scope)
    actionError.value = ''
    notice.value = ''
  }

  function replaceTurn(updated: MobileQaTurn) {
    const index = turns.value.findIndex(item => item.id === updated.id)
    if (index >= 0) {
      turns.value.splice(index, 1, preserveProtection(turns.value[index], updated))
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
    const stamp = authKey()
    listLoading.value = true
    listError.value = ''
    try {
      const res = await listMobileQaConversationsApi(targetCourse, {
        keyword: keyword.value.trim() || undefined,
        pageNo: pageNo.value,
        pageSize: pageSize.value,
      })
      if (seq !== listSeq || !isSameContext(stamp, targetCourse))
        return null
      if (!res || !Array.isArray(res.list) || res.list.some(item => !isNonEmptyString(item?.id))) {
        listError.value = '服务端返回的会话列表数据异常'
        return null
      }
      conversations.value = pageNo.value > 1
        ? [...conversations.value, ...res.list.filter(item => !conversations.value.some(existing => existing.id === item.id))]
        : res.list
      total.value = res.total
      return res.list
    }
    catch (err) {
      if (seq !== listSeq || !isSameContext(stamp, targetCourse))
        return null
      if (isForbiddenMobileQaError(err)) {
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

  async function openConversation(
    cid: string,
    conversationId: string,
    isActive?: () => boolean,
    onFollowUpConfirmed?: (question: string) => void,
  ): Promise<boolean> {
    const targetCourse = cid.trim()
    if (!targetCourse || !conversationId)
      return false
    if (courseId.value !== targetCourse)
      setCourse(targetCourse)
    const seq = ++activeSeq
    const stamp = authKey()
    submitSeq += 1
    turnEpoch += 1
    submitting.value = false
    busyTurnId.value = ''
    createKeyState = null
    activeConversation.value = { id: conversationId } as MobileQaConversationSummary
    turns.value = []
    invalidateRestrictionRevalidation()
    activeError.value = ''
    actionError.value = ''
    notice.value = ''
    activeLoading.value = true
    try {
      const detail = await fetchMobileQaConversationApi(targetCourse, conversationId)
      if (seq !== activeSeq || !isSameContext(stamp, targetCourse) || (isActive && !isActive()))
        return false
      if (!isConversationDetailFor(detail, targetCourse, conversationId)) {
        activeConversation.value = null
        turns.value = []
        activeError.value = '服务端返回的会话数据与当前课程或会话不一致'
        return false
      }
      // 没拿到提交回包时，用本次提问之前的轮次集合区分已提交追问和旧的同文问题。
      const id = followUpId(targetCourse, conversationId)
      const pendingFollowUp = pendingFollowUps.get(id)
      if (pendingFollowUp && detail.turns.some(turn =>
        pendingFollowUp.acceptedTurnId
          ? turn.id === pendingFollowUp.acceptedTurnId
          : turn.question === pendingFollowUp.question && !pendingFollowUp.priorTurnIds.has(turn.id),
      )) {
        pendingFollowUps.delete(id)
        onFollowUpConfirmed?.(pendingFollowUp.question)
      }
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
      if (seq !== activeSeq || !isSameContext(stamp, targetCourse) || (isActive && !isActive()))
        return false
      if (isMobileApiError(err) && err.type === 'canceled')
        return false
      if (isForbiddenMobileQaError(err)) {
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
    isActive?: () => boolean,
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
    const stamp = authKey()
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const fingerprint = JSON.stringify({ targetCourse, scope: normalized, question: trimmed })
      const key = createKeyState?.fingerprint === fingerprint ? createKeyState.key : createMobileQaIdempotencyKey('qa-create')
      createKeyState = { fingerprint, key }
      const started = await createMobileQaConversationApi(targetCourse, { question: trimmed, scope: normalized }, key)
      if (seq !== submitSeq || !isSameContext(stamp, targetCourse) || (isActive && !isActive()))
        return null
      if (
        !isNonEmptyString(started?.conversation?.id)
        || !isTurnForConversation(started?.turn, targetCourse, started.conversation.id)
      ) {
        actionError.value = '服务端返回的会话数据与当前课程不一致'
        return null
      }
      createKeyState = null
      activeConversation.value = started.conversation
      pendingScope.value = normalized
      turns.value = [started.turn]
      notice.value = '已创建会话并提交问题'
      if (started.turn.protectedContent)
        void revalidateAfterRestriction(targetCourse, started.conversation.id, isActive)
      return started.turn
    }
    catch (err) {
      if (seq !== submitSeq || !isSameContext(stamp, targetCourse) || (isActive && !isActive()))
        return null
      if (isForbiddenMobileQaError(err)) {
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

  async function submitFollowUp(
    cid: string,
    question: string,
    isActive?: () => boolean,
    retry = false,
  ): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const conversation = activeConversation.value
    if (!targetCourse || courseId.value !== targetCourse || !conversation?.id)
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
    const stamp = authKey()
    submitting.value = true
    actionError.value = ''
    notice.value = ''
    try {
      const id = followUpId(targetCourse, conversation.id)
      const previous = pendingFollowUps.get(id)
      const request = !retry && previous?.question === trimmed
        ? previous
        : {
            question: trimmed,
            key: createMobileQaIdempotencyKey('qa-turn'),
            priorTurnIds: new Set(turns.value.map(turn => turn.id)),
          }
      pendingFollowUps.set(id, request)
      const created = await submitMobileQaTurnApi(targetCourse, conversation.id, trimmed, request.key)
      const valid = isTurnForConversation(created, targetCourse, conversation.id)
      if (valid && pendingFollowUps.get(id) === request)
        request.acceptedTurnId = created.id
      if (
        seq !== submitSeq
        || !isSameContext(stamp, targetCourse)
        || activeConversation.value?.id !== conversation.id
        || (isActive && !isActive())
      ) {
        return null
      }
      if (!valid) {
        actionError.value = '服务端返回的轮次数据与当前课程或会话不一致'
        return null
      }
      pendingFollowUps.delete(id)
      replaceTurn(created)
      notice.value = '已提交追问'
      if (created.protectedContent)
        void revalidateAfterRestriction(targetCourse, conversation.id, isActive)
      return turns.value.find(item => item.id === created.id) ?? created
    }
    catch (err) {
      if (
        seq !== submitSeq
        || !isSameContext(stamp, targetCourse)
        || activeConversation.value?.id !== conversation.id
        || (isActive && !isActive())
      ) {
        return null
      }
      if (isForbiddenMobileQaError(err)) {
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

  async function refreshTurn(
    cid: string,
    conversationId: string,
    turnId: string,
    isActive?: () => boolean,
    contextGuard = isActive,
  ): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    if (restrictionRevalidating.value)
      return null
    const epoch = turnEpoch
    const seq = activeSeq
    const stamp = authKey()
    const isCurrent = () =>
      seq === activeSeq
      && isSameContext(stamp, targetCourse)
      && activeConversation.value?.id === conversationId
      && (!contextGuard || contextGuard())
    const isFresh = () => epoch === turnEpoch && (!isActive || isActive())
    lastRefreshTransient.value = false
    try {
      const updated = await fetchMobileQaTurnApi(targetCourse, conversationId, turnId)
      const current = turns.value.find(item => item.id === turnId)
      if (!isCurrent() || !current)
        return null
      if (!isTurnForRequest(updated, targetCourse, conversationId, turnId)) {
        if (isFresh())
          activeError.value = '服务端返回的轮次数据与当前课程或会话不一致'
        return null
      }
      if (updated.protectedContent) {
        // 权限结论仍有效，但迟到的状态不得覆盖更新的轮次。
        const base = !isFresh() || (!isActiveMobileQaTurn(current) && isActiveMobileQaTurn(updated))
          ? current
          : updated
        const safe = maskTurn({
          ...base,
          protectionReason: updated.protectionReason,
          protectionMessage: updated.protectionMessage,
        })
        replaceTurn(safe)
        void revalidateAfterRestriction(targetCourse, conversationId, contextGuard)
        return safe
      }
      if (!isFresh())
        return null
      activeError.value = ''
      replaceTurn(updated)
      return turns.value.find(item => item.id === turnId) ?? updated
    }
    catch (err) {
      if (!isCurrent())
        return null
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      if (!isFresh())
        return null
      if (!(isMobileApiError(err) && err.type === 'canceled')) {
        activeError.value = describeMobileQaError(err, '刷新问答状态失败')
        lastRefreshTransient.value = isMobileApiError(err)
          && ['network', 'timeout', 'service_unavailable', 'http', 'invalid_response'].includes(err.type)
      }
      return null
    }
  }

  async function stopTurn(
    cid: string,
    turnId: string,
    isActive?: () => boolean,
  ): Promise<MobileQaTurn | null> {
    const targetCourse = cid.trim()
    const conversation = activeConversation.value
    if (!targetCourse || !conversation?.id || busyTurnId.value)
      return null
    const stamp = authKey()
    const seq = activeSeq
    const isCurrent = () =>
      seq === activeSeq
      && isSameContext(stamp, targetCourse)
      && activeConversation.value?.id === conversation.id
    busyTurnId.value = turnId
    actionError.value = ''
    try {
      const updated = await cancelMobileQaTurnApi(targetCourse, conversation.id, turnId)
      if (!isCurrent() || (isActive && !isActive()))
        return null
      if (!isTurnForRequest(updated, targetCourse, conversation.id, turnId)) {
        actionError.value = '服务端返回的轮次数据与当前课程或会话不一致'
        return null
      }
      turnEpoch += 1
      replaceTurn(updated)
      notice.value = '已请求停止当前问答'
      if (updated.protectedContent)
        void revalidateAfterRestriction(targetCourse, conversation.id, isActive)
      return turns.value.find(item => item.id === turnId) ?? updated
    }
    catch (err) {
      if (!isCurrent() || (isActive && !isActive()))
        return null
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return null
      }
      actionError.value = describeMobileQaError(err, '停止问答失败')
      return null
    }
    finally {
      if (isCurrent() && busyTurnId.value === turnId)
        busyTurnId.value = ''
    }
  }

  async function deleteConversation(cid: string, conversationId: string): Promise<boolean> {
    const targetCourse = cid.trim()
    if (!targetCourse || !conversationId)
      return false
    const stamp = authKey()
    actionError.value = ''
    try {
      await deleteMobileQaConversationApi(targetCourse, conversationId)
      if (stamp !== authKey())
        return false
      pendingFollowUps.delete(followUpId(targetCourse, conversationId))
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
      if (courseId.value !== targetCourse || stamp !== authKey())
        return false
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      actionError.value = describeMobileQaError(err, '删除会话失败')
      return false
    }
  }

  function failClosedTurns(message = '部分依据当前不可访问，已隐藏回答内容') {
    turns.value = turns.value.map(turn => maskTurn(turn, message))
    activeError.value = '依据权限已变化，受限内容已隐藏，请稍后重试刷新'
  }

  async function revalidateAfterRestriction(
    cid: string,
    conversationId: string,
    isActive?: () => boolean,
  ): Promise<boolean> {
    const targetCourse = cid.trim()
    if (
      !targetCourse
      || courseId.value !== targetCourse
      || !conversationId
      || activeConversation.value?.id !== conversationId
      || (isActive && !isActive())
    ) {
      return false
    }
    const contextSeq = activeSeq
    const token = ++restrictSeq
    const stamp = authKey()
    const baseTurnIds = new Set(turns.value.map(turn => turn.id))
    const baseStatusById = new Map(turns.value.map(turn => [turn.id, turn.executionStatus] as const))
    const permanentById = new Map(
      turns.value
        .filter(turn => turn.protectionReason === 'PURGED')
        .map(turn => [turn.id, turn] as const),
    )
    // 先本地 fail-closed，再发起复核；不能等待网络返回后才隐藏已确认受限的内容。
    turnEpoch += 1
    failClosedTurns()
    const permissions = authStore.user?.permissions
    if (Array.isArray(permissions) && !permissions.includes('course:qa:query'))
      return false
    restrictionRevalidating.value = true
    try {
      const detail = await fetchMobileQaConversationApi(targetCourse, conversationId)
      if (
        token !== restrictSeq
        || contextSeq !== activeSeq
        || !isSameContext(stamp, targetCourse)
        || activeConversation.value?.id !== conversationId
        || (isActive && !isActive())
      ) {
        return false
      }
      if (!isConversationDetailFor(detail, targetCourse, conversationId)) {
        failClosedTurns()
        activeError.value = '服务端返回的会话数据与当前课程或会话不一致'
        return false
      }
      const serverTurns = detail.turns
      const serverIds = new Set(serverTurns.map(turn => turn.id))
      const currentById = new Map(turns.value.map(turn => [turn.id, turn] as const))
      const merged: MobileQaTurn[] = serverTurns.map((serverTurn) => {
        const current = currentById.get(serverTurn.id)
        const permanent = permanentById.get(serverTurn.id)
        const purged = permanent
          || current?.protectionReason === 'PURGED'
          || serverTurn.protectionReason === 'PURGED'
        // 旧快照中的活动态不得覆盖本端已更新的终态；活动态下本端已遮罩的保护状态不得被旧快照解除。
        let mergedTurn: MobileQaTurn = serverTurn
        const changedTerminalDuringRevalidation
          = current !== undefined
            && !isActiveMobileQaTurn(current)
            && baseStatusById.get(serverTurn.id) !== current.executionStatus
            && serverTurn.executionStatus !== current.executionStatus
        if (
          current
          && (
            (!isActiveMobileQaTurn(current) && isActiveMobileQaTurn(serverTurn))
            || changedTerminalDuringRevalidation
          )
        ) {
          mergedTurn = current
        }
        if (purged) {
          const message = permanent?.protectionMessage
            || (serverTurn.protectionReason === 'PURGED'
              ? serverTurn.protectionMessage
              : undefined)
            || (current?.protectionReason === 'PURGED'
              ? current.protectionMessage
              : undefined)
            || '资料已永久清理，回答内容受保护'
          mergedTurn = maskTurn(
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
          // 服务端快照未覆盖的本地既有轮次保持 fail-closed；新轮次保留。
          if (!baseTurnIds.has(turn.id))
            merged.push(turn)
          else
            merged.push(maskTurn(turn))
        }
      }
      // 复核完成时递增代次，使复核期间启动的旧轮询响应失效，避免回滚合并后的终态。
      turnEpoch += 1
      activeConversation.value = detail.conversation
      turns.value = merged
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
        token !== restrictSeq
        || contextSeq !== activeSeq
        || !isSameContext(stamp, targetCourse)
        || activeConversation.value?.id !== conversationId
        || (isActive && !isActive())
      ) {
        return false
      }
      turnEpoch += 1
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      failClosedTurns()
      return false
    }
    finally {
      if (token === restrictSeq && contextSeq === activeSeq)
        restrictionRevalidating.value = false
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
    const stamp = authKey()
    actionError.value = ''
    try {
      const updated = await renameMobileQaConversationApi(targetCourse, conversationId, trimmed)
      if (courseId.value !== targetCourse || stamp !== authKey())
        return false
      if (!isNonEmptyString(updated?.id) || updated.id !== conversationId) {
        actionError.value = '服务端返回的会话数据与当前会话不一致'
        return false
      }
      conversations.value = conversations.value.map(item =>
        item.id === conversationId ? updated : item,
      )
      if (activeConversation.value?.id === conversationId)
        activeConversation.value = updated
      notice.value = '会话已重命名'
      return true
    }
    catch (err) {
      if (courseId.value !== targetCourse || stamp !== authKey())
        return false
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err), targetCourse)
        return false
      }
      actionError.value = describeMobileQaError(err, '重命名会话失败')
      return false
    }
  }

  function reset() {
    clearLegacyMobileQaLastCourse()
    pendingFollowUps.clear()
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

  watch(
    [
      () => authStore.loginEpoch,
      () => mobileQaIdentity(authStore.user),
      () => Boolean(authStore.accessToken),
      permissionsKey,
    ],
    (
      [nextEpoch, nextIdentity, nextAuthed, nextPermissions],
      [prevEpoch, prevIdentity, prevAuthed, prevPermissions],
    ) => {
      if (prevIdentity && (nextIdentity !== prevIdentity || (prevAuthed && !nextAuthed)))
        clearMobileQaLastCourse(prevIdentity)
      // 同账号正常令牌续期只替换 user 对象和 token，不改变身份/权限标量，保留合法问答缓存；
      // 真实权限收窄（丢失任意既有权限）则清空缓存。
      if (
        nextEpoch !== prevEpoch
        || nextIdentity !== prevIdentity
        || (prevAuthed && !nextAuthed)
        || mobileQaPermissionsLost(prevPermissions, nextPermissions)
      ) {
        reset()
      }
    },
  )

  async function submitFeedback(
    targetCourse: string,
    targetConversation: string,
    targetTurn: string,
    payload: MobileQaFeedbackPayload,
    isActive?: () => boolean,
  ): Promise<boolean> {
    const stamp = authKey()
    if (!targetCourse || !targetConversation || !targetTurn || busyTurnId.value)
      return false
    const seq = activeSeq
    const epoch = turnEpoch
    const opSeq = ++feedbackOpSeq
    const isCurrent = () =>
      seq === activeSeq
      && isSameContext(stamp, targetCourse)
      && activeConversation.value?.id === targetConversation
      && (!isActive || isActive())
    busyTurnId.value = targetTurn
    actionError.value = ''
    notice.value = ''
    try {
      const saved = await submitMobileQaFeedbackApi(
        targetCourse,
        targetConversation,
        targetTurn,
        payload,
      )
      if (!isCurrent() || epoch !== turnEpoch)
        return false
      const target = turns.value.find(item => item.id === targetTurn)
      if (!target || target.protectedContent)
        return false
      turnEpoch += 1
      turns.value = turns.value.map(item =>
        item.id === targetTurn && !item.protectedContent ? { ...item, feedback: saved } : item,
      )
      notice.value = '反馈已保存，感谢你的评价。'
      return true
    }
    catch (err) {
      if (!isCurrent())
        return false
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err, '无权提交反馈'), targetCourse)
        return false
      }
      if (isMobileApiError(err) && err.code === 300501) {
        turnEpoch += 1
        turns.value = turns.value.map(item =>
          item.id === targetTurn ? maskTurn(item, '该轮次当前不可评价或依据已受限，已重新校验') : item,
        )
        void revalidateAfterRestriction(targetCourse, targetConversation, isActive)
        return false
      }
      actionError.value = describeMobileQaError(err, '提交反馈失败')
      return false
    }
    finally {
      if (
        opSeq === feedbackOpSeq
        && seq === activeSeq
        && isSameContext(stamp, targetCourse)
        && activeConversation.value?.id === targetConversation
        && busyTurnId.value === targetTurn
      ) {
        busyTurnId.value = ''
      }
    }
  }

  async function withdrawFeedback(
    targetCourse: string,
    targetConversation: string,
    targetTurn: string,
    isActive?: () => boolean,
  ): Promise<boolean> {
    const stamp = authKey()
    if (!targetCourse || !targetConversation || !targetTurn || busyTurnId.value)
      return false
    const seq = activeSeq
    const epoch = turnEpoch
    const opSeq = ++feedbackOpSeq
    const isCurrent = () =>
      seq === activeSeq
      && isSameContext(stamp, targetCourse)
      && activeConversation.value?.id === targetConversation
      && (!isActive || isActive())
    busyTurnId.value = targetTurn
    actionError.value = ''
    notice.value = ''
    try {
      await withdrawMobileQaFeedbackApi(targetCourse, targetConversation, targetTurn)
      if (!isCurrent() || epoch !== turnEpoch)
        return false
      turnEpoch += 1
      turns.value = turns.value.map(item =>
        item.id === targetTurn ? { ...item, feedback: null } : item,
      )
      notice.value = '反馈已撤回。'
      return true
    }
    catch (err) {
      if (!isCurrent())
        return false
      if (isForbiddenMobileQaError(err)) {
        handleForbidden(describeMobileQaError(err, '无权撤回反馈'), targetCourse)
        return false
      }
      if (isMobileApiError(err) && err.code === 300501) {
        turnEpoch += 1
        turns.value = turns.value.map(item =>
          item.id === targetTurn ? maskTurn(item, '该轮次当前不可评价或依据已受限，已重新校验') : item,
        )
        void revalidateAfterRestriction(targetCourse, targetConversation, isActive)
        return false
      }
      actionError.value = describeMobileQaError(err, '撤回反馈失败')
      return false
    }
    finally {
      if (
        opSeq === feedbackOpSeq
        && seq === activeSeq
        && isSameContext(stamp, targetCourse)
        && activeConversation.value?.id === targetConversation
        && busyTurnId.value === targetTurn
      ) {
        busyTurnId.value = ''
      }
    }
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
    restrictionRevalidating,
    setCourse,
    startNewConversation,
    loadConversations,
    openConversation,
    createConversation,
    submitFollowUp,
    refreshTurn,
    stopTurn,
    submitFeedback,
    withdrawFeedback,
    deleteConversation,
    renameConversation,
    revalidateAfterRestriction,
    clearCourseCache,
    clearForbidden,
    handleForbidden,
    reset,
  }
})

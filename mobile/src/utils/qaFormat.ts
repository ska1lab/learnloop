import type {
  MobileQaBusinessResult,
  MobileQaCitation,
  MobileQaExecutionStatus,
  MobileQaProtectionReason,
  MobileQaScope,
  MobileQaScopeType,
  MobileQaTurn,
} from '@/api/qa'
import { isMobileApiError } from '@/http/tools/enum'

export const MOBILE_QA_ERROR_LABELS: Record<number, string> = {
  300401: '问答会话不存在或不可访问',
  300402: '问答轮次不存在或不可访问',
  300403: '当前会话已达到 50 轮上限，请新建会话继续提问',
  300404: '当前会话有待处理的问答，请稍候或停止后再试',
  300405: '提问范围无效，请重新选择',
  300406: '当前提问范围已失效，请新建会话',
  300407: '引用不存在或不可访问',
  300408: '当前引用受保护，无法查看原文',
  300409: '当前轮次状态不允许该操作',
  300902: '同一请求标识提交了不同内容，请重试',
}

export const MOBILE_QA_EXECUTION_STATUS_LABELS: Record<MobileQaExecutionStatus, string> = {
  PENDING: '排队中',
  RETRIEVING: '检索中',
  GENERATING: '生成中',
  VALIDATING: '校验引用中',
  COMPLETED: '已完成',
  FAILED: '执行失败',
  CANCELLED: '已停止',
  TIMED_OUT: '已超时',
}

export const MOBILE_QA_BUSINESS_RESULT_LABELS: Record<MobileQaBusinessResult, string> = {
  ANSWERED: '已回答',
  PARTIALLY_ANSWERED: '部分回答',
  INSUFFICIENT_EVIDENCE: '依据不足，已拒答',
  NO_AVAILABLE_MATERIAL: '当前范围内没有可检索的资料',
  INDEX_NOT_READY: '资料索引尚未就绪',
  INDEX_REBUILD_REQUIRED: '索引需要重建，暂不可用',
  EVIDENCE_CHANGED: '依据资料已变化，请重新提问',
  MODEL_UNAVAILABLE: '问答模型暂不可用',
}

export const MOBILE_QA_PROTECTION_REASON_LABELS: Record<MobileQaProtectionReason, string> = {
  RESTRICTED: '部分依据当前不可访问，回答内容已受保护',
  PURGED: '部分依据已被永久清理，回答内容已受保护',
}

export const MOBILE_QA_SCOPE_LABELS: Record<MobileQaScopeType, string> = {
  ALL_COURSE: '全课资料',
  MATERIALS: '指定资料',
  KNOWLEDGE_POINT: '指定知识点',
}

const ACTIVE_STATUSES = new Set<MobileQaExecutionStatus>([
  'PENDING',
  'RETRIEVING',
  'GENERATING',
  'VALIDATING',
])

export function isActiveMobileQaTurn(turn: Pick<MobileQaTurn, 'executionStatus'>): boolean {
  return ACTIVE_STATUSES.has(turn.executionStatus)
}

export function isForbiddenMobileQaError(error: unknown): boolean {
  return isMobileApiError(error) && (error.statusCode === 403 || error.code === 403)
}

export function mobileQaPollDelayMs(attempt: number): number {
  return Math.min(1500 * Math.max(1, attempt), 5000)
}

export function createMobileQaIdempotencyKey(prefix = 'qa'): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

export function describeMobileQaError(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (!isMobileApiError(error)) {
    return error instanceof Error && error.message ? error.message : fallback
  }
  if (error.statusCode === 403 || error.code === 403) {
    return error.message || '没有该操作的权限（403）'
  }
  if (error.type === 'rate_limited')
    return error.message || '操作过于频繁，请稍后再试（429）'
  if (error.type === 'service_unavailable')
    return error.message || '服务暂不可用，请稍后重试（503）'
  if (error.type === 'timeout')
    return error.message || '请求超时，请稍后重试'
  if (error.type === 'network')
    return error.message || '无法连接后端服务，请稍后重试'
  if (error.type === 'canceled')
    return '请求已取消'
  if (typeof error.code === 'number' && MOBILE_QA_ERROR_LABELS[error.code]) {
    return MOBILE_QA_ERROR_LABELS[error.code]
  }
  return error.message || fallback
}

export function validateMobileQaQuestion(question: string): string {
  const trimmed = question.trim()
  if (!trimmed)
    return '请输入问题'
  if (trimmed.length > 2000)
    return '问题不能超过 2000 个字符'
  return ''
}

export function validateMobileQaScope(scope: MobileQaScope): string {
  if (scope.type === 'ALL_COURSE')
    return ''
  if (scope.type === 'MATERIALS') {
    const ids = new Set((scope.materialIds ?? []).filter(Boolean))
    if (ids.size < 1 || ids.size > 5)
      return '请选择 1–5 份资料作为提问范围'
    return ''
  }
  if (!scope.knowledgePointId?.trim())
    return '请选择 1 个知识点作为提问范围'
  return ''
}

export function normalizeMobileQaScope(scope: MobileQaScope): MobileQaScope {
  if (scope.type === 'ALL_COURSE')
    return { type: 'ALL_COURSE' }
  if (scope.type === 'MATERIALS') {
    const ids = Array.from(new Set((scope.materialIds ?? []).map(id => id.trim()).filter(Boolean)))
    return { type: 'MATERIALS', materialIds: ids }
  }
  return { type: 'KNOWLEDGE_POINT', knowledgePointId: (scope.knowledgePointId ?? '').trim() }
}

export interface MobileQaAnswerSegment {
  type: 'text' | 'citation'
  text: string
  number?: number
  citation?: MobileQaCitation
}

/** 仅按服务端 citations 识别 [n] 编号并做文本插值，不解析 HTML 或外部链接。 */
export function splitMobileQaAnswerCitations(
  text: string,
  citations: MobileQaCitation[],
): MobileQaAnswerSegment[] {
  const byNumber = new Map<number, MobileQaCitation>()
  for (const citation of citations) {
    if (typeof citation.number === 'number')
      byNumber.set(citation.number, citation)
  }
  const segments: MobileQaAnswerSegment[] = []
  const pattern = /\[(\d+)\]/g
  let lastIndex = 0
  let match = pattern.exec(text)
  while (match) {
    const number = Number(match[1])
    const citation = byNumber.get(number)
    if (citation) {
      if (match.index > lastIndex) {
        segments.push({ type: 'text', text: text.slice(lastIndex, match.index) })
      }
      segments.push({ type: 'citation', text: match[0], number, citation })
      lastIndex = match.index + match[0].length
    }
    match = pattern.exec(text)
  }
  if (lastIndex < text.length)
    segments.push({ type: 'text', text: text.slice(lastIndex) })
  if (segments.length === 0)
    segments.push({ type: 'text', text })
  return segments
}

export function mobileQaScopeLabel(scope: MobileQaScope, materialName?: string): string {
  if (scope.type === 'ALL_COURSE')
    return MOBILE_QA_SCOPE_LABELS.ALL_COURSE
  if (scope.type === 'MATERIALS') {
    if (materialName)
      return `${MOBILE_QA_SCOPE_LABELS.MATERIALS}：${materialName}`
    return `${MOBILE_QA_SCOPE_LABELS.MATERIALS}（${(scope.materialIds ?? []).length} 份）`
  }
  if (materialName)
    return `${MOBILE_QA_SCOPE_LABELS.KNOWLEDGE_POINT}：${materialName}`
  return MOBILE_QA_SCOPE_LABELS.KNOWLEDGE_POINT
}

export function buildMobileQaCopyText(turn: MobileQaTurn, withSources: boolean): string {
  if (turn.protectedContent || !turn.answerText)
    return ''
  if (!withSources)
    return turn.answerText
  const sources = turn.citations
    .filter(c => !c.masked)
    .map((c) => {
      const version = c.versionNo != null ? ` v${c.versionNo}` : ''
      return `[${c.number}] ${c.materialName ?? ''}${version} ${c.displayLocation ?? ''}`.trim()
    })
  return sources.length > 0 ? `${turn.answerText}\n\n来源：\n${sources.join('\n')}` : turn.answerText
}

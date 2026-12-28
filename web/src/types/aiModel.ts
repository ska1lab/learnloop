export type AiModelType = 'CHAT' | 'EMBEDDING'

export type AiCredentialAction = 'KEEP' | 'REPLACE' | 'CLEAR'

export type AiModelVersionStatus = 'DRAFT' | 'ACTIVE' | 'SUPERSEDED' | 'DISCARDED'

export type AiTestStatus = 'NOT_TESTED' | 'PASSED' | 'FAILED'

export type AiReasoningCompat = 'NONE' | 'REASONING_CONTENT'

export type AiFailureCategory =
  | 'CONNECTION'
  | 'TIMEOUT'
  | 'RATE_LIMITED'
  | 'AUTHENTICATION'
  | 'INVALID_REQUEST'
  | 'SERVER_ERROR'
  | 'MALFORMED_RESPONSE'
  | 'DIMENSION_MISMATCH'
  | 'OUTBOUND_BLOCKED'
  | 'REDIRECT_BLOCKED'
  | 'CANCELLED'
  | 'CREDENTIAL_UNAVAILABLE'
  | 'MODEL_UNAVAILABLE'
  | 'UNKNOWN'

export interface AiModelVersion {
  id: string
  versionNo: number
  status: AiModelVersionStatus
  provider: string
  baseUrl: string
  modelName: string
  credentialPresent: boolean
  credentialMask: string | null
  timeoutMs: number | null
  maxRetries: number | null
  temperature: number | null
  maxOutputTokens: number | null
  contextWindow: number | null
  streamEnabled: boolean | null
  reasoningCompat: string | null
  dimensions: number | null
  maxInputLength: number | null
  maxBatchSize: number | null
  outputDimensionsEnabled: boolean | null
  inputProcessingVersion: string | null
  embeddingSpaceId: string | null
  testStatus: AiTestStatus
  testedAt: string | null
  testDurationMs: number | null
  observedDimensions: number | null
  observedModel: string | null
  testFailureCategory: string | null
  creator: string | null
  createTime: string | null
  updater: string | null
  updateTime: string | null
}

export interface AiModelConfigSummary {
  id: string
  modelType: AiModelType
  name: string
  remark: string | null
  activeVersionId: string | null
  version: number
  createTime: string | null
  updateTime: string | null
  activeVersion: AiModelVersion | null
  draftVersion: AiModelVersion | null
}

export type AiModelConfigDetail = AiModelConfigSummary

export interface AiModelConfigList {
  globalDisabled: boolean
  globalVersion: number
  disabledAt: string | null
  disabledBy: string | null
  items: AiModelConfigSummary[]
}

export interface AiModelTestResult {
  configId: string
  versionNo: number
  testStatus: AiTestStatus
  failureCategory: string | null
  durationMs: number | null
  observedModel: string | null
  observedDimensions: number | null
  retryCount: number | null
  httpStatus: number | null
  traceId: string | null
}

export interface AiModelVersionFields {
  provider?: string
  baseUrl: string
  modelName: string
  credentialAction: AiCredentialAction
  apiKey?: string
  timeoutMs?: number
  maxRetries?: number
  temperature?: number
  maxOutputTokens?: number
  contextWindow?: number
  streamEnabled?: boolean
  reasoningCompat?: string
  dimensions?: number
  maxInputLength?: number
  maxBatchSize?: number
  outputDimensionsEnabled?: boolean
  inputProcessingVersion?: string
}

export interface CreateAiModelConfigPayload extends AiModelVersionFields {
  modelType: AiModelType
  name: string
  remark?: string
}

export interface CreateAiModelConfigVersionPayload extends AiModelVersionFields {
  expectedConfigVersion: number
}

export interface UpdateAiModelConfigMetaPayload {
  expectedConfigVersion: number
  name?: string
  remark?: string
}

export interface ActivateAiModelVersionPayload {
  expectedConfigVersion: number
  confirmed: boolean
  confirmSpaceChange?: boolean
}

export const AI_MODEL_ERROR_CODES = {
  SPACE_SWITCH_UNSUPPORTED: 300201,
  SPACE_SWITCH_CONFIRM_REQUIRED: 300202,
  SPACE_INFO_UNAVAILABLE: 300203,
  CONFIG_NOT_FOUND: 300301,
  VERSION_NOT_FOUND: 300302,
  TARGET_BLOCKED: 300303,
  CREDENTIAL_REAUTHORIZATION_REQUIRED: 300304,
  KEYLESS_LOCAL_FORBIDDEN: 300305,
  CREDENTIAL_UNAVAILABLE: 300306,
  MODEL_UNAVAILABLE: 300307,
  VERSION_TEST_REQUIRED: 300308,
  VERSION_CONFLICT: 300901,
  IDEMPOTENCY_PARAM_CONFLICT: 300902,
  IDEMPOTENCY_IN_PROGRESS: 300903,
  STATE_NOT_ALLOWED: 300904,
} as const

export const MODEL_TYPE_LABELS: Record<AiModelType, string> = {
  CHAT: '对话模型（Chat）',
  EMBEDDING: '向量化模型（Embedding）',
}

export const VERSION_STATUS_LABELS: Record<AiModelVersionStatus, string> = {
  DRAFT: '草稿',
  ACTIVE: '生效中',
  SUPERSEDED: '已替换',
  DISCARDED: '已废弃',
}

export const TEST_STATUS_LABELS: Record<AiTestStatus, string> = {
  NOT_TESTED: '未测试',
  PASSED: '测试通过',
  FAILED: '测试失败',
}

export const CREDENTIAL_ACTION_LABELS: Record<AiCredentialAction, string> = {
  KEEP: '沿用已有凭据',
  REPLACE: '替换为新凭据',
  CLEAR: '清空凭据（仅获批本地目标）',
}

const FAILURE_CATEGORY_LABELS: Record<AiFailureCategory, string> = {
  CONNECTION: '连接失败',
  TIMEOUT: '请求超时',
  RATE_LIMITED: '被限流',
  AUTHENTICATION: '认证失败',
  INVALID_REQUEST: '请求参数无效',
  SERVER_ERROR: '服务端错误',
  MALFORMED_RESPONSE: '响应格式异常',
  DIMENSION_MISMATCH: '返回维度不符',
  OUTBOUND_BLOCKED: '目标地址被出站策略阻止',
  REDIRECT_BLOCKED: '重定向被阻止',
  CANCELLED: '调用已取消',
  CREDENTIAL_UNAVAILABLE: '凭据不可用',
  MODEL_UNAVAILABLE: '模型不可用',
  UNKNOWN: '未知失败',
}

export function formatFailureCategory(category?: string | null): string {
  if (!category) return '—'
  return FAILURE_CATEGORY_LABELS[category as AiFailureCategory] ?? category
}

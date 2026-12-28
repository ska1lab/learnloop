import type {
  AiCredentialAction,
  AiModelType,
  AiModelVersion,
  AiModelVersionFields,
  AiReasoningCompat,
} from '@/types/aiModel'

export interface AiModelFormState {
  modelType: AiModelType
  name: string
  remark: string
  baseUrl: string
  modelName: string
  credentialAction: AiCredentialAction
  apiKey: string
  timeoutMs: string
  maxRetries: string
  temperature: string
  maxOutputTokens: string
  contextWindow: string
  streamEnabled: boolean
  reasoningCompat: AiReasoningCompat
  dimensions: string
  maxInputLength: string
  maxBatchSize: string
  outputDimensionsEnabled: boolean
  inputProcessingVersion: string
}

export type AiModelFormMode = 'create' | 'version'

export function createDefaultAiModelForm(modelType: AiModelType = 'CHAT'): AiModelFormState {
  const isChat = modelType === 'CHAT'
  return {
    modelType,
    name: '',
    remark: '',
    baseUrl: '',
    modelName: '',
    credentialAction: 'REPLACE',
    apiKey: '',
    timeoutMs: isChat ? '60000' : '30000',
    maxRetries: isChat ? '1' : '2',
    temperature: '0.2',
    maxOutputTokens: '2048',
    contextWindow: '',
    streamEnabled: false,
    reasoningCompat: 'NONE',
    dimensions: '',
    maxInputLength: '',
    maxBatchSize: '16',
    outputDimensionsEnabled: false,
    inputProcessingVersion: 'v1',
  }
}

export function populateFormFromVersion(
  state: AiModelFormState,
  version: AiModelVersion | null | undefined,
  modelType: AiModelType,
): void {
  state.modelType = modelType
  if (!version) {
    Object.assign(state, createDefaultAiModelForm(modelType), {
      name: state.name,
      remark: state.remark,
    })
    return
  }
  state.baseUrl = version.baseUrl ?? ''
  state.modelName = version.modelName ?? ''
  state.credentialAction = version.credentialPresent ? 'KEEP' : 'REPLACE'
  state.apiKey = ''
  state.timeoutMs = version.timeoutMs != null ? String(version.timeoutMs) : ''
  state.maxRetries = version.maxRetries != null ? String(version.maxRetries) : ''
  state.temperature = version.temperature != null ? String(version.temperature) : '0.2'
  state.maxOutputTokens = version.maxOutputTokens != null ? String(version.maxOutputTokens) : ''
  state.contextWindow = version.contextWindow != null ? String(version.contextWindow) : ''
  state.streamEnabled = version.streamEnabled === true
  state.reasoningCompat = (version.reasoningCompat ?? 'NONE') as AiReasoningCompat
  state.dimensions = version.dimensions != null ? String(version.dimensions) : ''
  state.maxInputLength = version.maxInputLength != null ? String(version.maxInputLength) : ''
  state.maxBatchSize = version.maxBatchSize != null ? String(version.maxBatchSize) : ''
  state.outputDimensionsEnabled = version.outputDimensionsEnabled === true
  state.inputProcessingVersion = version.inputProcessingVersion ?? 'v1'
}

function parseOptionalInteger(
  raw: string,
  label: string,
  min: number,
  max: number,
): { value?: number; error?: string } {
  const trimmed = raw.trim()
  if (!trimmed) return {}
  if (!/^-?\d+$/.test(trimmed)) return { error: `${label}必须为整数` }
  const value = Number(trimmed)
  if (!Number.isSafeInteger(value) || value < min || value > max) {
    return { error: `${label}需在 ${min} 到 ${max} 之间` }
  }
  return { value }
}

function parseOptionalNumber(
  raw: string,
  label: string,
  min: number,
  max: number,
): { value?: number; error?: string } {
  const trimmed = raw.trim()
  if (!trimmed) return {}
  const value = Number(trimmed)
  if (!Number.isFinite(value) || value < min || value > max) {
    return { error: `${label}需在 ${min} 到 ${max} 之间` }
  }
  return { value }
}

export interface BuildVersionPayloadResult {
  payload?: AiModelVersionFields
  error?: string
}

/**
 * 按后端严格白名单构造版本字段：仅提交当前模型类型的专用字段，省略留空的可选项，
 * 且非 REPLACE 时绝不携带 apiKey。
 */
export function buildAiVersionPayload(
  state: AiModelFormState,
  options: { mode: AiModelFormMode; originalBaseUrl?: string | null },
): BuildVersionPayloadResult {
  const baseUrl = state.baseUrl.trim()
  if (!baseUrl) return { error: '请输入目标地址 baseUrl' }
  const modelName = state.modelName.trim()
  if (!modelName) return { error: '请输入模型名称 modelName' }
  const action = state.credentialAction
  if (options.mode === 'create' && action === 'KEEP') {
    return { error: '新建配置不能沿用旧凭据，请选择 REPLACE 或 CLEAR' }
  }
  if (action === 'KEEP' && options.originalBaseUrl && options.originalBaseUrl.trim() !== baseUrl) {
    return { error: '修改目标地址须重新授权凭据，请选择 REPLACE 或 CLEAR' }
  }

  const payload: AiModelVersionFields = {
    provider: 'OPENAI_COMPATIBLE',
    baseUrl,
    modelName,
    credentialAction: action,
  }

  if (action === 'REPLACE') {
    const apiKey = state.apiKey.trim()
    if (!apiKey) return { error: '替换凭据时必须输入新凭据' }
    if (apiKey.length > 4096) return { error: '凭据长度不能超过 4096' }
    payload.apiKey = apiKey
  }

  const isChat = state.modelType === 'CHAT'
  const timeoutRange = isChat ? [5000, 180000] : [5000, 120000]
  const timeout = parseOptionalInteger(
    state.timeoutMs,
    '超时时间',
    timeoutRange[0]!,
    timeoutRange[1]!,
  )
  if (timeout.error) return { error: timeout.error }
  if (timeout.value !== undefined) payload.timeoutMs = timeout.value

  const retries = parseOptionalInteger(state.maxRetries, '最大重试次数', 0, 3)
  if (retries.error) return { error: retries.error }
  if (retries.value !== undefined) payload.maxRetries = retries.value

  if (isChat) {
    const temperature = parseOptionalNumber(state.temperature, 'temperature', 0, 2)
    if (temperature.error) return { error: temperature.error }
    if (temperature.value !== undefined) payload.temperature = temperature.value

    const maxOutput = parseOptionalInteger(state.maxOutputTokens, '最大输出 tokens', 1, 32768)
    if (maxOutput.error) return { error: maxOutput.error }
    if (maxOutput.value !== undefined) payload.maxOutputTokens = maxOutput.value

    const contextWindow = parseOptionalInteger(
      state.contextWindow,
      '上下文窗口 contextWindow',
      128,
      10_000_000,
    )
    if (contextWindow.error) return { error: contextWindow.error }
    if (contextWindow.value === undefined) {
      return { error: '对话模型必须填写上下文窗口 contextWindow' }
    }
    payload.contextWindow = contextWindow.value
    payload.streamEnabled = state.streamEnabled
    payload.reasoningCompat =
      state.reasoningCompat === 'REASONING_CONTENT' ? 'REASONING_CONTENT' : 'NONE'
    return { payload }
  }

  const dimensions = parseOptionalInteger(state.dimensions, '向量维度 dimensions', 128, 4096)
  if (dimensions.error) return { error: dimensions.error }
  if (dimensions.value === undefined) return { error: '向量化模型必须填写向量维度 dimensions' }
  payload.dimensions = dimensions.value

  const maxInputLength = parseOptionalInteger(
    state.maxInputLength,
    '最大输入长度 maxInputLength',
    200,
    1_000_000,
  )
  if (maxInputLength.error) return { error: maxInputLength.error }
  if (maxInputLength.value === undefined) {
    return { error: '向量化模型必须填写最大输入长度 maxInputLength' }
  }
  payload.maxInputLength = maxInputLength.value

  const maxBatchSize = parseOptionalInteger(state.maxBatchSize, '最大批量 maxBatchSize', 1, 2048)
  if (maxBatchSize.error) return { error: maxBatchSize.error }
  if (maxBatchSize.value !== undefined) payload.maxBatchSize = maxBatchSize.value

  payload.outputDimensionsEnabled = state.outputDimensionsEnabled
  const inputProcessingVersion = state.inputProcessingVersion.trim()
  if (inputProcessingVersion) {
    if (!/^[A-Za-z0-9._-]{1,32}$/.test(inputProcessingVersion)) {
      return { error: 'inputProcessingVersion 需为 1 到 32 位字母、数字、点、下划线或连字符' }
    }
    payload.inputProcessingVersion = inputProcessingVersion
  }
  return { payload }
}

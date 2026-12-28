import { describe, expect, it } from 'vitest'
import type { AiModelVersion } from '@/types/aiModel'
import {
  buildAiVersionPayload,
  createDefaultAiModelForm,
  populateFormFromVersion,
  type AiModelFormState,
} from '@/utils/aiModelForm'

function chatForm(): AiModelFormState {
  return {
    ...createDefaultAiModelForm('CHAT'),
    name: '对话模型',
    baseUrl: ' https://api.example.test/v1 ',
    modelName: ' chat-model ',
    credentialAction: 'REPLACE' as const,
    apiKey: ' placeholder-key ',
    contextWindow: '128000',
    temperature: '0.3',
    maxOutputTokens: '4096',
    timeoutMs: '30000',
    maxRetries: '2',
  }
}

function embeddingForm(): AiModelFormState {
  return {
    ...createDefaultAiModelForm('EMBEDDING'),
    name: '向量模型',
    baseUrl: 'http://127.0.0.1:8000/v1',
    modelName: 'embed-model',
    credentialAction: 'CLEAR' as const,
    dimensions: '1024',
    maxInputLength: '8192',
    maxBatchSize: '32',
    inputProcessingVersion: 'v2',
  }
}

describe('aiModelForm strict payload builder', () => {
  it('builds chat payload with chat-only fields and trims values', () => {
    const result = buildAiVersionPayload(chatForm(), { mode: 'create' })
    expect(result.error).toBeUndefined()
    expect(result.payload).toEqual({
      provider: 'OPENAI_COMPATIBLE',
      baseUrl: 'https://api.example.test/v1',
      modelName: 'chat-model',
      credentialAction: 'REPLACE',
      apiKey: 'placeholder-key',
      timeoutMs: 30000,
      maxRetries: 2,
      temperature: 0.3,
      maxOutputTokens: 4096,
      contextWindow: 128000,
      streamEnabled: false,
      reasoningCompat: 'NONE',
    })
    expect(result.payload).not.toHaveProperty('dimensions')
    expect(result.payload).not.toHaveProperty('maxInputLength')
  })

  it('builds embedding payload without chat-only fields or apiKey when clearing', () => {
    const result = buildAiVersionPayload(embeddingForm(), { mode: 'create' })
    expect(result.error).toBeUndefined()
    expect(result.payload).toEqual({
      provider: 'OPENAI_COMPATIBLE',
      baseUrl: 'http://127.0.0.1:8000/v1',
      modelName: 'embed-model',
      credentialAction: 'CLEAR',
      timeoutMs: 30000,
      maxRetries: 2,
      dimensions: 1024,
      maxInputLength: 8192,
      maxBatchSize: 32,
      outputDimensionsEnabled: false,
      inputProcessingVersion: 'v2',
    })
    expect(result.payload).not.toHaveProperty('apiKey')
    expect(result.payload).not.toHaveProperty('temperature')
    expect(result.payload).not.toHaveProperty('contextWindow')
  })

  it('keeps credentialAction KEEP without apiKey, but rejects baseUrl change or create-mode KEEP', () => {
    const form = chatForm()
    form.credentialAction = 'KEEP'
    const keep = buildAiVersionPayload(form, {
      mode: 'version',
      originalBaseUrl: 'https://api.example.test/v1',
    })
    expect(keep.error).toBeUndefined()
    expect(keep.payload?.apiKey).toBeUndefined()
    expect(keep.payload?.credentialAction).toBe('KEEP')

    expect(
      buildAiVersionPayload(form, {
        mode: 'version',
        originalBaseUrl: 'https://other.example.test/v1',
      }).error,
    ).toContain('重新授权凭据')
    expect(buildAiVersionPayload(form, { mode: 'create' }).error).toContain(
      '新建配置不能沿用旧凭据',
    )
  })

  it('validates required fields, credential, ranges and model-specific requirements', () => {
    const missingBase = chatForm()
    missingBase.baseUrl = ' '
    expect(buildAiVersionPayload(missingBase, { mode: 'create' }).error).toContain('baseUrl')

    const missingModel = chatForm()
    missingModel.modelName = ''
    expect(buildAiVersionPayload(missingModel, { mode: 'create' }).error).toContain('modelName')

    const missingKey = chatForm()
    missingKey.apiKey = ' '
    expect(buildAiVersionPayload(missingKey, { mode: 'create' }).error).toContain('新凭据')

    const missingContext = chatForm()
    missingContext.contextWindow = ''
    expect(buildAiVersionPayload(missingContext, { mode: 'create' }).error).toContain(
      'contextWindow',
    )

    const badTemp = chatForm()
    badTemp.temperature = '3'
    expect(buildAiVersionPayload(badTemp, { mode: 'create' }).error).toContain('temperature')

    const badTimeout = chatForm()
    badTimeout.timeoutMs = '100'
    expect(buildAiVersionPayload(badTimeout, { mode: 'create' }).error).toContain('超时时间')

    const missingDims = embeddingForm()
    missingDims.dimensions = ''
    expect(buildAiVersionPayload(missingDims, { mode: 'create' }).error).toContain('dimensions')

    const tooSmallDims = embeddingForm()
    tooSmallDims.dimensions = '64'
    expect(buildAiVersionPayload(tooSmallDims, { mode: 'create' }).error).toContain('128')

    const tooLargeDims = embeddingForm()
    tooLargeDims.dimensions = '8192'
    expect(buildAiVersionPayload(tooLargeDims, { mode: 'create' }).error).toContain('4096')

    const missingMaxInput = embeddingForm()
    missingMaxInput.maxInputLength = ''
    expect(buildAiVersionPayload(missingMaxInput, { mode: 'create' }).error).toContain(
      'maxInputLength',
    )

    const tooSmallMaxInput = embeddingForm()
    tooSmallMaxInput.maxInputLength = '100'
    expect(buildAiVersionPayload(tooSmallMaxInput, { mode: 'create' }).error).toContain('200')

    const badVersion = embeddingForm()
    badVersion.inputProcessingVersion = 'bad version!'
    expect(buildAiVersionPayload(badVersion, { mode: 'create' }).error).toContain(
      'inputProcessingVersion',
    )

    const longKey = chatForm()
    longKey.apiKey = 'x'.repeat(4097)
    expect(buildAiVersionPayload(longKey, { mode: 'create' }).error).toContain('4096')
  })

  it('omits optional blank numeric strings and resets sensitive state when populated', () => {
    const form = chatForm()
    form.timeoutMs = ' '
    form.maxRetries = ''
    const result = buildAiVersionPayload(form, { mode: 'create' })
    expect(result.error).toBeUndefined()
    expect(result.payload).not.toHaveProperty('timeoutMs')
    expect(result.payload).not.toHaveProperty('maxRetries')

    const version: AiModelVersion = {
      id: 'v1',
      versionNo: 1,
      status: 'DRAFT',
      provider: 'OPENAI_COMPATIBLE',
      baseUrl: 'http://127.0.0.1:9000/v1',
      modelName: 'embed-v1',
      credentialPresent: true,
      credentialMask: 'sk-****abcd',
      timeoutMs: 30000,
      maxRetries: 1,
      temperature: null,
      maxOutputTokens: null,
      contextWindow: null,
      streamEnabled: null,
      reasoningCompat: null,
      dimensions: 768,
      maxInputLength: 4096,
      maxBatchSize: 16,
      outputDimensionsEnabled: true,
      inputProcessingVersion: 'v1',
      embeddingSpaceId: 'space-1',
      testStatus: 'PASSED',
      testedAt: null,
      testDurationMs: null,
      observedDimensions: 768,
      observedModel: 'embed-v1',
      testFailureCategory: null,
      creator: 'admin',
      createTime: null,
      updater: null,
      updateTime: null,
    }
    const state = createDefaultAiModelForm('EMBEDDING')
    state.apiKey = 'stale-secret-placeholder'
    state.name = '保留名称'
    populateFormFromVersion(state, version, 'EMBEDDING')
    expect(state.apiKey).toBe('')
    expect(state.credentialAction).toBe('KEEP')
    expect(state.baseUrl).toBe(version.baseUrl)
    expect(state.dimensions).toBe('768')
    expect(state.outputDimensionsEnabled).toBe(true)

    const noCredential = { ...version, credentialPresent: false, credentialMask: null }
    populateFormFromVersion(state, noCredential, 'EMBEDDING')
    expect(state.credentialAction).toBe('REPLACE')
    expect(state.apiKey).toBe('')

    state.name = '保留名称'
    state.remark = '保留备注'
    populateFormFromVersion(state, null, 'EMBEDDING')
    expect(state.name).toBe('保留名称')
    expect(state.remark).toBe('保留备注')
    expect(state.apiKey).toBe('')
    expect(state.modelType).toBe('EMBEDDING')
  })
})

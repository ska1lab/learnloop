import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  activateAiModelVersionApi,
  createAiModelConfigApi,
  createAiModelVersionApi,
  deleteAiModelConfigApi,
  disableAiModelConfigApi,
  emergencyDisableAiModelApi,
  emergencyRestoreAiModelApi,
  listAiModelConfigsApi,
  listAiModelVersionsApi,
  testAiModelVersionApi,
  updateAiModelConfigMetaApi,
} from '@/api/aiModels'
import { useAuthStore } from '@/stores/auth'
import type { AiModelConfigList, AiModelConfigSummary, AiModelVersion } from '@/types/aiModel'
import { ApiError } from '@/utils/request'
import SystemAiModelsView from '@/views/SystemAiModelsView.vue'

vi.mock('@/api/aiModels', () => ({
  activateAiModelVersionApi: vi.fn(),
  createAiModelConfigApi: vi.fn(),
  createAiModelVersionApi: vi.fn(),
  deleteAiModelConfigApi: vi.fn(),
  disableAiModelConfigApi: vi.fn(),
  emergencyDisableAiModelApi: vi.fn(),
  emergencyRestoreAiModelApi: vi.fn(),
  listAiModelConfigsApi: vi.fn(),
  listAiModelVersionsApi: vi.fn(),
  testAiModelVersionApi: vi.fn(),
  updateAiModelConfigMetaApi: vi.fn(),
}))

function makeVersion(overrides: Partial<AiModelVersion> = {}): AiModelVersion {
  return {
    id: 'ver-1',
    versionNo: 1,
    status: 'DRAFT',
    provider: 'OPENAI_COMPATIBLE',
    baseUrl: 'http://127.0.0.1:9000/v1',
    modelName: 'chat-model-v1',
    credentialPresent: true,
    credentialMask: 'sk-****abcd',
    timeoutMs: 30000,
    maxRetries: 1,
    temperature: 0.2,
    maxOutputTokens: 2048,
    contextWindow: 128000,
    streamEnabled: false,
    reasoningCompat: 'NONE',
    dimensions: null,
    maxInputLength: null,
    maxBatchSize: null,
    outputDimensionsEnabled: null,
    inputProcessingVersion: null,
    embeddingSpaceId: null,
    testStatus: 'NOT_TESTED',
    testedAt: null,
    testDurationMs: null,
    observedDimensions: null,
    observedModel: null,
    testFailureCategory: null,
    creator: 'admin',
    createTime: null,
    updater: null,
    updateTime: null,
    ...overrides,
  }
}

function makeConfig(overrides: Partial<AiModelConfigSummary> = {}): AiModelConfigSummary {
  return {
    id: 'cfg-1',
    modelType: 'CHAT',
    name: '课程问答主模型',
    remark: '用于课程问答',
    activeVersionId: null,
    version: 3,
    createTime: null,
    updateTime: '2026-12-28T08:00:00Z',
    activeVersion: null,
    draftVersion: makeVersion(),
    ...overrides,
  }
}

function makeList(overrides: Partial<AiModelConfigList> = {}): AiModelConfigList {
  return {
    globalDisabled: false,
    globalVersion: 1,
    disabledAt: null,
    disabledBy: null,
    items: [makeConfig()],
    ...overrides,
  }
}

const ALL_PERMISSIONS = [
  'system:ai-model:list',
  'system:ai-model:query',
  'system:ai-model:create',
  'system:ai-model:update',
  'system:ai-model:delete',
  'system:ai-model:test',
  'system:ai-model:activate',
  'system:ai-model:disable',
  'system:ai-model:emergency-disable',
  'system:ai-model:emergency-restore',
]

function apiError(code: number, message: string, kind: 'business' | 'forbidden' = 'business') {
  return new ApiError({
    kind,
    code: kind === 'forbidden' ? 403 : code,
    businessCode: kind === 'forbidden' ? 403 : code,
    httpStatus: kind === 'forbidden' ? 403 : code === 300901 ? 409 : 400,
    message,
  })
}

async function flushAsync() {
  for (let i = 0; i < 4; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function byTestId<T extends HTMLElement = HTMLElement>(id: string): T {
  const el = document.querySelector<T>(`[data-testid="${id}"]`)
  if (!el) throw new Error(`Missing testid ${id}`)
  return el
}

function maybeTestId<T extends HTMLElement = HTMLElement>(id: string): T | null {
  return document.querySelector<T>(`[data-testid="${id}"]`)
}

function setInputValue(testId: string, value: string) {
  const input = byTestId<HTMLInputElement>(testId)
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
}

function click(testId: string) {
  byTestId<HTMLButtonElement>(testId).click()
}

describe('SystemAiModelsView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    localStorage.clear()
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(listAiModelConfigsApi).mockReset()
    vi.mocked(listAiModelVersionsApi).mockReset()
    vi.mocked(createAiModelConfigApi).mockReset()
    vi.mocked(updateAiModelConfigMetaApi).mockReset()
    vi.mocked(createAiModelVersionApi).mockReset()
    vi.mocked(testAiModelVersionApi).mockReset()
    vi.mocked(activateAiModelVersionApi).mockReset()
    vi.mocked(disableAiModelConfigApi).mockReset()
    vi.mocked(deleteAiModelConfigApi).mockReset()
    vi.mocked(emergencyDisableAiModelApi).mockReset()
    vi.mocked(emergencyRestoreAiModelApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountView(permissions: string[] = ALL_PERMISSIONS) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('admin-token', {
      id: '1',
      username: 'demo_admin',
      displayName: '独立管理员',
      realName: '独立管理员',
      role: 'admin',
      userType: 'admin',
      roles: ['admin'],
      permissions,
    })
    app = createApp(SystemAiModelsView)
    app.use(pinia)
    app.mount(container!)
    return auth
  }

  it('renders masked credentials and version metadata while hiding actions without permissions', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(
      makeList({
        items: [
          makeConfig({
            activeVersion: makeVersion({
              id: 'ver-active',
              versionNo: 1,
              status: 'ACTIVE',
              credentialMask: 'sk-****wxyz',
              testStatus: 'PASSED',
            }),
            draftVersion: makeVersion({
              id: 'ver-draft',
              versionNo: 2,
              credentialMask: 'sk-****1234',
              testStatus: 'FAILED',
              testFailureCategory: 'AUTHENTICATION',
              testedAt: '2026-12-28T01:00:00Z',
              observedModel: 'gpt-probe',
              observedDimensions: 1536,
            }),
          }),
        ],
      }),
    )
    mountView(['system:ai-model:list', 'system:ai-model:query'])
    await flushAsync()

    const text = document.body.textContent ?? ''
    expect(text).toContain('课程问答主模型')
    expect(text).toContain('sk-****wxyz')
    expect(text).toContain('sk-****1234')
    expect(text).toContain('gpt-probe')
    expect(text).toContain('认证失败')
    expect(byTestId('ai-config-card-cfg-1')).toBeTruthy()
    expect(maybeTestId('ai-create-btn')).toBeNull()
    expect(maybeTestId('ai-new-version-btn-cfg-1')).toBeNull()
    expect(maybeTestId('ai-test-btn-cfg-1')).toBeNull()
    expect(maybeTestId('ai-activate-btn-cfg-1')).toBeNull()
    expect(maybeTestId('ai-disable-btn-cfg-1')).toBeNull()
    expect(maybeTestId('ai-delete-btn-cfg-1')).toBeNull()
    expect(maybeTestId('ai-emergency-disable-btn')).toBeNull()
    expect(byTestId('ai-history-btn-cfg-1')).toBeTruthy()
  })

  it('shows forbidden state on 403 and clears data for forbidden action', async () => {
    vi.mocked(listAiModelConfigsApi).mockRejectedValueOnce(
      apiError(403, '仅独立管理员可访问模型配置', 'forbidden'),
    )
    mountView()
    await flushAsync()

    expect(byTestId('ai-forbidden-alert').textContent).toContain('仅独立管理员可访问模型配置')
    expect(maybeTestId('ai-config-list')).toBeNull()
    expect(maybeTestId('ai-create-btn')).toBeNull()

    vi.mocked(listAiModelConfigsApi).mockResolvedValueOnce(makeList())
    vi.mocked(emergencyDisableAiModelApi).mockRejectedValueOnce(
      apiError(403, '无权限', 'forbidden'),
    )
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    mountView()
    await flushAsync()
    click('ai-emergency-disable-btn')
    await flushAsync()
    click('ai-confirm-submit-btn')
    await flushAsync()
    expect(byTestId('ai-forbidden-alert')).toBeTruthy()
    expect(maybeTestId('ai-config-list')).toBeNull()
  })

  it('creates config with password credential, clears apiKey on close, and never persists it', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(makeList())
    vi.mocked(createAiModelConfigApi).mockResolvedValue(
      makeConfig({ id: 'cfg-new', name: '新模型' }),
    )
    mountView()
    await flushAsync()

    click('ai-create-btn')
    await flushAsync()
    setInputValue('ai-config-name-input', '新模型')
    setInputValue('ai-config-remark-input', ' 备注 ')
    setInputValue('ai-base-url-input', ' https://api.example.test/v1 ')
    setInputValue('ai-model-name-input', 'chat-x')
    setInputValue('ai-context-window-input', '128000')
    const apiKeyInput = byTestId<HTMLInputElement>('ai-api-key-input')
    expect(apiKeyInput.type).toBe('password')
    setInputValue('ai-api-key-input', 'placeholder-secret-key')
    byTestId('ai-version-form').dispatchEvent(
      new Event('submit', { bubbles: true, cancelable: true }),
    )
    await flushAsync()

    expect(createAiModelConfigApi).toHaveBeenCalledTimes(1)
    const payload = vi.mocked(createAiModelConfigApi).mock.calls[0]![0]
    expect(payload).toMatchObject({
      modelType: 'CHAT',
      name: '新模型',
      remark: '备注',
      baseUrl: 'https://api.example.test/v1',
      modelName: 'chat-x',
      credentialAction: 'REPLACE',
      apiKey: 'placeholder-secret-key',
      contextWindow: 128000,
      provider: 'OPENAI_COMPATIBLE',
    })
    expect(payload).not.toHaveProperty('dimensions')
    expect(byTestId('ai-notice-alert').textContent).toContain('新模型')
    expect(document.body.textContent).not.toContain('placeholder-secret-key')
    expect(JSON.stringify(localStorage)).not.toContain('placeholder-secret-key')
    expect(document.body.innerHTML).not.toContain('placeholder-secret-key')

    click('ai-create-btn')
    await flushAsync()
    expect(byTestId<HTMLInputElement>('ai-api-key-input').value).toBe('')
    setInputValue('ai-api-key-input', 'second-placeholder')
    click('ai-sheet-cancel-btn')
    await flushAsync()
    expect(document.body.textContent).not.toContain('second-placeholder')
    click('ai-create-btn')
    await flushAsync()
    expect(byTestId<HTMLInputElement>('ai-api-key-input').value).toBe('')
    expect(document.body.innerHTML).not.toContain('second-placeholder')
  })

  it('forces credential action replacement when base URL changes and sends strict embedding version fields', async () => {
    const embedding = makeConfig({
      id: 'cfg-emb',
      modelType: 'EMBEDDING',
      name: '向量模型',
      draftVersion: makeVersion({
        id: 'ver-emb',
        versionNo: 4,
        baseUrl: 'http://127.0.0.1:9000/v1',
        modelName: 'embed-v1',
        dimensions: 1024,
        maxInputLength: 4096,
        maxBatchSize: 16,
        outputDimensionsEnabled: true,
        inputProcessingVersion: 'v1',
      }),
    })
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(makeList({ items: [embedding] }))
    vi.mocked(createAiModelVersionApi).mockResolvedValue(embedding)
    mountView()
    await flushAsync()

    click('ai-new-version-btn-cfg-emb')
    await flushAsync()
    const keepRadio = byTestId('ai-credential-action-KEEP')
    expect(keepRadio).toBeTruthy()
    expect(document.body.textContent).toContain('sk-****abcd')
    expect(byTestId('ai-embedding-fields')).toBeTruthy()
    expect(maybeTestId('ai-chat-fields')).toBeNull()

    setInputValue('ai-base-url-input', 'http://127.0.0.1:9001/v1')
    await flushAsync()
    expect(byTestId<HTMLInputElement>('ai-api-key-input').type).toBe('password')
    setInputValue('ai-api-key-input', 'new-placeholder-key')
    byTestId('ai-version-form').dispatchEvent(
      new Event('submit', { bubbles: true, cancelable: true }),
    )
    await flushAsync()

    const payload = vi.mocked(createAiModelVersionApi).mock.calls[0]![1]
    expect(payload).toMatchObject({
      expectedConfigVersion: 3,
      baseUrl: 'http://127.0.0.1:9001/v1',
      modelName: 'embed-v1',
      credentialAction: 'REPLACE',
      apiKey: 'new-placeholder-key',
      dimensions: 1024,
      maxInputLength: 4096,
      maxBatchSize: 16,
      outputDimensionsEnabled: true,
      inputProcessingVersion: 'v1',
    })
    expect(payload).not.toHaveProperty('temperature')
    expect(payload).not.toHaveProperty('contextWindow')
    expect(payload).not.toHaveProperty('streamEnabled')
  })

  it('runs connectivity test with unique idempotency keys and displays test details', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(makeList())
    vi.mocked(testAiModelVersionApi).mockResolvedValue({
      configId: 'cfg-1',
      versionNo: 1,
      testStatus: 'PASSED',
      failureCategory: null,
      durationMs: 321,
      observedModel: 'gpt-test-observed',
      observedDimensions: 1536,
      retryCount: 0,
      httpStatus: 200,
      traceId: 'trace-xyz',
    })
    mountView()
    await flushAsync()

    click('ai-test-btn-cfg-1')
    await flushAsync()

    expect(testAiModelVersionApi).toHaveBeenCalledTimes(1)
    const [id, versionNo, key] = vi.mocked(testAiModelVersionApi).mock.calls[0]!
    expect(id).toBe('cfg-1')
    expect(versionNo).toBe(1)
    expect(key).toBeTruthy()
    expect(byTestId('ai-notice-alert').textContent).toContain('gpt-test-observed')
    expect(byTestId('ai-test-result-cfg-1').textContent).toContain('trace-xyz')
    expect(byTestId('ai-test-result-cfg-1').textContent).toContain('1536')
    expect(byTestId('ai-test-result-cfg-1').textContent).toContain('321')
  })

  it('reuses connectivity idempotency key after uncertain timeout but rotates it after a definitive result', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(makeList())
    vi.mocked(testAiModelVersionApi)
      .mockRejectedValueOnce(new ApiError({ kind: 'timeout', code: null, message: '请求超时' }))
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300903,
          businessCode: 300903,
          httpStatus: 409,
          message: '测试仍在执行中',
        }),
      )
      .mockResolvedValueOnce({
        configId: 'cfg-1',
        versionNo: 1,
        testStatus: 'FAILED',
        failureCategory: 'TIMEOUT',
        durationMs: 100,
        observedModel: null,
        observedDimensions: null,
        retryCount: 0,
        httpStatus: null,
        traceId: 'trace-recovered',
      })
      .mockResolvedValueOnce({
        configId: 'cfg-1',
        versionNo: 1,
        testStatus: 'PASSED',
        failureCategory: null,
        durationMs: 200,
        observedModel: 'gpt-test',
        observedDimensions: null,
        retryCount: 0,
        httpStatus: 200,
        traceId: 'trace-new',
      })
    mountView()
    await flushAsync()

    click('ai-test-btn-cfg-1')
    await flushAsync()
    expect(byTestId('ai-action-error').textContent).toContain('超时')

    click('ai-test-btn-cfg-1')
    await flushAsync()
    expect(byTestId('ai-action-error').textContent).toContain('相同测试请求正在执行中')

    click('ai-test-btn-cfg-1')
    await flushAsync()
    expect(testAiModelVersionApi).toHaveBeenCalledTimes(3)
    const firstKey = vi.mocked(testAiModelVersionApi).mock.calls[0]![2]
    expect(vi.mocked(testAiModelVersionApi).mock.calls[1]![2]).toBe(firstKey)
    expect(vi.mocked(testAiModelVersionApi).mock.calls[2]![2]).toBe(firstKey)

    click('ai-test-btn-cfg-1')
    await flushAsync()
    expect(testAiModelVersionApi).toHaveBeenCalledTimes(4)
    expect(vi.mocked(testAiModelVersionApi).mock.calls[3]![2]).not.toBe(firstKey)
  })

  it('does not refresh or show notices when the component unmounts during sheet submit', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(makeList())
    let resolveCreate!: (value: AiModelConfigSummary) => void
    const pending = new Promise<AiModelConfigSummary>((resolve) => {
      resolveCreate = resolve
    })
    vi.mocked(createAiModelConfigApi).mockReturnValue(pending)
    mountView()
    await flushAsync()
    const callsBefore = vi.mocked(listAiModelConfigsApi).mock.calls.length

    click('ai-create-btn')
    await flushAsync()
    setInputValue('ai-config-name-input', '卸载中的模型')
    setInputValue('ai-base-url-input', 'https://api.example.test/v1')
    setInputValue('ai-model-name-input', 'chat-x')
    setInputValue('ai-context-window-input', '128000')
    setInputValue('ai-api-key-input', 'unmount-placeholder-key')
    byTestId('ai-version-form').dispatchEvent(
      new Event('submit', { bubbles: true, cancelable: true }),
    )
    await flushAsync()
    expect(createAiModelConfigApi).toHaveBeenCalledTimes(1)

    app?.unmount()
    app = null
    resolveCreate(makeConfig({ name: '卸载中的模型' }))
    await flushAsync()
    expect(listAiModelConfigsApi).toHaveBeenCalledTimes(callsBefore)
    expect(document.body.textContent).not.toContain('已新增模型配置')
  })

  it('requires space-change confirmation on 300202, reports 300201, and refreshes on 300901', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(
      makeList({
        items: [
          makeConfig({
            activeVersion: makeVersion({ id: 'ver-active', versionNo: 2, status: 'ACTIVE' }),
            draftVersion: makeVersion({ testStatus: 'PASSED' }),
          }),
        ],
      }),
    )
    vi.mocked(activateAiModelVersionApi)
      .mockRejectedValueOnce(apiError(300202, '需确认切换向量空间'))
      .mockResolvedValueOnce(makeConfig())
    mountView()
    await flushAsync()

    click('ai-activate-btn-cfg-1')
    await flushAsync()
    click('ai-confirm-submit-btn')
    await flushAsync()

    expect(vi.mocked(activateAiModelVersionApi).mock.calls[0]).toEqual([
      'cfg-1',
      1,
      { expectedConfigVersion: 3, confirmed: true },
    ])
    expect(byTestId('ai-confirm-dialog').textContent).toContain('切换 Embedding 向量空间')
    click('ai-confirm-submit-btn')
    await flushAsync()
    expect(vi.mocked(activateAiModelVersionApi).mock.calls[1]).toEqual([
      'cfg-1',
      1,
      { expectedConfigVersion: 3, confirmed: true, confirmSpaceChange: true },
    ])
    expect(byTestId('ai-notice-alert').textContent).toContain('已切换向量空间并启用')

    vi.mocked(activateAiModelVersionApi).mockRejectedValueOnce(apiError(300201, '暂不支持重建'))
    click('ai-activate-btn-cfg-1')
    await flushAsync()
    click('ai-confirm-submit-btn')
    await flushAsync()
    expect(byTestId('ai-confirm-error').textContent).toContain('300201')

    click('ai-confirm-cancel-btn')
    await flushAsync()
    const listCallsBefore = vi.mocked(listAiModelConfigsApi).mock.calls.length
    vi.mocked(disableAiModelConfigApi).mockRejectedValueOnce(apiError(300901, '冲突'))
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(
      makeList({
        items: [
          makeConfig({
            activeVersion: makeVersion({ status: 'ACTIVE', versionNo: 2 }),
            draftVersion: null,
          }),
        ],
      }),
    )
    click('ai-disable-btn-cfg-1')
    await flushAsync()
    click('ai-confirm-submit-btn')
    await flushAsync()
    expect(byTestId('ai-action-error').textContent).toContain('300901')
    expect(vi.mocked(listAiModelConfigsApi).mock.calls.length).toBeGreaterThan(listCallsBefore)
  })

  it('supports emergency disable/restore with expectedGlobalVersion and read-only history', async () => {
    vi.mocked(listAiModelConfigsApi).mockResolvedValueOnce(
      makeList({
        globalDisabled: true,
        globalVersion: 7,
        disabledAt: '2026-12-28T02:00:00Z',
        disabledBy: 'admin',
      }),
    )
    vi.mocked(emergencyRestoreAiModelApi).mockResolvedValue(
      makeList({ globalDisabled: false, globalVersion: 8 }),
    )
    vi.mocked(listAiModelConfigsApi).mockResolvedValue(
      makeList({ globalDisabled: false, globalVersion: 8 }),
    )
    mountView()
    await flushAsync()

    expect(byTestId('ai-global-disabled-alert').textContent).toContain('全局模型能力已紧急停用')
    expect(maybeTestId('ai-emergency-disable-btn')).toBeNull()
    expect(byTestId<HTMLButtonElement>('ai-test-btn-cfg-1').disabled).toBe(true)
    click('ai-emergency-restore-btn')
    await flushAsync()
    click('ai-confirm-submit-btn')
    await flushAsync()
    expect(emergencyRestoreAiModelApi).toHaveBeenCalledWith(7)

    vi.mocked(listAiModelVersionsApi).mockResolvedValue([
      makeVersion({ versionNo: 2, status: 'DRAFT' }),
      makeVersion({ versionNo: 1, status: 'ACTIVE' }),
    ])
    click('ai-history-btn-cfg-1')
    await flushAsync()
    expect(listAiModelVersionsApi).toHaveBeenCalledWith('cfg-1')
    expect(byTestId('ai-history-list').textContent).toContain('草稿')
    expect(byTestId('ai-history-list').textContent).toContain('生效中')
  })
})

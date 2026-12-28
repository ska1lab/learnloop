import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  activateAiModelVersionApi,
  createAiModelConfigApi,
  createAiModelVersionApi,
  deleteAiModelConfigApi,
  disableAiModelConfigApi,
  emergencyDisableAiModelApi,
  emergencyRestoreAiModelApi,
  getAiModelConfigApi,
  listAiModelConfigsApi,
  listAiModelVersionsApi,
  testAiModelVersionApi,
  updateAiModelConfigMetaApi,
} from '@/api/aiModels'
import { request, requestRaw } from '@/utils/request'

vi.mock('@/utils/request', () => ({
  request: vi.fn(),
  requestRaw: vi.fn(),
}))

describe('aiModels api wrappers', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(request).mockResolvedValue({} as never)
    vi.mocked(requestRaw).mockResolvedValue({ code: 0, data: null, msg: '', success: true })
  })

  it('lists configs with optional modelType filter and encoded id paths', async () => {
    const signal = new AbortController().signal
    await listAiModelConfigsApi('CHAT', signal)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models',
      method: 'GET',
      params: { modelType: 'CHAT' },
      signal,
    })

    await listAiModelConfigsApi()
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models',
      method: 'GET',
      params: undefined,
      signal: undefined,
    })

    await getAiModelConfigApi('cfg/1', signal)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1',
      method: 'GET',
      signal,
    })

    await listAiModelVersionsApi('cfg/1', signal)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1/versions',
      method: 'GET',
      signal,
    })
  })

  it('sends create/meta/version payloads on expected endpoints', async () => {
    const createPayload = {
      modelType: 'EMBEDDING' as const,
      name: '测试向量模型',
      baseUrl: 'http://127.0.0.1:9999/v1',
      modelName: 'embed-test',
      credentialAction: 'REPLACE' as const,
      apiKey: 'placeholder-key',
      dimensions: 1024,
      maxInputLength: 2048,
    }
    await createAiModelConfigApi(createPayload)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models',
      method: 'POST',
      data: createPayload,
    })

    const metaPayload = { expectedConfigVersion: 2, name: '新名称', remark: '备注' }
    await updateAiModelConfigMetaApi('cfg/1', metaPayload)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1',
      method: 'PATCH',
      data: metaPayload,
    })

    const versionPayload = {
      expectedConfigVersion: 2,
      baseUrl: 'http://127.0.0.1:9999/v1',
      modelName: 'chat-test',
      credentialAction: 'KEEP' as const,
      contextWindow: 128000,
    }
    await createAiModelVersionApi('cfg/1', versionPayload)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1/versions',
      method: 'POST',
      data: versionPayload,
    })
  })

  it('sends idempotency key for test and expected version for activate/disable', async () => {
    await testAiModelVersionApi('cfg/1', 3, 'test-key-123')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1/versions/3/test',
      method: 'POST',
      headers: { 'Idempotency-Key': 'test-key-123' },
      data: {},
    })

    await activateAiModelVersionApi('cfg/1', 3, {
      expectedConfigVersion: 5,
      confirmed: true,
      confirmSpaceChange: true,
    })
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1/versions/3/activate',
      method: 'POST',
      data: { expectedConfigVersion: 5, confirmed: true, confirmSpaceChange: true },
    })

    await disableAiModelConfigApi('cfg/1', 5)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1/disable',
      method: 'POST',
      data: { expectedConfigVersion: 5 },
    })
  })

  it('deletes with expectedConfigVersion query and unwraps nullable CommonResult', async () => {
    await expect(deleteAiModelConfigApi('cfg/1', 7)).resolves.toBeNull()
    expect(requestRaw).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/cfg%2F1',
      method: 'DELETE',
      params: { expectedConfigVersion: 7 },
    })
  })

  it('sends emergency disable and confirmed restore payloads', async () => {
    await emergencyDisableAiModelApi()
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/emergency-disable',
      method: 'POST',
      data: {},
    })

    await emergencyRestoreAiModelApi(9)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/system/ai-models/emergency-restore',
      method: 'POST',
      data: { expectedGlobalVersion: 9, confirmed: true },
    })
  })
})

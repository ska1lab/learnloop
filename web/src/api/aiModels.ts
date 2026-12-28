import type {
  ActivateAiModelVersionPayload,
  AiModelConfigDetail,
  AiModelConfigList,
  AiModelTestResult,
  AiModelType,
  AiModelVersion,
  CreateAiModelConfigPayload,
  CreateAiModelConfigVersionPayload,
  UpdateAiModelConfigMetaPayload,
} from '@/types/aiModel'
import { request, requestRaw } from '@/utils/request'

const BASE_PATH = '/api/web/system/ai-models'

export function listAiModelConfigsApi(
  modelType?: AiModelType,
  signal?: AbortSignal,
): Promise<AiModelConfigList> {
  return request<AiModelConfigList>({
    url: BASE_PATH,
    method: 'GET',
    params: modelType ? { modelType } : undefined,
    signal,
  })
}

export function getAiModelConfigApi(
  id: string,
  signal?: AbortSignal,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}`,
    method: 'GET',
    signal,
  })
}

export function listAiModelVersionsApi(
  id: string,
  signal?: AbortSignal,
): Promise<AiModelVersion[]> {
  return request<AiModelVersion[]>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}/versions`,
    method: 'GET',
    signal,
  })
}

export function createAiModelConfigApi(
  payload: CreateAiModelConfigPayload,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: BASE_PATH,
    method: 'POST',
    data: payload,
  })
}

export function updateAiModelConfigMetaApi(
  id: string,
  payload: UpdateAiModelConfigMetaPayload,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}`,
    method: 'PATCH',
    data: payload,
  })
}

export function createAiModelVersionApi(
  id: string,
  payload: CreateAiModelConfigVersionPayload,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}/versions`,
    method: 'POST',
    data: payload,
  })
}

export function testAiModelVersionApi(
  id: string,
  versionNo: number,
  idempotencyKey: string,
): Promise<AiModelTestResult> {
  return request<AiModelTestResult>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}/versions/${versionNo}/test`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    data: {},
  })
}

export function activateAiModelVersionApi(
  id: string,
  versionNo: number,
  payload: ActivateAiModelVersionPayload,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}/versions/${versionNo}/activate`,
    method: 'POST',
    data: payload,
  })
}

export function deleteAiModelConfigApi(id: string, expectedConfigVersion: number): Promise<null> {
  return requestRaw<null>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}`,
    method: 'DELETE',
    params: { expectedConfigVersion },
  }).then((result) => result.data)
}

export function disableAiModelConfigApi(
  id: string,
  expectedConfigVersion: number,
): Promise<AiModelConfigDetail> {
  return request<AiModelConfigDetail>({
    url: `${BASE_PATH}/${encodeURIComponent(id)}/disable`,
    method: 'POST',
    data: { expectedConfigVersion },
  })
}

export function emergencyDisableAiModelApi(): Promise<AiModelConfigList> {
  return request<AiModelConfigList>({
    url: `${BASE_PATH}/emergency-disable`,
    method: 'POST',
    data: {},
  })
}

export function emergencyRestoreAiModelApi(
  expectedGlobalVersion: number,
): Promise<AiModelConfigList> {
  return request<AiModelConfigList>({
    url: `${BASE_PATH}/emergency-restore`,
    method: 'POST',
    data: { expectedGlobalVersion, confirmed: true },
  })
}

import type { AiAdminRebuildResult, AiRuntimeOverview } from '@/types/aiMonitoring'
import { request } from '@/utils/request'

const BASE_PATH = '/api/web/system/ai-monitoring'

export function fetchAiRuntimeOverviewApi(signal?: AbortSignal): Promise<AiRuntimeOverview> {
  return request<AiRuntimeOverview>({
    url: `${BASE_PATH}/overview`,
    method: 'GET',
    signal,
  })
}

export function triggerAdminCourseRebuildApi(
  courseId: string,
  idempotencyKey: string,
): Promise<AiAdminRebuildResult> {
  return request<AiAdminRebuildResult>({
    url: `${BASE_PATH}/courses/${encodeURIComponent(courseId)}/rebuild`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

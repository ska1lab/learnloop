// @vitest-environment node
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  createMobileQaConversationApi,
  deleteMobileQaConversationApi,
  fetchMobileQaCitationApi,
  fetchMobileQaTurnApi,
  listMobileQaConversationsApi,
  submitMobileQaFeedbackApi,
  submitMobileQaTurnApi,
  withdrawMobileQaFeedbackApi,
} from '@/api/qa'
import { http, httpRaw } from '@/http/http'

vi.mock('@/http/http', () => ({ http: vi.fn(), httpRaw: vi.fn() }))
const mockedHttp = vi.mocked(http)
const mockedRaw = vi.mocked(httpRaw)

describe('mobile qa api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockedHttp.mockResolvedValue({} as any)
    mockedRaw.mockResolvedValue({ code: 0, data: null, msg: '', success: true })
  })

  it('uses mobile endpoints, encoded ids and Idempotency-Key headers', async () => {
    await listMobileQaConversationsApi('10', { keyword: ' 索引 ', pageNo: 2, pageSize: 10 })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/10/conversations',
      method: 'GET',
      query: { keyword: '索引', pageNo: 2, pageSize: 10 },
      hideErrorToast: true,
    })
    await createMobileQaConversationApi('10', { question: 'q', scope: { type: 'ALL_COURSE' } }, 'key-1')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/10/conversations',
      method: 'POST',
      header: { 'Idempotency-Key': 'key-1' },
      data: { question: 'q', scope: { type: 'ALL_COURSE' } },
      hideErrorToast: true,
    })
    await submitMobileQaTurnApi('10', '20', '追问', 'key-2')
    expect(mockedHttp).toHaveBeenLastCalledWith(expect.objectContaining({
      url: '/api/mobile/courses/10/conversations/20/turns',
      method: 'POST',
      header: { 'Idempotency-Key': 'key-2' },
    }))
  })

  it('deletes via raw request and asks citations only by citationId', async () => {
    await deleteMobileQaConversationApi('10', '20')
    expect(mockedRaw).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/10/conversations/20',
      method: 'DELETE',
      hideErrorToast: true,
    })
    await fetchMobileQaCitationApi('10', '20', '30', '40', 'NEXT')
    expect(mockedHttp).toHaveBeenLastCalledWith(expect.objectContaining({
      url: '/api/mobile/courses/10/conversations/20/turns/30/citations/40',
      method: 'GET',
      query: { expand: 'NEXT' },
    }))
    const controller = new AbortController()
    await fetchMobileQaTurnApi('10', '20', '30', controller.signal)
    expect(mockedHttp).toHaveBeenLastCalledWith(expect.objectContaining({
      url: '/api/mobile/courses/10/conversations/20/turns/30',
      cancelSignal: controller.signal,
    }))
  })

  it('submits and withdraws feedback via mobile turn feedback endpoints', async () => {
    await submitMobileQaFeedbackApi('10', '20', '30', {
      rating: 'UNHELPFUL',
      reasonCode: 'FALSE_REFUSAL',
      comment: '讲义有相关定义',
    })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/10/conversations/20/turns/30/feedback',
      method: 'PUT',
      data: { rating: 'UNHELPFUL', reasonCode: 'FALSE_REFUSAL', comment: '讲义有相关定义' },
      hideErrorToast: true,
    })

    await withdrawMobileQaFeedbackApi('10', '20', '30')
    expect(mockedRaw).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/10/conversations/20/turns/30/feedback',
      method: 'DELETE',
      hideErrorToast: true,
    })
  })
})

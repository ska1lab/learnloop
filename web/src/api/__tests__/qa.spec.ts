import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  createQaConversationApi,
  deleteQaConversationApi,
  fetchQaCitationApi,
  fetchQaTurnApi,
  listQaConversationsApi,
  runQaRetrievalTestApi,
  submitQaTurnApi,
} from '@/api/qa'
import { request, requestRaw } from '@/utils/request'

vi.mock('@/utils/request', () => ({
  request: vi.fn(),
  requestRaw: vi.fn(),
}))

describe('web qa api wrappers', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(request).mockResolvedValue({} as never)
    vi.mocked(requestRaw).mockResolvedValue({ code: 0, data: null, msg: '', success: true })
  })

  it('lists conversations with sanitized query and encoded course id', async () => {
    await listQaConversationsApi('c/1', { keyword: '  索引  ', pageNo: 1, pageSize: 20 })
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/c%2F1/conversations',
      method: 'GET',
      params: { keyword: '索引', pageNo: 1, pageSize: 20 },
      signal: undefined,
    })
  })

  it('creates conversation and turn with required Idempotency-Key headers', async () => {
    await createQaConversationApi('10', { question: 'q', scope: { type: 'ALL_COURSE' } }, 'key-1')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/conversations',
      method: 'POST',
      headers: { 'Idempotency-Key': 'key-1' },
      data: { question: 'q', scope: { type: 'ALL_COURSE' } },
      signal: undefined,
    })
    await submitQaTurnApi('10', '20', '追问', 'key-2')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/conversations/20/turns',
      method: 'POST',
      headers: { 'Idempotency-Key': 'key-2' },
      data: { question: '追问' },
      signal: undefined,
    })
  })

  it('uses raw request for delete null data and citationId-only citation request', async () => {
    await deleteQaConversationApi('10', '20')
    expect(requestRaw).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/conversations/20',
      method: 'DELETE',
    })
    await fetchQaCitationApi('10', '20', '30', '40', 'PREV')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/conversations/20/turns/30/citations/40',
      method: 'GET',
      params: { expand: 'PREV' },
      signal: undefined,
    })
  })

  it('fetches turn and runs teacher retrieval diagnostic endpoint', async () => {
    await fetchQaTurnApi('10', '20', '30')
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({
        url: '/api/web/courses/10/conversations/20/turns/30',
        method: 'GET',
      }),
    )
    await runQaRetrievalTestApi('10', {
      question: 'q',
      scope: { type: 'KNOWLEDGE_POINT', knowledgePointId: '7' },
    })
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({
        url: '/api/web/courses/10/retrieval-tests',
        method: 'POST',
        data: { question: 'q', scope: { type: 'KNOWLEDGE_POINT', knowledgePointId: '7' } },
      }),
    )
  })
})

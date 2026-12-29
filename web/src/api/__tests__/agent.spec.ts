import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  confirmAgentDraftApi,
  generateAgentTaskDraftApi,
  regenerateAgentTaskDraftApi,
  rejectAgentDraftApi,
} from '@/api/agent'

const requestMock = vi.fn()
vi.mock('@/utils/request', () => ({
  request: (...args: unknown[]) => requestMock(...args),
}))

describe('agent api', () => {
  beforeEach(() => {
    requestMock.mockReset()
    requestMock.mockResolvedValue({})
  })

  it('calls teacher task generation and draft decision endpoints', async () => {
    await generateAgentTaskDraftApi('10', { pointId: '5', requirement: '预习' })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/task-generations',
      method: 'POST',
      data: { pointId: '5', requirement: '预习' },
    })

    await confirmAgentDraftApi('10', '31', { title: 't', instructions: 'i' })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/drafts/31/confirm',
      method: 'POST',
      data: { title: 't', instructions: 'i' },
    })

    await rejectAgentDraftApi('10', '31')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/drafts/31/reject',
      method: 'POST',
    })

    await regenerateAgentTaskDraftApi('10', '31')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/drafts/31/regenerate',
      method: 'POST',
    })
  })
})

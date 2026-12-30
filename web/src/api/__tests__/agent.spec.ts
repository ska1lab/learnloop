import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  confirmAgentDraftApi,
  confirmAgentFeedbackDraftApi,
  confirmClassSummaryDraftApi,
  fetchClassSummaryStateApi,
  fetchCourseAgentSettingApi,
  generateAgentFeedbackDraftApi,
  generateAgentTaskDraftApi,
  generateClassSummaryDraftApi,
  regenerateAgentFeedbackDraftApi,
  regenerateAgentTaskDraftApi,
  regenerateClassSummaryDraftApi,
  rejectAgentDraftApi,
  rejectAgentFeedbackDraftApi,
  rejectClassSummaryDraftApi,
  updateCourseAgentSettingApi,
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

  it('calls single-submission feedback draft endpoints', async () => {
    await generateAgentFeedbackDraftApi('10', { taskId: '20', submissionId: '301' })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/feedback-generations',
      method: 'POST',
      data: { taskId: '20', submissionId: '301' },
    })

    await confirmAgentFeedbackDraftApi('10', '501', { score: 88, feedback: '继续完善' })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/feedback-drafts/501/confirm',
      method: 'POST',
      data: { score: 88, feedback: '继续完善' },
    })

    await rejectAgentFeedbackDraftApi('10', '501')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/feedback-drafts/501/reject',
      method: 'POST',
    })

    await regenerateAgentFeedbackDraftApi('10', '501')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/feedback-drafts/501/regenerate',
      method: 'POST',
    })
  })

  it('calls class summary and course AI setting endpoints', async () => {
    await fetchCourseAgentSettingApi('10')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/settings',
      method: 'GET',
    })
    await updateCourseAgentSettingApi('10', { enabled: false, version: 0 })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/settings',
      method: 'PUT',
      data: { enabled: false, version: 0 },
    })
    await fetchClassSummaryStateApi('10')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/class-summary',
      method: 'GET',
    })
    await generateClassSummaryDraftApi('10')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/class-summary-generations',
      method: 'POST',
    })
    await confirmClassSummaryDraftApi('10', '9', { summary: '确认摘要' })
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/class-summary-drafts/9/confirm',
      method: 'POST',
      data: { summary: '确认摘要' },
    })
    await rejectClassSummaryDraftApi('10', '9')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/class-summary-drafts/9/reject',
      method: 'POST',
    })
    await regenerateClassSummaryDraftApi('10', '9')
    expect(requestMock).toHaveBeenLastCalledWith({
      url: '/api/web/courses/10/agent/class-summary-drafts/9/regenerate',
      method: 'POST',
    })
  })
})

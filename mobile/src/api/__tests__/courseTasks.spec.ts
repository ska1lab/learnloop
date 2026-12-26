// @vitest-environment node
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  fetchMobileCourseTasksApi,
  fetchMobileTaskDetailApi,
  fetchMobileTaskProgressEventsApi,
  fetchMobileTaskTodoApi,
  formatTaskProgressState,
  formatTaskScope,
  isCompletedTaskState,
  isOverdueTaskState,
  reportMobileTaskViewApi,
  updateMobileTaskCompletionApi,
} from '@/api/courseTasks'
import { http } from '@/http/http'

vi.mock('@/http/http', () => ({
  http: vi.fn(),
}))

const mockedHttp = vi.mocked(http)

describe('mobile course task api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockedHttp.mockResolvedValue({} as any)
  })

  it('requests todo and course task list with optional filters', async () => {
    await fetchMobileTaskTodoApi()
    expect(mockedHttp).toHaveBeenCalledWith({
      url: '/api/mobile/tasks/todo',
      method: 'GET',
      hideErrorToast: true,
    })

    await fetchMobileCourseTasksApi('101')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks',
      method: 'GET',
      query: {},
      hideErrorToast: true,
    })

    await fetchMobileCourseTasksApi('101', { scope: 'HISTORICAL', completion: 'INCOMPLETE', due: 'OVERDUE' })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks',
      method: 'GET',
      query: { scope: 'HISTORICAL', completion: 'INCOMPLETE', due: 'OVERDUE' },
      hideErrorToast: true,
    })
  })

  it('requests detail, explicit view, completion and progress events', async () => {
    await fetchMobileTaskDetailApi('101', '9')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks/9',
      method: 'GET',
      hideErrorToast: true,
    })

    await reportMobileTaskViewApi('101', '9')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks/9/views',
      method: 'POST',
      hideErrorToast: true,
      idempotentRetry: true,
    })

    await updateMobileTaskCompletionApi('101', '9', { completed: true, progressVersion: 1 })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks/9/completion',
      method: 'PUT',
      data: { completed: true, progressVersion: 1 },
      hideErrorToast: true,
      idempotentRetry: true,
    })

    await fetchMobileTaskProgressEventsApi('101', '9')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/tasks/9/progress-events',
      method: 'GET',
      hideErrorToast: true,
    })
  })

  it('maps task labels and states', () => {
    expect(formatTaskScope('REQUIRED')).toBe('必做')
    expect(formatTaskScope('OPTIONAL')).toBe('选做')
    expect(formatTaskScope('HISTORICAL')).toBe('历史补学')
    expect(formatTaskProgressState('NOT_STARTED')).toBe('未开始')
    expect(formatTaskProgressState('PENDING')).toBe('已查看待完成')
    expect(formatTaskProgressState('OVERDUE')).toBe('已逾期')
    expect(formatTaskProgressState('OVERDUE_COMPLETED')).toBe('逾期完成')
    expect(formatTaskProgressState('INCOMPLETE')).toBe('未完成')
    expect(isOverdueTaskState('OVERDUE')).toBe(true)
    expect(isOverdueTaskState('OVERDUE_COMPLETED')).toBe(true)
    expect(isOverdueTaskState('COMPLETED')).toBe(false)
    expect(isCompletedTaskState('OVERDUE_COMPLETED')).toBe(true)
    expect(isCompletedTaskState('INCOMPLETE')).toBe(false)
  })
})

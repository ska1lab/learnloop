// @vitest-environment node
import type {
  MobileTaskDetail,
  MobileTaskList,
  MobileTaskProgress,
  MobileTaskSubmissionResult,
  MobileTaskSummary,
  MobileTaskTodo,
} from '@/api/courseTasks'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as taskApi from '@/api/courseTasks'
import { createHttpError } from '@/http/tools/enum'
import { useMobileTasksStore } from '@/store/mobileTasks'

vi.mock('@/api/courseTasks', () => ({
  fetchMobileTaskTodoApi: vi.fn(),
  fetchMobileCourseTasksApi: vi.fn(),
  fetchMobileTaskDetailApi: vi.fn(),
  reportMobileTaskViewApi: vi.fn(),
  updateMobileTaskCompletionApi: vi.fn(),
  submitMobileTaskSubmissionApi: vi.fn(),
  fetchMobileTaskProgressEventsApi: vi.fn(),
}))

const mockedTodo = vi.mocked(taskApi.fetchMobileTaskTodoApi)
const mockedList = vi.mocked(taskApi.fetchMobileCourseTasksApi)
const mockedDetail = vi.mocked(taskApi.fetchMobileTaskDetailApi)
const mockedReportView = vi.mocked(taskApi.reportMobileTaskViewApi)
const mockedCompletion = vi.mocked(taskApi.updateMobileTaskCompletionApi)
const mockedSubmission = vi.mocked(taskApi.submitMobileTaskSubmissionApi)
const mockedEvents = vi.mocked(taskApi.fetchMobileTaskProgressEventsApi)

function delayView() {
  let release!: () => void
  mockedReportView.mockImplementationOnce(async () => {
    await new Promise<void>((resolve) => {
      release = resolve
    })
    return { firstViewedAt: '2026-12-28T10:00:00Z', lastViewedAt: '2026-12-28T10:00:00Z', progressVersion: 1 }
  })
  return () => release()
}

function makeSummary(overrides: Partial<MobileTaskSummary> = {}): MobileTaskSummary {
  return {
    id: '9',
    courseId: '101',
    courseName: '数据库原理',
    className: '软件1班',
    title: '索引练习',
    taskType: 'PRACTICE',
    priority: 'NORMAL',
    requirement: 'REQUIRED',
    assignmentScope: 'REQUIRED',
    dueAt: '2026-12-28T15:59:00Z',
    completed: false,
    completedAt: null,
    firstViewedAt: null,
    lastViewedAt: null,
    progressVersion: 1,
    taskVersion: 1,
    updatedAfterPublish: false,
    latestUpdateAt: null,
    progressState: 'NOT_STARTED',
    viewed: false,
    overdue: false,
    canComplete: true,
    readOnly: false,
    ...overrides,
  }
}

function makeDetail(overrides: Partial<MobileTaskDetail> = {}): MobileTaskDetail {
  return {
    ...makeSummary(),
    instructions: '完成索引练习',
    learningObjective: '掌握索引',
    estimatedMinutes: 30,
    knowledgePoints: [{ id: '11', name: 'B+树索引', fullPath: '第一章 / B+树索引' }],
    ...overrides,
  }
}

function makeList(items: MobileTaskSummary[], overrides: Partial<MobileTaskList> = {}): MobileTaskList {
  return {
    courseId: '101',
    courseStatus: 'ONGOING',
    readOnly: false,
    counts: {
      requiredTotal: items.length,
      requiredIncomplete: items.filter(item => !item.completed).length,
      optionalTotal: 0,
      optionalIncomplete: 0,
      historicalTotal: 0,
      historicalIncomplete: 0,
    },
    items,
    ...overrides,
  }
}

function makeTodo(overrides: Partial<MobileTaskTodo> = {}): MobileTaskTodo {
  return {
    ongoingCourseCount: 1,
    pendingCount: 1,
    overdueRequiredCount: 0,
    requiredTasks: [makeSummary()],
    optionalTasks: [],
    ...overrides,
  }
}

describe('useMobileTasksStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    mockedReportView.mockResolvedValue({
      firstViewedAt: '2026-12-28T10:00:00Z',
      lastViewedAt: '2026-12-28T10:00:00Z',
      progressVersion: 1,
    })
  })

  it('loads todo and maps forbidden/service unavailable errors without losing session state', async () => {
    mockedTodo.mockResolvedValueOnce(makeTodo())
    const store = useMobileTasksStore()
    const loaded = await store.loadTodo()
    expect(loaded?.pendingCount).toBe(1)
    expect(store.todo?.requiredTasks).toHaveLength(1)

    mockedTodo.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权限' }))
    await store.loadTodo()
    expect(store.todo).toBeNull()
    expect(store.todoErrorType).toBe('forbidden')

    mockedTodo.mockRejectedValueOnce(createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '暂不可用' }))
    await store.loadTodo()
    expect(store.todoErrorType).toBe('service_unavailable')
    expect(store.todoError).toContain('暂不可用')
  })

  it('keeps filters and scroll per course and clears the old list immediately when switching courses', async () => {
    const taskA = makeSummary({ id: '9', courseId: '101' })
    const taskB = makeSummary({ id: '20', courseId: '202', courseName: '操作系统' })
    let resolveFirst!: (value: MobileTaskList) => void
    mockedList
      .mockResolvedValueOnce(makeList([taskA]))
      .mockResolvedValueOnce(makeList([taskA]))
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolveFirst = resolve
      }))
      .mockResolvedValueOnce(makeList([taskB], { courseId: '202' }))

    const store = useMobileTasksStore()
    await store.loadTaskList('101')
    expect(store.taskList?.courseId).toBe('101')
    await store.setListFilters('101', { scope: 'HISTORICAL', completion: 'INCOMPLETE' })
    expect(mockedList).toHaveBeenLastCalledWith('101', { scope: 'HISTORICAL', completion: 'INCOMPLETE' })
    store.setListScrollTop('101', 320)
    expect(store.getListScrollTop('101')).toBe(320)

    const pendingA = store.loadTaskList('101')
    const pendingB = store.loadTaskList('202')
    // 切换课程后立即清空旧课程列表，避免闪现旧数据
    expect(store.activeListCourseId).toBe('202')
    expect(store.taskList).toBeNull()
    expect(store.listFilters).toEqual({ scope: 'REQUIRED', completion: '', due: '' })

    resolveFirst(makeList([taskA]))
    await pendingA
    await pendingB
    expect(store.taskList?.courseId).toBe('202')
    expect(store.taskList?.items.map(item => item.id)).toEqual(['20'])
    expect(mockedList).toHaveBeenLastCalledWith('202', { scope: 'REQUIRED' })
    expect(store.getCourseViewState('101').filters).toEqual({ scope: 'HISTORICAL', completion: 'INCOMPLETE', due: '' })
    expect(store.getListScrollTop('101')).toBe(320)
  })

  it('refreshes list without clearing old data while in flight and clears cache on 403', async () => {
    mockedList.mockResolvedValueOnce(makeList([makeSummary()]))
    const store = useMobileTasksStore()
    await store.loadTaskList('101')

    let resolveRefresh!: (value: MobileTaskList) => void
    mockedList.mockImplementationOnce(() => new Promise((resolve) => {
      resolveRefresh = resolve
    }))
    const pending = store.loadTaskList('101')
    expect(store.taskList?.items).toHaveLength(1)
    expect(store.loadingList).toBe(true)
    resolveRefresh(makeList([makeSummary({ progressState: 'PENDING', viewed: true })]))
    await pending
    expect(store.taskList?.items[0].progressState).toBe('PENDING')

    mockedList.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权访问' }))
    await store.loadTaskList('101')
    expect(store.taskList).toBeNull()
    expect(store.listErrorType).toBe('forbidden')
    expect(store.getCourseViewState('101').filters.scope).toBe('REQUIRED')
  })

  it.each(['view', 'completion', 'conflict'])('ignores a late %s failure after opening a different task', async (action) => {
    const store = useMobileTasksStore()
    mockedTodo.mockResolvedValueOnce(makeTodo())
    await store.loadTodo()
    mockedDetail.mockResolvedValueOnce(makeDetail())
    await store.loadTaskDetail('101', '9')
    let rejectRequest!: (error: Error) => void
    const delayed = new Promise<never>((_, reject) => {
      rejectRequest = reject
    })
    if (action === 'view') {
      mockedReportView.mockReturnValueOnce(delayed)
    }
    else if (action === 'completion') {
      mockedCompletion.mockReturnValueOnce(delayed)
    }
    else {
      mockedCompletion.mockRejectedValueOnce(createHttpError({ type: 'business', statusCode: 200, code: 200501, message: '进度冲突' }))
      mockedDetail.mockReturnValueOnce(delayed)
    }
    const pending = action === 'view' ? store.reportTaskView('101', '9') : store.updateTaskCompletion('101', '9', true)
    if (action === 'conflict')
      await vi.waitFor(() => expect(mockedDetail).toHaveBeenCalledTimes(2))
    const next = makeDetail({ id: '10' })
    mockedDetail.mockResolvedValueOnce(next)
    await store.loadTaskDetail('101', '10')
    rejectRequest(action === 'completion'
      ? createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权操作' })
      : createHttpError({ type: 'business', statusCode: 200, code: 200402, message: '已撤回' }))
    await pending
    expect(store.currentDetail).toEqual(next)
    expect(store.detailErrorType).toBeNull()
    expect(store.completionError).toBe('')
    expect(store.todo?.requiredTasks).toHaveLength(0)
  })

  it('keeps the newer completion version when a view response arrives late', async () => {
    const store = useMobileTasksStore()
    mockedDetail.mockResolvedValueOnce(makeDetail())
    await store.loadTaskDetail('101', '9')
    const release = delayView()
    const pending = store.reportTaskView('101', '9')
    mockedCompletion.mockResolvedValueOnce(makeDetail({ completed: true, progressVersion: 2, progressState: 'COMPLETED' }))
    await store.updateTaskCompletion('101', '9', true)
    release()
    await pending
    expect(store.currentDetail).toMatchObject({ viewed: true, completed: true, progressVersion: 2 })
  })

  it('shares an in-flight view when the same task refreshes', async () => {
    const store = useMobileTasksStore()
    mockedDetail.mockResolvedValue(makeDetail())
    const release = delayView()
    await store.loadTaskDetail('101', '9')
    const first = store.reportTaskView('101', '9')
    await store.loadTaskDetail('101', '9')
    const second = store.reportTaskView('101', '9')
    release()
    await Promise.all([first, second])
    expect(mockedReportView).toHaveBeenCalledTimes(1)
    expect(store.currentDetail?.viewed).toBe(true)
  })

  it('loads detail with GET only and reports view explicitly once after detail loads', async () => {
    mockedDetail.mockResolvedValue(makeDetail())
    mockedReportView.mockResolvedValue({
      firstViewedAt: '2026-12-28T10:00:00Z',
      lastViewedAt: '2026-12-28T10:00:00Z',
      progressVersion: 1,
    })

    const store = useMobileTasksStore()
    const detail = await store.loadTaskDetail('101', '9')
    expect(detail?.progressState).toBe('NOT_STARTED')
    expect(mockedReportView).not.toHaveBeenCalled()

    let resolveReport!: (value: { firstViewedAt: string, lastViewedAt: string, progressVersion: number }) => void
    mockedReportView.mockImplementationOnce(() => new Promise((resolve) => {
      resolveReport = resolve
    }))
    // 模拟列表与待办缓存，验证查看后状态同步
    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedList.mockResolvedValueOnce(makeList([makeSummary()]))
    await store.loadTodo()
    await store.loadTaskList('101')

    const firstReport = store.reportTaskView('101', '9')
    const duplicateReport = await store.reportTaskView('101', '9')
    expect(duplicateReport.ok).toBe(true)
    expect(duplicateReport.busy).toBe(true)
    expect(mockedReportView).toHaveBeenCalledTimes(1)
    resolveReport({ firstViewedAt: '2026-12-28T10:00:00Z', lastViewedAt: '2026-12-28T10:00:05Z', progressVersion: 1 })
    await firstReport

    expect(store.currentDetail?.progressState).toBe('PENDING')
    expect(store.currentDetail?.viewed).toBe(true)
    expect(store.currentDetail?.lastViewedAt).toBe('2026-12-28T10:00:05Z')
    expect(store.currentDetail?.firstViewedAt).toBe('2026-12-28T10:00:00Z')
    expect(store.taskList?.items[0].progressState).toBe('PENDING')
    expect(store.taskList?.items[0].viewed).toBe(true)
    expect(store.todo?.requiredTasks[0].progressState).toBe('PENDING')
  })

  it('openTaskDetail re-reports view on return and treats archived 200002 as read-only without failing detail', async () => {
    mockedDetail.mockResolvedValue(makeDetail())
    mockedReportView
      .mockResolvedValueOnce({ firstViewedAt: '2026-12-28T10:00:00Z', lastViewedAt: '2026-12-28T10:00:00Z', progressVersion: 1 })
      .mockResolvedValueOnce({ firstViewedAt: '2026-12-28T10:00:00Z', lastViewedAt: '2026-12-28T10:05:00Z', progressVersion: 1 })

    const store = useMobileTasksStore()
    await store.openTaskDetail('101', '9')
    expect(mockedReportView).toHaveBeenCalledTimes(1)
    await store.openTaskDetail('101', '9')
    expect(mockedReportView).toHaveBeenCalledTimes(2)
    expect(store.currentDetail?.lastViewedAt).toBe('2026-12-28T10:05:00Z')

    mockedDetail.mockResolvedValueOnce(makeDetail())
    mockedReportView.mockRejectedValueOnce(createHttpError({ type: 'business', statusCode: 200, code: 200002, message: '已归档只读' }))
    await store.openTaskDetail('101', '9')
    expect(store.currentDetail?.readOnly).toBe(true)
    expect(store.currentDetail?.canComplete).toBe(false)
    expect(store.detailErrorType).toBeNull()
  })

  it('does not report view when archived detail is already read-only from GET', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ readOnly: true, canComplete: false }))

    const store = useMobileTasksStore()
    const detail = await store.openTaskDetail('101', '9')
    expect(detail?.readOnly).toBe(true)
    expect(detail?.canComplete).toBe(false)
    expect(mockedReportView).not.toHaveBeenCalled()
    expect(store.detailErrorType).toBeNull()
  })

  it('prevents duplicate completion submit and syncs detail, list and todo cache after completion', async () => {
    const overdueTask = makeSummary({ progressState: 'OVERDUE', overdue: true })
    mockedTodo.mockResolvedValueOnce(makeTodo({
      pendingCount: 1,
      overdueRequiredCount: 1,
      requiredTasks: [overdueTask],
    }))
    mockedList.mockResolvedValueOnce(makeList([overdueTask]))
    mockedDetail.mockResolvedValueOnce(makeDetail({ progressState: 'OVERDUE', overdue: true }))
    let resolveCompletion!: (value: MobileTaskProgress) => void
    mockedCompletion.mockImplementationOnce(() => new Promise((resolve) => {
      resolveCompletion = resolve
    }))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.openTaskDetail('101', '9')

    const first = store.updateTaskCompletion('101', '9', true)
    expect(store.submittingCompletion).toBe(true)
    const duplicate = await store.updateTaskCompletion('101', '9', true)
    expect(duplicate.busy).toBe(true)
    expect(mockedCompletion).toHaveBeenCalledTimes(1)
    expect(mockedCompletion).toHaveBeenCalledWith('101', '9', { completed: true, progressVersion: 1 })

    resolveCompletion({
      completed: true,
      completedAt: '2026-12-28T16:00:05Z',
      progressState: 'OVERDUE_COMPLETED',
      overdue: false,
      progressVersion: 2,
      viewed: true,
      canComplete: true,
      readOnly: false,
    })
    const result = await first
    expect(result.ok).toBe(true)
    expect(store.submittingCompletion).toBe(false)
    expect(store.currentDetail?.completed).toBe(true)
    expect(store.currentDetail?.progressVersion).toBe(2)
    expect(store.currentDetail?.progressState).toBe('OVERDUE_COMPLETED')
    expect(store.taskList?.items[0].progressState).toBe('OVERDUE_COMPLETED')
    expect(store.todo?.requiredTasks).toHaveLength(0)
    expect(store.todo?.pendingCount).toBe(0)
    expect(store.todo?.overdueRequiredCount).toBe(0)
  })

  it('rejects manual completion for submission tasks and submits once with atomic completion sync', async () => {
    const submissionSummary = makeSummary({
      completionMode: 'SUBMISSION',
      canComplete: false,
      canSubmit: true,
    })
    mockedTodo.mockResolvedValueOnce(makeTodo({ requiredTasks: [submissionSummary], pendingCount: 1 }))
    mockedList.mockResolvedValueOnce(makeList([submissionSummary]))
    mockedDetail.mockResolvedValueOnce(makeDetail({
      completionMode: 'SUBMISSION',
      canComplete: false,
      canSubmit: true,
    }))
    let resolveSubmit!: (value: MobileTaskSubmissionResult) => void
    mockedSubmission.mockImplementationOnce(() => new Promise((resolve) => {
      resolveSubmit = resolve
    }))
    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.openTaskDetail('101', '9')

    const manual = await store.updateTaskCompletion('101', '9', true)
    expect(manual.ok).toBe(false)
    expect(manual.error).toContain('作业型任务')
    expect(mockedCompletion).not.toHaveBeenCalled()

    const first = store.submitTask('101', '9', '  我的唯一作答  ')
    expect(store.submittingSubmission).toBe(true)
    const duplicate = await store.submitTask('101', '9', '重复')
    expect(duplicate.busy).toBe(true)
    expect(mockedSubmission).toHaveBeenCalledTimes(1)
    expect(mockedSubmission).toHaveBeenCalledWith('101', '9', '我的唯一作答')

    resolveSubmit({
      submission: {
        id: '55',
        content: '我的唯一作答',
        submittedAt: '2026-12-28T02:00:00Z',
      },
      completed: true,
      completedAt: '2026-12-28T02:00:00Z',
      progressState: 'COMPLETED',
      overdue: false,
      progressVersion: 2,
      viewed: false,
      canComplete: false,
      canSubmit: false,
      readOnly: false,
    })
    const result = await first
    expect(result.ok).toBe(true)
    expect(store.submittingSubmission).toBe(false)
    expect(store.currentDetail?.completed).toBe(true)
    expect(store.currentDetail?.canSubmit).toBe(false)
    expect(store.currentDetail?.submission?.content).toBe('我的唯一作答')
    expect(store.taskList?.items[0].completed).toBe(true)
    expect(store.todo?.requiredTasks).toHaveLength(0)
  })

  it('maps submission past-due and duplicate errors without retrying writes', async () => {
    const submissionSummary = makeSummary({
      completionMode: 'SUBMISSION',
      canComplete: false,
      canSubmit: true,
    })
    mockedDetail
      .mockResolvedValueOnce(makeDetail({
        completionMode: 'SUBMISSION',
        canComplete: false,
        canSubmit: true,
      }))
      .mockResolvedValueOnce(makeDetail({
        completionMode: 'SUBMISSION',
        canComplete: false,
        canSubmit: false,
      }))
    mockedSubmission.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 201003,
      message: '已超过截止时间，不能提交作业',
    }))
    const store = useMobileTasksStore()
    await store.openTaskDetail('101', '9')
    const expired = await store.submitTask('101', '9', '过期提交')
    expect(expired.ok).toBe(false)
    expect(expired.expired).toBe(true)
    expect(store.currentDetail?.canSubmit).toBe(false)
    expect(mockedSubmission).toHaveBeenCalledTimes(1)
  })

  it('handles 200501 conflict by refreshing latest detail, and never overwrites stale progress', async () => {
    mockedDetail
      .mockResolvedValueOnce(makeDetail())
      .mockResolvedValueOnce(makeDetail({
        completed: true,
        completedAt: '2026-12-28T09:00:00Z',
        progressState: 'COMPLETED',
        progressVersion: 3,
      }))
    mockedCompletion.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 200501,
      message: '当前学习进度不可更改，请刷新后重试',
    }))
    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedList.mockResolvedValueOnce(makeList([makeSummary()]))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.openTaskDetail('101', '9')

    const result = await store.updateTaskCompletion('101', '9', true)
    expect(result.ok).toBe(false)
    expect(result.conflict).toBe(true)
    expect(store.completionError).toContain('刷新后重试')
    expect(store.currentDetail?.completed).toBe(true)
    expect(store.currentDetail?.progressVersion).toBe(3)
    expect(store.currentDetail?.progressState).toBe('COMPLETED')
    expect(store.taskList?.items[0].progressState).toBe('COMPLETED')
    expect(store.submittingCompletion).toBe(false)
  })

  it('adds revoked required task back into sorted todo and skips historical tasks', async () => {
    const future = makeSummary({ id: '10', progressState: 'PENDING', viewed: true, dueAt: '2026-12-29T15:59:00Z' })
    mockedTodo.mockResolvedValueOnce(makeTodo({
      pendingCount: 1,
      overdueRequiredCount: 0,
      requiredTasks: [future],
    }))
    mockedDetail.mockResolvedValueOnce(makeDetail({
      id: '9',
      completed: true,
      completedAt: '2026-12-28T08:00:00Z',
      progressState: 'COMPLETED',
      progressVersion: 2,
    }))
    mockedCompletion.mockResolvedValueOnce({
      completed: false,
      completedAt: null,
      progressState: 'OVERDUE',
      overdue: true,
      progressVersion: 3,
      viewed: false,
      canComplete: true,
      readOnly: false,
    })

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.openTaskDetail('101', '9')
    const result = await store.updateTaskCompletion('101', '9', false)
    expect(result.ok).toBe(true)
    expect(store.todo?.requiredTasks.map(item => item.id)).toEqual(['9', '10'])
    expect(store.todo?.pendingCount).toBe(2)
    expect(store.todo?.overdueRequiredCount).toBe(1)

    // HISTORICAL 撤销后不进入待办
    setActivePinia(createPinia())
    vi.resetAllMocks()
    mockedReportView.mockResolvedValue({
      firstViewedAt: '2026-12-28T10:00:00Z',
      lastViewedAt: '2026-12-28T10:00:00Z',
      progressVersion: 1,
    })
    const histStore = useMobileTasksStore()
    mockedTodo.mockResolvedValueOnce(makeTodo({ pendingCount: 0, requiredTasks: [] }))
    mockedDetail.mockResolvedValueOnce(makeDetail({
      assignmentScope: 'HISTORICAL',
      requirement: 'REQUIRED',
      completed: true,
      completedAt: '2026-12-28T08:00:00Z',
      progressState: 'COMPLETED',
      progressVersion: 2,
    }))
    mockedCompletion.mockResolvedValueOnce({
      completed: false,
      completedAt: null,
      progressState: 'INCOMPLETE',
      overdue: false,
      progressVersion: 3,
      viewed: false,
      canComplete: true,
      readOnly: false,
    })
    await histStore.loadTodo()
    await histStore.openTaskDetail('101', '9')
    await histStore.updateTaskCompletion('101', '9', false)
    expect(histStore.todo?.requiredTasks).toHaveLength(0)
    expect(histStore.todo?.pendingCount).toBe(0)
  })

  it('clears caches and switches state on 403/200402 completion errors', async () => {
    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedList.mockResolvedValueOnce(makeList([makeSummary()]))
    mockedDetail.mockResolvedValueOnce(makeDetail())
    mockedCompletion.mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权操作' }))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.openTaskDetail('101', '9')
    const forbidden = await store.updateTaskCompletion('101', '9', true)
    expect(forbidden.forbidden).toBe(true)
    expect(store.detailErrorType).toBe('forbidden')
    expect(store.currentDetail).toBeNull()
    expect(store.taskList?.items).toHaveLength(0)
    expect(store.todo?.requiredTasks).toHaveLength(0)

    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedDetail.mockResolvedValueOnce(makeDetail())
    mockedCompletion.mockRejectedValueOnce(createHttpError({ type: 'business', statusCode: 200, code: 200402, message: '任务已撤回' }))
    await store.loadTodo()
    await store.openTaskDetail('101', '9')
    const withdrawn = await store.updateTaskCompletion('101', '9', true)
    expect(withdrawn.withdrawn).toBe(true)
    expect(store.detailErrorType).toBe('withdrawn')
    expect(store.currentDetail).toBeNull()
    expect(store.todo?.requiredTasks).toHaveLength(0)
  })

  it('loads progress events and maps withdrawn response', async () => {
    mockedEvents.mockResolvedValueOnce({
      taskId: '9',
      events: [
        { id: '3', eventType: 'COMPLETED', progressVersion: 4, occurredAt: '2026-12-28T16:00:05Z' },
        { id: '2', eventType: 'REVOKED', progressVersion: 3, occurredAt: '2026-12-28T16:00:00Z' },
        { id: '1', eventType: 'COMPLETED', progressVersion: 2, occurredAt: '2026-12-28T15:59:59Z' },
      ],
    })
    const store = useMobileTasksStore()
    await store.loadProgressEvents('101', '9')
    expect(store.progressEvents).toHaveLength(3)
    expect(store.progressEvents[0].eventType).toBe('COMPLETED')
    expect(store.eventsTaskKey).toBe('101\u00009')

    mockedEvents.mockRejectedValueOnce(createHttpError({ type: 'business', statusCode: 200, code: 200402, message: '任务已撤回' }))
    await store.loadProgressEvents('101', '9')
    expect(store.eventsErrorType).toBe('withdrawn')
    expect(store.progressEvents).toHaveLength(0)
  })

  it('syncs updated-after-publish marker, extended due time and recalculated state into detail, list, todo and recent caches', async () => {
    const staleOverdue = makeSummary({
      id: '9',
      progressState: 'OVERDUE',
      overdue: true,
      dueAt: '2026-12-28T15:59:00Z',
      taskVersion: 1,
    })
    mockedTodo.mockResolvedValueOnce(makeTodo({
      pendingCount: 1,
      overdueRequiredCount: 1,
      requiredTasks: [staleOverdue],
    }))
    mockedList
      .mockResolvedValueOnce(makeList([staleOverdue]))
      .mockResolvedValueOnce(makeList([staleOverdue]))
    mockedDetail.mockResolvedValueOnce(makeDetail({
      dueAt: '2026-12-31T15:59:00Z',
      taskVersion: 4,
      updatedAfterPublish: true,
      latestUpdateAt: '2026-12-26T03:00:00Z',
      progressState: 'PENDING',
      overdue: false,
      viewed: true,
      lastViewedAt: '2026-12-26T04:00:00Z',
      progressVersion: 2,
    }))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.loadRecentTasks('101')
    await store.loadTaskDetail('101', '9')

    expect(store.currentDetail?.updatedAfterPublish).toBe(true)
    expect(store.currentDetail?.taskVersion).toBe(4)
    expect(store.currentDetail?.latestUpdateAt).toBe('2026-12-26T03:00:00Z')
    expect(store.currentDetail?.dueAt).toBe('2026-12-31T15:59:00Z')
    expect(store.currentDetail?.progressState).toBe('PENDING')
    expect(store.taskList?.items[0]).toMatchObject({
      dueAt: '2026-12-31T15:59:00Z',
      taskVersion: 4,
      updatedAfterPublish: true,
      latestUpdateAt: '2026-12-26T03:00:00Z',
      progressState: 'PENDING',
      overdue: false,
    })
    expect(store.todo?.requiredTasks[0]).toMatchObject({
      dueAt: '2026-12-31T15:59:00Z',
      taskVersion: 4,
      updatedAfterPublish: true,
      progressState: 'PENDING',
      overdue: false,
    })
    expect(store.recentTasks[0]).toMatchObject({
      dueAt: '2026-12-31T15:59:00Z',
      taskVersion: 4,
      updatedAfterPublish: true,
      progressState: 'PENDING',
    })
  })

  it('refreshes latest update marker and due time into caches after completion conflict reload', async () => {
    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedList.mockResolvedValueOnce(makeList([makeSummary()]))
    mockedDetail
      .mockResolvedValueOnce(makeDetail())
      .mockResolvedValueOnce(makeDetail({
        dueAt: '2026-12-31T15:59:00Z',
        taskVersion: 4,
        updatedAfterPublish: true,
        latestUpdateAt: '2026-12-26T03:00:00Z',
        progressState: 'OVERDUE',
        overdue: true,
        progressVersion: 3,
      }))
    mockedCompletion.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 200501,
      message: '当前学习进度不可更改，请刷新后重试',
    }))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.openTaskDetail('101', '9')
    const result = await store.updateTaskCompletion('101', '9', true)

    expect(result.ok).toBe(false)
    expect(result.conflict).toBe(true)
    for (const item of [store.currentDetail, store.taskList?.items[0], store.todo?.requiredTasks[0]]) {
      expect(item).toMatchObject({
        dueAt: '2026-12-31T15:59:00Z',
        taskVersion: 4,
        updatedAfterPublish: true,
        latestUpdateAt: '2026-12-26T03:00:00Z',
        progressVersion: 3,
      })
    }
  })

  it('clears detail, list, todo and recent caches when detail refresh finds task withdrawn (200402)', async () => {
    const item = makeSummary()
    mockedTodo.mockResolvedValueOnce(makeTodo())
    mockedList
      .mockResolvedValueOnce(makeList([item]))
      .mockResolvedValueOnce(makeList([item]))
    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 200402,
      message: '任务已撤回，无法查看',
    }))

    const store = useMobileTasksStore()
    await store.loadTodo()
    await store.loadTaskList('101')
    await store.loadRecentTasks('101')
    expect(store.recentTasks).toHaveLength(1)

    await store.loadTaskDetail('101', '9')

    expect(store.currentDetail).toBeNull()
    expect(store.detailErrorType).toBe('withdrawn')
    expect(store.taskList?.items).toHaveLength(0)
    expect(store.todo?.requiredTasks).toHaveLength(0)
    expect(store.todo?.pendingCount).toBe(0)
    expect(store.recentTasks).toHaveLength(0)
  })

  it('keeps archived read-only detail and does not report view or write progress', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({
      readOnly: true,
      canComplete: false,
      taskVersion: 2,
      updatedAfterPublish: false,
    }))
    const store = useMobileTasksStore()
    await store.openTaskDetail('101', '9')

    expect(mockedReportView).not.toHaveBeenCalled()
    expect(store.currentDetail?.readOnly).toBe(true)
    expect(store.currentDetail?.canComplete).toBe(false)
    const result = await store.updateTaskCompletion('101', '9', true)
    expect(result.ok).toBe(false)
    expect(result.archived).toBe(true)
    expect(mockedCompletion).not.toHaveBeenCalled()
  })
})

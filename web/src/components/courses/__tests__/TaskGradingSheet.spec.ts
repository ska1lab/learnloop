import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  confirmAgentFeedbackDraftApi,
  generateAgentFeedbackDraftApi,
  regenerateAgentFeedbackDraftApi,
  rejectAgentFeedbackDraftApi,
} from '@/api/agent'
import {
  correctTaskEvaluationApi,
  fetchTaskSubmissionDetailApi,
  fetchTaskSubmissionsApi,
  publishTaskEvaluationApi,
} from '@/api/courseTasks'
import TaskGradingSheet from '@/components/courses/TaskGradingSheet.vue'
import { useAuthStore } from '@/stores/auth'
import type { CourseTaskSubmissionDetail, CourseTaskSubmissionPage } from '@/types/courseTask'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courseTasks', () => ({
  fetchTaskSubmissionsApi: vi.fn(),
  fetchTaskSubmissionDetailApi: vi.fn(),
  publishTaskEvaluationApi: vi.fn(),
  correctTaskEvaluationApi: vi.fn(),
}))

vi.mock('@/api/agent', () => ({
  generateAgentFeedbackDraftApi: vi.fn(),
  confirmAgentFeedbackDraftApi: vi.fn(),
  rejectAgentFeedbackDraftApi: vi.fn(),
  regenerateAgentFeedbackDraftApi: vi.fn(),
}))

const pageData: CourseTaskSubmissionPage = {
  courseId: '10',
  taskId: '20',
  title: '作业一',
  completionMode: 'SUBMISSION',
  taskStatus: 'PUBLISHED',
  readOnly: false,
  assignedCount: 2,
  unsubmittedCount: 1,
  submittedCount: 1,
  evaluatedCount: 0,
  total: 1,
  pageNo: 1,
  pageSize: 10,
  items: [
    {
      studentId: '101',
      username: 'S101',
      realName: '学生甲',
      memberStatus: 'ACTIVE',
      assignedAt: '2026-12-28T00:00:00Z',
      assignmentScope: 'REQUIRED',
      status: 'SUBMITTED',
      submissionId: '301',
      submittedAt: '2026-12-28T02:00:00Z',
      completedAt: '2026-12-28T02:00:00Z',
      evaluationId: null,
      score: null,
      evaluationVersion: null,
      evaluationUpdatedAt: null,
      overdue: false,
    },
  ],
}

const detailData: CourseTaskSubmissionDetail = {
  courseId: '10',
  taskId: '20',
  taskTitle: '作业一',
  taskInstructions: '说明需求分析边界',
  taskLearningObjective: '掌握需求分析',
  taskDueAt: '2026-12-29T15:59:00Z',
  completionMode: 'SUBMISSION',
  taskStatus: 'PUBLISHED',
  readOnly: false,
  submissionId: '301',
  studentId: '101',
  username: 'S101',
  realName: '学生甲',
  content: '学生甲的作答正文',
  submittedAt: '2026-12-28T02:00:00Z',
  completedAt: '2026-12-28T02:00:00Z',
  evaluation: null,
}

const aiDraft = {
  id: '501',
  courseId: '10',
  scene: 'SUBMISSION_FEEDBACK',
  status: 'PENDING' as const,
  targetTaskId: '20',
  targetTaskVersion: 2,
  studentId: '101',
  submissionId: '301',
  originalFeedback: '建议补充异常流程说明。',
  finalFeedback: null,
  modified: false,
  evidence: [
    {
      rank: 1,
      materialId: '1',
      materialName: '需求讲义',
      versionId: '2',
      versionNo: 1,
      chunkId: '3',
      displayLocation: '第 2 页 第 1 段',
      location: { page: 2 },
      snippet: '需求分析包含异常流程。',
      cited: true,
    },
  ],
  expiresAt: '2026-12-30T00:00:00Z',
  createTime: '2026-12-29T00:00:00Z',
  decidedAt: null,
  invalidatedReason: null,
  evaluationId: null,
  audience: 'STUDENT',
  impact: '确认后发布人工评价',
}

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function setValue(el: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement, value: string) {
  el.value = value
  el.dispatchEvent(new Event('input'))
  el.dispatchEvent(new Event('change'))
}

describe('TaskGradingSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
    pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.user = {
      id: '1',
      username: 'T10001',
      displayName: '张老师',
      realName: '张老师',
      userType: 'teacher',
      role: 'teacher',
      roles: ['teacher'],
      permissions: ['course:task:grade', 'course:agent:feedback:generate'],
    }
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
  })

  async function mountSheet(
    options: { initialStatus?: '' | 'UNSUBMITTED' | 'SUBMITTED' | 'EVALUATED' } = {},
  ) {
    vi.mocked(fetchTaskSubmissionsApi).mockResolvedValue(pageData)
    vi.mocked(fetchTaskSubmissionDetailApi).mockResolvedValue(detailData)
    app = createApp(TaskGradingSheet, {
      open: true,
      courseId: '10',
      taskId: '20',
      initialStatus: options.initialStatus ?? '',
      'onUpdate:open': () => {},
    })
    app.use(pinia)
    app.mount(container)
    await flushAsync()
  }

  it('starts with the provided initial status filter and allows switching to another status', async () => {
    await mountSheet({ initialStatus: 'SUBMITTED' })

    expect(fetchTaskSubmissionsApi).toHaveBeenCalledTimes(1)
    expect(fetchTaskSubmissionsApi).toHaveBeenCalledWith('10', '20', {
      pageNo: 1,
      pageSize: 10,
      status: 'SUBMITTED',
    })
    expect(document.body.querySelector('[data-testid="grading-counts"]')?.textContent).toContain(
      '已提交 1',
    )
    const submittedTab = document.body.querySelector(
      '[data-testid="grading-filter-SUBMITTED"]',
    ) as HTMLButtonElement
    const allTab = document.body.querySelector(
      '[data-testid="grading-filter-ALL"]',
    ) as HTMLButtonElement
    const evaluatedTab = document.body.querySelector(
      '[data-testid="grading-filter-EVALUATED"]',
    ) as HTMLButtonElement
    expect(submittedTab.className).toContain('bg-primary')
    expect(allTab.className).not.toContain('bg-primary')
    expect(evaluatedTab.className).not.toContain('bg-primary')

    vi.mocked(fetchTaskSubmissionsApi).mockClear()
    evaluatedTab.click()
    await flushAsync()

    expect(fetchTaskSubmissionsApi).toHaveBeenCalledWith('10', '20', {
      pageNo: 1,
      pageSize: 10,
      status: 'EVALUATED',
    })
    const activeEvaluated = document.body.querySelector(
      '[data-testid="grading-filter-EVALUATED"]',
    ) as HTMLButtonElement
    const inactiveSubmitted = document.body.querySelector(
      '[data-testid="grading-filter-SUBMITTED"]',
    ) as HTMLButtonElement
    expect(activeEvaluated.className).toContain('bg-primary')
    expect(inactiveSubmitted.className).not.toContain('bg-primary')
  })

  it('lists submissions, validates manual score bounds and supports publish then correction', async () => {
    vi.mocked(publishTaskEvaluationApi).mockResolvedValue({
      id: '701',
      taskId: '20',
      studentId: '101',
      score: 88,
      feedback: '结构清晰',
      version: 1,
      publishedAt: '2026-12-29T01:00:00Z',
      updatedAt: '2026-12-29T01:00:00Z',
    })
    vi.mocked(correctTaskEvaluationApi).mockResolvedValue({
      id: '701',
      taskId: '20',
      studentId: '101',
      score: 95,
      feedback: '修正后的反馈',
      version: 2,
      publishedAt: '2026-12-29T01:00:00Z',
      updatedAt: '2026-12-29T02:00:00Z',
    })
    await mountSheet()
    expect(fetchTaskSubmissionsApi).toHaveBeenCalledWith('10', '20', {
      pageNo: 1,
      pageSize: 10,
      status: '',
    })
    expect(
      (document.body.querySelector('[data-testid="grading-filter-ALL"]') as HTMLButtonElement)
        .className,
    ).toContain('bg-primary')
    expect(document.body.textContent).toContain('未提交 1')
    expect(document.body.textContent).toContain('学生甲')

    const openBtn = document.body.querySelector(
      '[data-testid="grading-open-101"]',
    ) as HTMLButtonElement
    openBtn.click()
    await flushAsync()
    expect(fetchTaskSubmissionDetailApi).toHaveBeenCalledWith('10', '20', '301')
    expect(
      document.body.querySelector('[data-testid="grading-answer-content"]')?.textContent,
    ).toContain('学生甲的作答正文')

    const scoreInput = document.body.querySelector(
      '[data-testid="grading-score-input"]',
    ) as HTMLInputElement
    const feedbackInput = document.body.querySelector(
      '[data-testid="grading-feedback-input"]',
    ) as HTMLTextAreaElement
    setValue(scoreInput, '101')
    setValue(feedbackInput, '越界')
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(publishTaskEvaluationApi).not.toHaveBeenCalled()
    expect(
      document.body.querySelector('[data-testid="grading-action-error"]')?.textContent,
    ).toContain('0～100')

    setValue(scoreInput, '88')
    setValue(feedbackInput, '结构清晰')
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(publishTaskEvaluationApi).toHaveBeenCalledWith('10', '20', '301', {
      score: 88,
      feedback: '结构清晰',
    })
    expect(
      document.body.querySelector('[data-testid="grading-action-message"]')?.textContent,
    ).toContain('评价已发布')

    setValue(scoreInput, '95')
    setValue(feedbackInput, '修正后的反馈')
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(correctTaskEvaluationApi).toHaveBeenCalledWith('10', '20', '301', '701', {
      version: 1,
      score: 95,
      feedback: '修正后的反馈',
    })
    expect(document.body.textContent).toContain('完成于')
  })

  it('generates editable AI feedback draft, confirms with manual score, and keeps manual path on failure', async () => {
    vi.mocked(generateAgentFeedbackDraftApi).mockResolvedValueOnce(aiDraft)
    vi.mocked(confirmAgentFeedbackDraftApi).mockResolvedValue({
      draftId: '501',
      status: 'ACCEPTED',
      modified: true,
      decidedAt: '2026-12-29T01:00:00Z',
      evaluationId: '701',
      submissionId: '301',
      evaluation: {
        id: '701',
        taskId: '20',
        studentId: '101',
        score: 87,
        feedback: '建议补充异常流程说明。',
        version: 1,
        publishedAt: '2026-12-29T01:00:00Z',
        updatedAt: '2026-12-29T01:00:00Z',
      },
    })
    await mountSheet()
    ;(document.body.querySelector('[data-testid="grading-open-101"]') as HTMLButtonElement).click()
    await flushAsync()

    ;(
      document.body.querySelector('[data-testid="grading-ai-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(generateAgentFeedbackDraftApi).toHaveBeenCalledWith('10', {
      taskId: '20',
      submissionId: '301',
    })
    expect(
      document.body.querySelector('[data-testid="grading-ai-evidence"]')?.textContent,
    ).toContain('需求讲义')
    const feedbackInput = document.body.querySelector(
      '[data-testid="grading-feedback-input"]',
    ) as HTMLTextAreaElement
    expect(feedbackInput.value).toBe('建议补充异常流程说明。')

    const scoreInput = document.body.querySelector(
      '[data-testid="grading-score-input"]',
    ) as HTMLInputElement
    setValue(scoreInput, '87')
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(confirmAgentFeedbackDraftApi).toHaveBeenCalledWith('10', '501', {
      score: 87,
      feedback: '建议补充异常流程说明。',
    })
    expect(publishTaskEvaluationApi).not.toHaveBeenCalled()
    expect(document.body.textContent).toContain('已确认发布评价')

    // AI failure falls back to manual path while preserving inputs.
    vi.mocked(generateAgentFeedbackDraftApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 400408,
        businessCode: 400408,
        message: '对话模型暂不可用，请手动填写',
      }),
    )
    vi.mocked(publishTaskEvaluationApi).mockResolvedValue({
      id: '702',
      taskId: '20',
      studentId: '101',
      score: 88,
      feedback: '手动反馈仍可用',
      version: 1,
      publishedAt: '2026-12-29T01:00:00Z',
      updatedAt: '2026-12-29T01:00:00Z',
    })
    // Simulate a fresh unsubmitted detail without evaluation.
    vi.mocked(fetchTaskSubmissionsApi).mockResolvedValue({
      ...pageData,
      items: [{ ...pageData.items[0], evaluationId: null, score: null, status: 'SUBMITTED' }],
    })
    ;(
      document.body.querySelector('[data-testid="grading-refresh-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(document.body.querySelector('[data-testid="grading-open-101"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-ai-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="grading-action-error"]')?.textContent,
    ).toContain('手动填写')
    setValue(
      document.body.querySelector('[data-testid="grading-score-input"]') as HTMLInputElement,
      '88',
    )
    setValue(
      document.body.querySelector('[data-testid="grading-feedback-input"]') as HTMLTextAreaElement,
      '手动反馈仍可用',
    )
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="grading-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(publishTaskEvaluationApi).toHaveBeenCalledWith('10', '20', '301', {
      score: 88,
      feedback: '手动反馈仍可用',
    })
    expect(regenerateAgentFeedbackDraftApi).not.toHaveBeenCalled()
    expect(rejectAgentFeedbackDraftApi).not.toHaveBeenCalled()
  })

  it('disables switching students while AI feedback is in flight and keeps each draft bound to its own submission', async () => {
    const studentBSubmissionId = '302'
    const detailB: CourseTaskSubmissionDetail = {
      ...detailData,
      submissionId: studentBSubmissionId,
      studentId: '102',
      username: 'S102',
      realName: '学生乙',
      content: '学生乙的作答正文',
    }
    let resolveDraft!: (value: typeof aiDraft) => void
    const pendingDraft = new Promise<typeof aiDraft>((resolve) => {
      resolveDraft = resolve
    })
    await mountSheet()
    vi.mocked(fetchTaskSubmissionsApi).mockResolvedValue({
      ...pageData,
      assignedCount: 2,
      unsubmittedCount: 0,
      submittedCount: 2,
      total: 2,
      items: [
        pageData.items[0],
        {
          ...pageData.items[0],
          studentId: '102',
          username: 'S102',
          realName: '学生乙',
          submissionId: studentBSubmissionId,
        },
      ],
    })
    vi.mocked(fetchTaskSubmissionDetailApi).mockImplementation((_courseId, _taskId, submissionId) =>
      Promise.resolve(submissionId === studentBSubmissionId ? detailB : detailData),
    )
    ;(
      document.body.querySelector('[data-testid="grading-refresh-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(document.body.querySelector('[data-testid="grading-open-101"]') as HTMLButtonElement).click()
    await flushAsync()
    vi.mocked(generateAgentFeedbackDraftApi).mockReturnValueOnce(pendingDraft)
    ;(
      document.body.querySelector('[data-testid="grading-ai-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(generateAgentFeedbackDraftApi).toHaveBeenCalledWith('10', {
      taskId: '20',
      submissionId: '301',
    })
    const openB = document.body.querySelector(
      '[data-testid="grading-open-102"]',
    ) as HTMLButtonElement
    expect(openB.disabled).toBe(true)
    resolveDraft(aiDraft)
    await flushAsync()
    expect(openB.disabled).toBe(false)
    expect(
      (document.body.querySelector('[data-testid="grading-feedback-input"]') as HTMLTextAreaElement)
        .value,
    ).toBe('建议补充异常流程说明。')
    expect(
      document.body.querySelector('[data-testid="grading-ai-evidence"]')?.textContent,
    ).toContain('需求讲义')

    openB.click()
    await flushAsync()
    expect(fetchTaskSubmissionDetailApi).toHaveBeenLastCalledWith('10', '20', studentBSubmissionId)
    expect(
      document.body.querySelector('[data-testid="grading-answer-content"]')?.textContent,
    ).toContain('学生乙的作答正文')
    expect(
      (document.body.querySelector('[data-testid="grading-feedback-input"]') as HTMLTextAreaElement)
        .value,
    ).toBe('')
    expect(document.body.querySelector('[data-testid="grading-ai-evidence"]')).toBeNull()
  })
})

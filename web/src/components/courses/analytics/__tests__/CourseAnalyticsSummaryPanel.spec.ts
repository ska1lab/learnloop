import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  confirmClassSummaryDraftApi,
  fetchClassSummaryStateApi,
  generateClassSummaryDraftApi,
  regenerateClassSummaryDraftApi,
  rejectClassSummaryDraftApi,
} from '@/api/agent'
import CourseAnalyticsSummaryPanel from '@/components/courses/analytics/CourseAnalyticsSummaryPanel.vue'
import { useAuthStore } from '@/stores/auth'
import type { ClassSummaryDraft, ClassSummaryState } from '@/types/agent'
import { ApiError } from '@/utils/request'

vi.mock('@/api/agent', () => ({
  fetchClassSummaryStateApi: vi.fn(),
  generateClassSummaryDraftApi: vi.fn(),
  confirmClassSummaryDraftApi: vi.fn(),
  rejectClassSummaryDraftApi: vi.fn(),
  regenerateClassSummaryDraftApi: vi.fn(),
}))

const draft: ClassSummaryDraft = {
  id: '9',
  courseId: '10',
  scene: 'CLASS_SUMMARY',
  status: 'PENDING',
  originalSummary: '统计口径 M2.4-v1；本课 1 名在课学生。',
  finalSummary: null,
  modified: false,
  asOf: '2026-12-30T00:00:00Z',
  metricVersion: 'M2.4-v1',
  source: 'LIVE',
  basis: null,
  expiresAt: '2026-12-31T00:00:00Z',
  createTime: '2026-12-30T00:00:00Z',
  decidedAt: null,
  invalidatedReason: null,
  audience: 'TEACHER',
  impact: '仅教师可见',
}

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseAnalyticsSummaryPanel', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
  })

  async function mountPanel(
    permissions = ['course:agent:summary:generate', 'course:analytics:query'],
  ) {
    const pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore().setSession('tok', {
      id: '2',
      username: 'T10002',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions,
    })
    app = createApp(CourseAnalyticsSummaryPanel, { courseId: '10' })
    app.use(pinia)
    app.mount(container)
    await flushAsync()
  }

  it('loads latest accepted summary, generates and confirms an edited draft', async () => {
    const state: ClassSummaryState = {
      latest: {
        draftId: '8',
        summary: '最近已采纳摘要',
        modified: false,
        decidedAt: '2026-12-29T00:00:00Z',
        asOf: '2026-12-29T00:00:00Z',
        metricVersion: 'M2.4-v1',
        source: 'LIVE',
      },
      pendingDraft: draft,
    }
    vi.mocked(fetchClassSummaryStateApi).mockResolvedValue(state)
    vi.mocked(confirmClassSummaryDraftApi).mockResolvedValue({
      draftId: '9',
      status: 'ACCEPTED',
      modified: true,
      decidedAt: '2026-12-30T01:00:00Z',
      summary: '编辑后摘要',
    })
    await mountPanel()

    expect(fetchClassSummaryStateApi).toHaveBeenCalledWith('10')
    expect(container.querySelector('[data-testid="class-summary-latest"]')?.textContent).toContain(
      '最近已采纳摘要',
    )
    expect(container.querySelector('[data-testid="class-summary-latest"]')?.textContent).toContain(
      'M2.4-v1',
    )
    const input = container.querySelector(
      '[data-testid="class-summary-draft-input"]',
    ) as HTMLTextAreaElement
    expect(input.value).toBe(draft.originalSummary)
    input.value = '编辑后摘要'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(container.querySelector('[data-testid="class-summary-confirm"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(confirmClassSummaryDraftApi).toHaveBeenCalledWith('10', '9', { summary: '编辑后摘要' })
    expect(container.querySelector('[data-testid="class-summary-latest"]')?.textContent).toContain(
      '编辑后摘要',
    )
    expect(container.querySelector('[data-testid="class-summary-draft"]')).toBeNull()
  })

  it('generates, rejects and regenerates with clear disabled errors', async () => {
    vi.mocked(fetchClassSummaryStateApi).mockResolvedValue({ latest: null, pendingDraft: null })
    vi.mocked(generateClassSummaryDraftApi).mockResolvedValue(draft)
    vi.mocked(rejectClassSummaryDraftApi).mockResolvedValue({
      draftId: '9',
      status: 'REJECTED',
      modified: false,
      decidedAt: '2026-12-30T01:00:00Z',
      summary: draft.originalSummary,
    })
    vi.mocked(regenerateClassSummaryDraftApi).mockResolvedValue({ ...draft, id: '10' })
    await mountPanel()

    ;(
      container.querySelector('[data-testid="class-summary-generate"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(generateClassSummaryDraftApi).toHaveBeenCalledWith('10')
    expect(
      (container.querySelector('[data-testid="class-summary-draft-input"]') as HTMLTextAreaElement)
        .value,
    ).toContain(draft.originalSummary)

    ;(container.querySelector('[data-testid="class-summary-reject"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(rejectClassSummaryDraftApi).toHaveBeenCalledWith('10', '9')
    expect(container.querySelector('[data-testid="class-summary-draft"]')).toBeNull()

    vi.mocked(generateClassSummaryDraftApi).mockResolvedValue(draft)
    ;(
      container.querySelector('[data-testid="class-summary-generate"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container.querySelector('[data-testid="class-summary-regenerate"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(regenerateClassSummaryDraftApi).toHaveBeenCalledWith('10', '9')
    expect(
      (container.querySelector('[data-testid="class-summary-draft-input"]') as HTMLTextAreaElement)
        .value,
    ).toContain(draft.originalSummary)

    vi.mocked(confirmClassSummaryDraftApi).mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 400407,
        businessCode: 400407,
        httpStatus: 200,
        message: '课程智能助手功能当前已停用',
      }),
    )
    ;(container.querySelector('[data-testid="class-summary-confirm"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(container.querySelector('[data-testid="class-summary-error"]')?.textContent).toContain(
      '已停用',
    )
    expect(container.querySelector('[data-testid="class-summary-draft"]')).not.toBeNull()
  })

  it('hides generation actions without permission', async () => {
    await mountPanel([])
    expect(fetchClassSummaryStateApi).not.toHaveBeenCalled()
    expect(container.querySelector('[data-testid="class-summary-no-permission"]')).not.toBeNull()
    const button = container.querySelector(
      '[data-testid="class-summary-generate"]',
    ) as HTMLButtonElement
    expect(button.disabled).toBe(true)
  })
})

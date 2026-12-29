import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchCourseQaQualityApi } from '@/api/qa'
import CourseQaQualityPanel from '@/components/qa/CourseQaQualityPanel.vue'

vi.mock('@/api/qa', () => ({
  fetchCourseQaQualityApi: vi.fn(),
}))

const mockedFetch = vi.mocked(fetchCourseQaQualityApi)

async function settle() {
  await Promise.resolve()
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('CourseQaQualityPanel', () => {
  let container: HTMLDivElement
  let app: App | null = null

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    if (app) {
      app.unmount()
      app = null
    }
    container.remove()
  })

  it('shows no-data state when effectiveTurnCount is 0', async () => {
    mockedFetch.mockResolvedValueOnce({
      preset: 'LAST_7_DAYS',
      fromDate: '2026-12-23',
      toDate: '2026-12-29',
      privacyThreshold: 5,
      participatingStudentCount: 0,
      effectiveTurnCount: 0,
      qaBreakdownVisible: false,
      qaPrivacySuppressed: false,
      answeredCount: null,
      partiallyAnsweredCount: null,
      refusalCount: null,
      answeredRate: null,
      partiallyAnsweredRate: null,
      refusalRate: null,
      feedbackStudentCount: 0,
      feedbackCount: 0,
      feedbackBreakdownVisible: false,
      feedbackPrivacySuppressed: false,
      helpfulCount: null,
      unhelpfulCount: null,
      helpfulRate: null,
      feedbackParticipationRate: null,
      unhelpfulReasons: null,
    })

    app = createApp(CourseQaQualityPanel, { courseId: '101' })
    app.mount(container)
    await settle()
    expect(container.querySelector('[data-testid="qa-quality-empty"]')).not.toBeNull()
    expect(container.textContent).toContain('暂无数据')
  })

  it('shows independent privacy suppression notices for QA and feedback', async () => {
    mockedFetch.mockResolvedValueOnce({
      preset: 'LAST_7_DAYS',
      fromDate: '2026-12-23',
      toDate: '2026-12-29',
      privacyThreshold: 5,
      participatingStudentCount: 5,
      effectiveTurnCount: 10,
      qaBreakdownVisible: true,
      qaPrivacySuppressed: false,
      answeredCount: 6,
      partiallyAnsweredCount: 2,
      refusalCount: 2,
      answeredRate: 0.6,
      partiallyAnsweredRate: 0.2,
      refusalRate: 0.2,
      feedbackStudentCount: 4,
      feedbackCount: 6,
      feedbackBreakdownVisible: false,
      feedbackPrivacySuppressed: true,
      helpfulCount: null,
      unhelpfulCount: null,
      helpfulRate: null,
      feedbackParticipationRate: null,
      unhelpfulReasons: null,
    })

    app = createApp(CourseQaQualityPanel, { courseId: '101' })
    app.mount(container)
    await settle()
    expect(
      container.querySelector('[data-testid="qa-quality-answered-card"]')?.textContent,
    ).toContain('60.0%')
    expect(container.querySelector('[data-testid="qa-quality-feedback-suppressed"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="qa-quality-helpful-card"]')).toBeNull()
  })
})

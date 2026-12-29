import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchCourseQaQualityApi } from '@/api/qa'
import CourseQaQualityPanel from '@/components/qa/CourseQaQualityPanel.vue'
import { useAuthStore } from '@/stores/auth'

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
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.user = {
      id: '10',
      username: 'teacher1',
      realName: '教师一',
      displayName: '教师一',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:qa:quality'],
    }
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
    app.use(pinia)
    app.mount(container)
    await settle()
    expect(container.querySelector('[data-testid="qa-quality-empty"]')).not.toBeNull()
    expect(container.textContent).toContain('暂无数据')
  })

  it('shows independent privacy suppression notices and clears data on permission loss', async () => {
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
    app.use(pinia)
    app.mount(container)
    await settle()
    expect(
      container.querySelector('[data-testid="qa-quality-answered-card"]')?.textContent,
    ).toContain('60.0%')
    expect(container.querySelector('[data-testid="qa-quality-feedback-suppressed"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="qa-quality-helpful-card"]')).toBeNull()

    const auth = useAuthStore()
    auth.user = { ...auth.user!, permissions: [] }
    await settle()
    expect(container.querySelector('[data-testid="qa-quality-answered-card"]')).toBeNull()
  })

  it('shows QA privacy suppression notice when participating students are below threshold', async () => {
    mockedFetch.mockResolvedValueOnce({
      preset: 'LAST_7_DAYS',
      fromDate: '2026-12-23',
      toDate: '2026-12-29',
      privacyThreshold: 5,
      participatingStudentCount: 3,
      effectiveTurnCount: 6,
      qaBreakdownVisible: false,
      qaPrivacySuppressed: true,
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
    app.use(pinia)
    app.mount(container)
    await settle()
    expect(container.querySelector('[data-testid="qa-quality-qa-suppressed"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="qa-quality-answered-card"]')).toBeNull()
  })

  it('clears data and ignores late response when userType or roles change with unchanged permissions', async () => {
    let resolveLate!: (value: Awaited<ReturnType<typeof fetchCourseQaQualityApi>>) => void
    mockedFetch.mockReturnValueOnce(
      new Promise((resolve) => {
        resolveLate = resolve
      }),
    )

    app = createApp(CourseQaQualityPanel, { courseId: '101' })
    app.use(pinia)
    app.mount(container)
    await settle()

    const auth = useAuthStore()
    // Keep id, loginEpoch, and permissions unchanged, only mutate roles / userType
    auth.user = { ...auth.user!, roles: ['student'] }
    await settle()
    auth.user = { ...auth.user!, userType: 'student', roles: ['student'] }
    await settle()

    resolveLate({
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
    await settle()

    expect(container.querySelector('[data-testid="qa-quality-answered-card"]')).toBeNull()
  })
})

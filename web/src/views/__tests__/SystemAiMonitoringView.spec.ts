import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchAiRuntimeOverviewApi, triggerAdminCourseRebuildApi } from '@/api/aiMonitoring'
import { useAuthStore } from '@/stores/auth'
import SystemAiMonitoringView from '@/views/SystemAiMonitoringView.vue'

vi.mock('@/api/aiMonitoring', () => ({
  fetchAiRuntimeOverviewApi: vi.fn(),
  triggerAdminCourseRebuildApi: vi.fn(),
}))

const mockedOverview = vi.mocked(fetchAiRuntimeOverviewApi)
const mockedRebuild = vi.mocked(triggerAdminCourseRebuildApi)

async function settle() {
  await Promise.resolve()
  await Promise.resolve()
  await nextTick()
  await Promise.resolve()
  await nextTick()
}

describe('SystemAiMonitoringView', () => {
  let container: HTMLDivElement
  let app: App | null = null
  let pinia: ReturnType<typeof createPinia>

  beforeEach(() => {
    pinia = createPinia()
    setActivePinia(pinia)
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

  it('denies dual-role teacher without calling monitoring API', async () => {
    const auth = useAuthStore()
    auth.user = {
      id: '2',
      username: 'dual',
      realName: '兼管教师',
      displayName: '兼管教师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: ['system:ai-monitoring:query'],
    }
    app = createApp(SystemAiMonitoringView)
    app.use(pinia)
    app.mount(container)
    await settle()
    expect(container.querySelector('[data-testid="ai-monitoring-forbidden"]')).not.toBeNull()
    expect(mockedOverview).not.toHaveBeenCalled()
  })

  it('renders masked model overview, missing token usage label, and triggers rebuild', async () => {
    const auth = useAuthStore()
    auth.user = {
      id: '1',
      username: 'admin',
      realName: '管理员',
      displayName: '管理员',
      role: 'admin',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:ai-monitoring:query', 'system:ai-monitoring:rebuild'],
    }
    mockedOverview.mockResolvedValue({
      date: '2026-12-29',
      timezone: 'Asia/Shanghai',
      globalDisabled: false,
      globalDisabledAt: null,
      globalVersion: 1,
      activeChatModel: {
        configId: '1',
        name: 'Chat 主模型',
        modelType: 'CHAT',
        provider: 'OPENAI_COMPATIBLE',
        modelName: 'gpt-4o-mini',
        versionNo: 2,
        credentialPresent: true,
        credentialMask: '****abcd',
        spaceId: null,
        dimensions: null,
      },
      activeEmbeddingModel: null,
      todayTotalCalls: 12,
      todaySuccessCalls: 10,
      todayFailureCalls: 2,
      todayTotalRetries: 3,
      todayAvgDurationMs: 250,
      todayP95DurationMs: 600,
      tokenUsage: {
        usageProvided: false,
        totalCalls: 12,
        reportedCalls: 0,
        missingCalls: 12,
        inputTokens: null,
        outputTokens: null,
        totalTokens: null,
      },
      purposeStats: [],
      failureCounts: [{ failureCategory: 'TIMEOUT', count: 2 }],
      indexQueue: {
        pendingCount: 1,
        blockedCount: 0,
        runningCount: 0,
        retryWaitCount: 0,
        failedCount: 0,
        todaySucceededCount: 5,
      },
      rebuildCourseTotalCount: 1,
      rebuildCoursesTruncated: false,
      rebuildCourses: [
        {
          courseId: '42',
          courseNo: 'CS-101',
          courseStatus: 'ARCHIVED',
          indexState: 'REBUILD_REQUIRED',
          requiredSpaceId: '9',
          totalTargets: 3,
          pendingTargets: 3,
          readyTargets: 0,
          failedTargets: 0,
          excludedTargets: 0,
          activeJobCount: 0,
        },
      ],
      recentFailures: [],
      recentConfigChanges: [],
      alerts: [],
    })
    mockedRebuild.mockResolvedValue({
      courseId: '42',
      indexState: 'REBUILD_REQUIRED',
      enqueuedCount: 3,
    })

    app = createApp(SystemAiMonitoringView)
    app.use(pinia)
    app.mount(container)
    await settle()
    expect(
      container.querySelector('[data-testid="ai-monitoring-token-usage"]')?.textContent,
    ).toContain('未提供')
    expect(
      container.querySelector('[data-testid="ai-monitoring-chat-model"]')?.textContent,
    ).toContain('****abcd')
    ;(container.querySelector('[data-testid="ai-rebuild-btn-42"]') as HTMLButtonElement).click()
    await nextTick()
    ;(container.querySelector('[data-testid="ai-rebuild-confirm-42"]') as HTMLButtonElement).click()
    await settle()
    expect(mockedRebuild).toHaveBeenCalledWith('42', expect.any(String))
    expect(container.querySelector('[data-testid="ai-monitoring-notice"]')?.textContent).toContain(
      '3 个维护性重建任务',
    )

    // Same account loses independent-admin status -> clears overview and shows forbidden
    auth.user = { ...auth.user!, userType: 'teacher', roles: ['teacher', 'admin'] }
    await settle()
    expect(container.querySelector('[data-testid="ai-monitoring-forbidden"]')).not.toBeNull()
    expect(container.querySelector('[data-testid="ai-monitoring-chat-model"]')).toBeNull()
  })

  it('shows truncation warning and supports manual courseId rebuild when over 50 courses', async () => {
    const auth = useAuthStore()
    auth.user = {
      id: '1',
      username: 'admin',
      realName: '管理员',
      displayName: '管理员',
      role: 'admin',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:ai-monitoring:query', 'system:ai-monitoring:rebuild'],
    }
    mockedOverview.mockResolvedValue({
      date: '2026-12-29',
      timezone: 'Asia/Shanghai',
      globalDisabled: false,
      globalDisabledAt: null,
      globalVersion: 1,
      activeChatModel: null,
      activeEmbeddingModel: null,
      todayTotalCalls: 0,
      todaySuccessCalls: 0,
      todayFailureCalls: 0,
      todayTotalRetries: 0,
      todayAvgDurationMs: null,
      todayP95DurationMs: null,
      tokenUsage: {
        usageProvided: false,
        totalCalls: 0,
        reportedCalls: 0,
        missingCalls: 0,
        inputTokens: null,
        outputTokens: null,
        totalTokens: null,
      },
      purposeStats: [],
      failureCounts: [],
      indexQueue: {
        pendingCount: 0,
        blockedCount: 0,
        runningCount: 0,
        retryWaitCount: 0,
        failedCount: 0,
        todaySucceededCount: 0,
      },
      rebuildCourseTotalCount: 51,
      rebuildCoursesTruncated: true,
      rebuildCourses: [],
      recentFailures: [],
      recentConfigChanges: [],
      alerts: [],
    })
    mockedRebuild.mockResolvedValue({
      courseId: '999',
      indexState: 'REBUILD_REQUIRED',
      enqueuedCount: 2,
    })

    app = createApp(SystemAiMonitoringView)
    app.use(pinia)
    app.mount(container)
    await settle()

    expect(
      container.querySelector('[data-testid="ai-rebuild-truncated-alert"]')?.textContent,
    ).toContain('51')
    const input = container.querySelector(
      '[data-testid="ai-rebuild-manual-input"]',
    ) as HTMLInputElement
    input.value = '999'
    input.dispatchEvent(new Event('input'))
    await nextTick()
    ;(container.querySelector('[data-testid="ai-rebuild-manual-btn"]') as HTMLButtonElement).click()
    await nextTick()
    ;(
      container.querySelector('[data-testid="ai-rebuild-manual-confirm"]') as HTMLButtonElement
    ).click()
    await settle()
    expect(mockedRebuild).toHaveBeenCalledWith('999', expect.any(String))
    expect(container.querySelector('[data-testid="ai-monitoring-notice"]')?.textContent).toContain(
      '999',
    )
  })
})

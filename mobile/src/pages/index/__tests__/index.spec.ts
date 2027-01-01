// @vitest-environment jsdom
import type { MobileRecentFeedback } from '@/api/feedback'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { App } from 'vue'
import { createApp, nextTick } from 'vue'
import * as courseTasksApi from '@/api/courseTasks'
import * as coursesApi from '@/api/courses'
import * as feedbackApi from '@/api/feedback'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import HomePage from '@/pages/index/index.vue'
import { useAuthStore } from '@/store/auth'

const hooks = vi.hoisted(() => ({
  onLoad: vi.fn(),
  onShow: vi.fn(),
  onUnload: vi.fn(),
  onPullDownRefresh: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

vi.mock('@/api/courses', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courses')>()
  return { ...actual, fetchMobileCoursesApi: vi.fn() }
})
vi.mock('@/api/courseTasks', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courseTasks')>()
  return { ...actual, fetchMobileTaskTodoApi: vi.fn() }
})
vi.mock('@/api/feedback', () => ({ fetchRecentFeedbackApi: vi.fn() }))

const mockedCourses = vi.mocked(coursesApi.fetchMobileCoursesApi)
const mockedTodo = vi.mocked(courseTasksApi.fetchMobileTaskTodoApi)
const mockedFeedback = vi.mocked(feedbackApi.fetchRecentFeedbackApi)

class FakeBroadcastChannel {
  static instances: FakeBroadcastChannel[] = []
  name: string
  listeners: Array<(event: MessageEvent) => void> = []
  posted: unknown[] = []

  constructor(name: string) {
    this.name = name
    FakeBroadcastChannel.instances.push(this)
  }

  addEventListener(type: string, listener: (event: MessageEvent) => void) {
    if (type === 'message') {
      this.listeners.push(listener)
    }
  }

  postMessage(data: unknown) {
    this.posted.push(data)
    for (const inst of FakeBroadcastChannel.instances) {
      if (inst !== this && inst.name === this.name) {
        for (const listener of inst.listeners) {
          listener({ data } as MessageEvent)
        }
      }
    }
  }

  close() {}
}

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function feedback(overrides: Partial<MobileRecentFeedback> = {}): MobileRecentFeedback {
  return {
    evaluationId: 'e1',
    courseId: '10',
    courseName: '数据库原理',
    className: '计科 2024 级 1 班',
    courseStatus: 'ONGOING',
    taskId: '101',
    taskTitle: '同名作业',
    score: 95,
    feedback: '修正后的反馈一',
    version: 2,
    publishedAt: '2026-12-30T01:00:00Z',
    updatedAt: '2026-12-31T02:00:00Z',
    ...overrides,
  }
}

describe('mobile home recent feedback (5C)', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let navigateTo: ReturnType<typeof vi.fn>
  let stopPullDownRefresh: ReturnType<typeof vi.fn>

  beforeEach(() => {
    setActivePinia(createPinia())
    useAuthStore().setSession('token-1', {
      id: '2',
      username: 'S2024001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
      userType: 'student',
      permissions: ['course:task:query', 'course:course:list'],
    })
    container = document.createElement('div')
    document.body.appendChild(container)
    navigateTo = vi.fn()
    stopPullDownRefresh = vi.fn()
    hooks.onLoad.mockReset()
    hooks.onShow.mockReset()
    hooks.onUnload.mockReset()
    hooks.onPullDownRefresh.mockReset()
    vi.stubGlobal('definePage', vi.fn())
    vi.stubGlobal('uni', {
      navigateTo,
      switchTab: vi.fn(),
      stopPullDownRefresh,
      showToast: vi.fn(),
      showModal: vi.fn(),
    })
    mockedCourses.mockReset()
    mockedCourses.mockResolvedValue({ list: [], total: 0 })
    mockedTodo.mockReset()
    mockedTodo.mockResolvedValue({
      ongoingCourseCount: 2,
      pendingCount: 0,
      overdueRequiredCount: 0,
      requiredTasks: [],
      optionalTasks: [],
    })
    mockedFeedback.mockReset()
    mockedFeedback.mockResolvedValue({ items: [] })
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
    vi.unstubAllGlobals()
  })

  async function mountAndShow() {
    app = createApp(HomePage)
    app.mount(container)
    const onShow = hooks.onShow.mock.calls.at(-1)?.[0] as (() => void) | undefined
    expect(onShow).toBeTypeOf('function')
    onShow!()
    await flushAsync()
  }

  async function showAgain() {
    const onShow = hooks.onShow.mock.calls.at(-1)?.[0] as (() => void) | undefined
    onShow!()
    await flushAsync()
  }

  it('renders recent feedback across courses and same-name tasks, showing corrections and navigating with ids only', async () => {
    mockedFeedback.mockResolvedValue({
      items: [
        feedback({
          content: 'ANSWER_SECRET_SHOULD_NOT_RENDER',
        } as Partial<MobileRecentFeedback>),
        feedback({
          evaluationId: 'e2',
          courseId: '20',
          courseName: '操作系统',
          className: '计科 2024 级 2 班',
          courseStatus: 'ARCHIVED',
          taskId: '202',
          taskTitle: '同名作业',
          score: 80,
          feedback: '归档课程反馈',
          version: 1,
          publishedAt: '2026-12-29T01:00:00Z',
          updatedAt: '2026-12-29T01:00:00Z',
        }),
      ],
    })
    await mountAndShow()

    expect(mockedFeedback).toHaveBeenCalledTimes(1)
    expect(mockedFeedback).toHaveBeenCalledWith()
    const items = Array.from(
      container.querySelectorAll('[data-testid^="home-feedback-item-"]'),
    )
    expect(items.map(el => el.getAttribute('data-testid'))).toEqual([
      'home-feedback-item-e1',
      'home-feedback-item-e2',
    ])
    const first = items[0] as HTMLElement
    const second = items[1] as HTMLElement
    expect(first.textContent).toContain('数据库原理')
    expect(first.textContent).toContain('同名作业')
    expect(first.textContent).toContain('95 分')
    expect(first.textContent).toContain('修正后的反馈一')
    expect(first.textContent).toContain('已修正')
    expect(first.textContent).toContain('2026-12-31 10:00')
    expect(second.textContent).toContain('操作系统')
    expect(second.textContent).toContain('同名作业')
    expect(second.textContent).toContain('已归档')
    expect(second.textContent).toContain('80 分')
    expect(second.textContent).toContain('归档课程反馈')
    expect(container.textContent).not.toContain('ANSWER_SECRET_SHOULD_NOT_RENDER')

    first.click()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/task-detail?courseId=10&taskId=101',
    })
    const url = navigateTo.mock.calls[0]?.[0]?.url as string
    expect(url).not.toContain('feedback')
    expect(url).not.toContain('修正后的反馈一')
    expect(url).not.toContain('e1')
    expect(container.textContent).not.toContain('ANSWER_SECRET_SHOULD_NOT_RENDER')

    second.click()
    expect(navigateTo).toHaveBeenLastCalledWith({
      url: '/pages/course/task-detail?courseId=20&taskId=202',
    })
  })

  it('shows explicit empty state when the learner has no published feedback', async () => {
    mockedFeedback.mockResolvedValue({ items: [] })
    await mountAndShow()

    expect(container.querySelector('[data-testid="home-feedback-empty"]')?.textContent).toContain(
      '暂无近期反馈',
    )
    expect(container.querySelector('[data-testid="home-feedback-list"]')).toBeNull()
    expect(container.querySelector('[data-testid="home-feedback-error"]')).toBeNull()
  })

  it('shows retryable error instead of stale feedback and recovers on retry', async () => {
    mockedFeedback
      .mockRejectedValueOnce(
        createHttpError({
          type: HttpErrorType.ServiceUnavailable,
          code: 503,
          statusCode: 503,
          message: '近期反馈服务暂不可用',
        }),
      )
      .mockResolvedValueOnce({ items: [feedback()] })
    await mountAndShow()

    expect(container.querySelector('[data-testid="home-feedback-error"]')?.textContent).toContain(
      '近期反馈服务暂不可用',
    )
    expect(container.querySelector('[data-testid="home-feedback-list"]')).toBeNull()
    const retry = container.querySelector(
      '[data-testid="home-feedback-retry"]',
    ) as HTMLElement | null
    expect(retry).not.toBeNull()
    retry!.click()
    await flushAsync()

    expect(mockedFeedback).toHaveBeenCalledTimes(2)
    expect(container.querySelector('[data-testid="home-feedback-error"]')).toBeNull()
    expect(
      container.querySelector('[data-testid="home-feedback-item-e1"]')?.textContent,
    ).toContain('修正后的反馈一')
  })

  it('refreshes on show, replaces corrections in place, and clears after leaving the course', async () => {
    mockedFeedback
      .mockResolvedValueOnce({ items: [feedback()] })
      .mockResolvedValueOnce({
        items: [
          feedback({
            score: 98,
            feedback: '第二次修正反馈',
            version: 3,
            updatedAt: '2026-12-31T04:00:00Z',
          }),
        ],
      })
      .mockResolvedValueOnce({ items: [] })
    await mountAndShow()

    expect(mockedFeedback).toHaveBeenCalledTimes(1)
    expect(
      container.querySelectorAll('[data-testid^="home-feedback-item-"]'),
    ).toHaveLength(1)
    expect(container.textContent).toContain('修正后的反馈一')

    await showAgain()
    expect(mockedFeedback).toHaveBeenCalledTimes(2)
    const afterCorrection = container.querySelectorAll('[data-testid^="home-feedback-item-"]')
    expect(afterCorrection).toHaveLength(1)
    expect(container.querySelector('[data-testid="home-feedback-item-e1"]')?.textContent).toContain(
      '第二次修正反馈',
    )
    expect(container.textContent).toContain('98 分')
    expect(container.textContent).not.toContain('修正后的反馈一')

    await showAgain()
    expect(mockedFeedback).toHaveBeenCalledTimes(3)
    expect(container.querySelectorAll('[data-testid^="home-feedback-item-"]')).toHaveLength(0)
    expect(container.querySelector('[data-testid="home-feedback-empty"]')?.textContent).toContain(
      '暂无近期反馈',
    )
    expect(container.textContent).not.toContain('第二次修正反馈')
  })

  it('clears private feedback immediately when access is revoked with 403', async () => {
    mockedFeedback
      .mockResolvedValueOnce({ items: [feedback()] })
      .mockRejectedValueOnce(
        createHttpError({
          type: HttpErrorType.Business,
          code: 403,
          statusCode: 403,
          message: '无权查看近期反馈或您已离开课程',
        }),
      )
    await mountAndShow()
    expect(container.textContent).toContain('修正后的反馈一')

    await showAgain()
    expect(container.querySelectorAll('[data-testid^="home-feedback-item-"]')).toHaveLength(0)
    expect(container.querySelector('[data-testid="home-feedback-error"]')?.textContent).toContain(
      '无权查看近期反馈或您已离开课程',
    )
    expect(container.textContent).not.toContain('修正后的反馈一')
  })

  it('reloads feedback on pull-down refresh', async () => {
    mockedFeedback
      .mockResolvedValueOnce({ items: [feedback()] })
      .mockResolvedValueOnce({ items: [] })
    await mountAndShow()
    expect(container.textContent).toContain('修正后的反馈一')

    const onPullDownRefresh = hooks.onPullDownRefresh.mock.calls.at(-1)?.[0] as
      | (() => Promise<void> | void)
      | undefined
    expect(onPullDownRefresh).toBeTypeOf('function')
    await onPullDownRefresh!()
    await flushAsync()

    expect(mockedFeedback).toHaveBeenCalledTimes(2)
    expect(stopPullDownRefresh).toHaveBeenCalledTimes(1)
    expect(container.querySelector('[data-testid="home-feedback-empty"]')).not.toBeNull()
  })

  it('clears account A feedback immediately on cross-tab login B and renders only B feedback', async () => {
    FakeBroadcastChannel.instances = []
    vi.stubGlobal('BroadcastChannel', FakeBroadcastChannel)
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('token-a', {
      id: '2',
      username: 'S2024001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
      userType: 'student',
      permissions: ['course:task:query', 'course:course:list'],
    }, null, 'sess-a')
    mockedFeedback
      .mockResolvedValueOnce({ items: [feedback({ evaluationId: 'ea', feedback: 'A账号反馈' })] })
    let resolveB!: (value: { items: MobileRecentFeedback[] }) => void
    mockedFeedback.mockImplementationOnce(() => new Promise((resolve) => {
      resolveB = resolve
    }))
    await mountAndShow()
    expect(container.textContent).toContain('A账号反馈')

    const peer = new FakeBroadcastChannel('learnloop_mobile_auth')
    peer.postMessage({
      type: 'SESSION_LOGGED_IN',
      accessToken: 'token-b',
      expiresIn: 1800,
      sessionExpiresAt: '2027-01-05T08:00:00Z',
      sessionId: 'sess-b',
      user: {
        id: '3',
        username: 'S2024002',
        realName: '李同学',
        displayName: '李同学',
        role: 'student',
        permissions: ['course:task:query', 'course:course:list'],
      },
    })
    await nextTick()

    expect(auth.user?.id).toBe('3')
    expect(container.textContent).not.toContain('A账号反馈')
    expect(container.querySelector('[data-testid="home-feedback-item-ea"]')).toBeNull()
    expect(container.querySelector('[data-testid="home-feedback-list"]')).toBeNull()

    resolveB({ items: [feedback({ evaluationId: 'eb', feedback: 'B账号反馈', taskTitle: 'B的作业' })] })
    await flushAsync()

    expect(mockedFeedback).toHaveBeenCalledTimes(2)
    expect(container.querySelectorAll('[data-testid^="home-feedback-item-"]')).toHaveLength(1)
    expect(container.querySelector('[data-testid="home-feedback-item-eb"]')?.textContent).toContain('B账号反馈')
    expect(container.textContent).not.toContain('A账号反馈')
  })

  it('clears feedback on logout, ignores a late account A response after login B, and renders B only', async () => {
    const auth = useAuthStore()
    mockedFeedback.mockResolvedValueOnce({ items: [feedback({ evaluationId: 'ea', feedback: 'A账号反馈' })] })
    await mountAndShow()
    expect(container.textContent).toContain('A账号反馈')

    let resolveLateA!: (value: { items: MobileRecentFeedback[] }) => void
    mockedFeedback.mockImplementationOnce(() => new Promise((resolve) => {
      resolveLateA = resolve
    }))
    await showAgain()
    expect(mockedFeedback).toHaveBeenCalledTimes(2)

    auth.clearSession()
    await nextTick()
    expect(container.textContent).not.toContain('A账号反馈')
    expect(container.querySelector('[data-testid="home-feedback-item-ea"]')).toBeNull()
    expect(container.querySelector('[data-testid="home-feedback-empty"]')).not.toBeNull()

    mockedFeedback.mockResolvedValueOnce({ items: [feedback({ evaluationId: 'eb', feedback: 'B账号反馈', taskTitle: 'B的作业' })] })
    auth.setSession('token-b', {
      id: '3',
      username: 'S2024002',
      realName: '李同学',
      displayName: '李同学',
      role: 'student',
      userType: 'student',
      permissions: ['course:task:query', 'course:course:list'],
    }, null, 'sess-b')
    await flushAsync()

    expect(mockedFeedback).toHaveBeenCalledTimes(3)
    expect(container.querySelector('[data-testid="home-feedback-item-eb"]')?.textContent).toContain('B账号反馈')
    expect(container.textContent).not.toContain('A账号反馈')

    resolveLateA({ items: [feedback({ evaluationId: 'ea-late', feedback: 'A迟到反馈', taskTitle: 'A的作业' })] })
    await flushAsync()

    expect(container.textContent).toContain('B账号反馈')
    expect(container.textContent).not.toContain('A迟到反馈')
    expect(container.querySelector('[data-testid="home-feedback-item-ea-late"]')).toBeNull()
    expect(container.querySelectorAll('[data-testid^="home-feedback-item-"]')).toHaveLength(1)
  })
})

// @vitest-environment jsdom
import type { MobileKnowledgePointDetail } from '@/api/courseKnowledge'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { App } from 'vue'
import { createApp, nextTick } from 'vue'
import * as knowledgeApi from '@/api/courseKnowledge'
import KnowledgeDetailPage from '@/pages/course/knowledge-detail.vue'
import { useAuthStore } from '@/store/auth'

const hooks = vi.hoisted(() => ({
  onLoad: vi.fn(),
  onShow: vi.fn(),
  onHide: vi.fn(),
  onUnload: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

const route = vi.hoisted(() => ({
  path: '/pages/course/knowledge-detail',
  query: {} as Record<string, unknown>,
}))
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  return { useRoute: () => reactive(route) }
})

vi.mock('@/api/courseKnowledge', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courseKnowledge')>()
  return { ...actual, fetchMobileKnowledgeDetailApi: vi.fn() }
})

const mockedDetail = vi.mocked(knowledgeApi.fetchMobileKnowledgeDetailApi)

async function flushAsync() {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function makeDetail(overrides: Partial<MobileKnowledgePointDetail> = {}): MobileKnowledgePointDetail {
  return {
    id: '5',
    courseId: '10',
    parentId: '1',
    nodeType: 'POINT',
    name: '索引',
    fullPath: '第一章 / 索引',
    depth: 2,
    description: '索引用于加速查询。',
    learningObjective: '理解 B+ 树索引。',
    difficulty: 'BASIC',
    estimatedMinutes: 20,
    isKeyPoint: true,
    courseStatus: 'ONGOING',
    readOnly: false,
    prerequisites: [],
    dependents: [],
    linkedTasks: [],
    ...overrides,
  }
}

describe('mobile knowledge detail learning-record entry (5D)', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let navigateTo: ReturnType<typeof vi.fn>

  beforeEach(() => {
    setActivePinia(createPinia())
    container = document.createElement('div')
    document.body.appendChild(container)
    navigateTo = vi.fn()
    hooks.onLoad.mockReset()
    hooks.onShow.mockReset()
    hooks.onHide.mockReset()
    hooks.onUnload.mockReset()
    vi.stubGlobal('definePage', vi.fn())
    vi.stubGlobal('uni', {
      navigateTo,
      navigateBack: vi.fn(),
      switchTab: vi.fn(),
      showToast: vi.fn(),
    })
    mockedDetail.mockReset()
    mockedDetail.mockResolvedValue(makeDetail())
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container.remove()
    document.body.innerHTML = ''
    vi.unstubAllGlobals()
  })

  async function mountAndLoad(permissions: string[], detail = makeDetail()) {
    useAuthStore().setSession('token-1', {
      id: '2',
      username: 'S2024001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
      userType: 'student',
      permissions,
    })
    mockedDetail.mockResolvedValue(detail)
    route.query = { courseId: '10', pointId: '5' }
    app = createApp(KnowledgeDetailPage)
    app.mount(container)
    const onLoad = hooks.onLoad.mock.calls.at(-1)?.[0] as ((options: Record<string, unknown>) => void) | undefined
    const onShow = hooks.onShow.mock.calls.at(-1)?.[0] as (() => void) | undefined
    onLoad?.({ courseId: '10', pointId: '5' })
    onShow?.()
    await flushAsync()
  }

  it('hides the learning-record entry without course:record:manage', async () => {
    await mountAndLoad(['course:qa:ask'])

    expect(container.textContent).toContain('索引')
    expect(container.querySelector('[data-testid="knowledge-records-btn"]')).toBeNull()
  })

  it('opens the filtered learning-record page for the current course and point when permitted', async () => {
    await mountAndLoad(['course:record:manage'])

    const button = container.querySelector(
      '[data-testid="knowledge-records-btn"]',
    ) as HTMLElement | null
    expect(button).not.toBeNull()
    expect(button!.textContent).toContain('学习记录')
    button!.click()
    expect(navigateTo).toHaveBeenCalledTimes(1)
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=10&pointId=5',
    })
  })

  it('keeps the entry available as read-only for an archived course', async () => {
    await mountAndLoad(
      ['course:record:manage'],
      makeDetail({ courseStatus: 'ARCHIVED', readOnly: true }),
    )

    expect(container.querySelector('[data-testid="archived-readonly"]')).not.toBeNull()
    const button = container.querySelector(
      '[data-testid="knowledge-records-btn"]',
    ) as HTMLElement | null
    expect(button).not.toBeNull()
    button!.click()
    expect(navigateTo).toHaveBeenCalledWith({
      url: '/pages/course/learning-records?courseId=10&pointId=5',
    })
  })
})

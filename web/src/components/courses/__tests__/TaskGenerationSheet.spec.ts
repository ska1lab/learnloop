import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  confirmAgentDraftApi,
  generateAgentTaskDraftApi,
  regenerateAgentTaskDraftApi,
  rejectAgentDraftApi,
} from '@/api/agent'
import TaskGenerationSheet from '@/components/courses/TaskGenerationSheet.vue'
import type { AgentDraft } from '@/types/agent'
import type { CourseTaskDetail } from '@/types/courseTask'
import { ApiError } from '@/utils/request'

vi.mock('@/api/agent', () => ({
  generateAgentTaskDraftApi: vi.fn(),
  confirmAgentDraftApi: vi.fn(),
  rejectAgentDraftApi: vi.fn(),
  regenerateAgentTaskDraftApi: vi.fn(),
}))

const draft: AgentDraft = {
  id: '31',
  courseId: '10',
  scene: 'TASK_GENERATION',
  status: 'PENDING',
  pointId: '5',
  pointName: '需求分析',
  pointFullPath: '第一章 / 需求分析',
  requirement: '设计预习任务',
  originalTitle: '需求分析预习',
  originalInstructions: '阅读讲义并总结需求获取步骤',
  finalTitle: null,
  finalInstructions: null,
  modified: false,
  evidence: [
    {
      rank: 1,
      materialId: '11',
      materialName: '需求工程讲义',
      versionId: '12',
      versionNo: 2,
      chunkId: '13',
      displayLocation: '第 3 页 第 2 段',
      location: { page: 3 },
      snippet: '需求分析包括需求获取、分析与规格说明。',
      cited: true,
    },
  ],
  expiresAt: '2026-12-30T00:00:00Z',
  createTime: '2026-12-29T00:00:00Z',
  decidedAt: null,
  invalidatedReason: null,
  taskId: null,
  audience: 'STUDENT',
  impact: '确认后仅创建本课教学任务草稿，不会自动发布，学生暂不可见。',
}

const createdTask = {
  id: '88',
  courseId: '10',
  title: '需求分析预习（修订）',
  source: 'AGENT_DRAFT',
  status: 'DRAFT',
  version: 1,
} as CourseTaskDetail

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('TaskGenerationSheet', () => {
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
  })

  it('generates preview with evidence, edits and confirms into a task draft', async () => {
    vi.mocked(generateAgentTaskDraftApi).mockResolvedValue(draft)
    vi.mocked(confirmAgentDraftApi).mockResolvedValue({
      draftId: '31',
      status: 'ACCEPTED',
      modified: true,
      taskId: '88',
      decidedAt: '2026-12-29T01:00:00Z',
      task: createdTask,
    })
    const created: CourseTaskDetail[] = []
    let openValue: boolean | null = null

    app = createApp(TaskGenerationSheet, {
      open: true,
      courseId: '10',
      pointOptions: [
        { id: '5', name: '需求分析', fullPath: '第一章 / 需求分析', status: 'ACTIVE' },
        { id: '6', name: '已停用', fullPath: '第一章 / 已停用', status: 'ARCHIVED' },
      ],
      onCreated: (task: CourseTaskDetail) => created.push(task),
      'onUpdate:open': (value: boolean) => {
        openValue = value
      },
    })
    app.mount(container)
    await flushAsync()

    const select = document.body.querySelector(
      '[data-testid="task-gen-point-select"]',
    ) as HTMLSelectElement
    expect(select.options.length).toBe(2)
    select.value = '5'
    select.dispatchEvent(new Event('change'))
    const requirement = document.body.querySelector(
      '[data-testid="task-gen-requirement-input"]',
    ) as HTMLTextAreaElement
    requirement.value = '设计预习任务'
    requirement.dispatchEvent(new Event('input'))
    await flushAsync()

    const generateBtn = document.body.querySelector(
      '[data-testid="task-gen-generate-btn"]',
    ) as HTMLButtonElement
    expect(generateBtn.disabled).toBe(false)
    generateBtn.click()
    await flushAsync()

    expect(generateAgentTaskDraftApi).toHaveBeenCalledWith('10', {
      pointId: '5',
      requirement: '设计预习任务',
    })
    expect(document.body.textContent ?? '').toContain('需求工程讲义')
    expect(document.body.textContent ?? '').toContain('第 3 页 第 2 段')
    expect(document.body.textContent ?? '').toContain('学生暂不可见')

    const titleInput = document.body.querySelector(
      '[data-testid="task-gen-title-input"]',
    ) as HTMLInputElement
    titleInput.value = '需求分析预习（修订）'
    titleInput.dispatchEvent(new Event('input'))
    await flushAsync()

    const confirmBtn = document.body.querySelector(
      '[data-testid="task-gen-confirm-btn"]',
    ) as HTMLButtonElement
    confirmBtn.click()
    await flushAsync()

    expect(confirmAgentDraftApi).toHaveBeenCalledWith('10', '31', {
      title: '需求分析预习（修订）',
      instructions: '阅读讲义并总结需求获取步骤',
    })
    expect(created).toHaveLength(1)
    expect(created[0].id).toBe('88')
    expect(openValue).toBe(false)
  })

  it('supports regenerate and reject without formal writes', async () => {
    vi.mocked(generateAgentTaskDraftApi).mockResolvedValue(draft)
    vi.mocked(regenerateAgentTaskDraftApi).mockResolvedValue({ ...draft, id: '32' })
    vi.mocked(rejectAgentDraftApi).mockResolvedValue({
      draftId: '32',
      status: 'REJECTED',
      modified: false,
      taskId: null,
      decidedAt: '2026-12-29T01:00:00Z',
      task: null,
    })
    app = createApp(TaskGenerationSheet, {
      open: true,
      courseId: '10',
      pointOptions: [{ id: '5', name: '需求分析', fullPath: '需求分析', status: 'ACTIVE' }],
    })
    app.mount(container)
    await flushAsync()
    const select = document.body.querySelector(
      '[data-testid="task-gen-point-select"]',
    ) as HTMLSelectElement
    select.value = '5'
    select.dispatchEvent(new Event('change'))
    const requirement = document.body.querySelector(
      '[data-testid="task-gen-requirement-input"]',
    ) as HTMLTextAreaElement
    requirement.value = '设计要求'
    requirement.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="task-gen-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    ;(
      document.body.querySelector('[data-testid="task-gen-regenerate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(regenerateAgentTaskDraftApi).toHaveBeenCalledWith('10', '31')
    expect(document.body.querySelector('[data-testid="task-gen-preview"]')).not.toBeNull()

    ;(
      document.body.querySelector('[data-testid="task-gen-reject-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(rejectAgentDraftApi).toHaveBeenCalledWith('10', '32')
    expect(document.body.querySelector('[data-testid="task-gen-preview"]')).toBeNull()
    expect(document.body.textContent ?? '').toContain('正式任务数据未发生变更')
  })

  it('shows generate errors such as rate limit without hiding manual path externally', async () => {
    vi.mocked(generateAgentTaskDraftApi).mockRejectedValue(
      new ApiError({
        kind: 'rate_limited',
        code: 429,
        httpStatus: 429,
        message: '助手请求过于频繁，请稍后重试',
      }),
    )
    app = createApp(TaskGenerationSheet, {
      open: true,
      courseId: '10',
      pointOptions: [{ id: '5', name: '需求分析', fullPath: '需求分析', status: 'ACTIVE' }],
    })
    app.mount(container)
    await flushAsync()
    const select = document.body.querySelector(
      '[data-testid="task-gen-point-select"]',
    ) as HTMLSelectElement
    select.value = '5'
    select.dispatchEvent(new Event('change'))
    const requirement = document.body.querySelector(
      '[data-testid="task-gen-requirement-input"]',
    ) as HTMLTextAreaElement
    requirement.value = '设计要求'
    requirement.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="task-gen-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(document.body.querySelector('[data-testid="task-gen-error"]')?.textContent).toContain(
      '助手请求过于频繁',
    )
    expect(document.body.querySelector('[data-testid="task-gen-preview"]')).toBeNull()
  })

  it('shows audience scope and disables an invalidated draft after confirm conflict', async () => {
    vi.mocked(generateAgentTaskDraftApi).mockResolvedValue(draft)
    vi.mocked(confirmAgentDraftApi).mockRejectedValue(
      new ApiError({
        kind: 'business',
        code: 400404,
        httpStatus: 200,
        businessCode: 400404,
        message: '草案已过期，请重新生成',
      }),
    )
    app = createApp(TaskGenerationSheet, {
      open: true,
      courseId: '10',
      pointOptions: [{ id: '5', name: '需求分析', fullPath: '需求分析', status: 'ACTIVE' }],
    })
    app.mount(container)
    await flushAsync()
    const select = document.body.querySelector(
      '[data-testid="task-gen-point-select"]',
    ) as HTMLSelectElement
    select.value = '5'
    select.dispatchEvent(new Event('change'))
    const requirement = document.body.querySelector(
      '[data-testid="task-gen-requirement-input"]',
    ) as HTMLTextAreaElement
    requirement.value = '设计要求'
    requirement.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="task-gen-generate-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(document.body.querySelector('[data-testid="task-gen-audience"]')?.textContent).toContain(
      '本课学生可见资料',
    )
    ;(
      document.body.querySelector('[data-testid="task-gen-confirm-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(document.body.querySelector('[data-testid="task-gen-error"]')?.textContent).toContain(
      '草案已过期',
    )
    expect(
      document.body.querySelector('[data-testid="task-gen-invalidated-reason"]')?.textContent,
    ).toContain('草案已过期')
    expect(
      document.body.querySelector('[data-testid="task-gen-draft-status"]')?.textContent,
    ).toContain('INVALIDATED')
    expect(
      (document.body.querySelector('[data-testid="task-gen-confirm-btn"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)
  })
})

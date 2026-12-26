import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchTaskPublishPreviewApi, publishCourseTaskApi } from '@/api/courseTasks'
import TaskPublishPreviewDialog from '@/components/courses/TaskPublishPreviewDialog.vue'
import type { CourseTaskPublishPreview } from '@/types/courseTask'

vi.mock('@/api/courseTasks', () => ({
  fetchTaskPublishPreviewApi: vi.fn(),
  publishCourseTaskApi: vi.fn(),
}))

const blockedPreview: CourseTaskPublishPreview = {
  taskId: '55',
  courseId: '10',
  courseName: '操作系统',
  className: '软件3班',
  academicYear: 2026,
  term: 'FIRST',
  courseStatus: 'ONGOING',
  taskStatus: 'DRAFT',
  version: 2,
  title: '预习进程调度',
  taskType: 'PREVIEW',
  instructions: '阅读讲义第三章',
  learningObjective: '理解时间片轮转',
  estimatedMinutes: 30,
  priority: 'NORMAL',
  requirement: 'REQUIRED',
  dueAt: '2026-12-28T15:59:00Z',
  eligibleStudentCount: 35,
  knowledgePoints: [
    { id: '1', name: '进程调度', fullPath: '第3章 / 进程调度', status: 'ACTIVE' },
    { id: '2', name: '旧节点', fullPath: '第3章 / 旧节点', status: 'ARCHIVED' },
  ],
  archivedKnowledgePoints: [
    { id: '2', name: '旧节点', fullPath: '第3章 / 旧节点', status: 'ARCHIVED' },
  ],
  canPublish: false,
  blockingReasons: [
    { code: 'ARCHIVED_KNOWLEDGE_POINTS', message: '以下关联知识点已停用：第3章 / 旧节点' },
  ],
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('TaskPublishPreviewDialog', () => {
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

  it('highlights course, class, scope, Beijing deadline and blocks confirm when archived kp present', async () => {
    vi.mocked(fetchTaskPublishPreviewApi).mockResolvedValue(blockedPreview)

    app = createApp(TaskPublishPreviewDialog, {
      open: true,
      courseId: '10',
      taskId: '55',
    })
    app.mount(container)
    await flushAsync()

    const bodyText = document.body.textContent ?? ''
    expect(bodyText).toContain('操作系统')
    expect(bodyText).toContain('软件3班')
    expect(bodyText).toContain('35 人')
    expect(bodyText).toContain('2026-12-28 23:59（北京时间）')
    expect(bodyText).toContain('第3章 / 旧节点')

    const confirmBtn = document.body.querySelector(
      '[data-testid="confirm-publish-btn"]',
    ) as HTMLButtonElement
    expect(confirmBtn).not.toBeNull()
    expect(confirmBtn.disabled).toBe(true)
    expect(publishCourseTaskApi).not.toHaveBeenCalled()
  })
})

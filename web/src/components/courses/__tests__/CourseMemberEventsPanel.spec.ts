import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref, type App } from 'vue'
import { fetchCourseMemberEventsApi } from '@/api/courseStudents'
import CourseMemberEventsPanel from '@/components/courses/CourseMemberEventsPanel.vue'
import type { CourseMemberEventItem } from '@/types/courseStudents'

vi.mock('@/api/courseStudents', () => ({
  fetchCourseMemberEventsApi: vi.fn(),
}))

const mockedEvents = vi.mocked(fetchCourseMemberEventsApi)

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

const sampleEvent: CourseMemberEventItem = {
  id: '1',
  courseId: '101',
  userId: '21',
  username: '001024',
  realName: '张同学',
  memberRole: 'STUDENT',
  actorUserId: '10',
  actorUsername: 'T10001',
  actorRealName: '王老师',
  operationId: 'op-1',
  eventType: 'STUDENT_REMOVED',
  beforeStatus: 'ACTIVE',
  afterStatus: 'REMOVED',
  source: 'TEACHER_MANAGE',
  reason: null,
  occurredAt: '2026-12-25T08:00:00Z',
}

describe('CourseMemberEventsPanel', () => {
  let host: HTMLDivElement
  let app: App<Element> | null = null

  beforeEach(() => {
    host = document.createElement('div')
    document.body.appendChild(host)
    vi.clearAllMocks()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    host.remove()
  })

  it('renders member event history without platform audit details', async () => {
    mockedEvents.mockResolvedValue({ list: [sampleEvent], total: 1 })
    app = createApp(CourseMemberEventsPanel, { courseId: '101' })
    app.mount(host)
    await flushAsync()

    expect(host.textContent).toContain('教师移除学生')
    expect(host.textContent).toContain('001024')
    expect(host.textContent).toContain('正常在课')
    expect(host.textContent).toContain('教师移除')
    expect(host.textContent).toContain('王老师')
  })

  it('clears previous course events when courseId switches (H02)', async () => {
    let resolveOld!: (val: { list: CourseMemberEventItem[]; total: number }) => void
    mockedEvents
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolveOld = resolve
          }),
      )
      .mockResolvedValueOnce({ list: [], total: 0 })

    const cid = ref('101')
    app = createApp({
      setup() {
        return () => h(CourseMemberEventsPanel, { courseId: cid.value })
      },
    })
    app.mount(host)
    await flushAsync()

    cid.value = '202'
    await flushAsync()
    expect(host.textContent).toContain('暂无成员变更记录')

    resolveOld({ list: [sampleEvent], total: 1 })
    await flushAsync()
    expect(host.textContent).not.toContain('001024')
  })
})

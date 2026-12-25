import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  addCollaboratorApi,
  fetchTeacherMembersApi,
  leaveCourseAsTeacherApi,
  lookupTeacherApi,
  removeCollaboratorApi,
} from '@/api/courseTeam'
import { fetchCourseDetailApi } from '@/api/courses'
import CourseTeacherTeamPanel from '@/components/courses/CourseTeacherTeamPanel.vue'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseDetail } from '@/types/course'
import { COURSE_MEMBER_ALREADY_JOINED_CODE, type TeacherMemberItem } from '@/types/courseTeam'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courseTeam', () => ({
  fetchTeacherMembersApi: vi.fn(),
  lookupTeacherApi: vi.fn(),
  addCollaboratorApi: vi.fn(),
  removeCollaboratorApi: vi.fn(),
  leaveCourseAsTeacherApi: vi.fn(),
}))

vi.mock('@/api/courses', () => ({
  fetchCourseDetailApi: vi.fn(),
}))

const mockedList = vi.mocked(fetchTeacherMembersApi)
const mockedLookup = vi.mocked(lookupTeacherApi)
const mockedAdd = vi.mocked(addCollaboratorApi)
const mockedRemove = vi.mocked(removeCollaboratorApi)
const mockedLeave = vi.mocked(leaveCourseAsTeacherApi)
const mockedDetail = vi.mocked(fetchCourseDetailApi)

function makeCourse(role: 'OWNER' | 'COLLABORATOR' = 'OWNER'): CourseDetail {
  return {
    id: '101',
    courseNo: 'LL-2026ABC234',
    name: '数据库原理',
    className: '软件1班',
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: null,
    endDate: null,
    owner: { userId: '2', realName: '张老师', username: 'T10001' },
    status: 'ONGOING',
    version: 2,
    myCourseRole: role,
    studentCount: 10,
    teacherCount: 2,
    dateReminder: null,
    allowedActions: {
      edit: role === 'OWNER',
      open: false,
      archive: role === 'OWNER',
      restore: false,
      delete: false,
    },
    updateTime: '2026-12-25T08:00:00Z',
    description: null,
    objective: null,
    openedAt: '2026-12-01T08:00:00Z',
    archivedAt: null,
    createTime: '2026-12-01T08:00:00Z',
    lifecycleHistory: [],
  }
}

const sampleMembers: TeacherMemberItem[] = [
  {
    userId: '2',
    username: 'T10001',
    realName: '张老师',
    college: '计算机学院',
    professionalTitle: '教授',
    userStatus: 'ENABLED',
    memberRole: 'TEACHER',
    memberStatus: 'ACTIVE',
    isOwner: true,
    joinedAt: '2026-12-01T08:00:00Z',
    endedAt: null,
    joinSource: 'COURSE_CREATE',
  },
  {
    userId: '15',
    username: '00T10015',
    realName: '李老师',
    college: '软件学院',
    professionalTitle: '副教授',
    userStatus: 'ENABLED',
    memberRole: 'TEACHER',
    memberStatus: 'ACTIVE',
    isOwner: false,
    joinedAt: '2026-12-05T08:00:00Z',
    endedAt: null,
    joinSource: 'TEACHER_ADD',
  },
]

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('CourseTeacherTeamPanel', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    mockedList.mockReset()
    mockedLookup.mockReset()
    mockedAdd.mockReset()
    mockedRemove.mockReset()
    mockedLeave.mockReset()
    mockedDetail.mockReset()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  async function mountPanel(
    role: 'OWNER' | 'COLLABORATOR',
    userId = role === 'OWNER' ? '2' : '15',
  ) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('tok', {
      id: userId,
      username: userId === '2' ? 'T10001' : '00T10015',
      realName: userId === '2' ? '张老师' : '李老师',
      displayName: userId === '2' ? '张老师' : '李老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [
        'course:member:list',
        'course:member:lookup',
        'course:member:add',
        'course:member:remove',
        'course:member:leave',
      ],
    })
    const context = useCourseContextStore()
    context.setCourse(makeCourse(role))
    mockedDetail.mockResolvedValue(makeCourse(role))

    const onLeft = vi.fn()
    app = createApp(CourseTeacherTeamPanel, { courseId: '101', onLeft })
    app.use(pinia)
    app.mount(container!)
    await flushAsync()
    return { onLeft }
  }

  it('allows owner to lookup by leading-zero employee number and add collaborator', async () => {
    mockedList.mockResolvedValue({ list: sampleMembers, total: 2 })
    mockedLookup.mockResolvedValueOnce({
      userId: '28',
      username: '00T10028',
      realName: '赵老师',
      college: '软件学院',
      professionalTitle: '讲师',
      memberRole: 'TEACHER',
      currentMemberStatus: null,
      requiresRestoreConfirm: false,
    })
    mockedAdd.mockResolvedValueOnce({
      ...sampleMembers[1]!,
      userId: '28',
      username: '00T10028',
      realName: '赵老师',
    })

    await mountPanel('OWNER')
    expect(container!.querySelector('[data-testid="teacher-lookup-section"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="teacher-leave-section"]')).toBeNull()

    const input = container!.querySelector(
      '[data-testid="teacher-lookup-input"]',
    ) as HTMLInputElement
    input.value = '00T10028'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    container!
      .querySelector('[data-testid="teacher-lookup-form"]')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    expect(mockedLookup).toHaveBeenCalledWith('101', '00T10028')
    expect(
      container!.querySelector('[data-testid="teacher-lookup-result"]')?.textContent,
    ).toContain('赵老师')
    expect(
      container!.querySelector('[data-testid="teacher-lookup-result"]')?.textContent,
    ).toContain('00T10028')

    // Editing username after lookup must clear stale preview
    input.value = '00T10099'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="teacher-lookup-result"]')).toBeNull()

    // Re-lookup with exact employee number and confirm add
    mockedLookup.mockResolvedValueOnce({
      userId: '28',
      username: '00T10028',
      realName: '赵老师',
      college: '软件学院',
      professionalTitle: '讲师',
      memberRole: 'TEACHER',
      currentMemberStatus: null,
      requiresRestoreConfirm: false,
    })
    input.value = '00T10028'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    container!
      .querySelector('[data-testid="teacher-lookup-form"]')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    ;(
      container!.querySelector('[data-testid="teacher-confirm-add-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedAdd).toHaveBeenCalledWith('101', { userId: '28', username: '00T10028' })
    expect(container!.querySelector('[data-testid="team-success-alert"]')?.textContent).toContain(
      '赵老师',
    )
  })

  it('shows clear message on already joined (200101) and rate limit (429)', async () => {
    mockedList.mockResolvedValue({ list: sampleMembers, total: 2 })
    mockedLookup
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: COURSE_MEMBER_ALREADY_JOINED_CODE,
          businessCode: COURSE_MEMBER_ALREADY_JOINED_CODE,
          message: '已加入',
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'rate_limited',
          code: 429,
          httpStatus: 429,
          message: '查询过于频繁，请稍后再试',
        }),
      )

    await mountPanel('OWNER')
    const input = container!.querySelector(
      '[data-testid="teacher-lookup-input"]',
    ) as HTMLInputElement
    const form = container!.querySelector('[data-testid="teacher-lookup-form"]')!

    input.value = '00T10015'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="teacher-lookup-error"]')?.textContent).toContain(
      '无需重复添加',
    )

    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()
    expect(container!.querySelector('[data-testid="teacher-lookup-error"]')?.textContent).toContain(
      '查询过于频繁',
    )
  })

  it('shows remove action only for non-owner active collaborators and supports self-leave for collaborator', async () => {
    mockedList.mockResolvedValue({ list: sampleMembers, total: 2 })
    mockedRemove.mockResolvedValueOnce({ code: 0, data: null, msg: 'ok', success: true })

    await mountPanel('OWNER')
    expect(container!.querySelector('[data-testid="teacher-remove-trigger-2"]')).toBeNull()
    ;(
      container!.querySelector('[data-testid="teacher-remove-trigger-15"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector('[data-testid="teacher-remove-submit-15"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedRemove).toHaveBeenCalledWith('101', '15')

    // Collaborator view
    app?.unmount()
    app = null
    container!.innerHTML = ''
    mockedLeave.mockResolvedValueOnce({ code: 0, data: null, msg: 'ok', success: true })
    const { onLeft } = await mountPanel('COLLABORATOR', '15')
    expect(container!.querySelector('[data-testid="teacher-lookup-section"]')).toBeNull()
    expect(container!.querySelector('[data-testid="teacher-leave-section"]')).not.toBeNull()
    ;(
      container!.querySelector('[data-testid="teacher-leave-trigger"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector('[data-testid="teacher-leave-confirm-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedLeave).toHaveBeenCalledWith('101')
    expect(onLeft).toHaveBeenCalledTimes(1)
  })
})

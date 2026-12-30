import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { fetchCourseAgentSettingApi, updateCourseAgentSettingApi } from '@/api/agent'
import {
  archiveCourseApi,
  deleteCourseApi,
  fetchCourseDetailApi,
  openCourseApi,
  restoreCourseApi,
  updateCourseApi,
} from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import {
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  type CourseDetail,
} from '@/types/course'
import { ApiError } from '@/utils/request'
import CourseMembersView from '@/views/courses/CourseMembersView.vue'
import CourseModulePlaceholderView from '@/views/courses/CourseModulePlaceholderView.vue'
import CourseSettingsView from '@/views/courses/CourseSettingsView.vue'

vi.mock('@/api/agent', () => ({
  fetchCourseAgentSettingApi: vi.fn(),
  updateCourseAgentSettingApi: vi.fn(),
}))

vi.mock('@/api/courses', () => ({
  fetchCourseDetailApi: vi.fn(),
  updateCourseApi: vi.fn(),
  openCourseApi: vi.fn(),
  archiveCourseApi: vi.fn(),
  restoreCourseApi: vi.fn(),
  deleteCourseApi: vi.fn(),
  createCourseApi: vi.fn(),
}))

vi.mock('@/api/courseTeam', () => ({
  fetchTeacherMembersApi: vi.fn().mockResolvedValue({ list: [], total: 0 }),
  lookupTeacherApi: vi.fn(),
  addCollaboratorApi: vi.fn(),
  removeCollaboratorApi: vi.fn(),
  leaveCourseAsTeacherApi: vi.fn(),
  transferCourseOwnerApi: vi.fn(),
}))

vi.mock('@/api/courseStudents', () => ({
  fetchStudentMembersApi: vi.fn().mockResolvedValue({ list: [], total: 0 }),
  fetchCourseMemberEventsApi: vi.fn().mockResolvedValue({ list: [], total: 0 }),
  lookupCourseStudentApi: vi.fn(),
  addOrRestoreCourseStudentApi: vi.fn(),
  removeCourseStudentApi: vi.fn(),
  downloadStudentImportTemplateApi: vi.fn(),
  importCourseStudentsApi: vi.fn(),
  buildStudentImportFailureWorkbook: vi.fn(),
}))

const mockedFetchAgentSetting = vi.mocked(fetchCourseAgentSettingApi)
const mockedUpdateAgentSetting = vi.mocked(updateCourseAgentSettingApi)
const mockedFetchDetail = vi.mocked(fetchCourseDetailApi)
const mockedUpdate = vi.mocked(updateCourseApi)
const mockedOpen = vi.mocked(openCourseApi)
const mockedArchive = vi.mocked(archiveCourseApi)
const mockedRestore = vi.mocked(restoreCourseApi)
const mockedDelete = vi.mocked(deleteCourseApi)

function makeCourse(overrides?: Partial<CourseDetail>): CourseDetail {
  return {
    id: '101',
    courseNo: 'C20260101',
    name: '软件工程',
    className: '软工 2024 级 1班',
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: '2026-09-01',
    endDate: '2027-01-15',
    owner: { userId: '2', realName: '张老师', username: 'T10001' },
    status: 'PREPARING',
    version: 3,
    myCourseRole: 'OWNER',
    studentCount: 0,
    teacherCount: 1,
    dateReminder: null,
    allowedActions: { edit: true, open: true, archive: false, restore: false, delete: true },
    updateTime: '2026-12-20T08:00:00Z',
    description: '原课程简介',
    objective: '原课程目标',
    openedAt: null,
    archivedAt: null,
    createTime: '2026-12-01T08:00:00Z',
    lifecycleHistory: [
      {
        action: 'CREATE',
        fromStatus: null,
        toStatus: 'PREPARING',
        actorUserId: '2',
        operationId: 'op-1',
        occurredAt: '2026-12-01T08:00:00Z',
      },
    ],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
  await new Promise((resolve) => setTimeout(resolve, 0))
  await nextTick()
}

function setInputValue(el: HTMLInputElement | HTMLTextAreaElement, value: string) {
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
}

describe('Course workspace views', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    mockedFetchAgentSetting.mockReset()
    mockedUpdateAgentSetting.mockReset()
    mockedFetchDetail.mockReset()
    mockedUpdate.mockReset()
    mockedOpen.mockReset()
    mockedArchive.mockReset()
    mockedRestore.mockReset()
    mockedDelete.mockReset()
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

  async function mountWithCourse(
    component: object,
    course: CourseDetail,
    initialPath = '/courses/101/settings',
    extraPermissions: string[] = [],
  ) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('tok', {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [
        'course:course:query',
        'course:course:update',
        'course:course:open',
        ...extraPermissions,
      ],
    })
    const context = useCourseContextStore()
    context.setCourse(course)

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: ROUTE_NAMES.courses, component: { template: '<div />' } },
        {
          path: '/courses/:courseId/settings',
          name: ROUTE_NAMES.courseSettings,
          component: CourseSettingsView,
        },
        {
          path: '/courses/:courseId/members',
          name: ROUTE_NAMES.courseMembers,
          component: CourseMembersView,
        },
        {
          path: '/courses/:courseId/tasks',
          name: ROUTE_NAMES.courseTasks,
          component: CourseModulePlaceholderView,
          meta: { title: '教学任务', constraint: '教师发布任务前须经人工确认' },
        },
      ],
    })
    await router.push(initialPath)

    app = createApp(component)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()
    return { router, context }
  }

  it('supports two-step lifecycle actions: open, archive, restore, and delete', async () => {
    const preparing = makeCourse({
      status: 'PREPARING',
      allowedActions: { edit: true, open: true, archive: false, restore: false, delete: true },
    })
    const ongoing = makeCourse({
      status: 'ONGOING',
      version: 4,
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    })
    const archived = makeCourse({
      status: 'ARCHIVED',
      version: 5,
      allowedActions: { edit: false, open: false, archive: false, restore: true, delete: false },
    })

    mockedOpen.mockResolvedValueOnce(ongoing)
    mockedArchive.mockResolvedValueOnce(archived)
    mockedRestore.mockResolvedValueOnce({ ...ongoing, version: 6 })

    const { context } = await mountWithCourse(CourseSettingsView, preparing)

    // Open with confirmation
    ;(
      container!.querySelector('[data-testid="lifecycle-trigger-open"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedOpen).not.toHaveBeenCalled()
    ;(
      container!.querySelector('[data-testid="lifecycle-confirm-submit-open"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedOpen).toHaveBeenCalledWith('101', 3)
    expect(context.currentCourse?.status).toBe('ONGOING')

    // Archive with confirmation
    ;(
      container!.querySelector('[data-testid="lifecycle-trigger-archive"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector(
        '[data-testid="lifecycle-confirm-submit-archive"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedArchive).toHaveBeenCalledWith('101', 4)
    expect(context.currentCourse?.status).toBe('ARCHIVED')

    // Restore with confirmation
    ;(
      container!.querySelector('[data-testid="lifecycle-trigger-restore"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector(
        '[data-testid="lifecycle-confirm-submit-restore"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedRestore).toHaveBeenCalledWith('101', 5)
    expect(context.currentCourse?.status).toBe('ONGOING')
  })

  it('redirects back to /courses after deleting empty preparing course', async () => {
    mockedDelete.mockResolvedValueOnce({ code: 0, data: null, msg: 'ok', success: true })
    const { router } = await mountWithCourse(CourseSettingsView, makeCourse())

    ;(
      container!.querySelector('[data-testid="lifecycle-trigger-delete"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector(
        '[data-testid="lifecycle-confirm-submit-delete"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(mockedDelete).toHaveBeenCalledWith('101', 3)
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courses)
  })

  it('preserves local edits and offers refresh on 200901 version conflict', async () => {
    mockedUpdate.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_VERSION_CONFLICT_CODE,
        businessCode: COURSE_VERSION_CONFLICT_CODE,
        message: '版本冲突',
      }),
    )
    mockedFetchDetail.mockResolvedValueOnce(makeCourse({ version: 4, name: '服务器已更新课程名' }))

    await mountWithCourse(CourseSettingsView, makeCourse())
    ;(
      container!.querySelector('[data-testid="settings-edit-course-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    const nameInput = document.body.querySelector(
      '[data-testid="course-name-input"]',
    ) as HTMLInputElement
    const descInput = document.body.querySelector(
      '[data-testid="course-description-input"]',
    ) as HTMLTextAreaElement

    setInputValue(nameInput, '我本地修改的名称')
    // Clear optional field -> must send explicit null in PATCH!
    setInputValue(descInput, '')
    await flushAsync()

    const form = document.body.querySelector('[data-testid="course-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    // Verify minimal PATCH diff with explicit null for cleared optional field
    expect(mockedUpdate).toHaveBeenCalledWith('101', {
      version: 3,
      name: '我本地修改的名称',
      description: null,
    })

    // Local input MUST be preserved!
    expect(nameInput.value).toBe('我本地修改的名称')
    const errorEl = document.body.querySelector('[data-testid="course-form-error"]')
    expect(errorEl?.textContent).toContain('版本冲突')

    const refreshBtn = document.body.querySelector(
      '[data-testid="course-form-refresh-btn"]',
    ) as HTMLButtonElement
    expect(refreshBtn).not.toBeNull()
    refreshBtn.click()
    await flushAsync()

    expect(mockedFetchDetail).toHaveBeenCalledWith('101')
    // Still preserves local input until user explicitly chooses to apply latest
    expect(nameInput.value).toBe('我本地修改的名称')
    expect(
      document.body.querySelector('[data-testid="course-form-notice"]')?.textContent,
    ).toContain('v4')
  })

  it('shows course AI switch to owner and keeps collaborator read-only', async () => {
    mockedFetchAgentSetting.mockResolvedValue({
      enabled: true,
      platformAllowed: true,
      canManage: true,
      version: 0,
      updatedAt: null,
    })
    mockedUpdateAgentSetting.mockResolvedValue({
      enabled: false,
      platformAllowed: true,
      canManage: true,
      version: 1,
      updatedAt: '2026-12-30T01:00:00Z',
    })
    await mountWithCourse(CourseSettingsView, makeCourse(), '/courses/101/settings', [
      'course:agent:setting:manage',
    ])
    expect(mockedFetchAgentSetting).toHaveBeenCalledWith('101')
    const card = container!.querySelector('[data-testid="settings-ai-card"]')
    expect(card?.textContent).toContain('本课 AI 助手：已启用')
    const toggle = container!.querySelector(
      '[data-testid="settings-ai-toggle"]',
    ) as HTMLButtonElement
    expect(toggle.disabled).toBe(false)
    toggle.click()
    await flushAsync()
    expect(mockedUpdateAgentSetting).toHaveBeenCalledWith('101', { enabled: false, version: 0 })
    expect(container!.querySelector('[data-testid="settings-ai-status"]')?.textContent).toContain(
      '已停用',
    )
    expect(container!.querySelector('[data-testid="settings-ai-success"]')?.textContent).toContain(
      '已停用',
    )

    app?.unmount()
    app = null
    container!.innerHTML = ''
    mockedFetchAgentSetting.mockResolvedValue({
      enabled: true,
      platformAllowed: true,
      canManage: false,
      version: 1,
      updatedAt: null,
    })
    await mountWithCourse(
      CourseSettingsView,
      makeCourse({ myCourseRole: 'COLLABORATOR' }),
      '/courses/101/settings',
      ['course:agent:setting:manage'],
    )
    expect(container!.querySelector('[data-testid="settings-ai-readonly"]')).not.toBeNull()
    expect(
      (container!.querySelector('[data-testid="settings-ai-toggle"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)
  })

  it('shows read-only settings for collaborator teachers', async () => {
    await mountWithCourse(
      CourseSettingsView,
      makeCourse({
        myCourseRole: 'COLLABORATOR',
        status: 'ONGOING',
        allowedActions: { edit: false, open: false, archive: false, restore: false, delete: false },
      }),
    )

    expect(container!.querySelector('[data-testid="collaborator-readonly-notice"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="settings-edit-course-btn"]')).toBeNull()
    expect(container!.querySelector('[data-testid="settings-lifecycle-card"]')).toBeNull()
  })

  it('renders 3-tab members shell with live student, teacher team and events panels', async () => {
    await mountWithCourse(CourseMembersView, makeCourse(), '/courses/101/members')

    expect(container!.querySelector('[data-testid="members-panel-students"]')).not.toBeNull()
    ;(container!.querySelector('[data-testid="members-tab-teachers"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="teacher-team-panel"]')).not.toBeNull()
    ;(container!.querySelector('[data-testid="members-tab-events"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="members-panel-events"]')).not.toBeNull()
  })

  it('ignores stale lifecycle mutation response after switching active course', async () => {
    let resolveArchive!: (value: CourseDetail) => void
    mockedArchive.mockReturnValue(
      new Promise((resolve) => {
        resolveArchive = resolve
      }),
    )

    const courseA = makeCourse({
      id: '101',
      name: '课程A',
      status: 'ONGOING',
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    })
    const courseB = makeCourse({
      id: '202',
      name: '课程B',
      status: 'ONGOING',
      allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    })
    await mountWithCourse(CourseSettingsView, courseA)
    const courseContext = useCourseContextStore()

    ;(
      container!.querySelector('[data-testid="lifecycle-trigger-archive"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector(
        '[data-testid="lifecycle-confirm-submit-archive"]',
      ) as HTMLButtonElement
    ).click()
    await flushAsync()

    // Switch active course to B before A's archive settles
    courseContext.setCourse(courseB)
    resolveArchive(makeCourse({ id: '101', name: '课程A', status: 'ARCHIVED', version: 2 }))
    await flushAsync()

    expect(courseContext.currentCourse?.id).toBe('202')
    expect(courseContext.currentCourse?.name).toBe('课程B')
    expect(courseContext.currentCourse?.status).toBe('ONGOING')
  })

  it('shows refresh action and syncs read-only state on 200002 during edit', async () => {
    const course = makeCourse({ status: 'ONGOING', version: 2 })
    const archivedLatest = makeCourse({
      status: 'ARCHIVED',
      version: 3,
      allowedActions: { edit: false, open: false, archive: false, restore: true, delete: false },
    })
    mockedUpdate.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_STATUS_NOT_ALLOWED_CODE,
        businessCode: COURSE_STATUS_NOT_ALLOWED_CODE,
        httpStatus: 200,
        message: '当前课程状态不允许执行该操作',
      }),
    )
    mockedFetchDetail.mockResolvedValueOnce(archivedLatest)

    await mountWithCourse(CourseSettingsView, course)
    const courseContext = useCourseContextStore()

    ;(
      container!.querySelector('[data-testid="settings-edit-course-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    const nameInput = document.body.querySelector(
      '[data-testid="course-name-input"]',
    ) as HTMLInputElement
    setInputValue(nameInput, '归档期间的编辑')
    await flushAsync()

    const form = document.body.querySelector('[data-testid="course-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    const errorEl = document.body.querySelector('[data-testid="course-form-error"]')
    expect(errorEl?.textContent).toContain('不可编辑')
    expect(nameInput.value).toBe('归档期间的编辑')

    const refreshBtn = document.body.querySelector(
      '[data-testid="course-form-refresh-btn"]',
    ) as HTMLButtonElement
    expect(refreshBtn).not.toBeNull()
    refreshBtn.click()
    await flushAsync()

    expect(mockedFetchDetail).toHaveBeenCalledWith('101')
    expect(courseContext.currentCourse?.status).toBe('ARCHIVED')
    expect(courseContext.currentCourse?.allowedActions.edit).toBe(false)
  })

  it('renders honest module placeholder without fake numbers', async () => {
    await mountWithCourse(CourseModulePlaceholderView, makeCourse(), '/courses/101/tasks')
    const el = container!.querySelector('[data-testid="course-module-placeholder"]')
    expect(el?.textContent).toContain('M2.3 待接入')
    expect(el?.textContent).toContain('软件工程')
    expect(el?.textContent).toContain('不展示虚构统计数值')
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref, type App } from 'vue'
import {
  addOrRestoreCourseStudentApi,
  fetchStudentMembersApi,
  importCourseStudentsApi,
  lookupCourseStudentApi,
  removeCourseStudentApi,
} from '@/api/courseStudents'
import CourseStudentMembersPanel from '@/components/courses/CourseStudentMembersPanel.vue'
import type { CourseMemberItem, CourseStudentImportResult } from '@/types/courseStudents'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courseStudents', () => ({
  fetchStudentMembersApi: vi.fn(),
  lookupCourseStudentApi: vi.fn(),
  addOrRestoreCourseStudentApi: vi.fn(),
  removeCourseStudentApi: vi.fn(),
  downloadStudentImportTemplateApi: vi.fn(),
  importCourseStudentsApi: vi.fn(),
  buildStudentImportFailureWorkbook: vi.fn(),
}))

const mockedList = vi.mocked(fetchStudentMembersApi)
const mockedLookup = vi.mocked(lookupCourseStudentApi)
const mockedAdd = vi.mocked(addOrRestoreCourseStudentApi)
const mockedRemove = vi.mocked(removeCourseStudentApi)
const mockedImport = vi.mocked(importCourseStudentsApi)

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

const activeLeadingZeroStudent: CourseMemberItem = {
  userId: '21',
  username: '001024',
  realName: '张同学',
  college: '计算机学院',
  userStatus: 'DISABLED',
  memberRole: 'STUDENT',
  memberStatus: 'ACTIVE',
  isOwner: false,
  joinedAt: '2026-12-20T08:00:00Z',
  endedAt: null,
  joinSource: 'STUDENT_SINGLE_ADD',
  professionalTitle: null,
  major: '软件工程',
  grade: '2024',
  className: '软工1班',
}

const removedStudent: CourseMemberItem = {
  ...activeLeadingZeroStudent,
  userId: '22',
  username: '002048',
  realName: '李同学',
  userStatus: 'ENABLED',
  memberStatus: 'REMOVED',
  endedAt: '2026-12-21T08:00:00Z',
}

describe('CourseStudentMembersPanel', () => {
  let host: HTMLDivElement
  let app: App<Element> | null = null

  beforeEach(() => {
    setActivePinia(createPinia())
    host = document.createElement('div')
    document.body.appendChild(host)
    vi.clearAllMocks()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    host.remove()
  })

  it('renders leading-zero student numbers and distinguishes account disabled vs member status', async () => {
    mockedList.mockResolvedValue({ list: [activeLeadingZeroStudent, removedStudent], total: 2 })

    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
    })
    app.mount(host)
    await flushAsync()

    expect(host.textContent).toContain('001024')
    expect(host.textContent).toContain('已禁用')
    expect(host.textContent).toContain('正常在课')
    expect(host.textContent).toContain('教师移除')
    expect(host.querySelector('[data-testid="student-restore-btn-002048"]')).not.toBeNull()
  })

  it('ignores stale response after switching courseId (H02)', async () => {
    let resolveFirst!: (val: { list: CourseMemberItem[]; total: number }) => void
    mockedList
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolveFirst = resolve
          }),
      )
      .mockResolvedValueOnce({ list: [removedStudent], total: 1 })

    const cid = ref('101')
    app = createApp({
      setup() {
        return () =>
          h(CourseStudentMembersPanel, {
            courseId: cid.value,
            courseName: '数据库原理',
            className: '班',
            courseStatus: 'ONGOING',
          })
      },
    })
    app.mount(host)
    await flushAsync()

    cid.value = '202'
    await flushAsync()
    expect(host.textContent).toContain('002048')

    resolveFirst({ list: [activeLeadingZeroStudent], total: 1 })
    await flushAsync()
    expect(host.textContent).not.toContain('001024')
    expect(host.textContent).toContain('002048')
  })

  it('requires explicit restore confirmation when adding previously removed student', async () => {
    mockedList.mockResolvedValue({ list: [], total: 0 })
    mockedLookup.mockResolvedValue({
      userId: '22',
      username: '002048',
      realName: '李同学',
      college: '计算机学院',
      major: '软件工程',
      grade: '2024',
      className: '软工1班',
      professionalTitle: null,
      memberRole: 'STUDENT',
      currentMemberStatus: 'REMOVED',
      requiresRestoreConfirm: true,
    })
    mockedAdd.mockResolvedValue({ ...removedStudent, memberStatus: 'ACTIVE' })

    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
    })
    app.mount(host)
    await flushAsync()

    ;(host.querySelector('[data-testid="student-open-add-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    const input = document.body.querySelector(
      '[data-testid="student-lookup-input"]',
    ) as HTMLInputElement
    input.value = '002048'
    input.dispatchEvent(new Event('input'))
    await flushAsync()

    document.body
      .querySelector('[data-testid="student-lookup-submit"]')
      ?.dispatchEvent(new Event('click', { bubbles: true }))
    document.body
      .querySelector('form')
      ?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    // Lookup inside dialog form
    const forms = Array.from(document.body.querySelectorAll('form'))
    forms[forms.length - 1]?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    const confirmBtn = document.body.querySelector(
      '[data-testid="student-add-confirm-btn"]',
    ) as HTMLButtonElement
    expect(confirmBtn.disabled).toBe(true)

    const checkbox = document.body.querySelector(
      '[data-testid="student-restore-confirm-checkbox"]',
    ) as HTMLInputElement
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await flushAsync()

    expect(confirmBtn.disabled).toBe(false)
    confirmBtn.click()
    await flushAsync()

    expect(mockedAdd).toHaveBeenCalledWith('101', {
      userId: '22',
      username: '002048',
      confirmRestore: true,
    })
  })

  it('emits forbidden event on 403 without crashing and calls remove api cleanly', async () => {
    const onForbidden = vi.fn()
    mockedList.mockResolvedValue({ list: [activeLeadingZeroStudent], total: 1 })
    mockedRemove.mockRejectedValue(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '已被移出课程' }),
    )

    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
      onForbidden,
    })
    app.mount(host)
    await flushAsync()

    ;(host.querySelector('[data-testid="student-remove-btn-001024"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      document.body.querySelector('[data-testid="student-remove-confirm-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(onForbidden).toHaveBeenCalledWith('已被移出课程')
  })

  it('displays import summary counts and non-success details', async () => {
    mockedList.mockResolvedValue({ list: [], total: 0 })
    const importRes: CourseStudentImportResult = {
      total: 4,
      successCount: 1,
      skippedCount: 2,
      failedCount: 1,
      rows: [
        {
          rowNumber: 3,
          username: '001001',
          status: 'SKIPPED',
          reasonCode: 'DUPLICATE_IN_FILE',
          message: '重复',
        },
        {
          rowNumber: 4,
          username: '001002',
          status: 'SKIPPED',
          reasonCode: 'PREVIOUSLY_REMOVED',
          message: '此前由教师移除',
        },
        {
          rowNumber: 5,
          username: '009999',
          status: 'FAILED',
          reasonCode: 'USER_NOT_FOUND',
          message: '不存在',
        },
      ],
    }
    mockedImport.mockResolvedValue(importRes)

    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
    })
    app.mount(host)
    await flushAsync()

    ;(host.querySelector('[data-testid="student-open-import-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    const fileInput = document.body.querySelector(
      '[data-testid="student-import-file-input"]',
    ) as HTMLInputElement
    const file = new File(['xlsx'], 'students.xlsx', {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    })
    Object.defineProperty(fileInput, 'files', { value: [file], configurable: true })
    fileInput.dispatchEvent(new Event('change'))
    await flushAsync()

    ;(
      document.body.querySelector('[data-testid="student-import-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(mockedImport).toHaveBeenCalledWith('101', file)
    const resultText =
      document.body.querySelector('[data-testid="student-import-result"]')?.textContent ?? ''
    expect(resultText).toContain('001002')
    expect(resultText).toContain('此前由教师移除')
    expect(resultText).toContain('009999')
  })

  it('disables invitation button for preparing course and enables for ongoing course', async () => {
    mockedList.mockResolvedValue({ list: [], total: 0 })

    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'PREPARING',
    })
    app.mount(host)
    await flushAsync()

    const prepBtn = host.querySelector(
      '[data-testid="student-open-invitation-btn"]',
    ) as HTMLButtonElement
    expect(prepBtn.disabled).toBe(true)

    app.unmount()
    app = createApp(CourseStudentMembersPanel, {
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      courseStatus: 'ONGOING',
    })
    app.mount(host)
    await flushAsync()

    const ongoingBtn = host.querySelector(
      '[data-testid="student-open-invitation-btn"]',
    ) as HTMLButtonElement
    expect(ongoingBtn.disabled).toBe(false)
  })
})

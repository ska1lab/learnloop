import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { createCourseApi, fetchCoursesApi } from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { COURSE_DUPLICATE_ARCHIVED_CODE, type CourseCard, type CourseDetail } from '@/types/course'
import { ApiError } from '@/utils/request'
import CoursesView from '@/views/CoursesView.vue'

vi.mock('@/api/courses', () => ({
  fetchCoursesApi: vi.fn(),
  createCourseApi: vi.fn(),
  fetchCourseDetailApi: vi.fn(),
  updateCourseApi: vi.fn(),
}))

const mockedList = vi.mocked(fetchCoursesApi)
const mockedCreate = vi.mocked(createCourseApi)

const sampleCard: CourseCard = {
  id: '101',
  courseNo: 'C20260101',
  name: '数据结构与算法',
  className: '计科 2024 级 1班',
  academicYear: 2026,
  term: 'FIRST',
  coverKey: 'preset-emerald',
  startDate: '2026-09-01',
  endDate: '2027-01-15',
  owner: { userId: '2', realName: '张老师', username: 'T10001' },
  status: 'ONGOING',
  version: 1,
  myCourseRole: 'OWNER',
  studentCount: 45,
  teacherCount: 2,
  dateReminder: 'PAST_END_DATE',
  allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
  updateTime: '2026-12-20T08:00:00Z',
}

const createdDetail: CourseDetail = {
  ...sampleCard,
  id: '500',
  courseNo: 'C20260500',
  name: '人工智能导论',
  className: '软工 2025 级 1班',
  status: 'PREPARING',
  description: null,
  objective: null,
  openedAt: null,
  archivedAt: null,
  createTime: '2026-12-25T08:00:00Z',
  lifecycleHistory: [],
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
  await new Promise((resolve) => setTimeout(resolve, 0))
  await nextTick()
}

function setInputValue(el: HTMLInputElement, value: string) {
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
}

describe('CoursesView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    mockedList.mockReset()
    mockedCreate.mockReset()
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

  async function mountCourses() {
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
      permissions: ['course:course:list', 'course:course:create', 'course:course:query'],
    })

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: ROUTE_NAMES.courses, component: CoursesView },
        {
          path: '/courses/:courseId/overview',
          name: ROUTE_NAMES.courseOverview,
          component: { template: '<div data-testid="overview-target">overview</div>' },
        },
      ],
    })
    await router.push('/courses')

    app = createApp(CoursesView)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()
    return { router }
  }

  it('loads course cards, supports filtering, and renders reminder badge', async () => {
    mockedList.mockResolvedValue({ list: [sampleCard], total: 1 })
    await mountCourses()

    expect(mockedList).toHaveBeenCalledTimes(1)
    const card = container!.querySelector('[data-testid="course-card-101"]')
    expect(card).not.toBeNull()
    expect(card?.textContent).toContain('数据结构与算法')
    expect(card?.textContent).toContain('C20260101')
    expect(card?.textContent).toContain('负责人')
    expect(card?.textContent).toContain('45 学生')
    expect(card?.textContent).toContain('已超过结课日期，可归档课程')

    const keywordInput = container!.querySelector(
      '[data-testid="courses-keyword-input"]',
    ) as HTMLInputElement
    setInputValue(keywordInput, '数据')
    const searchBtn = container!.querySelector(
      '[data-testid="courses-search-btn"]',
    ) as HTMLButtonElement
    searchBtn
      .closest('form')
      ?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    expect(mockedList).toHaveBeenCalledTimes(2)
    expect(mockedList.mock.calls[1]?.[0]).toMatchObject({
      pageNo: 1,
      keyword: '数据',
    })
  })

  it('shows archived duplicate offering hint on 200004', async () => {
    mockedList.mockResolvedValueOnce({ list: [], total: 0 })
    mockedCreate.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_DUPLICATE_ARCHIVED_CODE,
        businessCode: COURSE_DUPLICATE_ARCHIVED_CODE,
        message: '已存在同名归档课程',
      }),
    )

    await mountCourses()
    ;(container!.querySelector('[data-testid="create-course-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    setInputValue(
      document.body.querySelector('[data-testid="course-name-input"]') as HTMLInputElement,
      '人工智能导论',
    )
    setInputValue(
      document.body.querySelector('[data-testid="course-class-name-input"]') as HTMLInputElement,
      '软工 2025 级 1班',
    )
    await flushAsync()

    const form = document.body.querySelector('[data-testid="course-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    const errorEl = document.body.querySelector('[data-testid="course-form-error"]')
    expect(errorEl?.textContent).toContain('已存在同名归档课程')
    expect(errorEl?.textContent).toContain('已归档')
    expect(errorEl?.textContent).toContain('恢复')
  })

  it('reuses Idempotency-Key on retry with identical payload and resets key when fields change', async () => {
    mockedList.mockResolvedValueOnce({ list: [], total: 0 })
    mockedCreate
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络暂时断开' }))
      .mockRejectedValueOnce(new ApiError({ kind: 'network', code: null, message: '网络暂时断开' }))
      .mockResolvedValueOnce(createdDetail)

    const { router } = await mountCourses()
    ;(container!.querySelector('[data-testid="create-course-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    const nameInput = document.body.querySelector(
      '[data-testid="course-name-input"]',
    ) as HTMLInputElement
    const classInput = document.body.querySelector(
      '[data-testid="course-class-name-input"]',
    ) as HTMLInputElement
    const form = document.body.querySelector('[data-testid="course-form"]') as HTMLFormElement

    setInputValue(nameInput, '人工智能导论')
    setInputValue(classInput, '软工 2025 级 1班')
    await flushAsync()

    // First attempt
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()
    const key1 = mockedCreate.mock.calls[0]?.[1]
    expect(key1).toBeTruthy()

    // Retry with identical payload -> MUST reuse same Idempotency-Key
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()
    const key2 = mockedCreate.mock.calls[1]?.[1]
    expect(key2).toBe(key1)

    // Modify a field -> MUST reset to a new Idempotency-Key
    setInputValue(classInput, '软工 2025 级 2班')
    await flushAsync()
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()
    const key3 = mockedCreate.mock.calls[2]?.[1]
    expect(key3).toBeTruthy()
    expect(key3).not.toBe(key1)

    // Navigates to created course overview
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseOverview)
    expect(router.currentRoute.value.params.courseId).toBe('500')
  })
})

// @vitest-environment jsdom
import type { MobileCourseCard } from '@/api/courses'
import type { MobileQaConversationSummary, MobileQaMaterialOption } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import type { App } from 'vue'
import * as coursesApi from '@/api/courses'
import * as knowledgeApi from '@/api/courseKnowledge'
import * as qaApi from '@/api/qa'
import * as qaOptionsApi from '@/api/qaOptions'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import QaIndexPage from '@/pages/qa/index.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'
import {
  mobileQaLastCourseKey,
  readMobileQaLastCourse,
  writeMobileQaLastCourse,
} from '@/utils/qaStorage'

const hooks = vi.hoisted(() => ({
  onShow: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

vi.mock('@/api/courses', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/courses')>()
  return { ...actual, fetchMobileCoursesApi: vi.fn() }
})
vi.mock('@/api/courseKnowledge', () => ({ fetchMobileKnowledgeTreeApi: vi.fn() }))
vi.mock('@/api/qaOptions', () => ({ fetchMobileQaMaterialOptionsApi: vi.fn() }))
vi.mock('@/api/qa', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/qa')>()
  return {
    ...actual,
    listMobileQaConversationsApi: vi.fn(),
    fetchMobileQaConversationApi: vi.fn(),
    createMobileQaConversationApi: vi.fn(),
    submitMobileQaTurnApi: vi.fn(),
    fetchMobileQaTurnApi: vi.fn(),
    cancelMobileQaTurnApi: vi.fn(),
    deleteMobileQaConversationApi: vi.fn(),
    renameMobileQaConversationApi: vi.fn(),
  }
})

const mockedCourses = vi.mocked(coursesApi.fetchMobileCoursesApi)
const mockedKnowledgeTree = vi.mocked(knowledgeApi.fetchMobileKnowledgeTreeApi)
const mockedMaterials = vi.mocked(qaOptionsApi.fetchMobileQaMaterialOptionsApi)
const mockedList = vi.mocked(qaApi.listMobileQaConversationsApi)
const mockedDelete = vi.mocked(qaApi.deleteMobileQaConversationApi)
const mockedRename = vi.mocked(qaApi.renameMobileQaConversationApi)
const mockedConversation = vi.mocked(qaApi.fetchMobileQaConversationApi)

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function makeCourse(id: string, index = Number(id.replace(/\D/g, '') || 1)): MobileCourseCard {
  return {
    id,
    courseNo: `C${id}`,
    name: `课程${id}`,
    className: `班级${index}`,
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'software-engineering',
    startDate: null,
    endDate: null,
    status: 'ONGOING',
    owner: { userId: '1', realName: '教师', username: 'T1' },
    joinedAt: '2026-12-01T08:00:00Z',
    updateTime: '2026-12-20T08:00:00Z',
  }
}

function makeConversation(id = 'c1'): MobileQaConversationSummary {
  return {
    id,
    title: `会话${id}`,
    scopeType: 'ALL_COURSE',
    scopeKnowledgePointId: null,
    materialIds: [],
    turnCount: 1,
    lastTurnAt: null,
    createTime: null,
    updateTime: null,
  }
}

function makeMaterial(id: string): MobileQaMaterialOption {
  return {
    id,
    name: `资料${id}`,
    description: null,
    category: 'COURSEWARE',
    currentVersionId: 'v1',
    versionNo: 1,
    originalFileName: 'a.pdf',
    fileFormat: 'PDF',
    sizeBytes: 10,
    updateTime: null,
  }
}

async function flushAsync() {
  for (let i = 0; i < 10; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function query(testId: string): HTMLElement | null {
  return document.body.querySelector(`[data-testid="${testId}"]`)
}

const defaultPermissions = [
  'course:course:list',
  'course:qa:list',
  'course:qa:query',
  'course:qa:ask',
  'course:qa:update',
  'course:qa:delete',
  'course:material:list',
  'course:material:query',
  'course:knowledge:list',
]

function basePermissions(overrides: string[] = defaultPermissions) {
  return [...overrides]
}

describe('qa hub page', () => {
  let app: App | null = null
  let container: HTMLDivElement
  let storage: Map<string, unknown>

  beforeEach(async () => {
    vi.resetAllMocks()
    vi.stubGlobal('definePage', vi.fn())
    mockedList.mockResolvedValue({ list: [makeConversation()], total: 1 })
    mockedKnowledgeTree.mockResolvedValue({ nodes: [] } as never)
    mockedMaterials.mockResolvedValue([])
    Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
      navigateTo: vi.fn(),
      switchTab: vi.fn(),
      showToast: vi.fn(),
      showModal: vi.fn(),
    })
    storage = new Map<string, unknown>()
    Object.assign((globalThis as unknown as { uni: Record<string, unknown> }).uni, {
      getStorageSync: (key: string) => storage.get(key) ?? '',
      setStorageSync: (key: string, value: unknown) => {
        storage.set(key, value)
      },
      removeStorageSync: (key: string) => {
        storage.delete(key)
      },
    })
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('token', {
      id: 'S001',
      username: 'S001',
      displayName: '学生A',
      role: 'student',
      userType: 'student',
      permissions: basePermissions(),
    })
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  async function mountPage() {
    app = createApp(QaIndexPage)
    app.mount(container)
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
  }

  async function showPage() {
    hooks.onShow.mock.calls.at(-1)![0]()
    await flushAsync()
  }

  it('retries the first course page after failure instead of treating the click event as load-more', async () => {
    mockedCourses
      .mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '网络异常' }))
      .mockResolvedValueOnce({ list: [makeCourse('1')], total: 1 })
    await mountPage()
    expect(query('qa-courses-error')).toBeTruthy()
    expect(query('qa-courses-empty')).toBeNull()
    ;(query('qa-courses-retry') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCourses).toHaveBeenCalledTimes(2)
    expect(mockedCourses.mock.calls[1]?.[0]).toEqual({ pageNo: 1, pageSize: 50 })
    expect(query('qa-course-option-1')).toBeTruthy()
    expect(query('qa-courses-error')).toBeNull()
  })

  it('keeps loaded courses after a load-more failure and retries that page; duplicate clicks do not cancel it', async () => {
    const page2 = deferred<{ list: MobileCourseCard[], total: number }>()
    mockedCourses
      .mockResolvedValueOnce({
        list: Array.from({ length: 50 }, (_, index) => makeCourse(String(index + 1))),
        total: 51,
      })
      .mockRejectedValueOnce(createHttpError({ type: HttpErrorType.Network, message: '分页网络异常' }))
      .mockReturnValueOnce(page2.promise)
    await mountPage()
    expect(query('qa-course-option-1')).toBeTruthy()
    ;(query('qa-courses-more') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-courses-error')?.textContent).toContain('分页网络异常')
    expect(query('qa-course-option-1')).toBeTruthy()
    ;(query('qa-courses-retry') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedCourses).toHaveBeenCalledTimes(3)
    expect(mockedCourses.mock.calls[2]?.[0]).toEqual({ pageNo: 2, pageSize: 50 })
    // 分页请求 pending 时再次点击加载更多不能递增序号使当前合法请求失效。
    ;(query('qa-courses-more') as HTMLButtonElement).click()
    ;(query('qa-courses-more') as HTMLButtonElement).click()
    expect(mockedCourses).toHaveBeenCalledTimes(3)
    page2.resolve({ list: [makeCourse('51')], total: 51 })
    await flushAsync()
    expect(query('qa-course-option-51')).toBeTruthy()
    expect(query('qa-courses-more')).toBeNull()
    expect(query('qa-courses-error')).toBeNull()
  })

  it('restores a remembered course from page 2 on cold start and when returning from chat', async () => {
    writeMobileQaLastCourse('S001', '51')
    mockedCourses.mockImplementation(({ pageNo }) => {
      if (pageNo === 1) {
        return Promise.resolve({
          list: Array.from({ length: 50 }, (_, index) => makeCourse(String(index + 1))),
          total: 51,
        })
      }
      return Promise.resolve({ list: [makeCourse('51')], total: 51 })
    })
    await mountPage()
    expect(mockedCourses.mock.calls.map(call => call[0].pageNo)).toEqual([1, 2])
    expect(readMobileQaLastCourse('S001')).toBe('51')
    expect(query('qa-course-option-51')).toBeTruthy()
    expect(container.textContent).toContain('班级51')
    expect(useMobileQaStore().courseId).toBe('51')
    expect(mockedList).toHaveBeenCalledWith('51', expect.objectContaining({ pageNo: 1 }))

    mockedCourses.mockClear()
    await showPage()
    expect(mockedCourses.mock.calls.map(call => call[0].pageNo)).toEqual([1, 2])
    expect(useMobileQaStore().courseId).toBe('51')
    expect(container.textContent).toContain('班级51')
  })

  it('clears a remembered course only after searching all pages and confirming it is absent', async () => {
    writeMobileQaLastCourse('S001', '999')
    mockedCourses.mockImplementation(({ pageNo }) => {
      if (pageNo === 1) {
        return Promise.resolve({
          list: Array.from({ length: 50 }, (_, index) => makeCourse(String(index + 1))),
          total: 51,
        })
      }
      return Promise.resolve({ list: [makeCourse('51')], total: 51 })
    })
    await mountPage()
    expect(mockedCourses.mock.calls.map(call => call[0].pageNo)).toEqual([1, 2])
    expect(readMobileQaLastCourse('S001')).toBe('1')
    expect(useMobileQaStore().courseId).toBe('1')
  })

  it('keeps courses, selection, history and scope options on normal token renewal with a replaced user object', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    mockedMaterials.mockResolvedValue([makeMaterial('m1')])
    await mountPage()
    expect(useMobileQaStore().courseId).toBe('1')
    expect(useMobileQaStore().conversations).toHaveLength(1)
    ;(query('qa-course-option-2') as HTMLElement).click()
    await flushAsync()
    expect(useMobileQaStore().courseId).toBe('2')
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedMaterials).toHaveBeenCalledWith('2', expect.any(Function))
    expect(mockedCourses).toHaveBeenCalledTimes(1)

    const auth = useAuthStore()
    const oldUser = auth.user!
    auth.accessToken = 'token-renewed'
    auth.user = { ...oldUser }
    await flushAsync()
    expect(mockedCourses).toHaveBeenCalledTimes(1)
    expect(useMobileQaStore().courseId).toBe('2')
    expect(useMobileQaStore().conversations).toHaveLength(1)
    expect(container.textContent).toContain('班级2')
  })

  it('clears page state and per-identity preference on logout and does not inherit it after switching account', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    await mountPage()
    ;(query('qa-course-option-2') as HTMLElement).click()
    await flushAsync()
    expect(readMobileQaLastCourse('S001')).toBe('2')
    const auth = useAuthStore()
    auth.accessToken = ''
    auth.user = null
    await flushAsync()
    expect(useMobileQaStore().courseId).toBe('')
    expect(query('qa-course-option-2')).toBeNull()
    expect(readMobileQaLastCourse('S001')).toBe('')
    expect(storage.has(mobileQaLastCourseKey('S001'))).toBe(false)

    auth.user = {
      id: 'S002',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: basePermissions(),
    }
    auth.accessToken = 'token-b'
    await flushAsync()
    mockedCourses.mockClear()
    await showPage()
    // 新账号不继承前一账号选中的第 2 门课，回落到第一门课程。
    expect(useMobileQaStore().courseId).toBe('1')
    expect(readMobileQaLastCourse('S002')).toBe('1')
    expect(readMobileQaLastCourse('S001')).toBe('')
  })

  it('does not show a stale course response after switching account', async () => {
    const oldRequest = deferred<{ list: MobileCourseCard[], total: number }>()
    mockedCourses.mockReturnValueOnce(oldRequest.promise)
    await mountPage()
    const auth = useAuthStore()
    auth.user = {
      id: 'S002',
      username: 'S002',
      displayName: '学生B',
      role: 'student',
      userType: 'student',
      permissions: basePermissions(),
    }
    auth.loginEpoch += 1
    auth.accessToken = 'token-b'
    await flushAsync()
    oldRequest.resolve({ list: [makeCourse('9')], total: 1 })
    await flushAsync()
    expect(query('qa-course-option-9')).toBeNull()
    expect(useMobileQaStore().courseId).toBe('')
  })

  it('skips missing auxiliary permission requests without marking the whole course forbidden', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:course:list', 'course:qa:list', 'course:qa:query', 'course:qa:ask', 'course:material:list'],
    })
    mockedMaterials.mockResolvedValue([makeMaterial('m1')])
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedMaterials).toHaveBeenCalledTimes(1)
    expect(mockedKnowledgeTree).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(query('qa-scope-sheet')).toBeTruthy()

    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:course:list', 'course:qa:list', 'course:qa:query', 'course:qa:ask'],
    })
    await flushAsync()
    // 真实权限收窄后旧课程/选课/历史缓存必须立即清空。
    expect(query('qa-course-option-1')).toBeNull()
    expect(useMobileQaStore().courseId).toBe('')
    expect(useMobileQaStore().conversations).toHaveLength(0)
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    await showPage()
    ;(query('qa-course-option-2') as HTMLElement).click()
    await flushAsync()
    mockedMaterials.mockClear()
    mockedKnowledgeTree.mockClear()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedMaterials).not.toHaveBeenCalled()
    expect(mockedKnowledgeTree).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(query('qa-scope-sheet')).toBeTruthy()
  })

  it('clears loaded hub state when the same account loses permissions on renewal', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    mockedMaterials.mockResolvedValue([makeMaterial('m1')])
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-scope-sheet')).toBeTruthy()
    const auth = useAuthStore()
    auth.accessToken = 'token-renewed'
    // 仅替换 user 对象且权限不变：保留布局与缓存。
    auth.user = { ...auth.user! }
    await flushAsync()
    expect(query('qa-scope-sheet')).toBeTruthy()
    expect(useMobileQaStore().courseId).toBe('1')
    // 同账号权限被移除：关闭范围弹层并清空课程/历史/选项。
    auth.user = {
      ...auth.user!,
      permissions: auth.user!.permissions!.filter(permission => permission !== 'course:qa:delete'),
    }
    await flushAsync()
    expect(query('qa-scope-sheet')).toBeNull()
    expect(query('qa-course-option-1')).toBeNull()
    expect(useMobileQaStore().courseId).toBe('')
    expect(useMobileQaStore().conversations).toHaveLength(0)
  })

  it('handles an option 403 immediately while the other request is pending and stops later option writes', async () => {
    const pendingMaterials = deferred<MobileQaMaterialOption[]>()
    mockedMaterials.mockReturnValueOnce(pendingMaterials.promise)
    mockedKnowledgeTree.mockRejectedValueOnce(
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '无权访问' }),
    )
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(useMobileQaStore().forbidden).toBe(true)
    expect(query('qa-hub-forbidden')).toBeTruthy()
    expect(query('qa-scope-sheet')).toBeNull()
    pendingMaterials.resolve([makeMaterial('m-late')])
    await flushAsync()
    expect(useMobileQaStore().forbidden).toBe(true)
    expect(mockedMaterials).toHaveBeenCalledTimes(1)
  })

  it('ignores a late option 403 from the previous course', async () => {
    const oldCourseRequest = deferred<MobileQaMaterialOption[]>()
    mockedMaterials.mockImplementation((courseId) => {
      if (courseId === '1')
        return oldCourseRequest.promise
      return Promise.resolve([makeMaterial('m2')])
    })
    mockedKnowledgeTree.mockResolvedValue({ nodes: [] } as never)
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-course-option-2') as HTMLElement).click()
    await flushAsync()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    oldCourseRequest.reject(
      createHttpError({ type: HttpErrorType.Business, code: 403, statusCode: 403, message: '旧课程无权访问' }),
    )
    await flushAsync()
    expect(useMobileQaStore().forbidden).toBe(false)
    expect(query('qa-hub-forbidden')).toBeNull()
    expect(query('qa-scope-sheet')).toBeTruthy()
  })

  it('hides delete confirmation when lacking delete permission and only requests deletion after explicit confirmation', async () => {
    const auth = useAuthStore()
    auth.setSession('token', {
      ...auth.user!,
      permissions: ['course:course:list', 'course:qa:list', 'course:qa:query', 'course:qa:ask'],
    })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    await mountPage()
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-delete-conversation-c1')).toBeNull()
    expect(query('qa-delete-confirm-c1')).toBeNull()
    expect(container.textContent).not.toContain('确认删除该会话')

    auth.setSession('token', { ...auth.user!, permissions: basePermissions() })
    await flushAsync()
    await showPage()
    mockedDelete.mockResolvedValueOnce()
    ;(query('qa-delete-conversation-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-delete-confirm-c1')).toBeTruthy()
    ;(query('qa-delete-confirm-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedDelete).toHaveBeenCalledWith('1', 'c1')
  })

  it('allows list-only users to select a course and view history without query permission', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:course:list', 'course:qa:list'] })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    await mountPage()
    expect(mockedCourses).toHaveBeenCalledTimes(1)
    expect(useMobileQaStore().courseId).toBe('1')
    expect(mockedList).toHaveBeenCalledWith('1', expect.objectContaining({ pageNo: 1 }))
    expect(query('qa-history-item-c1')).toBeTruthy()
    expect(query('qa-new-btn')).toBeNull()
    expect(query('qa-delete-conversation-c1')).toBeNull()
    expect(query('qa-rename-conversation-c1')).toBeNull()
    expect(container.textContent).not.toContain('进入 →')
    const uniMock = (globalThis as unknown as { uni: { navigateTo: ReturnType<typeof vi.fn> } }).uni
    ;(query('qa-conversation-item-c1') as HTMLElement).click()
    await flushAsync()
    expect(uniMock.navigateTo).not.toHaveBeenCalled()
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
  })

  it('allows list+update without query to rename history without reading conversation detail', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:course:list', 'course:qa:list', 'course:qa:update'] })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    mockedRename.mockResolvedValueOnce({ ...makeConversation('c1'), title: '新标题' })
    await mountPage()
    ;(query('qa-rename-conversation-c1') as HTMLButtonElement).click()
    await flushAsync()
    const input = query('qa-rename-input') as HTMLInputElement
    expect(input).toBeTruthy()
    input.value = '新标题'
    input.dispatchEvent(new Event('input'))
    await flushAsync()
    ;(query('qa-rename-confirm-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedRename).toHaveBeenCalledWith('1', 'c1', '新标题')
    expect(container.textContent).toContain('新标题')
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
  })

  it('allows list+delete without query to confirm and delete history', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:course:list', 'course:qa:list', 'course:qa:delete'] })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    mockedDelete.mockResolvedValueOnce()
    await mountPage()
    ;(query('qa-delete-conversation-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-delete-confirm-c1')).toBeTruthy()
    ;(query('qa-delete-confirm-c1') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedDelete).toHaveBeenCalledWith('1', 'c1')
    expect(useMobileQaStore().conversations).toHaveLength(0)
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
  })

  it('passes material IDs without material names when confirming a new scope', async () => {
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    mockedMaterials.mockResolvedValue([makeMaterial('m1')])
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    ;(query('qa-scope-materials') as HTMLButtonElement).click()
    await flushAsync()
    const option = query('qa-material-option-m1')
    expect(option?.textContent).toContain('资料m1')
    option!.click()
    await flushAsync()
    ;(query('qa-scope-confirm') as HTMLButtonElement).click()
    expect(uni.navigateTo).toHaveBeenCalledWith({
      url: '/pages/qa/chat?courseId=1&scopeType=MATERIALS&fresh=1&materialIds=m1',
    })
  })

  it('skips the course picker request without course-list permission', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:qa:list', 'course:qa:ask'] })
    await mountPage()
    expect(mockedCourses).not.toHaveBeenCalled()
    expect(mockedList).not.toHaveBeenCalled()
  })

  it('selects a course and starts a new chat with ask but no history permission', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:course:list', 'course:qa:ask'] })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1'), makeCourse('2')], total: 2 })
    await mountPage()
    query('qa-course-option-2')!.click()
    await flushAsync()
    expect(useMobileQaStore().courseId).toBe('2')
    query('qa-new-btn')!.click()
    await flushAsync()
    query('qa-scope-confirm')!.click()
    await flushAsync()
    expect(uni.navigateTo).toHaveBeenCalledWith({ url: '/pages/qa/chat?courseId=2&scopeType=ALL_COURSE&fresh=1' })
    expect(mockedList).not.toHaveBeenCalled()
    expect(mockedConversation).not.toHaveBeenCalled()
  })

  it('allows list+ask without query to open the scope sheet and navigate to chat without detail requests', async () => {
    const auth = useAuthStore()
    auth.setSession('token', { ...auth.user!, permissions: ['course:course:list', 'course:qa:list', 'course:qa:ask'] })
    mockedCourses.mockResolvedValue({ list: [makeCourse('1')], total: 1 })
    await mountPage()
    ;(query('qa-new-btn') as HTMLButtonElement).click()
    await flushAsync()
    expect(query('qa-scope-sheet')).toBeTruthy()
    ;(query('qa-scope-confirm') as HTMLButtonElement).click()
    await flushAsync()
    const uniMock = (globalThis as unknown as {
      uni: { navigateTo: ReturnType<typeof vi.fn> }
    }).uni
    expect(uniMock.navigateTo).toHaveBeenCalledWith({
      url: '/pages/qa/chat?courseId=1&scopeType=ALL_COURSE&fresh=1',
    })
    expect(mockedConversation).not.toHaveBeenCalled()
    expect(useMobileQaStore().forbidden).toBe(false)
  })
})

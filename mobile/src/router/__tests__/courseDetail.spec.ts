import type { MobileTaskDetail, MobileTaskList } from '@/api/courseTasks'
import type { MobileCourseDetail } from '@/api/courses'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, nextTick, reactive, ssrContextKey } from 'vue'
import * as taskApi from '@/api/courseTasks'
import * as courseApi from '@/api/courses'
import { createHttpError } from '@/http/tools/enum'
import CourseDetail from '@/pages/course/detail.vue'
import KnowledgeDetail from '@/pages/course/knowledge-detail.vue'
import TaskDetail from '@/pages/course/task-detail.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileAnalyticsStore } from '@/store/mobileAnalytics'
import { useMobileCourseStore } from '@/store/mobileCourse'
import { useMobileKnowledgeStore } from '@/store/mobileKnowledge'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'
import { useMobileTasksStore } from '@/store/mobileTasks'

const hooks = vi.hoisted(() => ({
  onLoad: vi.fn(),
  onShow: vi.fn(),
  onHide: vi.fn(),
  onPageScroll: vi.fn(),
  onUnload: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)
const route = vi.hoisted(() => ({ path: '/course', query: {} as Record<string, unknown> }))
const onBeforeRouteLeave = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRoute: () => reactive(route), onBeforeRouteLeave }))

let scope: ReturnType<typeof effectScope>

beforeEach(() => {
  vi.clearAllMocks()
  scope = effectScope()
  setActivePinia(createPinia())
  vi.stubGlobal('definePage', vi.fn())
})

afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

function setupPage(component: typeof CourseDetail, query: Record<string, unknown>) {
  route.query = query
  const app = createSSRApp(component).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => component.setup({}, { attrs: {}, slots: {}, emit: vi.fn(), expose: vi.fn() })))
  hooks.onLoad.mock.calls[0][0](query)
  hooks.onShow.mock.calls[0][0]()
  return page
}

async function changeQuery(query: Record<string, unknown>) {
  reactive(route).query = query
  await nextTick()
}

it.each(['pageScroll', 'routeLeave'])('restores the filtered list after loading using %s', async (source) => {
  const tasks = useMobileTasksStore()
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101' } as MobileCourseDetail)
  vi.spyOn(tasks, 'loadRecentTasks').mockResolvedValue([])
  vi.spyOn(taskApi, 'fetchMobileCourseTasksApi').mockResolvedValue({ courseId: '101', items: [] } as MobileTaskList)
  const pageScrollTo = vi.fn()
  vi.stubGlobal('uni', { ...uni, pageScrollTo })
  const page = setupPage(CourseDetail, { courseId: '101' }) as { switchTab: (tab: 'tasks') => void }
  const scroll = hooks.onPageScroll.mock.calls[0][0]
  page.switchTab('tasks')
  await tasks.setListFilters('101', { due: 'WITH_DUE' })
  if (source === 'pageScroll') {
    scroll({ scrollTop: 160 })
  }
  else {
    vi.stubGlobal('window', { scrollY: 160 })
    onBeforeRouteLeave.mock.calls[0][0]()
  }
  hooks.onHide.mock.calls[0][0]()
  scroll({ scrollTop: 0 })
  hooks.onShow.mock.calls[0][0]()
  await vi.waitFor(() => expect(useMobileCourseStore().currentCourse?.id).toBe('101'))
  expect(pageScrollTo).not.toHaveBeenCalled()
  await tasks.loadTaskList('101')
  await nextTick()
  expect(taskApi.fetchMobileCourseTasksApi).toHaveBeenLastCalledWith('101', { scope: 'REQUIRED', due: 'WITH_DUE' })
  expect(pageScrollTo).toHaveBeenCalledWith({ scrollTop: 160, duration: 0 })
  scroll({ scrollTop: 0 })
  expect(tasks.getListScrollTop('101')).toBe(0)
})

it('does not repopulate recent tasks after unloading without onHide', async () => {
  const recent = vi.spyOn(useMobileTasksStore(), 'loadRecentTasks').mockResolvedValue([])
  const load = vi.spyOn(useMobileCourseStore(), 'loadCourseDetail')
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101' } as MobileCourseDetail)
  setupPage(CourseDetail, { courseId: '101' })
  hooks.onUnload.mock.calls[0][0]()
  await load.mock.results[0].value
  expect(recent).not.toHaveBeenCalled()
  expect(useMobileCourseStore().currentCourse).toBeNull()
})

it('clears the previous course and reports invalid query parameters', async () => {
  const tasks = useMobileTasksStore()
  const load = vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue(null)
  tasks.activeListCourseId = '101'
  setupPage(CourseDetail, { courseId: '101' })
  await changeQuery({ courseId: '202' })
  expect(tasks.activeListCourseId).toBe('')
  expect(load).toHaveBeenLastCalledWith('202')
  await changeQuery({ courseId: ['101', '202'] })
  expect(useMobileCourseStore().detailError).toBe('无效的课程标识')
  expect(load).toHaveBeenCalledTimes(2)
})

it('rechecks task access and never reports a view for a rejected detail', async () => {
  const tasks = useMobileTasksStore()
  const load = vi.spyOn(taskApi, 'fetchMobileTaskDetailApi')
    .mockResolvedValueOnce({ courseId: '101', id: '7', readOnly: true } as MobileTaskDetail)
    .mockResolvedValueOnce({ courseId: '101', id: '8', readOnly: true } as MobileTaskDetail)
    .mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权限' }))
  const view = vi.spyOn(taskApi, 'reportMobileTaskViewApi')
  setupPage(TaskDetail, { courseId: '101', taskId: '7' })
  await changeQuery({ courseId: '101', taskId: '8' })
  await changeQuery({ courseId: '202', taskId: '8' })
  await vi.waitFor(() => expect(tasks.detailErrorType).toBe('forbidden'))
  expect(tasks.currentDetail).toBeNull()
  expect(load.mock.calls).toEqual([['101', '7'], ['101', '8'], ['202', '8']])
  expect(view).not.toHaveBeenCalled()
})

it('does not report a late detail or refresh a hidden task on browser foreground', async () => {
  const doc = Object.assign(new EventTarget(), { visibilityState: 'visible' })
  const open = vi.spyOn(useMobileTasksStore(), 'openTaskDetail')
  vi.stubGlobal('document', doc)
  const load = vi.spyOn(taskApi, 'fetchMobileTaskDetailApi').mockResolvedValue({ id: '7', courseId: '101' } as MobileTaskDetail)
  const view = vi.spyOn(taskApi, 'reportMobileTaskViewApi').mockResolvedValue({ firstViewedAt: '', lastViewedAt: '', progressVersion: 1 })
  setupPage(TaskDetail, { courseId: '101', taskId: '7' })
  hooks.onHide.mock.calls[0][0]()
  doc.visibilityState = 'hidden'
  doc.dispatchEvent(new Event('visibilitychange'))
  doc.visibilityState = 'visible'
  doc.dispatchEvent(new Event('visibilitychange'))
  await open.mock.results[0].value
  expect(load).toHaveBeenCalledTimes(1)
  expect(view).not.toHaveBeenCalled()
  hooks.onShow.mock.calls[0][0]()
  doc.dispatchEvent(new Event('visibilitychange'))
  await vi.waitFor(() => expect(view).toHaveBeenCalledTimes(1))
  expect(load).toHaveBeenCalledTimes(2)
  hooks.onUnload.mock.calls[0][0]()
})

it('rejects a stale confirmation after another completion replaced the original', () => {
  const tasks = useMobileTasksStore()
  vi.spyOn(tasks, 'openTaskDetail').mockResolvedValue(null)
  const update = vi.spyOn(tasks, 'updateTaskCompletion').mockResolvedValue({ ok: true })
  const modal = vi.fn()
  vi.stubGlobal('uni', { ...uni, showModal: modal })
  const page = setupPage(TaskDetail, { courseId: '101', taskId: '7' }) as { confirmRevoke: () => void }
  tasks.currentDetail = { courseId: '101', id: '7', completed: true, canComplete: true, progressVersion: 2 } as MobileTaskDetail
  page.confirmRevoke()
  tasks.currentDetail.progressVersion = 4
  modal.mock.calls[0][0].success({ confirm: true })
  expect(update).not.toHaveBeenCalled()
  page.confirmRevoke()
  modal.mock.calls[1][0].success({ confirm: true })
  expect(update).toHaveBeenCalledWith('101', '7', false)
})

it('confirms one-time submission, shows completed time and never revokes submission', async () => {
  const tasks = useMobileTasksStore()
  vi.spyOn(taskApi, 'fetchMobileTaskDetailApi').mockResolvedValue({
    id: '7',
    courseId: '101',
    courseName: '数据库原理',
    className: '软件1班',
    title: '需求分析作业',
    taskType: 'STUDY',
    priority: 'NORMAL',
    requirement: 'REQUIRED',
    completionMode: 'SUBMISSION',
    assignmentScope: 'REQUIRED',
    dueAt: '2026-12-30T15:59:00Z',
    completed: false,
    completedAt: null,
    firstViewedAt: null,
    lastViewedAt: null,
    progressVersion: 1,
    taskVersion: 1,
    updatedAfterPublish: false,
    latestUpdateAt: null,
    progressState: 'PENDING',
    viewed: true,
    overdue: false,
    canComplete: false,
    canSubmit: true,
    readOnly: false,
    instructions: '说明需求分析边界',
    learningObjective: null,
    estimatedMinutes: 20,
    knowledgePoints: [],
    submission: null,
    evaluation: null,
  } as MobileTaskDetail)
  vi.spyOn(taskApi, 'reportMobileTaskViewApi').mockResolvedValue({
    firstViewedAt: '2026-12-28T10:00:00Z',
    lastViewedAt: '2026-12-28T10:00:00Z',
    progressVersion: 1,
  })
  const submitSpy = vi.spyOn(taskApi, 'submitMobileTaskSubmissionApi').mockResolvedValue({
    submission: {
      id: '55',
      content: '确认提交内容',
      submittedAt: '2026-12-28T02:00:00Z',
    },
    completed: true,
    completedAt: '2026-12-28T02:00:00Z',
    progressState: 'COMPLETED',
    overdue: false,
    progressVersion: 2,
    viewed: true,
    canComplete: false,
    canSubmit: false,
    readOnly: false,
  })
  const modal = vi.fn()
  const toast = vi.fn()
  vi.stubGlobal('uni', { ...uni, showModal: modal, showToast: toast })
  const page = setupPage(TaskDetail, { courseId: '101', taskId: '7' }) as {
    confirmSubmit: () => void
    submissionText?: unknown
  }
  await vi.waitFor(() => expect(tasks.currentDetail?.completionMode).toBe('SUBMISSION'))
  const binding = page.submissionText
  if (binding && typeof binding === 'object' && 'value' in binding) {
    ;(binding as { value: string }).value = ' 确认提交内容 '
  }
  else {
    page.submissionText = ' 确认提交内容 '
  }
  await nextTick()
  page.confirmSubmit()
  expect(modal).toHaveBeenCalledTimes(1)
  expect(modal.mock.calls[0][0].title).toBe('确认提交作业')
  expect(String(modal.mock.calls[0][0].content)).toContain('仅有一次机会')
  expect(String(modal.mock.calls[0][0].content)).toContain('不可修改、撤销或重新提交')
  modal.mock.calls[0][0].success({ confirm: true })
  await vi.waitFor(() => expect(submitSpy).toHaveBeenCalledWith('101', '7', '确认提交内容'))
  expect(tasks.currentDetail?.submission?.content).toBe('确认提交内容')
  expect(tasks.currentDetail?.completedAt).toBe('2026-12-28T02:00:00Z')
  expect(tasks.currentDetail?.canSubmit).toBe(false)
  await vi.waitFor(() =>
    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: '作业已提交' })),
  )
  const completionSpy = vi.spyOn(taskApi, 'updateMobileTaskCompletionApi')
  const manual = await tasks.updateTaskCompletion('101', '7', false)
  expect(manual.ok).toBe(false)
  expect(completionSpy).not.toHaveBeenCalled()
})

it('clears personal analytics cache and returns to forbidden state when progress reports 403', async () => {
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101' } as MobileCourseDetail)
  vi.spyOn(useMobileTasksStore(), 'loadRecentTasks').mockResolvedValue([])
  const coursesStore = useMobileCourseStore()
  const analyticsStore = useMobileAnalyticsStore()
  coursesStore.courses = [{ id: '101' }, { id: '202' }] as any
  const page = setupPage(CourseDetail, { courseId: '101' }) as {
    handleForbidden: (message: string) => void
  }
  await vi.waitFor(() => expect(coursesStore.currentCourse?.id).toBe('101'))
  analyticsStore.cache = {
    101: { courseId: '101' } as any,
    202: { courseId: '202' } as any,
  }

  page.handleForbidden('无权访问该课程')
  expect(analyticsStore.getAnalytics('101')).toBeNull()
  expect(analyticsStore.getAnalytics('202')).not.toBeNull()
  expect(coursesStore.currentCourse).toBeNull()
  expect(coursesStore.detailErrorType).toBe('forbidden')
  expect(coursesStore.detailError).toBe('无权访问该课程')
  expect(coursesStore.courses.map(item => item.id)).toEqual(['202'])

  analyticsStore.cache = { 101: { courseId: '101' } as any }
  hooks.onUnload.mock.calls[0][0]()
  expect(analyticsStore.getAnalytics('101')).toBeNull()
})

it('reloads personal progress when returning from task detail to the active progress tab', async () => {
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101' } as MobileCourseDetail)
  vi.spyOn(useMobileTasksStore(), 'loadRecentTasks').mockResolvedValue([])
  const analyticsStore = useMobileAnalyticsStore()
  const loadAnalytics = vi.spyOn(analyticsStore, 'loadAnalytics')
    .mockResolvedValue({ courseId: '101' } as any)
  const page = setupPage(CourseDetail, { courseId: '101' }) as {
    switchTab: (tab: 'progress') => void
  }
  await vi.waitFor(() => expect(useMobileCourseStore().currentCourse?.id).toBe('101'))
  expect(loadAnalytics).not.toHaveBeenCalled()

  page.switchTab('progress')
  hooks.onShow.mock.calls[0][0]()
  await vi.waitFor(() => expect(loadAnalytics).toHaveBeenCalledWith('101'))
  expect(loadAnalytics).toHaveBeenCalledTimes(1)
})

it('clears cached course views and enters forbidden state when progress reload returns 403', async () => {
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101' } as MobileCourseDetail)
  vi.spyOn(useMobileTasksStore(), 'loadRecentTasks').mockResolvedValue([])
  const coursesStore = useMobileCourseStore()
  const analyticsStore = useMobileAnalyticsStore()
  coursesStore.courses = [{ id: '101' }, { id: '202' }] as any
  analyticsStore.cache = { 101: { courseId: '101' } as any, 202: { courseId: '202' } as any }
  vi.spyOn(analyticsStore, 'loadAnalytics').mockImplementation(async () => {
    analyticsStore.errorType = 'forbidden'
    analyticsStore.error = '无权访问该课程'
    analyticsStore.cache = { 101: { courseId: '101' } as any }
    return null
  })
  const page = setupPage(CourseDetail, { courseId: '101' }) as {
    switchTab: (tab: 'progress') => void
  }
  await vi.waitFor(() => expect(coursesStore.currentCourse?.id).toBe('101'))

  page.switchTab('progress')
  hooks.onShow.mock.calls[0][0]()
  await vi.waitFor(() => expect(coursesStore.detailErrorType).toBe('forbidden'))
  expect(coursesStore.currentCourse).toBeNull()
  expect(coursesStore.detailError).toBe('无权访问该课程')
  expect(analyticsStore.getAnalytics('101')).toBeNull()
  expect(coursesStore.courses.map(item => item.id)).toEqual(['202'])
})

it('reloads for point-only and course changes but preserves the hidden knowledge page', async () => {
  const load = vi.spyOn(useMobileKnowledgeStore(), 'loadDetail').mockResolvedValue(null)
  setupPage(KnowledgeDetail, { courseId: '101', pointId: '7' })
  await changeQuery({ courseId: '101', pointId: '8' })
  await changeQuery({ courseId: '202', pointId: '8' })
  hooks.onHide.mock.calls[0][0]()
  await changeQuery({ courseId: '202', pointId: '9' })
  await changeQuery({ courseId: '202', pointId: '8' })
  hooks.onShow.mock.calls[0][0]()
  expect(load.mock.calls).toEqual([['101', '7'], ['101', '8'], ['202', '8'], ['202', '8']])
})

it('places the materials tab between knowledge and progress and clears material caches on forbidden and unload', async () => {
  vi.spyOn(courseApi, 'fetchMobileCourseDetailApi').mockResolvedValue({ id: '101', teachers: [], readOnly: false } as MobileCourseDetail)
  vi.spyOn(useMobileTasksStore(), 'loadRecentTasks').mockResolvedValue([])
  const coursesStore = useMobileCourseStore()
  const materialsStore = useMobileMaterialsStore()
  coursesStore.courses = [{ id: '101' }, { id: '202' }] as any
  materialsStore.listCourseId = '101'
  materialsStore.items = [{ id: 'm1', name: '课件' }] as any
  materialsStore.total = 1
  materialsStore.detailCache = { '101:m1': { id: 'm1' } as any }

  const page = setupPage(CourseDetail, { courseId: '101' }) as {
    tabs: Array<{ key: string, label: string }>
    switchTab: (tab: string) => void
    handleForbidden: (message: string) => void
  }
  await vi.waitFor(() => expect(coursesStore.currentCourse?.id).toBe('101'))
  expect(page.tabs.map(tab => tab.key)).toEqual(['overview', 'tasks', 'knowledge', 'materials', 'progress'])
  expect(page.tabs.find(tab => tab.key === 'materials')?.label).toBe('资料')

  page.switchTab('materials')
  page.handleForbidden('无权访问该课程')
  expect(materialsStore.listCourseId).toBe('')
  expect(materialsStore.items).toEqual([])
  expect(materialsStore.total).toBe(0)
  expect(materialsStore.detailCache).toEqual({})
  expect(coursesStore.currentCourse).toBeNull()
  expect(coursesStore.detailErrorType).toBe('forbidden')
  expect(coursesStore.courses.map(item => item.id)).toEqual(['202'])

  // 重新建立缓存后卸载页面，同样应清理资料缓存
  materialsStore.listCourseId = '101'
  materialsStore.items = [{ id: 'm1' }] as any
  materialsStore.total = 1
  materialsStore.detailCache = { '101:m1': { id: 'm1' } as any, '202:m2': { id: 'm2' } as any }
  hooks.onUnload.mock.calls.at(-1)![0]()
  expect(materialsStore.listCourseId).toBe('')
  expect(materialsStore.items).toEqual([])
  expect(materialsStore.detailCache).toEqual({ '202:m2': { id: 'm2' } })
})

it('offers evaluation mistake and plan actions only for writable published evaluations and navigates with ids only', async () => {
  const tasks = useMobileTasksStore()
  vi.spyOn(tasks, 'openTaskDetail').mockResolvedValue(null)
  const navigateTo = vi.fn((options?: { url?: string, complete?: () => void }) => options?.complete?.())
  const request = vi.fn()
  vi.stubGlobal('uni', { ...uni, navigateTo, request })
  const auth = useAuthStore()
  auth.setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions: ['course:record:manage', 'course:plan:manage'],
  })
  const evaluated = {
    courseId: '101',
    id: '7',
    completionMode: 'SUBMISSION',
    readOnly: false,
    updatedAfterPublish: false,
    submission: { id: 's1', content: 'E2E-ANSWER-2A', submittedAt: '2026-12-30T00:00:00Z' },
    evaluation: {
      id: 'e1',
      score: 88,
      feedback: 'E2E-FEEDBACK-2A',
      publishedAt: '2026-12-30T01:00:00Z',
      updatedAt: '2026-12-30T01:00:00Z',
    },
  } as MobileTaskDetail
  const page = setupPage(TaskDetail, { courseId: '101', taskId: '7' }) as {
    canCreateMistake: { value: boolean }
    canOpenStudyPlan: { value: boolean }
    openMistakeFromEvaluation: () => void
    openStudyPlan: () => void
  }
  tasks.currentDetail = evaluated
  await nextTick()
  expect(page.canCreateMistake.value).toBe(true)
  expect(page.canOpenStudyPlan.value).toBe(true)

  page.openMistakeFromEvaluation()
  expect(navigateTo).toHaveBeenLastCalledWith(expect.objectContaining({
    url: '/pages/course/learning-records?courseId=101&tab=MISTAKE&sourceTaskId=7&compose=1',
  }))
  const mistakeUrl = navigateTo.mock.calls.at(-1)?.[0]?.url as string
  expect(mistakeUrl).not.toContain('E2E-ANSWER-2A')
  expect(mistakeUrl).not.toContain('88')
  expect(mistakeUrl).not.toContain('E2E-FEEDBACK-2A')
  expect(request).not.toHaveBeenCalled()

  page.openStudyPlan()
  expect(navigateTo).toHaveBeenLastCalledWith(expect.objectContaining({
    url: '/pages/course/study-plan?courseId=101',
  }))
  expect(request).not.toHaveBeenCalled()
  expect(navigateTo.mock.calls.at(-1)?.[0]?.url).not.toContain('7')

  tasks.currentDetail = { ...evaluated, readOnly: true }
  await nextTick()
  expect(page.canCreateMistake.value).toBe(false)
  expect(page.canOpenStudyPlan.value).toBe(false)
  navigateTo.mockClear()
  page.openMistakeFromEvaluation()
  page.openStudyPlan()
  expect(navigateTo).not.toHaveBeenCalled()

  tasks.currentDetail = { ...evaluated, evaluation: null }
  await nextTick()
  expect(page.canCreateMistake.value).toBe(false)
  expect(page.canOpenStudyPlan.value).toBe(false)

  tasks.currentDetail = { ...evaluated, updatedAfterPublish: true }
  await nextTick()
  expect(page.canCreateMistake.value).toBe(false)
  expect(page.canOpenStudyPlan.value).toBe(true)
  navigateTo.mockClear()
  page.openMistakeFromEvaluation()
  expect(navigateTo).not.toHaveBeenCalled()

  tasks.currentDetail = { ...evaluated, completionMode: 'SELF_MARK' }
  await nextTick()
  expect(page.canCreateMistake.value).toBe(false)
  expect(page.canOpenStudyPlan.value).toBe(false)

  tasks.currentDetail = evaluated
  auth.setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions: ['course:record:manage'],
  })
  await nextTick()
  expect(page.canCreateMistake.value).toBe(true)
  expect(page.canOpenStudyPlan.value).toBe(false)
  navigateTo.mockClear()
  page.openStudyPlan()
  expect(navigateTo).not.toHaveBeenCalled()

  auth.setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions: ['course:plan:manage'],
  })
  await nextTick()
  expect(page.canCreateMistake.value).toBe(false)
  expect(page.canOpenStudyPlan.value).toBe(true)
  navigateTo.mockClear()
  page.openMistakeFromEvaluation()
  expect(navigateTo).not.toHaveBeenCalled()

  navigateTo.mockImplementation(() => {})
  page.openStudyPlan()
  page.openStudyPlan()
  expect(navigateTo).toHaveBeenCalledTimes(1)
  navigateTo.mock.calls[0][0].complete?.()
  page.openStudyPlan()
  expect(navigateTo).toHaveBeenCalledTimes(2)
})

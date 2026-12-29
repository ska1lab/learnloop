import type {
  MobileTaskCompletionFilter,
  MobileTaskDetail,
  MobileTaskDueFilter,
  MobileTaskList,
  MobileTaskListFilters,
  MobileTaskProgress,
  MobileTaskProgressEvent,
  MobileTaskProgressEventList,
  MobileTaskScope,
  MobileTaskSubmissionResult,
  MobileTaskSummary,
  MobileTaskTodo,
  MobileTaskViewResult,
} from '@/api/courseTasks'
import { defineStore } from 'pinia'
import { ref } from 'vue'
import {
  fetchMobileCourseTasksApi,
  fetchMobileTaskDetailApi,
  fetchMobileTaskProgressEventsApi,
  fetchMobileTaskTodoApi,
  reportMobileTaskViewApi,
  submitMobileTaskSubmissionApi,
  updateMobileTaskCompletionApi,
} from '@/api/courseTasks'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileTaskErrorType = 'forbidden' | 'service_unavailable' | 'withdrawn' | 'other' | null

export interface MobileTaskListFilterState {
  scope: MobileTaskScope
  completion: '' | MobileTaskCompletionFilter
  due: '' | MobileTaskDueFilter
}

export interface MobileCourseTaskViewState {
  filters: MobileTaskListFilterState
  scrollTop: number
}

export interface MobileTaskViewReportResult {
  ok: boolean
  busy?: boolean
  readOnly?: boolean
  withdrawn?: boolean
  forbidden?: boolean
  serviceUnavailable?: boolean
  error?: string
  view?: MobileTaskViewResult
}

export interface MobileTaskMutationResult {
  ok: boolean
  busy?: boolean
  conflict?: boolean
  archived?: boolean
  withdrawn?: boolean
  forbidden?: boolean
  serviceUnavailable?: boolean
  error?: string
  progress?: MobileTaskProgress
}

export interface MobileTaskSubmitResult {
  ok: boolean
  busy?: boolean
  conflict?: boolean
  expired?: boolean
  archived?: boolean
  withdrawn?: boolean
  forbidden?: boolean
  serviceUnavailable?: boolean
  error?: string
}

const CODE_TASK_SUBMISSION_ALREADY_EXISTS = 201001
const CODE_TASK_SUBMISSION_PAST_DUE = 201003
const CODE_TASK_PROGRESS_CONFLICT = 200501
const CODE_COURSE_STATUS_NOT_ALLOWED = 200002
const CODE_TASK_WITHDRAWN = 200402

const PRIORITY_RANK: Record<string, number> = {
  URGENT: 3,
  IMPORTANT: 2,
  NORMAL: 1,
}

function defaultFilters(): MobileTaskListFilterState {
  return { scope: 'REQUIRED', completion: '', due: '' }
}

function isForbiddenError(err: unknown): boolean {
  return isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)
}

function isServiceUnavailableError(err: unknown): boolean {
  return isMobileApiError(err) && (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503)
}

function errorCode(err: unknown): number | null {
  return isMobileApiError(err) ? err.code : null
}

function errorMessage(err: unknown, fallback: string): string {
  return err instanceof Error && err.message ? err.message : fallback
}

function toListFilters(filters: MobileTaskListFilterState): MobileTaskListFilters {
  const query: MobileTaskListFilters = {}
  if (filters.scope)
    query.scope = filters.scope
  if (filters.completion)
    query.completion = filters.completion
  if (filters.due)
    query.due = filters.due
  return query
}

function summaryFromDetail(detail: MobileTaskDetail): MobileTaskSummary {
  return {
    id: detail.id,
    courseId: detail.courseId,
    courseName: detail.courseName,
    className: detail.className,
    title: detail.title,
    taskType: detail.taskType,
    priority: detail.priority,
    requirement: detail.requirement,
    completionMode: detail.completionMode,
    assignmentScope: detail.assignmentScope,
    dueAt: detail.dueAt,
    completed: detail.completed,
    completedAt: detail.completedAt,
    firstViewedAt: detail.firstViewedAt,
    lastViewedAt: detail.lastViewedAt,
    progressVersion: detail.progressVersion,
    taskVersion: detail.taskVersion,
    updatedAfterPublish: detail.updatedAfterPublish,
    latestUpdateAt: detail.latestUpdateAt,
    progressState: detail.progressState,
    viewed: detail.viewed,
    overdue: detail.overdue,
    canComplete: detail.canComplete,
    canSubmit: detail.canSubmit,
    readOnly: detail.readOnly,
  }
}

function compareOptionalTasks(a: MobileTaskSummary, b: MobileTaskSummary): number {
  if (a.dueAt && b.dueAt && a.dueAt !== b.dueAt)
    return a.dueAt < b.dueAt ? -1 : 1
  if (Boolean(a.dueAt) !== Boolean(b.dueAt))
    return a.dueAt ? -1 : 1
  const priorityDiff = (PRIORITY_RANK[b.priority] ?? 0) - (PRIORITY_RANK[a.priority] ?? 0)
  if (priorityDiff !== 0)
    return priorityDiff
  return Number(a.id) - Number(b.id)
}

function compareRequiredTasks(a: MobileTaskSummary, b: MobileTaskSummary): number {
  if (a.overdue !== b.overdue)
    return a.overdue ? -1 : 1
  return compareOptionalTasks(a, b)
}

export const useMobileTasksStore = defineStore('mobileTasks', () => {
  // ---------- 首页待办 ----------
  const todo = ref<MobileTaskTodo | null>(null)
  const loadingTodo = ref(false)
  const todoError = ref('')
  const todoErrorType = ref<MobileTaskErrorType>(null)
  let todoSeq = 0

  // ---------- 课程任务列表（按课程保留筛选与滚动位置） ----------
  const courseViewStates = ref<Record<string, MobileCourseTaskViewState>>({})
  const activeListCourseId = ref('')
  const taskList = ref<MobileTaskList | null>(null)
  const listFilters = ref<MobileTaskListFilterState>(defaultFilters())
  const loadingList = ref(false)
  const listError = ref('')
  const listErrorType = ref<MobileTaskErrorType>(null)
  let listSeq = 0

  // ---------- 课程概览近期必做（仅预览，不写查看） ----------
  const recentCourseId = ref('')
  const recentTasks = ref<MobileTaskSummary[]>([])
  const loadingRecent = ref(false)
  const recentError = ref('')
  const recentErrorType = ref<MobileTaskErrorType>(null)
  let recentSeq = 0

  // ---------- 任务详情 ----------
  const detailCourseId = ref('')
  const detailTaskId = ref('')
  const currentDetail = ref<MobileTaskDetail | null>(null)
  const loadingDetail = ref(false)
  const detailError = ref('')
  const detailErrorType = ref<MobileTaskErrorType>(null)
  const submittingCompletion = ref(false)
  const submittingSubmission = ref(false)
  const completionError = ref('')
  let detailSeq = 0
  const viewReports = new Map<string, { seq: number, request: Promise<MobileTaskViewResult> }>()

  // ---------- 进度事件 ----------
  const eventsTaskKey = ref('')
  const progressEvents = ref<MobileTaskProgressEvent[]>([])
  const loadingEvents = ref(false)
  const eventsError = ref('')
  const eventsErrorType = ref<MobileTaskErrorType>(null)
  let eventsSeq = 0

  function getCourseViewState(courseId: string): MobileCourseTaskViewState {
    const id = courseId.trim()
    const existing = courseViewStates.value[id]
    if (existing) {
      return existing
    }
    const created: MobileCourseTaskViewState = { filters: defaultFilters(), scrollTop: 0 }
    courseViewStates.value = { ...courseViewStates.value, [id]: created }
    return created
  }

  function updateCourseViewState(courseId: string, patch: Partial<MobileCourseTaskViewState>) {
    const id = courseId.trim()
    if (!id)
      return
    const existing = courseViewStates.value[id] ?? { filters: defaultFilters(), scrollTop: 0 }
    courseViewStates.value = {
      ...courseViewStates.value,
      [id]: { ...existing, ...patch, filters: patch.filters ? { ...patch.filters } : existing.filters },
    }
  }

  function setListScrollTop(courseId: string, top: number) {
    const id = courseId.trim()
    if (!id)
      return
    updateCourseViewState(id, { scrollTop: Math.max(0, Math.round(Number.isFinite(top) ? top : 0)) })
  }

  function getListScrollTop(courseId: string): number {
    return courseViewStates.value[courseId.trim()]?.scrollTop ?? 0
  }

  function resetDetailState(type: MobileTaskErrorType, message: string) {
    detailSeq += 1
    currentDetail.value = null
    loadingDetail.value = false
    detailError.value = message
    detailErrorType.value = type
    completionError.value = ''
    eventsSeq += 1
    eventsTaskKey.value = ''
    progressEvents.value = []
    loadingEvents.value = false
    eventsError.value = ''
    eventsErrorType.value = null
  }

  function patchSummaryInCaches(courseId: string, taskId: string, patch: Partial<MobileTaskSummary>) {
    if (taskList.value && taskList.value.courseId === courseId) {
      let changed = false
      const items = taskList.value.items.map((item) => {
        if (item.id !== taskId)
          return item
        changed = true
        return { ...item, ...patch }
      })
      if (changed) {
        taskList.value = { ...taskList.value, items }
      }
    }
    if (recentCourseId.value === courseId.trim()) {
      let changed = false
      const mapped = recentTasks.value.map((item) => {
        if (item.id !== taskId)
          return item
        changed = true
        return { ...item, ...patch }
      })
      if (changed) {
        recentTasks.value = mapped
      }
    }
    if (todo.value) {
      let changed = false
      const apply = (items: MobileTaskSummary[]) => items.map((item) => {
        if (item.id !== taskId || item.courseId !== courseId)
          return item
        changed = true
        return { ...item, ...patch }
      })
      const requiredTasks = apply(todo.value.requiredTasks)
      const optionalTasks = apply(todo.value.optionalTasks)
      if (changed) {
        todo.value = { ...todo.value, requiredTasks, optionalTasks }
      }
    }
  }

  function removeTaskFromTodoLists(courseId: string, taskId: string, removedWasOverdueRequired: boolean) {
    if (!todo.value)
      return
    const requiredTasks = todo.value.requiredTasks.filter(item => !(item.id === taskId && item.courseId === courseId))
    const optionalTasks = todo.value.optionalTasks.filter(item => !(item.id === taskId && item.courseId === courseId))
    const removedCount = (todo.value.requiredTasks.length - requiredTasks.length)
      + (todo.value.optionalTasks.length - optionalTasks.length)
    if (removedCount === 0)
      return
    todo.value = {
      ...todo.value,
      requiredTasks,
      optionalTasks,
      pendingCount: Math.max(0, todo.value.pendingCount - removedCount),
      overdueRequiredCount: Math.max(
        0,
        todo.value.overdueRequiredCount - (removedWasOverdueRequired ? 1 : 0),
      ),
    }
  }

  function removeTaskInCaches(courseId: string, taskId: string) {
    const removedItem = todo.value
      ? [...todo.value.requiredTasks, ...todo.value.optionalTasks].find(item => item.id === taskId && item.courseId === courseId)
      : undefined
    removeTaskFromTodoLists(courseId, taskId, Boolean(removedItem?.overdue && removedItem?.assignmentScope === 'REQUIRED'))
    if (taskList.value && taskList.value.courseId === courseId) {
      const items = taskList.value.items.filter(item => item.id !== taskId)
      if (items.length !== taskList.value.items.length) {
        taskList.value = { ...taskList.value, items }
      }
    }
    if (recentCourseId.value === courseId) {
      const recent = recentTasks.value.filter(item => item.id !== taskId)
      if (recent.length !== recentTasks.value.length) {
        recentTasks.value = recent
      }
    }
  }

  function clearCourseCache(courseId: string) {
    const id = courseId.trim()
    if (!id)
      return
    if (courseViewStates.value[id]) {
      const next = { ...courseViewStates.value }
      delete next[id]
      courseViewStates.value = next
    }
    if (activeListCourseId.value === id) {
      listSeq += 1
      activeListCourseId.value = ''
      taskList.value = null
      listFilters.value = defaultFilters()
      loadingList.value = false
      listError.value = ''
      listErrorType.value = null
    }
    if (recentCourseId.value === id) {
      recentSeq += 1
      recentCourseId.value = ''
      recentTasks.value = []
      loadingRecent.value = false
      recentError.value = ''
      recentErrorType.value = null
    }
    if (detailCourseId.value === id) {
      detailCourseId.value = ''
      detailTaskId.value = ''
      resetDetailState(null, '')
    }
    if (todo.value) {
      const removedTasks = [...todo.value.requiredTasks, ...todo.value.optionalTasks].filter(item => item.courseId === id)
      const requiredTasks = todo.value.requiredTasks.filter(item => item.courseId !== id)
      const optionalTasks = todo.value.optionalTasks.filter(item => item.courseId !== id)
      if (removedTasks.length > 0) {
        const removedOverdue = removedTasks.filter(item => item.overdue && item.assignmentScope === 'REQUIRED').length
        todo.value = {
          ...todo.value,
          requiredTasks,
          optionalTasks,
          pendingCount: Math.max(0, todo.value.pendingCount - removedTasks.length),
          overdueRequiredCount: Math.max(0, todo.value.overdueRequiredCount - removedOverdue),
        }
      }
    }
  }

  // ---------- 首页待办 ----------
  async function loadTodo(): Promise<MobileTaskTodo | null> {
    const seq = ++todoSeq
    loadingTodo.value = true
    todoError.value = ''
    todoErrorType.value = null
    try {
      const res = await fetchMobileTaskTodoApi()
      if (seq !== todoSeq)
        return null
      todo.value = res
      return res
    }
    catch (err) {
      if (seq !== todoSeq)
        return null
      todo.value = null
      if (isForbiddenError(err)) {
        todoErrorType.value = 'forbidden'
        todoError.value = errorMessage(err, '当前账号无权查看学习待办，登录会话保持有效')
      }
      else if (isServiceUnavailableError(err)) {
        todoErrorType.value = 'service_unavailable'
        todoError.value = errorMessage(err, '待办服务暂不可用，请稍后重试')
      }
      else {
        todoErrorType.value = 'other'
        todoError.value = errorMessage(err, '加载待办失败，请重试')
      }
      return null
    }
    finally {
      if (seq === todoSeq) {
        loadingTodo.value = false
      }
    }
  }

  // ---------- 课程任务列表 ----------
  async function loadTaskList(courseId: string): Promise<MobileTaskList | null> {
    const normalized = courseId.trim()
    if (activeListCourseId.value !== normalized) {
      // 切换课程立即清空旧课程列表，防止闪现旧任务
      listSeq += 1
      activeListCourseId.value = normalized
      taskList.value = null
      listError.value = ''
      listErrorType.value = null
      listFilters.value = { ...getCourseViewState(normalized).filters }
    }
    const seq = ++listSeq
    loadingList.value = true
    listError.value = ''
    listErrorType.value = null

    if (!normalized) {
      loadingList.value = false
      listErrorType.value = 'other'
      listError.value = '无效的课程标识'
      return null
    }

    updateCourseViewState(normalized, { filters: { ...listFilters.value } })

    try {
      const res = await fetchMobileCourseTasksApi(normalized, toListFilters(listFilters.value))
      if (seq !== listSeq || activeListCourseId.value !== normalized)
        return null
      taskList.value = res
      return res
    }
    catch (err) {
      if (seq !== listSeq || activeListCourseId.value !== normalized)
        return null
      if (isForbiddenError(err)) {
        clearCourseCache(normalized)
        listErrorType.value = 'forbidden'
        listError.value = errorMessage(err, '无权访问该课程任务或您已不再是该课程成员，登录会话保持有效')
      }
      else if (isServiceUnavailableError(err)) {
        listErrorType.value = 'service_unavailable'
        listError.value = errorMessage(err, '任务服务暂不可用，请稍后重试')
      }
      else {
        listErrorType.value = 'other'
        listError.value = errorMessage(err, '加载课程任务失败，请重试')
      }
      return null
    }
    finally {
      if (seq === listSeq && activeListCourseId.value === normalized) {
        loadingList.value = false
      }
    }
  }

  async function setListFilters(courseId: string, patch: Partial<MobileTaskListFilterState>): Promise<MobileTaskList | null> {
    const normalized = courseId.trim()
    if (!normalized)
      return null
    const base = activeListCourseId.value === normalized
      ? listFilters.value
      : getCourseViewState(normalized).filters
    const next: MobileTaskListFilterState = { ...base, ...patch }
    updateCourseViewState(normalized, { filters: next })
    if (activeListCourseId.value !== normalized) {
      listSeq += 1
      activeListCourseId.value = normalized
      taskList.value = null
      listError.value = ''
      listErrorType.value = null
    }
    listFilters.value = next
    return loadTaskList(normalized)
  }

  function resetListFilters(courseId: string): Promise<MobileTaskList | null> {
    return setListFilters(courseId, defaultFilters())
  }

  // ---------- 课程概览近期必做 ----------
  async function loadRecentTasks(courseId: string): Promise<MobileTaskSummary[] | null> {
    const normalized = courseId.trim()
    if (recentCourseId.value !== normalized) {
      recentSeq += 1
      recentCourseId.value = normalized
      recentTasks.value = []
      recentError.value = ''
      recentErrorType.value = null
    }
    const seq = ++recentSeq
    loadingRecent.value = true
    recentError.value = ''
    recentErrorType.value = null
    if (!normalized) {
      loadingRecent.value = false
      recentErrorType.value = 'other'
      recentError.value = '无效的课程标识'
      return null
    }
    try {
      const res = await fetchMobileCourseTasksApi(normalized, { scope: 'REQUIRED', completion: 'INCOMPLETE' })
      if (seq !== recentSeq || recentCourseId.value !== normalized)
        return null
      recentTasks.value = res.items.slice(0, 3)
      return recentTasks.value
    }
    catch (err) {
      if (seq !== recentSeq || recentCourseId.value !== normalized)
        return null
      if (isForbiddenError(err)) {
        clearCourseCache(normalized)
        recentErrorType.value = 'forbidden'
        recentError.value = errorMessage(err, '无权访问该课程任务或您已不再是该课程成员，登录会话保持有效')
      }
      else if (isServiceUnavailableError(err)) {
        recentErrorType.value = 'service_unavailable'
        recentError.value = errorMessage(err, '任务服务暂不可用，请稍后重试')
      }
      else {
        recentErrorType.value = 'other'
        recentError.value = errorMessage(err, '加载近期任务失败，请重试')
      }
      return null
    }
    finally {
      if (seq === recentSeq && recentCourseId.value === normalized) {
        loadingRecent.value = false
      }
    }
  }

  function clearRecentTasks(courseId?: string) {
    if (courseId && recentCourseId.value !== courseId.trim())
      return
    recentSeq += 1
    recentCourseId.value = ''
    recentTasks.value = []
    loadingRecent.value = false
    recentError.value = ''
    recentErrorType.value = null
  }

  // ---------- 任务详情 ----------
  async function loadTaskDetail(courseId: string, taskId: string): Promise<MobileTaskDetail | null> {
    const normalizedCourse = courseId.trim()
    const normalizedTask = taskId.trim()
    const seq = ++detailSeq
    const taskChanged = detailCourseId.value !== normalizedCourse || detailTaskId.value !== normalizedTask
    detailCourseId.value = normalizedCourse
    detailTaskId.value = normalizedTask
    currentDetail.value = null
    detailError.value = ''
    detailErrorType.value = null
    completionError.value = ''
    if (taskChanged) {
      eventsSeq += 1
      eventsTaskKey.value = ''
      progressEvents.value = []
      loadingEvents.value = false
      eventsError.value = ''
      eventsErrorType.value = null
    }

    if (!normalizedCourse || !normalizedTask) {
      loadingDetail.value = false
      detailErrorType.value = 'other'
      detailError.value = '无效的任务参数'
      return null
    }

    loadingDetail.value = true
    try {
      const detail = await fetchMobileTaskDetailApi(normalizedCourse, normalizedTask)
      if (!isCurrentDetail(seq, normalizedCourse, normalizedTask))
        return null
      currentDetail.value = detail
      patchSummaryInCaches(normalizedCourse, normalizedTask, summaryFromDetail(detail))
      return detail
    }
    catch (err) {
      if (!isCurrentDetail(seq, normalizedCourse, normalizedTask))
        return null
      currentDetail.value = null
      if (isForbiddenError(err)) {
        removeTaskInCaches(normalizedCourse, normalizedTask)
        detailErrorType.value = 'forbidden'
        detailError.value = errorMessage(err, '无权访问该任务或您已不再是该课程成员，登录会话保持有效')
      }
      else if (errorCode(err) === 200402) {
        removeTaskInCaches(normalizedCourse, normalizedTask)
        detailErrorType.value = 'withdrawn'
        detailError.value = errorMessage(err, '该任务已撤回，无法查看')
      }
      else if (isServiceUnavailableError(err)) {
        detailErrorType.value = 'service_unavailable'
        detailError.value = errorMessage(err, '任务服务暂不可用，请稍后重试')
      }
      else {
        detailErrorType.value = 'other'
        detailError.value = errorMessage(err, '加载任务详情失败，请重试')
      }
      return null
    }
    finally {
      if (isCurrentDetail(seq, normalizedCourse, normalizedTask)) {
        loadingDetail.value = false
      }
    }
  }

  function isCurrentDetail(seq: number, courseId: string, taskId: string) {
    return seq === detailSeq && detailCourseId.value === courseId && detailTaskId.value === taskId
  }

  // 旧任务的拒绝/撤回仍需从列表移除，但不能清空新详情或覆盖重新进入后的状态。
  function discardStaleError(seq: number, courseId: string, taskId: string, err: unknown) {
    if (isCurrentDetail(seq, courseId, taskId))
      return false
    if ((detailCourseId.value !== courseId || detailTaskId.value !== taskId) && (isForbiddenError(err) || errorCode(err) === 200402))
      removeTaskInCaches(courseId, taskId)
    return true
  }

  async function reloadDetailSilently(courseId: string, taskId: string) {
    const seq = detailSeq
    try {
      const detail = await fetchMobileTaskDetailApi(courseId, taskId)
      if (isCurrentDetail(seq, courseId, taskId)) {
        currentDetail.value = detail
        patchSummaryInCaches(courseId, taskId, summaryFromDetail(detail))
      }
      return detail
    }
    catch (err) {
      if (discardStaleError(seq, courseId, taskId, err))
        return null
      if (isForbiddenError(err)) {
        removeTaskInCaches(courseId, taskId)
        resetDetailState('forbidden', errorMessage(err, '无权访问该任务，登录会话保持有效'))
      }
      else if (errorCode(err) === 200402) {
        removeTaskInCaches(courseId, taskId)
        resetDetailState('withdrawn', errorMessage(err, '该任务已撤回，无法查看'))
      }
      return null
    }
  }

  async function reportTaskView(courseId: string, taskId: string): Promise<MobileTaskViewReportResult> {
    const normalizedCourse = courseId.trim()
    const normalizedTask = taskId.trim()
    if (!normalizedCourse || !normalizedTask) {
      return { ok: false, error: '无效的任务参数' }
    }
    const seq = detailSeq
    const key = `${normalizedCourse}\u0000${normalizedTask}`
    const pending = viewReports.get(key)
    if (pending?.seq === seq)
      return { ok: true, busy: true }
    // 同一任务刷新期间复用在途请求，仅最新详情消费结果。
    const request = pending?.request ?? reportMobileTaskViewApi(normalizedCourse, normalizedTask)
    viewReports.set(key, { seq, request })
    try {
      const view = await request
      if (currentDetail.value && isCurrentDetail(seq, normalizedCourse, normalizedTask)) {
        const nextState = currentDetail.value.progressState === 'NOT_STARTED' && !currentDetail.value.completed
          ? 'PENDING'
          : currentDetail.value.progressState
        currentDetail.value = {
          ...currentDetail.value,
          firstViewedAt: view.firstViewedAt,
          lastViewedAt: view.lastViewedAt,
          progressVersion: Math.max(currentDetail.value.progressVersion, view.progressVersion),
          viewed: true,
          progressState: nextState,
        }
        patchSummaryInCaches(normalizedCourse, normalizedTask, summaryFromDetail(currentDetail.value))
      }
      return { ok: true, view }
    }
    catch (err) {
      if (discardStaleError(seq, normalizedCourse, normalizedTask, err))
        return { ok: false }
      if (errorCode(err) === 200002) {
        if (currentDetail.value) {
          currentDetail.value = {
            ...currentDetail.value,
            readOnly: true,
            canComplete: false,
          }
          patchSummaryInCaches(normalizedCourse, normalizedTask, summaryFromDetail(currentDetail.value))
        }
        return { ok: false, readOnly: true, error: errorMessage(err, '课程已归档，当前为只读状态') }
      }
      if (errorCode(err) === 200402) {
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('withdrawn', errorMessage(err, '该任务已撤回，无法查看'))
        return { ok: false, withdrawn: true, error: detailError.value }
      }
      if (isForbiddenError(err)) {
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('forbidden', errorMessage(err, '无权查看该任务，登录会话保持有效'))
        return { ok: false, forbidden: true, error: detailError.value }
      }
      if (isServiceUnavailableError(err)) {
        return { ok: false, serviceUnavailable: true, error: errorMessage(err, '服务暂不可用，请稍后重试') }
      }
      return { ok: false, error: errorMessage(err, '记录查看失败，请稍后重试') }
    }
    finally {
      if (viewReports.get(key)?.seq === seq)
        viewReports.delete(key)
    }
  }

  async function openTaskDetail(courseId: string, taskId: string, isVisible?: () => boolean): Promise<MobileTaskDetail | null> {
    const pending = loadTaskDetail(courseId, taskId)
    const seq = detailSeq
    const detail = await pending
    if (!detail || seq !== detailSeq || (isVisible && !isVisible()))
      return null
    // 归档课程只读，不再上报查看（后端同样会以 200002 拒绝零写入）
    if (detail.readOnly)
      return detail
    await reportTaskView(courseId, taskId)
    return seq === detailSeq ? currentDetail.value : null
  }

  function applyCompletionToCaches(courseId: string, taskId: string, progress: MobileTaskProgress) {
    const existingTodo = todo.value
      ? [...todo.value.requiredTasks, ...todo.value.optionalTasks]
          .find(item => item.id === taskId && item.courseId === courseId)
      : undefined
    const previousDetail = currentDetail.value
    if (previousDetail && previousDetail.courseId === courseId && previousDetail.id === taskId) {
      if (previousDetail.progressVersion > progress.progressVersion || previousDetail.readOnly)
        return
      currentDetail.value = {
        ...previousDetail,
        completed: progress.completed,
        completedAt: progress.completedAt,
        progressState: progress.progressState,
        overdue: progress.overdue,
        progressVersion: progress.progressVersion,
        viewed: progress.viewed,
        canComplete: progress.canComplete,
        readOnly: progress.readOnly,
      }
      patchSummaryInCaches(courseId, taskId, summaryFromDetail(currentDetail.value))
    }
    else {
      patchSummaryInCaches(courseId, taskId, {
        completed: progress.completed,
        completedAt: progress.completedAt,
        progressState: progress.progressState,
        overdue: progress.overdue,
        progressVersion: progress.progressVersion,
        viewed: progress.viewed,
        canComplete: progress.canComplete,
        readOnly: progress.readOnly,
      })
    }

    const completedDetail = currentDetail.value?.courseId === courseId && currentDetail.value.id === taskId ? currentDetail.value : null
    if (recentCourseId.value === courseId) {
      if (progress.completed) {
        recentTasks.value = recentTasks.value.filter(item => item.id !== taskId)
      }
      else if (
        completedDetail
        && completedDetail.assignmentScope === 'REQUIRED'
        && !recentTasks.value.some(item => item.id === taskId)
      ) {
        recentTasks.value = [...recentTasks.value, summaryFromDetail(completedDetail)]
          .sort(compareRequiredTasks)
          .slice(0, 3)
      }
    }

    if (!todo.value)
      return
    if (progress.completed) {
      if (existingTodo) {
        removeTaskFromTodoLists(courseId, taskId, existingTodo.assignmentScope === 'REQUIRED' && existingTodo.overdue)
      }
      return
    }
    // 撤销/取消完成后恢复待办展示
    const detail = completedDetail
    if (!detail || detail.assignmentScope === 'HISTORICAL')
      return
    if (existingTodo) {
      return
    }
    const summary = summaryFromDetail(detail)
    if (detail.assignmentScope === 'REQUIRED') {
      const requiredTasks = [...todo.value.requiredTasks, summary].sort(compareRequiredTasks)
      todo.value = {
        ...todo.value,
        requiredTasks,
        pendingCount: todo.value.pendingCount + 1,
        overdueRequiredCount: todo.value.overdueRequiredCount + (summary.overdue ? 1 : 0),
      }
    }
    else {
      const optionalTasks = [...todo.value.optionalTasks, summary].sort(compareOptionalTasks)
      todo.value = {
        ...todo.value,
        optionalTasks,
        pendingCount: todo.value.pendingCount + 1,
      }
    }
  }

  async function updateTaskCompletion(courseId: string, taskId: string, completed: boolean): Promise<MobileTaskMutationResult> {
    const normalizedCourse = courseId.trim()
    const normalizedTask = taskId.trim()
    if (submittingCompletion.value) {
      return { ok: false, busy: true, error: '正在提交，请稍候' }
    }
    const detail = currentDetail.value
    if (
      !detail
      || detailCourseId.value !== normalizedCourse
      || detailTaskId.value !== normalizedTask
      || detail.id !== normalizedTask
    ) {
      return { ok: false, error: '请先加载任务详情后再操作' }
    }
    if (detail.completionMode === 'SUBMISSION') {
      return { ok: false, error: '作业型任务需提交作答，不能手动完成或撤销' }
    }
    if (detail.completed === completed) {
      return { ok: true }
    }
    if (!detail.canComplete || detail.readOnly) {
      return { ok: false, archived: detail.readOnly, error: detail.readOnly ? '课程已归档，当前为只读状态' : '当前任务不可修改进度' }
    }
    const seq = detailSeq
    submittingCompletion.value = true
    completionError.value = ''
    try {
      const progress = await updateMobileTaskCompletionApi(normalizedCourse, normalizedTask, {
        completed,
        progressVersion: detail.progressVersion,
      })
      applyCompletionToCaches(normalizedCourse, normalizedTask, progress)
      return { ok: true, progress }
    }
    catch (err) {
      if (discardStaleError(seq, normalizedCourse, normalizedTask, err))
        return { ok: false }
      if (errorCode(err) === 200501) {
        const message = errorMessage(err, '当前学习进度已更新，请核对后再操作')
        await reloadDetailSilently(normalizedCourse, normalizedTask)
        if (isCurrentDetail(seq, normalizedCourse, normalizedTask))
          completionError.value = message
        return { ok: false, conflict: true, error: message }
      }
      if (errorCode(err) === 200002) {
        const message = errorMessage(err, '已归档课程只读，不能更改任务进度')
        if (currentDetail.value && currentDetail.value.id === normalizedTask) {
          currentDetail.value = { ...currentDetail.value, readOnly: true, canComplete: false }
          patchSummaryInCaches(normalizedCourse, normalizedTask, summaryFromDetail(currentDetail.value))
        }
        completionError.value = message
        return { ok: false, archived: true, error: message }
      }
      if (errorCode(err) === CODE_TASK_WITHDRAWN) {
        const message = errorMessage(err, '该任务已撤回，无法操作')
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('withdrawn', message)
        return { ok: false, withdrawn: true, error: message }
      }
      if (isForbiddenError(err)) {
        const message = errorMessage(err, '无权操作该任务或您已不再是该课程成员，登录会话保持有效')
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('forbidden', message)
        return { ok: false, forbidden: true, error: message }
      }
      if (isServiceUnavailableError(err)) {
        const message = errorMessage(err, '服务暂不可用，请稍后重试')
        completionError.value = message
        return { ok: false, serviceUnavailable: true, error: message }
      }
      const message = errorMessage(err, '更新进度失败，请重试')
      completionError.value = message
      return { ok: false, error: message }
    }
    finally {
      submittingCompletion.value = false
    }
  }

  function applySubmissionToCaches(courseId: string, taskId: string, result: MobileTaskSubmissionResult) {
    const existingTodo = todo.value
      ? [...todo.value.requiredTasks, ...todo.value.optionalTasks]
          .find(item => item.id === taskId && item.courseId === courseId)
      : undefined
    const previousDetail = currentDetail.value
    if (previousDetail && previousDetail.courseId === courseId && previousDetail.id === taskId) {
      currentDetail.value = {
        ...previousDetail,
        completed: result.completed,
        completedAt: result.completedAt,
        progressState: result.progressState,
        overdue: result.overdue,
        progressVersion: result.progressVersion,
        viewed: result.viewed,
        canComplete: false,
        canSubmit: false,
        readOnly: result.readOnly,
        submission: result.submission,
      }
    }
    patchSummaryInCaches(courseId, taskId, {
      completed: result.completed,
      completedAt: result.completedAt,
      progressState: result.progressState,
      overdue: result.overdue,
      progressVersion: result.progressVersion,
      viewed: result.viewed,
      canComplete: false,
      canSubmit: false,
      readOnly: result.readOnly,
    })
    if (result.completed) {
      if (existingTodo) {
        removeTaskFromTodoLists(courseId, taskId, existingTodo.assignmentScope === 'REQUIRED' && existingTodo.overdue)
      }
      if (recentCourseId.value === courseId) {
        recentTasks.value = recentTasks.value.filter(item => item.id !== taskId)
      }
    }
  }

  async function submitTask(courseId: string, taskId: string, content: string): Promise<MobileTaskSubmitResult> {
    const normalizedCourse = courseId.trim()
    const normalizedTask = taskId.trim()
    if (submittingSubmission.value) {
      return { ok: false, busy: true, error: '正在提交，请稍候' }
    }
    const detail = currentDetail.value
    if (
      !detail
      || detailCourseId.value !== normalizedCourse
      || detailTaskId.value !== normalizedTask
      || detail.id !== normalizedTask
    ) {
      return { ok: false, error: '请先加载任务详情后再操作' }
    }
    if (detail.submission || detail.completed) {
      return { ok: false, conflict: true, error: '该作业已提交，不能重复提交' }
    }
    if (detail.completionMode !== 'SUBMISSION') {
      return { ok: false, error: '当前任务不是作业型任务' }
    }
    const text = content.trim()
    if (!text) {
      return { ok: false, error: '作答内容不能为空' }
    }
    if (text.length > 5000) {
      return { ok: false, error: '作答内容不能超过 5000 个字符' }
    }
    if (!detail.canSubmit || detail.readOnly) {
      return { ok: false, archived: detail.readOnly, error: detail.readOnly ? '课程已归档，当前为只读状态' : '已超过截止时间或当前不可提交' }
    }
    const seq = detailSeq
    submittingSubmission.value = true
    completionError.value = ''
    try {
      const result = await submitMobileTaskSubmissionApi(normalizedCourse, normalizedTask, text)
      if (isCurrentDetail(seq, normalizedCourse, normalizedTask)) {
        applySubmissionToCaches(normalizedCourse, normalizedTask, result)
      }
      return { ok: true }
    }
    catch (err) {
      if (discardStaleError(seq, normalizedCourse, normalizedTask, err))
        return { ok: false }
      if (errorCode(err) === CODE_TASK_SUBMISSION_ALREADY_EXISTS) {
        const message = errorMessage(err, '该作业已提交，不能重复提交')
        await reloadDetailSilently(normalizedCourse, normalizedTask)
        if (isCurrentDetail(seq, normalizedCourse, normalizedTask))
          completionError.value = message
        return { ok: false, conflict: true, error: message }
      }
      if (errorCode(err) === CODE_TASK_SUBMISSION_PAST_DUE) {
        const message = errorMessage(err, '已超过截止时间，不能提交作业')
        await reloadDetailSilently(normalizedCourse, normalizedTask)
        if (isCurrentDetail(seq, normalizedCourse, normalizedTask)) {
          completionError.value = message
          if (currentDetail.value) {
            currentDetail.value = { ...currentDetail.value, canSubmit: false }
          }
        }
        return { ok: false, expired: true, error: message }
      }
      if (errorCode(err) === CODE_TASK_PROGRESS_CONFLICT) {
        const message = errorMessage(err, '当前学习进度已更新，请核对后再操作')
        await reloadDetailSilently(normalizedCourse, normalizedTask)
        if (isCurrentDetail(seq, normalizedCourse, normalizedTask))
          completionError.value = message
        return { ok: false, conflict: true, error: message }
      }
      if (errorCode(err) === CODE_COURSE_STATUS_NOT_ALLOWED) {
        const message = errorMessage(err, '已归档课程只读，不能提交作业')
        if (currentDetail.value && currentDetail.value.id === normalizedTask) {
          currentDetail.value = { ...currentDetail.value, readOnly: true, canComplete: false, canSubmit: false }
          patchSummaryInCaches(normalizedCourse, normalizedTask, summaryFromDetail(currentDetail.value))
        }
        completionError.value = message
        return { ok: false, archived: true, error: message }
      }
      if (errorCode(err) === CODE_TASK_WITHDRAWN) {
        const message = errorMessage(err, '该任务已撤回，无法操作')
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('withdrawn', message)
        return { ok: false, withdrawn: true, error: message }
      }
      if (isForbiddenError(err)) {
        const message = errorMessage(err, '无权操作该任务或您已不再是该课程成员，登录会话保持有效')
        removeTaskInCaches(normalizedCourse, normalizedTask)
        resetDetailState('forbidden', message)
        return { ok: false, forbidden: true, error: message }
      }
      if (isServiceUnavailableError(err)) {
        const message = errorMessage(err, '服务暂不可用，请稍后重试')
        completionError.value = message
        return { ok: false, serviceUnavailable: true, error: message }
      }
      const message = errorMessage(err, '提交作业失败，请重试')
      completionError.value = message
      return { ok: false, error: message }
    }
    finally {
      submittingSubmission.value = false
    }
  }

  // ---------- 进度事件 ----------
  async function loadProgressEvents(courseId: string, taskId: string): Promise<MobileTaskProgressEventList | null> {
    const normalizedCourse = courseId.trim()
    const normalizedTask = taskId.trim()
    const key = `${normalizedCourse}\u0000${normalizedTask}`
    const seq = ++eventsSeq
    if (eventsTaskKey.value !== key) {
      eventsTaskKey.value = key
      progressEvents.value = []
    }
    eventsError.value = ''
    eventsErrorType.value = null
    if (!normalizedCourse || !normalizedTask) {
      loadingEvents.value = false
      eventsErrorType.value = 'other'
      eventsError.value = '无效的任务参数'
      return null
    }
    loadingEvents.value = true
    try {
      const res = await fetchMobileTaskProgressEventsApi(normalizedCourse, normalizedTask)
      if (seq !== eventsSeq || eventsTaskKey.value !== key)
        return null
      progressEvents.value = res.events
      return res
    }
    catch (err) {
      if (seq !== eventsSeq || eventsTaskKey.value !== key)
        return null
      progressEvents.value = []
      if (errorCode(err) === 200402) {
        removeTaskInCaches(normalizedCourse, normalizedTask)
        if (detailCourseId.value === normalizedCourse && detailTaskId.value === normalizedTask) {
          resetDetailState('withdrawn', errorMessage(err, '该任务已撤回，无法查看'))
        }
        eventsErrorType.value = 'withdrawn'
        eventsError.value = errorMessage(err, '该任务已撤回')
      }
      else if (isForbiddenError(err)) {
        eventsErrorType.value = 'forbidden'
        eventsError.value = errorMessage(err, '无权查看该任务进度记录，登录会话保持有效')
      }
      else if (isServiceUnavailableError(err)) {
        eventsErrorType.value = 'service_unavailable'
        eventsError.value = errorMessage(err, '服务暂不可用，请稍后重试')
      }
      else {
        eventsErrorType.value = 'other'
        eventsError.value = errorMessage(err, '加载进度记录失败，请重试')
      }
      return null
    }
    finally {
      if (seq === eventsSeq && eventsTaskKey.value === key) {
        loadingEvents.value = false
      }
    }
  }

  function clearTaskDetail(courseId?: string, taskId?: string) {
    if (courseId && detailCourseId.value !== courseId.trim())
      return
    if (taskId && detailTaskId.value !== taskId.trim())
      return
    detailSeq += 1
    detailCourseId.value = ''
    detailTaskId.value = ''
    resetDetailState(null, '')
  }

  function clearList(courseId?: string) {
    if (courseId && activeListCourseId.value !== courseId.trim())
      return
    listSeq += 1
    activeListCourseId.value = ''
    taskList.value = null
    listFilters.value = defaultFilters()
    loadingList.value = false
    listError.value = ''
    listErrorType.value = null
    clearRecentTasks(courseId)
  }

  function reset() {
    todoSeq += 1
    todo.value = null
    loadingTodo.value = false
    todoError.value = ''
    todoErrorType.value = null
    listSeq += 1
    courseViewStates.value = {}
    activeListCourseId.value = ''
    taskList.value = null
    listFilters.value = defaultFilters()
    loadingList.value = false
    listError.value = ''
    listErrorType.value = null
    recentSeq += 1
    recentCourseId.value = ''
    recentTasks.value = []
    loadingRecent.value = false
    recentError.value = ''
    recentErrorType.value = null
    detailSeq += 1
    detailCourseId.value = ''
    detailTaskId.value = ''
    resetDetailState(null, '')
    submittingCompletion.value = false
    submittingSubmission.value = false
    viewReports.clear()
  }

  return {
    todo,
    loadingTodo,
    todoError,
    todoErrorType,
    courseViewStates,
    activeListCourseId,
    taskList,
    listFilters,
    loadingList,
    listError,
    listErrorType,
    recentCourseId,
    recentTasks,
    loadingRecent,
    recentError,
    recentErrorType,
    detailCourseId,
    detailTaskId,
    currentDetail,
    loadingDetail,
    detailError,
    detailErrorType,
    submittingCompletion,
    submittingSubmission,
    completionError,
    eventsTaskKey,
    progressEvents,
    loadingEvents,
    eventsError,
    eventsErrorType,
    getCourseViewState,
    setListScrollTop,
    getListScrollTop,
    loadTodo,
    loadTaskList,
    setListFilters,
    resetListFilters,
    loadRecentTasks,
    clearRecentTasks,
    loadTaskDetail,
    reportTaskView,
    openTaskDetail,
    updateTaskCompletion,
    submitTask,
    loadProgressEvents,
    clearCourseCache,
    clearTaskDetail,
    clearList,
    reset,
  }
})

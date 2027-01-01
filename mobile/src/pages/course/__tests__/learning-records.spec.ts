// @vitest-environment node
import type { MobileTaskDetail } from '@/api/courseTasks'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, ssrContextKey } from 'vue'
import { fetchMobileKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMobileTaskDetailApi } from '@/api/courseTasks'
import Records from '@/pages/course/learning-records.vue'
import { useAuthStore } from '@/store/auth'

const api = vi.hoisted(() => ({
  list: vi.fn(),
  get: vi.fn(),
  save: vi.fn(),
  remove: vi.fn(),
  generate: vi.fn(),
  reject: vi.fn(),
  confirm: vi.fn(),
}))
const routeState = vi.hoisted(() => ({
  courseId: '1',
  tab: undefined as string | undefined,
  extraQuery: {} as Record<string, unknown>,
  onSet: undefined as undefined | ((courseId: string, resourceId: string, query?: Record<string, unknown>) => void),
}))
const routerState = vi.hoisted(() => ({
  path: '/pages/course/learning-records',
  query: {} as Record<string, unknown>,
  replace: vi.fn(),
}))
vi.mock('vue-router', () => ({
  useRoute: () => routerState,
  useRouter: () => ({ replace: routerState.replace }),
}))
vi.mock('@/api/learningRecords', () => ({ learningRecords: () => api }))
vi.mock('@/api/courseKnowledge', () => ({ fetchMobileKnowledgeTreeApi: vi.fn().mockRejectedValue({ code: 403 }) }))
vi.mock('@/api/courseTasks', () => ({ fetchMobileTaskDetailApi: vi.fn() }))
vi.mock('@/composables/useCoursePage', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/composables/useCoursePage')>()
  return {
    ...actual,
    useCoursePage: (_key: unknown, set: (id: string, resourceId: string, query?: Record<string, unknown>) => void) => {
      routeState.onSet = set
      set(routeState.courseId, '', {
        ...(routeState.tab === undefined ? {} : { tab: routeState.tab }),
        ...routeState.extraQuery,
      })
      return () => true
    },
  }
})

const detailApi = vi.mocked(fetchMobileTaskDetailApi)
const treeApi = vi.mocked(fetchMobileKnowledgeTreeApi)
let scope: ReturnType<typeof effectScope>
afterEach(() => {
  routeState.courseId = '1'
  routeState.tab = undefined
  routeState.extraQuery = {}
  routeState.onSet = undefined
  routerState.path = '/pages/course/learning-records'
  routerState.query = {}
  routerState.replace.mockReset()
  scope?.stop()
  detailApi.mockReset()
  treeApi.mockRejectedValue({ code: 403 })
  vi.clearAllMocks()
  vi.unstubAllGlobals()
})

function makeSourceDetail(overrides: Partial<MobileTaskDetail> = {}): MobileTaskDetail {
  return {
    id: '7',
    courseId: '10',
    title: '需求分析作业',
    completionMode: 'SUBMISSION',
    readOnly: false,
    taskVersion: 3,
    updatedAfterPublish: false,
    submission: {
      id: 's1',
      content: 'E2E-ANSWER-2A',
      submittedAt: '2026-12-30T00:00:00Z',
    },
    evaluation: {
      id: 'e1',
      score: 88,
      feedback: 'E2E-FEEDBACK-2A',
      publishedAt: '2026-12-30T01:00:00Z',
      updatedAt: '2026-12-30T01:00:00Z',
    },
    ...overrides,
  } as MobileTaskDetail
}

function createRecordsPage(
  permissions = ['course:record:manage', 'course:knowledge:list', 'course:plan:manage', 'course:agent:record:generate'],
) {
  scope = effectScope()
  setActivePinia(createPinia())
  useAuthStore().setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions,
  })
  vi.stubGlobal('definePage', vi.fn())
  const local = { setItem: vi.fn(), getItem: vi.fn(), removeItem: vi.fn(), clear: vi.fn() }
  const session = { setItem: vi.fn(), getItem: vi.fn(), removeItem: vi.fn(), clear: vi.fn() }
  const uniSetStorage = vi.fn()
  const navigateTo = vi.fn((options?: { url?: string, complete?: () => void }) => options?.complete?.())
  vi.stubGlobal('localStorage', local)
  vi.stubGlobal('sessionStorage', session)
  vi.stubGlobal('uni', {
    ...uni,
    showModal: vi.fn(async () => ({ confirm: true })),
    showToast: vi.fn(),
    setStorageSync: uniSetStorage,
    removeStorageSync: vi.fn(),
    navigateTo,
  })
  const app = createSSRApp(Records).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (Records as any).setup({}, { expose: vi.fn() })))
  return { page, local, session, uniSetStorage, navigateTo }
}

async function openSourcePage(
  options: {
    detail?: MobileTaskDetail
    list?: { items: Array<{ id: string, type: string, title: string, body: string }>, readOnly: boolean }
    query?: Record<string, unknown>
    courseId?: string
    permissions?: string[]
  } = {},
) {
  routeState.courseId = options.courseId ?? '10'
  routeState.extraQuery = options.query ?? { tab: 'NOTE', sourceTaskId: '7', compose: '1' }
  api.list.mockResolvedValue(options.list ?? { items: [], readOnly: false })
  detailApi.mockResolvedValue(options.detail ?? makeSourceDetail())
  treeApi.mockResolvedValue({
    nodes: [{ id: 'p1', nodeType: 'POINT', fullPath: '第一章 / 知识点', children: [] }],
  } as any)
  const ctx = createRecordsPage(options.permissions)
  await ctx.page.refresh()
  return ctx
}

function savedMistake(overrides: Record<string, unknown> = {}) {
  return {
    id: 'm9',
    type: 'MISTAKE',
    title: '手动错题',
    body: '题目',
    pointId: null,
    wrongAnswer: '错误作答',
    analysis: '分析',
    version: 1,
    citations: [],
    ...overrides,
  }
}

function savedNote(overrides: Record<string, unknown> = {}) {
  return {
    id: 'n9',
    type: 'NOTE',
    title: '新笔记',
    body: '新正文',
    pointId: null,
    version: 1,
    citations: [],
    ...overrides,
  }
}

it('applies tab query whitelist, enforces archived read-only, and clears stale course data on switch', async () => {
  scope = effectScope()
  setActivePinia(createPinia())
  useAuthStore().setSession('token', { username: 's', role: 'student', displayName: '学生', permissions: ['course:record:manage', 'course:agent:record:generate'] })
  vi.stubGlobal('definePage', vi.fn())
  vi.stubGlobal('uni', { ...uni, showModal: vi.fn(async () => ({ confirm: true })) })

  routeState.courseId = '10'
  routeState.tab = 'MISTAKE'
  api.list.mockResolvedValueOnce({
    items: [{ id: 'm1', type: 'MISTAKE', title: '错题A', body: '题干' }],
    readOnly: true,
  })
  const app = createSSRApp(Records).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (Records as any).setup({}, { expose: vi.fn() })))
  expect(page.tab.value).toBe('MISTAKE')
  expect(page.loaded.value).toBe(false)

  await page.refresh()
  expect(page.loaded.value).toBe(true)
  expect(page.readOnly.value).toBe(true)
  expect(page.visibleRows.value).toHaveLength(1)
  expect(page.visibleRows.value[0].id).toBe('m1')
  await page.openRecord()
  expect(page.editing.value).toBe(false)
  await page.save()
  expect(api.list).toHaveBeenCalledTimes(1)

  // Invalid tab falls back to NOTE and switching course clears previous course rows.
  let resolveOld!: (value: unknown) => void
  api.list.mockImplementationOnce(() => new Promise((resolve) => {
    resolveOld = resolve
  }))
  const staleRefresh = page.refresh()
  routeState.onSet?.('20', '', { tab: 'INVALID' })
  expect(page.courseId.value).toBe('20')
  expect(page.tab.value).toBe('NOTE')
  expect(page.rows.value).toEqual([])
  resolveOld({ items: [{ id: 'stale', type: 'NOTE', title: '旧课数据', body: 'old' }], readOnly: false })
  await staleRefresh
  expect(page.rows.value).toEqual([])

  // Explicit NOTE query opens NOTE tab.
  routeState.onSet?.('30', '', { tab: 'note' })
  expect(page.courseId.value).toBe('30')
  expect(page.tab.value).toBe('NOTE')
})

it('keeps the original when rejecting a preview and clears private data on access loss', async () => {
  scope = effectScope()
  setActivePinia(createPinia())
  useAuthStore().setSession('token', { username: 's', role: 'student', displayName: '学生', permissions: ['course:record:manage', 'course:agent:record:generate'] })
  vi.stubGlobal('definePage', vi.fn())
  vi.stubGlobal('uni', { ...uni, showModal: vi.fn(async () => ({ confirm: true })) })
  const row = { id: '3', type: 'NOTE', title: '笔记', body: '原文', version: 1, pointId: null, citations: [] }
  api.list.mockResolvedValue({ items: [row], readOnly: false })
  api.get.mockResolvedValue(row)
  api.generate.mockResolvedValue({ id: '9', text: '建议', citations: [] })
  const app = createSSRApp(Records).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (Records as any).setup({}, { expose: vi.fn() })))
  await page.refresh()
  await page.openRecord(page.rows.value[0])
  expect(api.get).toHaveBeenCalledWith('3')
  expect(page.current.value.generated).toBeUndefined()
  page.current.value = { ...row, generated: '收权前分析', citations: [{ snippet: '旧引用' }] }
  await page.generate()
  expect(page.draft.value.text).toBe('建议')
  await page.decide(false)
  expect(api.reject).toHaveBeenCalledWith('9')
  expect(api.confirm).not.toHaveBeenCalled()
  expect(api.get).toHaveBeenCalledTimes(2)
  expect(page.current.value.generated).toBeUndefined()
  expect(page.current.value.citations).toEqual([])
  await page.generate()
  api.generate.mockRejectedValueOnce({ code: 400410 })
  await page.generate()
  expect(page.draft.value).toBeUndefined()
  expect(page.form.value.body).toBe('原文')
  api.list.mockRejectedValueOnce({ code: 403 })
  await page.refresh()
  expect(page.rows.value).toEqual([])
  expect(page.form.value.body).toBe('')
})

it('opens a source mistake with blank fields, active points and no copied answer, evaluation, log or storage', async () => {
  const consoleSpies = (['log', 'info', 'warn', 'error', 'debug'] as const)
    .map(level => vi.spyOn(console, level).mockImplementation(() => {}))
  const { page, local, session, uniSetStorage } = await openSourcePage()

  expect(detailApi).toHaveBeenCalledWith('10', '7')
  expect(api.save).not.toHaveBeenCalled()
  expect(api.generate).not.toHaveBeenCalled()
  expect(api.confirm).not.toHaveBeenCalled()
  expect(api.reject).not.toHaveBeenCalled()
  expect(page.editing.value).toBe(true)
  expect(page.tab.value).toBe('MISTAKE')
  expect(page.form.value).toEqual({
    type: 'MISTAKE',
    title: '需求分析作业',
    body: '',
    pointId: null,
    wrongAnswer: '',
    analysis: '',
  })
  expect(page.points.value.map((point: { id: string }) => point.id)).toEqual(['p1'])
  page.choosePoint({ detail: { value: '1' } })
  expect(page.form.value.pointId).toBe('p1')
  page.choosePoint({ detail: { value: '0' } })
  expect(page.form.value.pointId).toBeNull()

  const serialized = JSON.stringify({ form: page.form.value, source: page.source?.value ?? null })
  expect(serialized).not.toContain('E2E-ANSWER-2A')
  expect(serialized).not.toContain('E2E-FEEDBACK-2A')
  expect(serialized).not.toContain('88')
  expect(local.setItem).not.toHaveBeenCalled()
  expect(local.getItem).not.toHaveBeenCalled()
  expect(session.setItem).not.toHaveBeenCalled()
  expect(session.getItem).not.toHaveBeenCalled()
  expect(uniSetStorage).not.toHaveBeenCalled()
  expect(consoleSpies.every(spy => spy.mock.calls.length === 0)).toBe(true)
  consoleSpies.forEach(spy => spy.mockRestore())

  page.close()
  expect(page.editing.value).toBe(false)
  expect(page.source.value).toBeUndefined()
  expect(api.save).not.toHaveBeenCalled()
})

it('consumes the source request once so a later refresh does not reopen the editor', async () => {
  const { page } = await openSourcePage()
  expect(page.editing.value).toBe(true)
  expect(detailApi).toHaveBeenCalledTimes(1)

  await page.refresh()
  expect(detailApi).toHaveBeenCalledTimes(1)
  expect(page.editing.value).toBe(false)
  expect(page.source.value).toBeUndefined()
  expect(api.save).not.toHaveBeenCalled()
})

it.each([
  ['archived task', { readOnly: true }],
  ['task updated after publish', { updatedAfterPublish: true }],
  ['evaluation missing', { evaluation: null }],
  ['task from another course', { courseId: '99' }],
  ['different task id', { id: '99' }],
  ['non-submission task', { completionMode: 'SELF_MARK' }],
])('does not open the source editor for %s', async (_label, override) => {
  const { page } = await openSourcePage({ detail: makeSourceDetail(override as Partial<MobileTaskDetail>) })
  expect(page.editing.value).toBe(false)
  expect(page.error.value).toBeTruthy()
  expect(page.source.value).toBeUndefined()
  expect(api.save).not.toHaveBeenCalled()
})

it('rejects malformed or incomplete source query params without requesting task details', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'MISTAKE', sourceTaskId: 'abc', compose: '1' }
  api.list.mockResolvedValue({ items: [], readOnly: false })
  treeApi.mockResolvedValue({ nodes: [] } as any)
  const { page } = createRecordsPage()
  await page.refresh()
  expect(detailApi).not.toHaveBeenCalled()
  expect(page.editing.value).toBe(false)
  expect(page.error.value).toBeTruthy()
  expect(api.save).not.toHaveBeenCalled()

  await page.refresh()
  routeState.extraQuery = { tab: 'MISTAKE', sourceTaskId: '7', compose: '0' }
  routeState.onSet?.('10', '', { tab: 'MISTAKE', sourceTaskId: '7', compose: '0' })
  await page.refresh()
  expect(detailApi).not.toHaveBeenCalled()
  expect(page.editing.value).toBe(false)
})

it('clears private records and source state when task access is forbidden', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', sourceTaskId: '7', compose: '1' }
  api.list.mockResolvedValue({
    items: [{ id: 'n1', type: 'NOTE', title: '笔记', body: '正文' }],
    readOnly: false,
  })
  treeApi.mockResolvedValue({ nodes: [] } as any)
  detailApi.mockRejectedValue({ code: 403, message: '无权访问该任务' })
  const { page } = createRecordsPage()
  await page.refresh()
  expect(page.editing.value).toBe(false)
  expect(page.rows.value).toEqual([])
  expect(page.form.value.body).toBe('')
  expect(page.source.value).toBeUndefined()
  expect(page.error.value).toBe('无权访问该任务')
  expect(api.save).not.toHaveBeenCalled()
})

it('saves a manually filled source mistake once with no source field and confirms private visibility', async () => {
  const { page } = await openSourcePage()
  page.form.value.title = '手动错题'
  page.form.value.body = '题目'
  page.form.value.wrongAnswer = '错误作答'
  page.form.value.analysis = '分析'

  let resolveSave!: (value: unknown) => void
  api.save.mockImplementationOnce(() => new Promise((resolve) => {
    resolveSave = resolve
  }))
  const first = page.save()
  const second = page.save()
  await vi.waitFor(() => expect(api.save).toHaveBeenCalledTimes(1))
  expect(page.busy.value).toBe(true)
  const [payload, current] = api.save.mock.calls[0]
  expect(current).toBeUndefined()
  expect(payload).toEqual({
    type: 'MISTAKE',
    title: '手动错题',
    body: '题目',
    pointId: null,
    wrongAnswer: '错误作答',
    analysis: '分析',
  })
  expect(Object.keys(payload).sort()).toEqual(['analysis', 'body', 'pointId', 'title', 'type', 'wrongAnswer'])
  expect(payload).not.toHaveProperty('sourceTaskId')

  resolveSave(savedMistake())
  await Promise.all([first, second])
  expect(api.save).toHaveBeenCalledTimes(1)
  expect(page.current.value?.id).toBe('m9')
  expect(page.source.value).toBeUndefined()
  expect(page.savedNotice.value).toContain('仅本人可见')
  expect(page.savedNotice.value).toContain('来源')
})

it.each([
  ['task version', { taskVersion: 4 }],
  ['evaluation correction', {
    evaluation: {
      id: 'e1',
      score: 88,
      feedback: 'E2E-FEEDBACK-2A',
      publishedAt: '2026-12-30T01:00:00Z',
      updatedAt: '2026-12-31T01:00:00Z',
    },
  }],
  ['task updated after publish', { updatedAfterPublish: true }],
  ['evaluation removed', { evaluation: null }],
])('blocks saving the source mistake when %s changed after entry', async (_label, override) => {
  const { page } = await openSourcePage()
  page.form.value.body = '已填写题目'
  page.form.value.wrongAnswer = '已填写错误作答'
  detailApi.mockResolvedValueOnce(makeSourceDetail(override as Partial<MobileTaskDetail>))

  await page.save()
  expect(api.save).not.toHaveBeenCalled()
  expect(page.source.value).toBeUndefined()
  expect(page.editing.value).toBe(true)
  expect(page.form.value.body).toBe('已填写题目')
  expect(page.error.value).toContain('未保存')
})

it('clears the form and source state when membership is lost before saving', async () => {
  const { page } = await openSourcePage()
  page.form.value.body = '已填写题目'
  page.form.value.wrongAnswer = '已填写错误作答'
  detailApi.mockRejectedValueOnce({ code: 403, message: '已不再是该课程成员' })

  await page.save()
  expect(api.save).not.toHaveBeenCalled()
  expect(page.editing.value).toBe(false)
  expect(page.form.value.body).toBe('')
  expect(page.source.value).toBeUndefined()
  expect(page.error.value).toBe('已不再是该课程成员')
})

it('opens the same-course study plan from a saved mistake with only the course id and no AI call', async () => {
  const { page, navigateTo, local, session, uniSetStorage } = await openSourcePage()
  page.form.value.body = '题目'
  page.form.value.wrongAnswer = '错误作答'
  api.save.mockResolvedValue(savedMistake())
  await page.save()
  expect(page.current.value?.type).toBe('MISTAKE')
  expect(page.canOpenPlanFromMistake.value).toBe(true)

  api.generate.mockClear()
  api.confirm.mockClear()
  api.reject.mockClear()
  page.openStudyPlan()

  expect(navigateTo).toHaveBeenCalledTimes(1)
  expect(navigateTo).toHaveBeenCalledWith(expect.objectContaining({ url: '/pages/course/study-plan?courseId=10' }))
  const url = navigateTo.mock.calls[0][0].url as string
  expect(url).not.toContain('m9')
  expect(url).not.toContain('手动错题')
  expect(url).not.toContain('错误作答')
  expect(api.generate).not.toHaveBeenCalled()
  expect(api.confirm).not.toHaveBeenCalled()
  expect(api.reject).not.toHaveBeenCalled()
  expect(local.setItem).not.toHaveBeenCalled()
  expect(session.setItem).not.toHaveBeenCalled()
  expect(uniSetStorage).not.toHaveBeenCalled()
})

it('hides the study plan entry for notes, missing plan permission, or archived courses', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'MISTAKE' }
  api.list.mockResolvedValue({
    items: [{ id: 'm9', type: 'MISTAKE', title: '手动错题', body: '题目' }],
    readOnly: false,
  })
  api.get.mockResolvedValue(savedMistake())
  treeApi.mockRejectedValue({ code: 403 })
  const { page, navigateTo } = createRecordsPage(['course:record:manage'])
  await page.refresh()
  await page.openRecord(page.rows.value[0])
  expect(page.current.value?.type).toBe('MISTAKE')
  expect(page.canOpenPlanFromMistake.value).toBe(false)
  page.openStudyPlan()
  expect(navigateTo).not.toHaveBeenCalled()

  useAuthStore().setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions: ['course:record:manage', 'course:plan:manage'],
  })
  expect(page.canOpenPlanFromMistake.value).toBe(true)
  page.readOnly.value = true
  expect(page.canOpenPlanFromMistake.value).toBe(false)
  page.openStudyPlan()
  expect(navigateTo).not.toHaveBeenCalled()

  page.readOnly.value = false
  page.current.value = { ...savedMistake(), id: 'n1', type: 'NOTE' }
  expect(page.canOpenPlanFromMistake.value).toBe(false)
  page.openStudyPlan()
  expect(navigateTo).not.toHaveBeenCalled()
})

it('ignores repeated study plan navigation taps until the first navigation completes', async () => {
  const { page, navigateTo } = await openSourcePage()
  page.form.value.body = '题目'
  page.form.value.wrongAnswer = '错误作答'
  api.save.mockResolvedValue(savedMistake())
  await page.save()
  navigateTo.mockClear()
  navigateTo.mockImplementation(() => {})

  page.openStudyPlan()
  page.openStudyPlan()
  expect(navigateTo).toHaveBeenCalledTimes(1)
  navigateTo.mock.calls[0][0].complete?.()
  page.openStudyPlan()
  expect(navigateTo).toHaveBeenCalledTimes(2)
})

it('filters by point, preserves the filter across tabs, preselects the point on create and clears back to all records while keeping the tab', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', pointId: '5' }
  api.list
    .mockResolvedValueOnce({
      items: [
        { id: 'n1', type: 'NOTE', title: '索引笔记', body: '仅本知识点' },
        { id: 'm1', type: 'MISTAKE', title: '索引错题', body: '仅本知识点' },
      ],
      readOnly: false,
    })
    .mockResolvedValueOnce({
      items: [
        { id: 'n1', type: 'NOTE', title: '索引笔记', body: '仅本知识点' },
        { id: 'm1', type: 'MISTAKE', title: '索引错题', body: '仅本知识点' },
        { id: 'n2', type: 'NOTE', title: '其他笔记', body: '其他知识点' },
        { id: 'm2', type: 'MISTAKE', title: '其他错题', body: '其他知识点' },
      ],
      readOnly: false,
    })
  treeApi.mockResolvedValue({
    nodes: [
      { id: '5', nodeType: 'POINT', name: '索引', fullPath: '第一章 / 索引', children: [] },
      { id: '6', nodeType: 'POINT', name: '事务', fullPath: '第二章 / 事务', children: [] },
    ],
  } as any)
  const { page } = createRecordsPage()
  await page.refresh()

  expect(api.list).toHaveBeenLastCalledWith('5')
  expect(page.pointIdFilter.value).toBe('5')
  expect(page.activePointName.value).toBe('第一章 / 索引')
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['n1'])

  page.tab.value = 'MISTAKE'
  expect(page.pointIdFilter.value).toBe('5')
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['m1'])

  await page.openRecord()
  expect(page.editing.value).toBe(true)
  expect(page.form.value.type).toBe('MISTAKE')
  expect(page.form.value.pointId).toBe('5')
  page.close()

  routerState.query = { courseId: '10', tab: 'NOTE', pointId: '5' }
  routerState.replace.mockClear()
  await page.clearPointFilter()

  expect(routerState.replace).toHaveBeenCalledTimes(1)
  const replaced = routerState.replace.mock.calls[0]?.[0] as {
    path: string
    query: Record<string, unknown>
  }
  expect(replaced.path).toBe('/pages/course/learning-records')
  expect(replaced.query).not.toHaveProperty('pointId')
  expect(replaced.query.tab).toBe('MISTAKE')
  expect(api.list).toHaveBeenLastCalledWith(undefined)
  expect(page.pointIdFilter.value).toBeUndefined()
  expect(page.tab.value).toBe('MISTAKE')
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['m1', 'm2'])
})

it.each([
  ['rebound to another point', '6'],
  ['unbound from its point', null],
])('removes the edited row from a point-filtered list when %s', async (_label, savedPointId) => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', pointId: '5' }
  api.list.mockResolvedValueOnce({
    items: [
      { id: 'n1', type: 'NOTE', title: '索引笔记', body: '旧正文', pointId: '5' },
      { id: 'n2', type: 'NOTE', title: '索引笔记二', body: '保留', pointId: '5' },
    ],
    readOnly: false,
  })
  treeApi.mockResolvedValue({
    nodes: [
      { id: '5', nodeType: 'POINT', name: '索引', fullPath: '第一章 / 索引', children: [] },
      { id: '6', nodeType: 'POINT', name: '事务', fullPath: '第二章 / 事务', children: [] },
    ],
  } as any)
  api.get.mockResolvedValue({
    id: 'n1',
    type: 'NOTE',
    title: '索引笔记',
    body: '旧正文',
    pointId: '5',
    version: 1,
    citations: [],
  })
  api.save.mockResolvedValue(savedNote({
    id: 'n1',
    title: '已改绑笔记',
    body: '新正文',
    pointId: savedPointId,
    version: 2,
  }))
  const { page } = createRecordsPage()
  await page.refresh()
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n1', 'n2'])

  await page.openRecord(page.rows.value[0])
  page.form.value.title = '已改绑笔记'
  page.form.value.body = '新正文'
  page.form.value.pointId = savedPointId
  await page.save()

  expect(page.error.value).toBe('')
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n2'])
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['n2'])
  expect(page.current.value?.id).toBe('n1')
  expect(page.current.value?.pointId).toBe(savedPointId)
})

it('keeps matching saves in a point-filtered list for edits and new records and excludes mismatch creates', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', pointId: '5' }
  api.list.mockResolvedValueOnce({
    items: [{ id: 'n1', type: 'NOTE', title: '索引笔记', body: '旧正文', pointId: '5' }],
    readOnly: false,
  })
  treeApi.mockResolvedValue({
    nodes: [
      { id: '5', nodeType: 'POINT', name: '索引', fullPath: '第一章 / 索引', children: [] },
      { id: '6', nodeType: 'POINT', name: '事务', fullPath: '第二章 / 事务', children: [] },
    ],
  } as any)
  api.get.mockResolvedValue({
    id: 'n1',
    type: 'NOTE',
    title: '索引笔记',
    body: '旧正文',
    pointId: '5',
    version: 1,
    citations: [],
  })
  api.save.mockResolvedValueOnce(savedNote({
    id: 'n1',
    title: '索引笔记更新',
    body: '更新正文',
    pointId: '5',
    version: 2,
  }))
  const { page } = createRecordsPage()
  await page.refresh()

  await page.openRecord(page.rows.value[0])
  page.form.value.title = '索引笔记更新'
  page.form.value.body = '更新正文'
  await page.save()
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n1'])
  expect(page.rows.value[0]?.title).toBe('索引笔记更新')

  api.save.mockResolvedValueOnce(savedNote({
    id: 'n9',
    title: '新索引笔记',
    body: '新正文',
    pointId: '5',
  }))
  await page.openRecord()
  expect(page.form.value.pointId).toBe('5')
  page.form.value.title = '新索引笔记'
  page.form.value.body = '新正文'
  await page.save()
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n9', 'n1'])
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['n9', 'n1'])

  api.save.mockResolvedValueOnce(savedNote({
    id: 'n10',
    title: '其他知识点新笔记',
    body: '新正文',
    pointId: '6',
  }))
  await page.openRecord()
  page.form.value.pointId = '6'
  page.form.value.title = '其他知识点新笔记'
  page.form.value.body = '新正文'
  await page.save()
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n9', 'n1'])
  expect(page.current.value?.id).toBe('n10')
  expect(page.current.value?.pointId).toBe('6')
})

it('reinserts an edited row regardless of its point when no point filter is active', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE' }
  api.list.mockResolvedValueOnce({
    items: [
      { id: 'n1', type: 'NOTE', title: '无筛选笔记', body: '旧正文', pointId: '5' },
      { id: 'n2', type: 'NOTE', title: '另一笔记', body: '正文', pointId: null },
    ],
    readOnly: false,
  })
  api.get.mockResolvedValue({
    id: 'n1',
    type: 'NOTE',
    title: '无筛选笔记',
    body: '旧正文',
    pointId: '5',
    version: 1,
    citations: [],
  })
  api.save.mockResolvedValue(savedNote({
    id: 'n1',
    title: '无筛选改绑',
    body: '新正文',
    pointId: '6',
    version: 2,
  }))
  const { page } = createRecordsPage()
  await page.refresh()

  await page.openRecord(page.rows.value[0])
  page.form.value.title = '无筛选改绑'
  page.form.value.body = '新正文'
  page.form.value.pointId = '6'
  await page.save()

  expect(page.pointIdFilter.value).toBeUndefined()
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n1', 'n2'])
  expect(page.rows.value[0]?.title).toBe('无筛选改绑')
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['n1', 'n2'])
  expect(page.current.value?.pointId).toBe('6')
})

it('shows backend validation or access errors for invalid, deleted or cross-course points without leaking rows and stays clearable', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', pointId: 'abc' }
  api.list.mockRejectedValueOnce({ code: 400, message: '请选择有效的本课知识点' })
  const { page } = createRecordsPage()
  await page.refresh()

  expect(api.list).toHaveBeenLastCalledWith('abc')
  expect(page.rows.value).toEqual([])
  expect(page.visibleRows.value).toEqual([])
  expect(page.error.value).toContain('请选择有效的本课知识点')
  expect(page.pointIdFilter.value).toBe('abc')

  api.list.mockReset()
  api.list.mockResolvedValueOnce({
    items: [{ id: 'n1', type: 'NOTE', title: '恢复全部', body: '正文' }],
    readOnly: false,
  })
  routerState.query = { courseId: '10', tab: 'NOTE', pointId: 'abc' }
  routerState.replace.mockClear()
  await page.clearPointFilter()
  expect(page.error.value).toBe('')
  expect(page.rows.value.map((row: { id: string }) => row.id)).toEqual(['n1'])
  expect(routerState.replace).toHaveBeenCalledTimes(1)

  routeState.extraQuery = { tab: 'NOTE', pointId: '999' }
  api.list.mockReset()
  api.list.mockRejectedValueOnce({ code: 403, message: '无权访问该课程或知识点' })
  const other = createRecordsPage()
  await other.page.refresh()
  expect(api.list).toHaveBeenLastCalledWith('999')
  expect(other.page.rows.value).toEqual([])
  expect(other.page.error.value).toContain('无权访问该课程或知识点')
})

it('keeps archived filtered view read-only without preselecting a writable create form', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', pointId: '5' }
  api.list.mockResolvedValueOnce({
    items: [{ id: 'n1', type: 'NOTE', title: '归档笔记', body: '正文' }],
    readOnly: true,
  })
  treeApi.mockResolvedValue({
    nodes: [{ id: '5', nodeType: 'POINT', name: '索引', fullPath: '第一章 / 索引', children: [] }],
  } as any)
  const { page } = createRecordsPage()
  await page.refresh()

  expect(api.list).toHaveBeenLastCalledWith('5')
  expect(page.readOnly.value).toBe(true)
  expect(page.visibleRows.value.map((row: { id: string }) => row.id)).toEqual(['n1'])
  await page.openRecord()
  expect(page.editing.value).toBe(false)
  expect(page.form.value.pointId).toBeNull()
})

it('opens the source editor immediately without waiting for the knowledge tree and never overwrites typed input', async () => {
  routeState.courseId = '10'
  routeState.extraQuery = { tab: 'NOTE', sourceTaskId: '7', compose: '1' }
  api.list.mockResolvedValue({ items: [], readOnly: false })
  detailApi.mockResolvedValue(makeSourceDetail())
  let resolveTree!: (value: unknown) => void
  treeApi.mockImplementationOnce(() => new Promise((resolve) => {
    resolveTree = resolve
  }))
  const { page } = createRecordsPage()

  const refreshing = page.refresh()
  await vi.waitFor(() => expect(page.editing.value).toBe(true))
  expect(page.form.value.body).toBe('')
  page.form.value.body = '用户输入不会被覆盖'
  page.form.value.wrongAnswer = '错误作答'
  resolveTree({ nodes: [{ id: 'p1', nodeType: 'POINT', fullPath: '第一章 / 知识点', children: [] }] })
  await refreshing
  expect(page.form.value.body).toBe('用户输入不会被覆盖')
  expect(page.points.value.map((point: { id: string }) => point.id)).toEqual(['p1'])
})

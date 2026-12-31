// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, ssrContextKey } from 'vue'
import StudyPlanPage from '@/pages/course/study-plan.vue'
import { useAuthStore } from '@/store/auth'

const api = vi.hoisted(() => ({
  get: vi.fn(),
  create: vi.fn(),
  update: vi.fn(),
  addItem: vi.fn(),
  updateItem: vi.fn(),
  completeItem: vi.fn(),
  deleteItem: vi.fn(),
  updateShare: vi.fn(),
  generate: vi.fn(),
  adjust: vi.fn(),
  confirm: vi.fn(),
  reject: vi.fn(),
  regenerate: vi.fn(),
}))
const records = vi.hoisted(() => ({ list: vi.fn(), get: vi.fn() }))
vi.mock('@/api/studyPlan', () => ({ studyPlan: () => api }))
vi.mock('@/api/learningRecords', () => ({ learningRecords: () => records }))
vi.mock('@/api/courseKnowledge', () => ({ fetchMobileKnowledgeTreeApi: vi.fn().mockResolvedValue({
  nodes: [{ id: 'p1', nodeType: 'POINT', fullPath: '第一章 / 知识点', children: [] }],
}) }))
vi.mock('@/api/courseTasks', () => ({ fetchMobileCourseTasksApi: vi.fn().mockResolvedValue({
  items: [{ id: 't1', title: '必做任务' }],
}) }))
vi.mock('@/composables/useCoursePage', () => ({
  useCoursePage: (_key: unknown, set: (id: string) => void) => {
    set('1')
    return () => true
  },
}))

let scope: ReturnType<typeof effectScope>
afterEach(() => {
  scope?.stop()
  vi.clearAllMocks()
  vi.unstubAllGlobals()
})

function plan(overrides: Record<string, unknown> = {}) {
  return {
    id: '5',
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    status: 'ACTIVE',
    source: 'MANUAL',
    version: 2,
    items: [{
      id: '8',
      date: '2026-12-30',
      content: '复习知识点',
      estimatedMinutes: 30,
      type: 'POINT',
      taskId: null,
      pointId: 'p1',
      completed: false,
      completedAt: null,
      version: 1,
      sourceAvailable: true,
    }],
    completedCount: 0,
    totalCount: 1,
    completionPercent: 0,
    gaps: { unassignedRequiredTaskIds: [], capacityShortfallMinutes: 0, deadlineRisks: [], days: [] },
    createTime: '2026-12-30T00:00:00Z',
    updateTime: '2026-12-30T00:00:00Z',
    ...overrides,
  }
}

async function setupPage() {
  scope = effectScope()
  setActivePinia(createPinia())
  useAuthStore().setSession('token', {
    username: 's',
    role: 'student',
    displayName: '学生',
    permissions: [
      'course:plan:manage',
      'course:agent:plan:generate',
      'course:knowledge:list',
      'course:task:list',
      'course:record:manage',
    ],
  })
  vi.stubGlobal('definePage', vi.fn())
  vi.stubGlobal('uni', { ...uni, showModal: vi.fn(async () => ({ confirm: true })) })
  const app = createSSRApp(StudyPlanPage).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (StudyPlanPage as any).setup({}, { expose: vi.fn() })))
  await page.refresh()
  return page
}

it('creates a manual plan, edits items and keeps completed items locked', async () => {
  api.get.mockResolvedValue({ readOnly: false, plan: null, pendingDraft: null })
  api.create.mockResolvedValue(plan({ version: 1, items: [] }))
  records.list.mockResolvedValue({ items: [], readOnly: false })
  const page = await setupPage()
  expect(page.plan.value).toBeUndefined()
  page.goal.value = ' 通过考试 '
  page.budget.value = '60'
  await page.savePlan()
  expect(api.create).toHaveBeenCalledWith({ goal: '通过考试', dailyBudgetMinutes: 60, items: [] })

  api.get.mockResolvedValue({
    readOnly: false,
    plan: plan(),
    pendingDraft: null,
    share: { planId: '5', shared: false },
  })
  await page.refresh()
  expect(page.plan.value.id).toBe('5')
  expect(page.shared.value).toBe(false)
  api.updateShare.mockResolvedValue({ planId: '5', shared: true })
  await page.toggleShare()
  expect(api.updateShare).toHaveBeenCalledWith('5', true)
  expect(page.shared.value).toBe(true)
  expect(page.notice.value).toContain('已开启当前计划进度共享')
  api.updateShare.mockResolvedValue({ planId: '5', shared: false })
  await page.toggleShare()
  expect(api.updateShare).toHaveBeenLastCalledWith('5', false)
  expect(page.shared.value).toBe(false)
  page.openEditItem(page.plan.value.items[0])
  expect(page.itemForm.value.content).toBe('复习知识点')
  page.itemForm.value.content = '编辑后的内容'
  api.updateItem.mockResolvedValue({ ...page.plan.value.items[0], content: '编辑后的内容', version: 2 })
  await page.saveItem()
  expect(api.updateItem).toHaveBeenCalledWith('8', 1, {
    date: '2026-12-30',
    content: '编辑后的内容',
    estimatedMinutes: 30,
    type: 'POINT',
    taskId: null,
    pointId: 'p1',
  })

  api.completeItem.mockResolvedValue({})
  await page.completeItem(page.plan.value.items[0])
  expect(api.completeItem).toHaveBeenCalledWith('8', 1)
  page.plan.value = plan({ items: [{ ...plan().items[0], completed: true, version: 2 }] })
  page.openEditItem(page.plan.value.items[0])
  expect(page.itemEditorOpen.value).toBe(false)
  api.deleteItem.mockClear()
  await page.removeItem(page.plan.value.items[0])
  expect(api.deleteItem).not.toHaveBeenCalled()

  api.create.mockResolvedValue(plan({ id: '6', version: 1, items: [] }))
  await page.startNewPlan()
  expect(uni.showModal).toHaveBeenCalledWith(expect.objectContaining({ title: '开始新的七天周期？' }))
  expect(api.create).toHaveBeenLastCalledWith({ goal: '初始目标', dailyBudgetMinutes: 60, items: [] })
})

it('generates, edits, confirms or rejects a draft and clears it on invalidation', async () => {
  const base = plan()
  api.get.mockResolvedValue({ readOnly: false, plan: base, pendingDraft: null })
  records.list.mockResolvedValue({ items: [{ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目' }], readOnly: false })
  records.get.mockResolvedValue({ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目', version: 3, citations: [] })
  const draft = {
    id: '9',
    scene: 'PLAN_GENERATION',
    status: 'PENDING',
    noAdjustment: false,
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    items: [{ id: null, date: '2026-12-30', content: 'AI 安排', estimatedMinutes: 30, type: 'TASK', taskId: 't1', pointId: null, completed: false, completedAt: null, version: 0, sourceAvailable: true }],
    reason: '依据任务安排',
    basis: null,
    diff: { added: [{}], removed: [], changed: [], completedPreserved: 0 },
    expiresAt: '2026-12-31T00:00:00Z',
    modified: false,
  }
  const page = await setupPage()
  expect(page.mistakes.value).toEqual([{ id: 'm1', title: '错题' }])

  api.generate.mockResolvedValue(draft)
  await page.generateAi()
  expect(api.generate).toHaveBeenCalledWith('初始目标', 60)
  expect(page.draft.value.id).toBe('9')
  page.addDraftItem()
  expect(page.draft.value.items).toHaveLength(2)
  page.draft.value.items.pop()
  page.draft.value.items[0].content = '编辑后的 AI 安排'
  page.draft.value.goal = '编辑后的目标'
  api.confirm.mockResolvedValue({ draftId: '9', status: 'ACCEPTED', modified: true, planId: '5', planVersion: 3, decidedAt: '2026-12-30T01:00:00Z' })
  await page.confirmDraft()
  expect(api.confirm).toHaveBeenCalledWith('9', {
    goal: '编辑后的目标',
    dailyBudgetMinutes: 60,
    items: [{
      id: undefined,
      date: '2026-12-30',
      content: '编辑后的 AI 安排',
      estimatedMinutes: 30,
      type: 'TASK',
      taskId: 't1',
      pointId: null,
    }],
  })
  expect(page.draft.value).toBeUndefined()

  const adjustment = { ...draft, id: '10', scene: 'PLAN_ADJUSTMENT', items: [{ ...base.items[0], id: '8', completed: false }] }
  api.adjust.mockResolvedValue(adjustment)
  page.selectedMistakes.value = ['m1']
  await page.adjustAi()
  expect(records.get).toHaveBeenCalledWith('m1')
  expect(api.adjust).toHaveBeenCalledWith(2, [{ id: 'm1', version: 3 }])
  expect(page.draft.value.id).toBe('10')
  api.reject.mockResolvedValue({ draftId: '10', status: 'REJECTED', modified: false, planId: '5', planVersion: 2, decidedAt: '2026-12-30T01:00:00Z' })
  await page.rejectDraft()
  expect(api.reject).toHaveBeenCalledWith('10')
  expect(page.draft.value).toBeUndefined()

  api.adjust.mockResolvedValue({ ...draft, id: null, noAdjustment: true, reason: '当前安排充足，无需调整', items: [] })
  await page.adjustAi()
  expect(page.draft.value).toBeUndefined()
  expect(page.notice.value).toContain('无需调整')
  expect(page.plan.value.id).toBe('5')

  api.generate.mockResolvedValue(draft)
  await page.generateAi()
  api.regenerate.mockResolvedValue({ ...draft, id: '11', reason: '重新生成' })
  await page.regenerateDraft()
  expect(api.regenerate).toHaveBeenCalledWith('9')
  expect(page.draft.value.id).toBe('11')
  api.confirm.mockRejectedValueOnce({ code: 400402, message: '草案已失效' })
  await page.confirmDraft()
  expect(page.draft.value).toBeUndefined()
  expect(page.plan.value.id).toBe('5')
})

it('keeps archived plans read-only and clears private state on access loss', async () => {
  api.get.mockResolvedValue({ readOnly: true, plan: plan(), pendingDraft: null })
  records.list.mockResolvedValue({ items: [], readOnly: true })
  const page = await setupPage()
  expect(page.readOnly.value).toBe(true)
  page.openNewItem()
  expect(page.itemEditorOpen.value).toBe(false)
  await page.generateAi()
  expect(api.generate).not.toHaveBeenCalled()
  api.get.mockRejectedValueOnce({ code: 403, message: '无权限' })
  await page.refresh()
  expect(page.plan.value).toBeUndefined()
  expect(page.points.value).toEqual([])
  expect(page.tasks.value).toEqual([])
  expect(page.mistakes.value).toEqual([])
})

it('generates an empty plan only after explicit consent and before any write', async () => {
  api.get.mockResolvedValue({ readOnly: false, plan: null, pendingDraft: null })
  records.list.mockResolvedValue({ items: [], readOnly: false })
  const page = await setupPage()
  expect(page.plan.value).toBeUndefined()
  expect(api.create).not.toHaveBeenCalled()
  expect(api.generate).not.toHaveBeenCalled()
  expect(uni.showModal).not.toHaveBeenCalled()

  page.goal.value = '七天目标'
  page.budget.value = '45'
  api.generate.mockResolvedValue({
    id: '12',
    scene: 'PLAN_GENERATION',
    status: 'PENDING',
    noAdjustment: false,
    goal: '七天目标',
    dailyBudgetMinutes: 45,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    items: [{ id: null, date: '2026-12-30', content: 'AI 安排', estimatedMinutes: 30, type: 'POINT', pointId: 'p1', taskId: null, completed: false, completedAt: null, version: 0, sourceAvailable: true }],
    reason: '依据目标安排',
    basis: null,
    diff: { added: [{}], removed: [], changed: [], completedPreserved: 0 },
    expiresAt: '2026-12-31T00:00:00Z',
    modified: false,
  })
  await page.generateAi()
  const modal = vi.mocked(uni.showModal).mock.calls.at(-1)?.[0] as { content?: string }
  expect(modal.content).toContain('笔记不会发送')
  expect(api.generate).toHaveBeenCalledWith('七天目标', 45)
  expect(page.draft.value.id).toBe('12')
})

it('does not preselect mistakes, send notes, or invoke the model without explicit consent', async () => {
  const base = plan()
  api.get.mockResolvedValue({ readOnly: false, plan: base, pendingDraft: null, share: { planId: '5', shared: false } })
  records.list.mockResolvedValue({
    items: [
      { id: 'n1', type: 'NOTE', title: '私人笔记', body: 'E2E-NOTE-NEVER-SEND' },
      { id: 'm1', type: 'MISTAKE', title: '错题', body: 'E2E-MISTAKE-BODY' },
    ],
    readOnly: false,
  })
  records.get.mockResolvedValue({ id: 'm1', type: 'MISTAKE', title: '错题', body: 'E2E-MISTAKE-BODY', version: 3, citations: [] })
  const page = await setupPage()
  expect(page.selectedMistakes.value).toEqual([])
  expect(page.mistakes.value).toEqual([{ id: 'm1', title: '错题' }])
  expect(api.generate).not.toHaveBeenCalled()
  expect(api.adjust).not.toHaveBeenCalled()
  expect(api.create).not.toHaveBeenCalled()
  expect(api.updateShare).not.toHaveBeenCalled()
  expect(records.get).not.toHaveBeenCalled()
  expect(uni.showModal).not.toHaveBeenCalled()

  page.toggleMistake('m1')
  expect(page.selectedMistakes.value).toEqual(['m1'])
  vi.mocked(uni.showModal).mockResolvedValueOnce({ confirm: false } as any)
  await page.adjustAi()
  expect(records.get).not.toHaveBeenCalled()
  expect(api.adjust).not.toHaveBeenCalled()
  expect(page.draft.value).toBeUndefined()
  expect(page.plan.value.id).toBe('5')

  page.selectedMistakes.value = []
  api.adjust.mockResolvedValue({
    id: '10',
    scene: 'PLAN_ADJUSTMENT',
    status: 'PENDING',
    noAdjustment: true,
    reason: '暂无调整',
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    items: [],
    basis: null,
    diff: null,
    expiresAt: '2026-12-31T00:00:00Z',
    modified: false,
  })
  await page.adjustAi()
  const consent = vi.mocked(uni.showModal).mock.calls.at(-1)?.[0] as { content?: string }
  expect(consent.content).toContain('笔记不会发送')
  expect(records.get).not.toHaveBeenCalled()
  expect(api.adjust).toHaveBeenCalledWith(2, [])
  const sent = JSON.stringify([api.adjust.mock.calls, records.get.mock.calls, api.generate.mock.calls])
  expect(sent).not.toContain('E2E-NOTE-NEVER-SEND')
  expect(sent).not.toContain('E2E-MISTAKE-BODY')
})

it('keeps completed draft items when editing and confirming an authorized adjustment', async () => {
  const base = plan({
    items: [
      { id: '8', date: '2026-12-30', content: '已完成项', estimatedMinutes: 25, type: 'POINT', taskId: null, pointId: 'p1', completed: true, completedAt: '2026-12-30T02:00:00Z', version: 1, sourceAvailable: true },
      { id: '9', date: '2026-12-31', content: '待调整项', estimatedMinutes: 30, type: 'POINT', taskId: null, pointId: 'p1', completed: false, completedAt: null, version: 1, sourceAvailable: true },
    ],
    completedCount: 1,
    totalCount: 2,
    completionPercent: 50,
  })
  api.get.mockResolvedValue({ readOnly: false, plan: base, pendingDraft: null, share: { planId: '5', shared: false } })
  records.list.mockResolvedValue({ items: [{ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目' }], readOnly: false })
  records.get.mockResolvedValue({ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目', version: 3, citations: [] })
  const page = await setupPage()
  api.adjust.mockResolvedValue({
    id: '10',
    scene: 'PLAN_ADJUSTMENT',
    status: 'PENDING',
    noAdjustment: false,
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    items: base.items.map(item => ({ ...item })),
    reason: '依据错题调整未完成项',
    basis: { selectedMistakes: [{ id: 'm1', version: 3 }], snapshot: { tasks: [], evaluations: [], points: [], mistakes: [{ id: 'm1' }] } },
    diff: { added: [], removed: [], changed: [{ id: '9', before: { content: '待调整项' }, after: { content: '调整后的内容' } }], completedPreserved: 1 },
    expiresAt: '2026-12-31T00:00:00Z',
    modified: false,
  })
  page.toggleMistake('m1')
  await page.adjustAi()
  expect(api.adjust).toHaveBeenCalledWith(2, [{ id: 'm1', version: 3 }])
  expect(page.draft.value.id).toBe('10')
  expect(page.basisSummary.value).toContain('授权错题 1 条')
  expect(page.draft.value.diff.completedPreserved).toBe(1)

  page.draft.value.items[1].content = '调整后的内容'
  expect(page.draft.value.items[0]).toMatchObject({
    id: '8',
    content: '已完成项',
    completed: true,
    completedAt: '2026-12-30T02:00:00Z',
  })
  api.confirm.mockResolvedValue({ draftId: '10', status: 'ACCEPTED', modified: true, planId: '5', planVersion: 3, decidedAt: '2026-12-30T03:00:00Z' })
  await page.confirmDraft()
  expect(api.confirm).toHaveBeenCalledTimes(1)
  const [draftId, payload] = api.confirm.mock.calls[0]
  expect(draftId).toBe('10')
  expect(payload).toEqual({
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    items: [
      { id: '8', date: '2026-12-30', content: '已完成项', estimatedMinutes: 25, type: 'POINT', taskId: null, pointId: 'p1' },
      { id: '9', date: '2026-12-31', content: '调整后的内容', estimatedMinutes: 30, type: 'POINT', taskId: null, pointId: 'p1' },
    ],
  })
  expect(page.draft.value).toBeUndefined()
})

it('leaves the plan unchanged when an adjustment is rejected or its source becomes invalid', async () => {
  const base = plan()
  api.get.mockResolvedValue({ readOnly: false, plan: base, pendingDraft: null, share: { planId: '5', shared: false } })
  records.list.mockResolvedValue({ items: [{ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目' }], readOnly: false })
  records.get.mockResolvedValue({ id: 'm1', type: 'MISTAKE', title: '错题', body: '题目', version: 3, citations: [] })
  const page = await setupPage()
  const adjustment = {
    id: '10',
    scene: 'PLAN_ADJUSTMENT',
    status: 'PENDING',
    noAdjustment: false,
    goal: '初始目标',
    dailyBudgetMinutes: 60,
    startDate: '2026-12-30',
    endDate: '2027-01-05',
    items: base.items.map(item => ({ ...item })),
    reason: '依据错题调整',
    basis: { selectedMistakes: [{ id: 'm1', version: 3 }], snapshot: { tasks: [], evaluations: [], points: [], mistakes: [{ id: 'm1' }] } },
    diff: { added: [], removed: [], changed: [], completedPreserved: 0 },
    expiresAt: '2026-12-31T00:00:00Z',
    modified: false,
  }
  api.adjust.mockResolvedValue(adjustment)
  await page.adjustAi()
  expect(page.draft.value.id).toBe('10')
  api.reject.mockResolvedValue({ draftId: '10', status: 'REJECTED', modified: false, planId: '5', planVersion: 2, decidedAt: '2026-12-30T03:00:00Z' })
  await page.rejectDraft()
  expect(api.reject).toHaveBeenCalledWith('10')
  expect(page.draft.value).toBeUndefined()
  await vi.waitFor(() => expect(page.plan.value).toEqual(base))

  api.adjust.mockResolvedValue({ ...adjustment, id: '11' })
  await page.adjustAi()
  expect(page.draft.value.id).toBe('11')
  api.confirm.mockRejectedValueOnce({ code: 400402, message: '草案来源已失效' })
  await page.confirmDraft()
  expect(page.draft.value).toBeUndefined()
  expect(page.error.value).toContain('失效')
  expect(page.plan.value).toEqual(base)
  expect(api.confirm).toHaveBeenCalledTimes(1)
})

it('keeps a new plan unshared until explicitly enabled and explains progress-only sharing', async () => {
  const base = plan({ items: [] })
  api.get.mockResolvedValue({ readOnly: false, plan: base, pendingDraft: null })
  records.list.mockResolvedValue({ items: [], readOnly: false })
  const page = await setupPage()
  expect(page.shared.value).toBe(false)
  expect(api.updateShare).not.toHaveBeenCalled()
  api.updateShare.mockResolvedValueOnce({ planId: '5', shared: true })
  await page.toggleShare()
  expect(api.updateShare).toHaveBeenCalledWith('5', true)
  expect(page.shared.value).toBe(true)
  expect(page.notice.value).toContain('仅本课获准教师')
  expect(page.notice.value).toContain('完成数、总数与百分比')
  expect(page.notice.value).not.toContain('学习目标')
  api.updateShare.mockResolvedValueOnce({ planId: '5', shared: false })
  await page.toggleShare()
  expect(api.updateShare).toHaveBeenLastCalledWith('5', false)
  expect(page.shared.value).toBe(false)
  expect(page.notice.value).toContain('已撤销当前计划进度共享')
})

it('renders adjustment diff details for minutes, type and linked task or knowledge point changes', async () => {
  api.get.mockResolvedValue({ readOnly: false, plan: plan(), pendingDraft: null })
  records.list.mockResolvedValue({ items: [], readOnly: false })
  const page = await setupPage()
  const pointText = page.diffItemText({ date: '2026-12-30', content: '复习知识点', estimatedMinutes: 45, type: 'POINT', pointId: 'p1' })
  expect(pointText).toContain('45 分钟')
  expect(pointText).toContain('知识点：第一章 / 知识点')
  const taskText = page.diffItemText({ date: '2026-12-31', content: '完成作业', estimatedMinutes: 30, type: 'TASK', taskId: 't1' })
  expect(taskText).toContain('任务：必做任务')
  expect(taskText).not.toBe(page.diffItemText({ date: '2026-12-30', content: '复习知识点', estimatedMinutes: 30, type: 'POINT', pointId: 'p1' }))
})

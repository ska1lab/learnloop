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

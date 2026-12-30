import { http } from '@/http/http'

export type PlanItemType = 'TASK' | 'POINT'

export interface PlanItemInput {
  id?: string | null
  date: string
  content: string
  estimatedMinutes: number
  type: PlanItemType
  taskId?: string | null
  pointId?: string | null
}

export interface PlanInputForm {
  goal: string
  dailyBudgetMinutes: number
  items: PlanItemInput[]
}

export interface PlanItem {
  id: string
  date: string
  content: string
  estimatedMinutes: number
  type: PlanItemType
  taskId: string | null
  pointId: string | null
  completed: boolean
  completedAt: string | null
  version: number
  sourceAvailable: boolean
}

export interface PlanGap {
  unassignedRequiredTaskIds: string[]
  capacityShortfallMinutes: number
  deadlineRisks: Array<{
    kind: string
    itemId: string | null
    taskId: string | null
    title: string
    dueAt: string | null
    date: string
  }>
  days: Array<{ date: string, plannedMinutes: number, budgetMinutes: number, itemCount: number }>
}

export interface StudyPlan {
  id: string
  goal: string
  dailyBudgetMinutes: number
  startDate: string
  endDate: string
  status: string
  source: string
  version: number
  items: PlanItem[]
  completedCount: number
  totalCount: number
  completionPercent: number | null
  gaps: PlanGap
  createTime: string
  updateTime: string
}

export interface PlanDraftItem extends Omit<PlanItem, 'id' | 'sourceAvailable'> {
  id: string | null
  sourceAvailable?: boolean
}

export interface PlanDiffItem {
  id?: string | null
  date?: string | null
  content?: string
  estimatedMinutes?: number
  type?: string
  taskId?: string | null
  pointId?: string | null
  completed?: boolean
}

export interface PlanDraft {
  id: string | null
  scene: string
  status: string | null
  noAdjustment: boolean
  goal: string
  dailyBudgetMinutes: number
  startDate: string
  endDate: string
  items: PlanDraftItem[]
  reason: string
  basis: {
    selectedMistakes?: Array<{ id: string, version: number }>
    snapshot?: Record<string, unknown>
  } | null
  diff: {
    added?: PlanDiffItem[]
    removed?: PlanDiffItem[]
    changed?: Array<{ id: string, before: PlanDiffItem, after: PlanDiffItem }>
    completedPreserved?: number
  } | null
  expiresAt: string | null
  modified: boolean
}

export interface PlanDecision {
  draftId: string
  status: string
  modified: boolean
  planId: string | null
  planVersion: number | null
  decidedAt: string
}

export interface PlanShareState {
  planId: string | null
  shared: boolean
}

export interface StudyPlanList {
  readOnly: boolean
  plan: StudyPlan | null
  pendingDraft: PlanDraft | null
  share?: PlanShareState | null
}

function itemData(item: PlanItemInput, withId: boolean) {
  const data: Record<string, unknown> = {
    date: item.date,
    content: item.content,
    estimatedMinutes: item.estimatedMinutes,
    type: item.type,
  }
  if (withId && item.id) {
    data.id = item.id
  }
  if (item.type === 'TASK') {
    data.taskId = item.taskId ?? null
  }
  else {
    data.pointId = item.pointId ?? null
  }
  return data
}

function planData(input: PlanInputForm, withIds: boolean) {
  return {
    goal: input.goal,
    dailyBudgetMinutes: input.dailyBudgetMinutes,
    items: input.items.map(item => itemData(item, withIds)),
  }
}

export function studyPlan(courseId: string) {
  const base = `/api/mobile/courses/${encodeURIComponent(courseId)}/study-plan`
  return {
    get: () => http<StudyPlanList>({ url: base, method: 'GET', hideErrorToast: true }),
    create: (input: PlanInputForm) => http<StudyPlan>({
      url: base,
      method: 'POST',
      data: planData(input, false),
      hideErrorToast: true,
    }),
    update: (version: number, patch: { goal?: string, dailyBudgetMinutes?: number }) => http<StudyPlan>({
      url: base,
      method: 'PATCH',
      data: { version, ...patch },
      hideErrorToast: true,
    }),
    addItem: (item: PlanItemInput) => http<PlanItem>({
      url: `${base}/items`,
      method: 'POST',
      data: itemData(item, false),
      hideErrorToast: true,
    }),
    updateItem: (itemId: string, version: number, item: PlanItemInput) => http<PlanItem>({
      url: `${base}/items/${encodeURIComponent(itemId)}`,
      method: 'PATCH',
      query: { version },
      data: itemData(item, false),
      hideErrorToast: true,
    }),
    updateShare: (planId: string, enabled: boolean) => http<PlanShareState>({
      url: `${base}/share`,
      method: 'PUT',
      data: { planId, enabled },
      hideErrorToast: true,
    }),
    completeItem: (itemId: string, version: number) => http<PlanItem>({
      url: `${base}/items/${encodeURIComponent(itemId)}/completion`,
      method: 'PUT',
      data: { completed: true, version },
      hideErrorToast: true,
    }),
    deleteItem: (itemId: string, version: number) => http<boolean>({
      url: `${base}/items/${encodeURIComponent(itemId)}`,
      method: 'DELETE',
      query: { version },
      hideErrorToast: true,
    }),
    generate: (goal: string, dailyBudgetMinutes: number) => http<PlanDraft>({
      url: `${base}/generations`,
      method: 'POST',
      timeout: 120000,
      data: { authorized: true, goal, dailyBudgetMinutes },
      hideErrorToast: true,
    }),
    adjust: (planVersion: number, mistakes: Array<{ id: string, version: number }>) => http<PlanDraft>({
      url: `${base}/adjustments`,
      method: 'POST',
      timeout: 120000,
      data: { authorized: true, planVersion, mistakes },
      hideErrorToast: true,
    }),
    confirm: (draftId: string, input: PlanInputForm) => http<PlanDecision>({
      url: `${base}/drafts/${encodeURIComponent(draftId)}/confirm`,
      method: 'POST',
      data: planData(input, true),
      idempotentRetry: true,
      hideErrorToast: true,
    }),
    reject: (draftId: string) => http<PlanDecision>({
      url: `${base}/drafts/${encodeURIComponent(draftId)}/reject`,
      method: 'POST',
      data: {},
      hideErrorToast: true,
    }),
    regenerate: (draftId: string) => http<PlanDraft>({
      url: `${base}/drafts/${encodeURIComponent(draftId)}/regenerate`,
      method: 'POST',
      timeout: 120000,
      hideErrorToast: true,
    }),
  }
}

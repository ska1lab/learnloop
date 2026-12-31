<script setup lang="ts">
import type { MobileKnowledgeTreeNode } from '@/api/courseKnowledge'
import type { MobileTaskSummary } from '@/api/courseTasks'
import type { PlanDiffItem, PlanDraft, PlanInputForm, PlanItem, PlanItemInput, PlanItemType, StudyPlan } from '@/api/studyPlan'
import { computed, ref, watch } from 'vue'
import { fetchMobileKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMobileCourseTasksApi } from '@/api/courseTasks'
import { learningRecords } from '@/api/learningRecords'
import { studyPlan } from '@/api/studyPlan'
import { useCoursePage } from '@/composables/useCoursePage'
import { useAuthStore } from '@/store/auth'
import { formatBeijingDateTime } from '@/utils/beijingTime'
import { errorMessage } from '@/utils/errorMessage'

definePage({ style: { navigationBarTitleText: '学习计划' } })

interface ItemForm {
  date: string
  content: string
  estimatedMinutes: string
  type: PlanItemType
  pointId: string
  taskId: string
}

const auth = useAuthStore()
const courseId = ref('')
const plan = ref<StudyPlan>()
const draft = ref<PlanDraft>()
const shared = ref(false)
const readOnly = ref(true)
const busy = ref(false)
const generating = ref(false)
const error = ref('')
const notice = ref('')
const goal = ref('')
const budget = ref('60')
const points = ref<Array<{ id: string, fullPath: string }>>([])
const tasks = ref<MobileTaskSummary[]>([])
const mistakes = ref<Array<{ id: string, title: string }>>([])
const selectedMistakes = ref<string[]>([])
const editingItemId = ref('')
const itemForm = ref<ItemForm>(emptyItem())
const itemEditorOpen = ref(false)
const api = computed(() => studyPlan(courseId.value))
const recordsApi = computed(() => learningRecords(courseId.value))
let epoch = 0

const canUseAi = computed(() => auth.user?.permissions?.includes('course:agent:plan:generate') ?? false)
const readOnlyMessage = computed(() => readOnly.value ? '当前课程不可编辑或已归档，学习计划仅可查看。' : '')
const draftBusy = computed(() => busy.value || generating.value)
const canConfirmDraft = computed(() => {
  const current = draft.value
  if (!current || !current.id || readOnly.value)
    return false
  return !!current.goal?.trim() && Number(current.dailyBudgetMinutes) > 0 && current.items.length > 0
})
const diffAdded = computed<PlanDiffItem[]>(() => draft.value?.diff?.added ?? [])
const diffRemoved = computed<PlanDiffItem[]>(() => draft.value?.diff?.removed ?? [])
const diffChanged = computed(() => draft.value?.diff?.changed ?? [])
const basisSummary = computed(() => {
  const snapshot = draft.value?.basis?.snapshot
  if (!snapshot)
    return ''
  const count = (key: string) => Array.isArray(snapshot[key]) ? (snapshot[key] as unknown[]).length : 0
  return `任务 ${count('tasks')} 项 · 评价 ${count('evaluations')} 项 · 知识点 ${count('points')} 项 · 授权错题 ${count('mistakes')} 条`
})

function taskLabel(id?: string | null) {
  if (!id)
    return ''
  return tasks.value.find(task => task.id === id)?.title ?? `任务 ${id}`
}

function pointLabel(id?: string | null) {
  if (!id)
    return ''
  return points.value.find(point => point.id === id)?.fullPath ?? `知识点 ${id}`
}

function itemRefLabel(item: { type: string, taskId?: string | null, pointId?: string | null }) {
  return item.type === 'TASK' ? taskLabel(item.taskId) : pointLabel(item.pointId)
}

function diffItemText(item: PlanDiffItem) {
  const typeLabel = item.type === 'TASK' ? '任务' : item.type === 'POINT' ? '知识点' : ''
  const refLabel = itemRefLabel({ type: item.type ?? '', taskId: item.taskId, pointId: item.pointId })
  return [
    item.date,
    item.content,
    item.estimatedMinutes != null ? `${item.estimatedMinutes} 分钟` : '',
    typeLabel && refLabel ? `${typeLabel}：${refLabel}` : typeLabel || refLabel,
  ].map(part => (part ?? '').trim()).filter(Boolean).join(' · ')
}

function riskDue(dueAt?: string | null) {
  return dueAt ? formatBeijingDateTime(dueAt) : ''
}

function today() {
  return new Date(Date.now() + 8 * 60 * 60 * 1000).toISOString().slice(0, 10)
}

function emptyItem(): ItemForm {
  return { date: today(), content: '', estimatedMinutes: '30', type: 'POINT', pointId: '', taskId: '' }
}

function closePanels() {
  draft.value = undefined
  error.value = ''
  notice.value = ''
  itemEditorOpen.value = false
  editingItemId.value = ''
  itemForm.value = emptyItem()
  generating.value = false
}

function clear() {
  epoch++
  busy.value = false
  plan.value = undefined
  shared.value = false
  readOnly.value = true
  points.value = []
  tasks.value = []
  mistakes.value = []
  selectedMistakes.value = []
  goal.value = ''
  budget.value = '60'
  closePanels()
}

const visible = useCoursePage(null, (id) => {
  clear()
  courseId.value = id
}, refresh, clear)
watch([() => auth.sessionId, () => auth.user?.id, () => auth.isAuthenticated], clear, { flush: 'sync' })

function fail(e: unknown) {
  const code = (e as { code?: number })?.code
  if (code === 401 || code === 403 || code === 404) {
    clear()
  }
  else if (code && ((code >= 400401 && code <= 400405) || code === 400407 || code === 400409 || code === 400410 || code === 400413 || code === 400416)) {
    draft.value = undefined
  }
  error.value = errorMessage(e)
}

async function run<T>(action: () => Promise<T>, apply: (result: T) => void, read = false) {
  if (busy.value || (!read && readOnly.value))
    return
  busy.value = true
  error.value = ''
  const token = epoch
  try {
    const result = await action()
    if (token === epoch && visible())
      apply(result)
  }
  catch (e) {
    if (token === epoch)
      fail(e)
  }
  finally {
    if (token === epoch)
      busy.value = false
  }
}

function flattenPoints(nodes: MobileKnowledgeTreeNode[]): Array<{ id: string, fullPath: string }> {
  return nodes.flatMap(node => node.nodeType === 'POINT'
    ? [{ id: node.id, fullPath: node.fullPath }]
    : flattenPoints(node.children))
}

async function loadOptions(token: number) {
  const permissions = auth.user?.permissions ?? []
  if (permissions.includes('course:knowledge:list')) {
    const tree = await fetchMobileKnowledgeTreeApi(courseId.value).catch(() => undefined)
    if (token === epoch && tree && visible())
      points.value = flattenPoints(tree.nodes)
  }
  if (permissions.includes('course:task:list')) {
    const list = await fetchMobileCourseTasksApi(courseId.value).catch(() => undefined)
    if (token === epoch && list && visible())
      tasks.value = list.items ?? []
  }
  if (permissions.includes('course:record:manage')) {
    const records = await recordsApi.value.list().catch(() => undefined)
    if (token === epoch && records && visible())
      mistakes.value = records.items.filter(item => item.type === 'MISTAKE').map(item => ({ id: item.id, title: item.title }))
  }
}

async function refresh() {
  clear()
  const token = epoch
  await run(() => api.value.get(), (result) => {
    readOnly.value = result.readOnly
    plan.value = result.plan ?? undefined
    draft.value = result.pendingDraft ?? undefined
    shared.value = result.share?.shared ?? false
    if (result.plan) {
      goal.value = result.plan.goal
      budget.value = String(result.plan.dailyBudgetMinutes)
    }
  }, true)
  if (error.value || !visible())
    return
  await loadOptions(token)
}

async function savePlan() {
  const value = goal.value.trim()
  const dailyBudgetMinutes = Number(budget.value)
  if (!value || !Number.isInteger(dailyBudgetMinutes) || dailyBudgetMinutes < 1 || dailyBudgetMinutes > 1440) {
    error.value = '请填写学习目标及 1~1440 的每日可用分钟数'
    return
  }
  const current = plan.value
  await run(async () => current
    ? api.value.update(current.version, { goal: value, dailyBudgetMinutes })
    : api.value.create({ goal: value, dailyBudgetMinutes, items: [] }), () => {
    void refresh()
  })
}

async function startNewPlan() {
  if (readOnly.value || busy.value)
    return
  const value = goal.value.trim()
  const dailyBudgetMinutes = Number(budget.value)
  if (!value || !Number.isInteger(dailyBudgetMinutes) || dailyBudgetMinutes < 1 || dailyBudgetMinutes > 1440) {
    error.value = '请填写学习目标及 1~1440 的每日可用分钟数'
    return
  }
  const token = epoch
  const result = await uni.showModal({
    title: '开始新的七天周期？',
    content: currentPlanNotice(),
    confirmText: '创建新计划',
  })
  if (!result.confirm || token !== epoch || !visible())
    return
  await run(() => api.value.create({ goal: value, dailyBudgetMinutes, items: [] }), () => {
    void refresh()
  })
}

function currentPlanNotice() {
  return '将按今天起连续七天创建新的计划，当前生效计划及已完成记录会保留为已替换，不会被覆盖或删除。'
}

function openNewItem() {
  if (readOnly.value)
    return
  editingItemId.value = ''
  itemForm.value = { ...emptyItem(), date: plan.value?.startDate || today() }
  itemEditorOpen.value = true
}

function openEditItem(item: PlanItem) {
  if (readOnly.value || item.completed)
    return
  editingItemId.value = item.id
  itemForm.value = {
    date: item.date,
    content: item.content,
    estimatedMinutes: String(item.estimatedMinutes),
    type: item.type,
    pointId: item.pointId ?? '',
    taskId: item.taskId ?? '',
  }
  itemEditorOpen.value = true
}

function cancelItem() {
  itemEditorOpen.value = false
  editingItemId.value = ''
  itemForm.value = emptyItem()
}

async function saveItem() {
  const form = itemForm.value
  const minutes = Number(form.estimatedMinutes)
  const content = form.content.trim()
  const refId = form.type === 'TASK' ? form.taskId : form.pointId
  if (!form.date || !content || !Number.isInteger(minutes) || minutes < 1 || minutes > 1440) {
    error.value = '请填写日期、内容及 1~1440 的预计分钟数'
    return
  }
  if (!refId) {
    error.value = form.type === 'TASK' ? '请选择关联任务' : '请选择关联知识点'
    return
  }
  const item: PlanItemInput = {
    date: form.date,
    content,
    estimatedMinutes: minutes,
    type: form.type,
    taskId: form.type === 'TASK' ? form.taskId : null,
    pointId: form.type === 'POINT' ? form.pointId : null,
  }
  const editingId = editingItemId.value
  const existing = editingId ? plan.value?.items.find(entry => entry.id === editingId) : undefined
  await run(async () => {
    if (editingId && existing)
      return api.value.updateItem(editingId, existing.version, item)
    return api.value.addItem(item)
  }, () => {
    cancelItem()
    void refresh()
  })
}

async function toggleShare() {
  const current = plan.value
  if (readOnly.value || !current || busy.value)
    return
  await run(() => api.value.updateShare(current.id, !shared.value), (result) => {
    shared.value = result.shared
    notice.value = result.shared
      ? '已开启当前计划进度共享；仅本课获准教师可见完成数、总数与百分比。'
      : '已撤销当前计划进度共享。'
  })
}

async function completeItem(item: PlanItem) {
  if (readOnly.value || item.completed)
    return
  await run(() => api.value.completeItem(item.id, item.version), () => {
    void refresh()
  })
}

async function removeItem(item: PlanItem) {
  if (readOnly.value || item.completed)
    return
  const token = epoch
  const result = await uni.showModal({ title: '删除计划项？', content: '仅未完成计划项可删除，删除后不可恢复。' })
  if (!result.confirm || token !== epoch || !visible())
    return
  await run(() => api.value.deleteItem(item.id, item.version), () => {
    void refresh()
  })
}

function choosePoint(event: { detail: { value: string | number } }) {
  itemForm.value.pointId = points.value[Number(event.detail.value)]?.id ?? ''
}

function chooseTask(event: { detail: { value: string | number } }) {
  itemForm.value.taskId = tasks.value[Number(event.detail.value)]?.id ?? ''
}

function chooseDraftPoint(index: number, event: { detail: { value: string | number } }) {
  const item = draft.value?.items[index]
  if (item)
    item.pointId = points.value[Number(event.detail.value)]?.id ?? null
}

function chooseDraftTask(index: number, event: { detail: { value: string | number } }) {
  const item = draft.value?.items[index]
  if (item)
    item.taskId = tasks.value[Number(event.detail.value)]?.id ?? null
}

function toggleMistake(id: string) {
  if (draftBusy.value || readOnly.value)
    return
  selectedMistakes.value = selectedMistakes.value.includes(id)
    ? selectedMistakes.value.filter(item => item !== id)
    : [...selectedMistakes.value, id]
}

async function generateAi() {
  if (readOnly.value || !canUseAi.value || generating.value)
    return
  const value = goal.value.trim()
  const dailyBudgetMinutes = Number(budget.value)
  if (!value || !Number.isInteger(dailyBudgetMinutes) || dailyBudgetMinutes < 1 || dailyBudgetMinutes > 1440) {
    error.value = '请先填写学习目标及 1~1440 的每日可用分钟数'
    return
  }
  const token = epoch
  const consent = await uni.showModal({
    title: '授权本次 AI 处理？',
    content: '将学习目标、每日可用时间和本课任务与知识点目录发送给模型（笔记不会发送给模型），生成可编辑草案；确认前不会改动当前计划。',
    confirmText: '授权生成',
  })
  if (!consent.confirm || token !== epoch || !visible() || busy.value || generating.value)
    return
  generating.value = true
  draft.value = undefined
  notice.value = ''
  error.value = ''
  await run(() => api.value.generate(value, dailyBudgetMinutes), (result) => {
    if (result.noAdjustment)
      notice.value = result.reason
    else
      draft.value = result
  })
  if (token === epoch)
    generating.value = false
}

async function adjustAi() {
  if (readOnly.value || !canUseAi.value || !plan.value || generating.value)
    return
  const target = plan.value
  const token = epoch
  const consent = await uni.showModal({
    title: '授权本次 AI 调整？',
    content: '将当前计划、进度、本课任务、本人已发布评价及本次选中的错题发送给模型；笔记不会发送给模型；确认前不会改动当前计划。',
    confirmText: '授权调整',
  })
  if (!consent.confirm || token !== epoch || !visible() || busy.value || generating.value || plan.value !== target)
    return
  generating.value = true
  draft.value = undefined
  notice.value = ''
  error.value = ''
  try {
    const refs = await Promise.all(selectedMistakes.value.map(async (id) => {
      const record = await recordsApi.value.get(id)
      return { id, version: record.version }
    }))
    if (token !== epoch || !visible() || plan.value !== target)
      return
    await run(() => api.value.adjust(target.version, refs), (result) => {
      if (result.noAdjustment)
        notice.value = result.reason
      else
        draft.value = result
    })
  }
  catch (e) {
    if (token === epoch)
      fail(e)
  }
  finally {
    if (token === epoch)
      generating.value = false
  }
}

function draftForm(): PlanInputForm | undefined {
  const current = draft.value
  if (!current || !current.goal?.trim() || !Number(current.dailyBudgetMinutes) || !current.items.length)
    return undefined
  return {
    goal: current.goal.trim(),
    dailyBudgetMinutes: Number(current.dailyBudgetMinutes),
    items: current.items.map(item => ({
      id: item.id ?? undefined,
      date: item.date,
      content: item.content,
      estimatedMinutes: Number(item.estimatedMinutes),
      type: item.type,
      taskId: item.type === 'TASK' ? item.taskId : null,
      pointId: item.type === 'POINT' ? item.pointId : null,
    })),
  }
}

function addDraftItem() {
  const current = draft.value
  if (!current || readOnly.value)
    return
  current.items.push({
    id: null,
    date: current.startDate || plan.value?.startDate || today(),
    content: '',
    estimatedMinutes: 30,
    type: points.value.length || !tasks.value.length ? 'POINT' : 'TASK',
    taskId: null,
    pointId: points.value[0]?.id ?? null,
    completed: false,
    completedAt: null,
    version: 0,
    sourceAvailable: true,
  })
}

async function confirmDraft() {
  const current = draft.value
  const form = draftForm()
  if (readOnly.value)
    return
  if (!current?.id || !form) {
    error.value = '请完善草案目标、每日预算和计划项后再确认'
    return
  }
  if (form.items.some(item => !item.date || !item.content.trim() || !Number.isInteger(item.estimatedMinutes)
    || item.estimatedMinutes < 1 || (item.type === 'TASK' ? !item.taskId : !item.pointId))) {
    error.value = '请完善每个草案项的日期、内容、预计分钟数和关联对象'
    return
  }
  await run(() => api.value.confirm(current.id as string, form), () => {
    draft.value = undefined
    void refresh()
  })
}

async function rejectDraft() {
  const current = draft.value
  if (!current?.id || readOnly.value)
    return
  await run(() => api.value.reject(current.id as string), () => {
    draft.value = undefined
    void refresh()
  })
}

async function regenerateDraft() {
  const current = draft.value
  if (!current?.id || generating.value || readOnly.value)
    return
  generating.value = true
  draft.value = undefined
  error.value = ''
  try {
    await run(() => api.value.regenerate(current.id as string), (result) => {
      if (result.noAdjustment)
        notice.value = result.reason
      else
        draft.value = result
    })
  }
  finally {
    generating.value = false
  }
}

function closeNotice() {
  notice.value = ''
}
</script>

<template>
  <view class="p-4 text-14px text-[#17211f]">
    <view v-if="error" class="mb-3 text-[#a23c26]" role="alert" data-testid="plan-error">
      {{ error }}
    </view>
    <view v-if="notice" class="mb-3 rounded-10px bg-[#edf7f2] p-3" role="status" data-testid="plan-notice">
      <text class="block">{{ notice }}</text>
      <button size="mini" class="mt-2" data-testid="plan-notice-close" @click="closeNotice">
        知道了
      </button>
    </view>
    <view v-if="readOnly" class="mb-3 rounded-10px bg-[#f7f8f6] p-3 text-[#5a6663]" data-testid="plan-readonly">
      {{ readOnlyMessage }}
    </view>

    <view class="ll-card mb-3 p-4">
      <view class="mb-2 flex items-center justify-between">
        <text class="font-600">目标与每日时间</text>
        <text class="text-12px text-[#5a6663]">每课固定连续七天</text>
      </view>
      <wd-input v-model="goal" placeholder="输入一个学习目标" :maxlength="200" :disabled="readOnly || busy" data-testid="plan-goal" />
      <view class="mt-2 flex items-center gap-2">
        <text class="shrink-0 text-13px text-[#5a6663]">每日分钟数</text>
        <wd-input v-model="budget" type="number" placeholder="60" :disabled="readOnly || busy" data-testid="plan-budget" />
      </view>
      <button v-if="!readOnly" class="selected mt-3" :disabled="busy" data-testid="plan-save-meta" @click="savePlan">
        {{ plan ? '更新目标与预算' : '创建学习计划' }}
      </button>
      <button v-if="plan && !readOnly" class="mt-2" :disabled="busy" data-testid="plan-new-cycle" @click="startNewPlan">
        开始新的七天周期
      </button>
      <view v-if="plan" class="mt-3 text-12px text-[#5a6663]">
        {{ plan.startDate }} 至 {{ plan.endDate }} · {{ plan.completedCount }}/{{ plan.totalCount }} 已完成
        <template v-if="plan.completionPercent !== null">
          （{{ plan.completionPercent }}%）
        </template>
      </view>
    </view>

    <template v-if="plan">
      <view class="ll-card mb-3 p-4" data-testid="plan-share-card">
        <view class="mb-1 font-600">
          计划进度共享
        </view>
        <view class="text-12px text-[#5a6663]">
          默认不共享。开启后仅本课获准教师在学情列表看到完成数、总数与百分比；不展示目标或计划明细，不进入摘要、快照或导出。
        </view>
        <view class="mt-2 flex items-center justify-between gap-2">
          <text class="text-13px" data-testid="plan-share-status">
            {{ shared ? '当前计划已共享' : '当前计划未共享' }}
          </text>
          <button
            v-if="!readOnly"
            :class="{ selected: shared }"
            :disabled="busy"
            data-testid="plan-share-toggle"
            @click="toggleShare"
          >
            {{ shared ? '撤销共享' : '开启共享' }}
          </button>
        </view>
      </view>

      <view v-if="!readOnly" class="mb-3 flex items-center justify-between">
        <text class="text-13px text-[#5a6663]">计划项</text>
        <button size="mini" class="selected" :disabled="busy" data-testid="plan-add-item" @click="openNewItem">
          ＋ 新增计划项
        </button>
      </view>

      <view v-if="itemEditorOpen" class="ll-card mb-3 flex flex-col gap-2 p-4" data-testid="plan-item-editor">
        <view class="flex items-center justify-between">
          <text class="font-600">{{ editingItemId ? '编辑计划项' : '新增计划项' }}</text>
          <button size="mini" :disabled="busy" @click="cancelItem">
            取消
          </button>
        </view>
        <wd-input v-model="itemForm.date" placeholder="日期 YYYY-MM-DD" :maxlength="10" :disabled="busy" data-testid="plan-item-date" />
        <wd-input v-model="itemForm.content" placeholder="计划内容" :maxlength="500" :disabled="busy" data-testid="plan-item-content" />
        <wd-input v-model="itemForm.estimatedMinutes" type="number" placeholder="预计分钟数" :disabled="busy" data-testid="plan-item-minutes" />
        <view class="flex gap-2">
          <button class="flex-1" :class="{ selected: itemForm.type === 'POINT' }" data-testid="plan-item-type-point" @click="itemForm.type = 'POINT'">
            知识点
          </button>
          <button class="flex-1" :class="{ selected: itemForm.type === 'TASK' }" data-testid="plan-item-type-task" @click="itemForm.type = 'TASK'">
            任务
          </button>
        </view>
        <picker
          v-if="itemForm.type === 'POINT'"
          :disabled="busy"
          :range="points.map(point => point.fullPath)"
          :value="Math.max(0, points.findIndex(point => point.id === itemForm.pointId))"
          data-testid="plan-item-point"
          @change="choosePoint"
        >
          <view class="border border-[#cfd8d4] rounded-8px p-2 text-[#176956]">
            {{ points.find(point => point.id === itemForm.pointId)?.fullPath ?? '选择本课知识点' }} ▾
          </view>
        </picker>
        <picker
          v-else
          :disabled="busy"
          :range="tasks.map(task => task.title)"
          :value="Math.max(0, tasks.findIndex(task => task.id === itemForm.taskId))"
          data-testid="plan-item-task"
          @change="chooseTask"
        >
          <view class="border border-[#cfd8d4] rounded-8px p-2 text-[#176956]">
            {{ tasks.find(task => task.id === itemForm.taskId)?.title ?? '选择本课任务' }} ▾
          </view>
        </picker>
        <button class="selected" :disabled="busy" data-testid="plan-item-save" @click="saveItem">
          {{ editingItemId ? '保存计划项' : '添加计划项' }}
        </button>
      </view>

      <view v-if="!plan.items.length" class="ll-card mb-3 p-5 text-center text-[#5a6663]">
        暂无计划项，可手动添加或使用 AI 生成草案。
      </view>
      <view v-for="item in plan.items" :key="item.id" class="ll-card mb-2 p-3" :data-testid="`plan-item-${item.id}`">
        <view class="flex items-start justify-between gap-2">
          <view class="min-w-0 flex-1">
            <view class="flex flex-wrap items-center gap-1.5">
              <text class="text-13px font-600">{{ item.content }}</text>
              <view class="rounded-full px-2 py-0.5 text-10px" :class="item.completed ? 'bg-[#e4eeeb] text-[#1f5e5b]' : 'bg-[#eef2f0] text-[#5a6663]'">
                {{ item.completed ? '已完成' : '未完成' }}
              </view>
            </view>
            <view class="mt-1 text-12px text-[#5a6663]">
              {{ item.date }} · {{ item.estimatedMinutes }} 分钟 ·
              {{ item.type === 'TASK' ? '任务' : '知识点' }}：{{ itemRefLabel(item) }}
            </view>
            <view v-if="!item.sourceAvailable" class="mt-1 text-12px text-[#a23c26]">
              关联来源已变化，请编辑或删除该未完成项。
            </view>
            <view v-if="item.completed && item.completedAt" class="mt-1 text-11px text-[#5a6663]">
              完成于 {{ item.completedAt }}
            </view>
          </view>
          <view v-if="!readOnly && !item.completed" class="flex shrink-0 flex-col gap-1">
            <button size="mini" class="selected" :disabled="busy" :data-testid="`plan-complete-${item.id}`" @click="completeItem(item)">
              完成
            </button>
            <button size="mini" :disabled="busy" :data-testid="`plan-edit-${item.id}`" @click="openEditItem(item)">
              编辑
            </button>
            <button size="mini" :disabled="busy" :data-testid="`plan-delete-${item.id}`" @click="removeItem(item)">
              删除
            </button>
          </view>
        </view>
      </view>

      <view v-if="plan.gaps && (plan.gaps.unassignedRequiredTaskIds.length || plan.gaps.capacityShortfallMinutes > 0 || plan.gaps.deadlineRisks.length)" class="ll-card mb-3 p-3 text-12px text-[#5a6663]" data-testid="plan-gaps">
        <view class="mb-1 text-[#17211f] font-600">
          容量与截止提示
        </view>
        <view v-if="plan.gaps.unassignedRequiredTaskIds.length">
          未安排的必做任务：{{ plan.gaps.unassignedRequiredTaskIds.map(id => taskLabel(id)).join('、') }}
        </view>
        <view v-if="plan.gaps.capacityShortfallMinutes > 0">
          时间缺口约 {{ plan.gaps.capacityShortfallMinutes }} 分钟
        </view>
        <view v-for="(risk, index) in plan.gaps.deadlineRisks" :key="index">
          {{ risk.kind === 'SAME_DAY' ? '截止当天安排' : risk.kind === 'OVERDUE' ? '已过截止' : '未安排任务' }}：{{ risk.title }}（{{ risk.date }}<template v-if="risk.dueAt">
            ，截止 {{ riskDue(risk.dueAt) }}
          </template>）
        </view>
      </view>

      <view v-if="!readOnly && canUseAi" class="ll-card mb-3 p-4">
        <view class="mb-2 font-600">
          AI 学习计划
        </view>
        <button class="selected mb-2" :disabled="draftBusy" data-testid="plan-generate" @click="generateAi">
          {{ generating ? '正在生成…' : 'AI 生成七天计划' }}
        </button>
        <view class="mb-2 text-12px text-[#5a6663]">
          调整时可选择本次授权给模型的错题（仅本次有效，笔记不会发送）：
        </view>
        <view v-if="!mistakes.length" class="mb-2 text-12px text-[#5a6663]">
          暂无可授权错题
        </view>
        <view v-else class="mb-2 flex flex-wrap gap-2">
          <button
            v-for="mistake in mistakes"
            :key="mistake.id"
            size="mini"
            :class="{ selected: selectedMistakes.includes(mistake.id) }"
            :data-testid="`plan-mistake-${mistake.id}`"
            @click="toggleMistake(mistake.id)"
          >
            {{ selectedMistakes.includes(mistake.id) ? '已选' : '选择' }} · {{ mistake.title }}
          </button>
        </view>
        <button :disabled="draftBusy" data-testid="plan-adjust" @click="adjustAi">
          {{ generating ? '正在调整…' : 'AI 主动调整当前计划' }}
        </button>
      </view>
    </template>

    <view v-else-if="!readOnly && canUseAi" class="ll-card mb-3 p-4">
      <view class="mb-2 text-13px text-[#5a6663]">
        填写目标与每日时间后，可先由 AI 生成草案再确认。
      </view>
      <button class="selected" :disabled="draftBusy" data-testid="plan-generate-empty" @click="generateAi">
        {{ generating ? '正在生成…' : 'AI 生成七天计划' }}
      </button>
    </view>

    <view v-if="draft" class="preview-panel" role="dialog" data-testid="plan-draft-panel">
      <view class="flex items-center justify-between">
        <text class="font-600">{{ draft.scene === 'PLAN_ADJUSTMENT' ? 'AI 调整建议' : 'AI 计划草案' }} · 可编辑后整份确认</text>
        <button size="mini" :disabled="busy" @click="draft = undefined">
          收起
        </button>
      </view>
      <view v-if="readOnly" class="rounded-8px bg-[#f7f8f6] p-2 text-12px text-[#a23c26]" data-testid="plan-draft-readonly">
        当前课程不可编辑或已归档，草案仅可查看，不能确认、拒绝或重新生成。
      </view>
      <view v-if="draft.scene === 'PLAN_GENERATION' && plan" class="rounded-8px bg-[#fef3e2] p-2 text-12px text-[#9a5b13]" data-testid="plan-draft-replace-warning">
        确认本草案将替换当前生效计划，旧计划及已完成记录保留为已替换。
      </view>
      <view class="rounded-8px bg-[#f7f8f6] p-2 text-12px text-[#5a6663]">
        依据与理由：{{ draft.reason }}
      </view>
      <view v-if="basisSummary" class="text-12px text-[#5a6663]" data-testid="plan-draft-basis">
        依据快照：{{ basisSummary }}
      </view>
      <view v-if="draft.diff" class="text-12px text-[#5a6663]" data-testid="plan-draft-diff">
        新增 {{ diffAdded.length }} 项 · 修改 {{ diffChanged.length }} 项 ·
        移除 {{ diffRemoved.length }} 项 · 保留已完成 {{ draft.diff.completedPreserved ?? 0 }} 项
      </view>
      <view v-if="diffAdded.length || diffRemoved.length || diffChanged.length" class="text-12px text-[#5a6663]" data-testid="plan-draft-diff-detail">
        <view v-for="(entry, index) in diffAdded" :key="`add-${index}`">
          ＋ {{ diffItemText(entry) }}
        </view>
        <view v-for="entry in diffChanged" :key="`change-${entry.id}`">
          ~ {{ diffItemText(entry.before) }} → {{ diffItemText(entry.after) }}
        </view>
        <view v-for="(entry, index) in diffRemoved" :key="`remove-${index}`">
          － {{ diffItemText(entry) }}
        </view>
      </view>
      <view v-if="draft.basis?.selectedMistakes?.length" class="text-12px text-[#5a6663]">
        本次授权错题：{{ draft.basis.selectedMistakes.length }} 条
      </view>
      <wd-input v-model="draft.goal" placeholder="学习目标" :maxlength="200" :disabled="busy || readOnly" data-testid="plan-draft-goal" />
      <wd-input v-model="draft.dailyBudgetMinutes" type="number" placeholder="每日分钟数" :disabled="busy || readOnly" data-testid="plan-draft-budget" />
      <view v-for="(item, index) in draft.items" :key="item.id ?? `new-${index}`" class="border border-[#e4ebe8] rounded-8px p-2">
        <view class="text-12px text-[#5a6663]">
          {{ item.type === 'TASK' ? '任务' : '知识点' }}：{{ itemRefLabel(item) }} · {{ item.completed ? '已完成（保留）' : '可编辑' }}
        </view>
        <wd-input v-model="item.date" placeholder="日期 YYYY-MM-DD" :maxlength="10" :disabled="busy || readOnly || item.completed" :data-testid="`plan-draft-item-date-${index}`" />
        <wd-input v-model="item.content" placeholder="计划内容" :maxlength="500" :disabled="busy || readOnly || item.completed" :data-testid="`plan-draft-item-content-${index}`" />
        <wd-input v-model="item.estimatedMinutes" type="number" placeholder="预计分钟数" :disabled="busy || readOnly || item.completed" :data-testid="`plan-draft-item-minutes-${index}`" />
        <template v-if="!item.completed">
          <view class="flex gap-2">
            <button class="flex-1" :class="{ selected: item.type === 'POINT' }" :disabled="busy || readOnly" @click="item.type = 'POINT'">
              知识点
            </button>
            <button class="flex-1" :class="{ selected: item.type === 'TASK' }" :disabled="busy || readOnly" @click="item.type = 'TASK'">
              任务
            </button>
            <button size="mini" :disabled="busy || readOnly" @click="draft.items.splice(index, 1)">
              移除
            </button>
          </view>
          <picker
            v-if="item.type === 'POINT'"
            :disabled="busy || readOnly"
            :range="points.map(point => point.fullPath)"
            :value="Math.max(0, points.findIndex(point => point.id === item.pointId))"
            @change="chooseDraftPoint(index, $event)"
          >
            <view class="border border-[#cfd8d4] rounded-8px p-2 text-[#176956]">
              {{ pointLabel(item.pointId) || '选择本课知识点' }} ▾
            </view>
          </picker>
          <picker
            v-else
            :disabled="busy || readOnly"
            :range="tasks.map(task => task.title)"
            :value="Math.max(0, tasks.findIndex(task => task.id === item.taskId))"
            @change="chooseDraftTask(index, $event)"
          >
            <view class="border border-[#cfd8d4] rounded-8px p-2 text-[#176956]">
              {{ taskLabel(item.taskId) || '选择本课任务' }} ▾
            </view>
          </picker>
        </template>
        <view v-if="!item.sourceAvailable && !item.completed" class="text-12px text-[#a23c26]">
          该来源可能已失效，确认前请核对或重新生成。
        </view>
      </view>
      <button v-if="!readOnly" :disabled="busy" data-testid="plan-draft-add-item" @click="addDraftItem">
        ＋ 添加草案项
      </button>
      <view v-if="!readOnly" class="flex gap-2">
        <button class="selected flex-1" :disabled="busy || !canConfirmDraft" data-testid="plan-draft-confirm" @click="confirmDraft">
          确认整份计划
        </button>
        <button class="flex-1" :disabled="busy" data-testid="plan-draft-reject" @click="rejectDraft">
          拒绝
        </button>
      </view>
      <button v-if="!readOnly" :disabled="busy" data-testid="plan-draft-regenerate" @click="regenerateDraft">
        重新生成
      </button>
    </view>
  </view>
</template>

<style scoped>
.preview-panel {
  position: fixed;
  z-index: 20;
  inset: auto 0 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 78vh;
  overflow-y: auto;
  padding: 16px 16px calc(16px + env(safe-area-inset-bottom));
  background: white;
  border-radius: 20px 20px 0 0;
  box-shadow: 0 -8px 32px #15342b26;
}
button {
  margin: 0;
  font-size: 13px;
}
.selected {
  color: white;
  background: #176956;
}
</style>

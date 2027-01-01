<script setup lang="ts">
import type { MobileKnowledgeTreeNode } from '@/api/courseKnowledge'
import type { MobileTaskDetail } from '@/api/courseTasks'
import type { LearningRecord, RecordDraft, RecordForm, RecordSummary } from '@/api/learningRecords'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchMobileKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMobileTaskDetailApi } from '@/api/courseTasks'
import { learningRecords } from '@/api/learningRecords'
import { readId, useCoursePage } from '@/composables/useCoursePage'
import { useAuthStore } from '@/store/auth'
import { errorMessage } from '@/utils/errorMessage'

definePage({ style: { navigationBarTitleText: '学习记录' } })

interface EvaluationSourceSnapshot {
  taskId: string
  taskVersion: number
  publishedAt: string | null
  updatedAt: string | null
}

const SOURCE_INVALID_MESSAGE = '来源评价已失效、已撤回或任务已更新，本次未创建错题'
const SOURCE_CHANGED_MESSAGE = '来源评价已失效或任务已更新，本次未保存'
const SOURCE_SAVED_MESSAGE = '错题已保存，仅本人可见；不保存评价来源关联'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const routePath = route.path
const courseId = ref('')
const rows = ref<RecordSummary[]>([])
const generating = ref(false)
const points = ref<MobileKnowledgeTreeNode[]>([])
const tab = ref<RecordForm['type']>('NOTE')
const tabs = [{ type: 'NOTE', label: '笔记' }, { type: 'MISTAKE', label: '错题' }] as const
const visibleRows = computed(() => rows.value.filter(row => row.type === tab.value))
const current = ref<LearningRecord>()
const draft = ref<RecordDraft>()
const editing = ref(false)
const busy = ref(false)
const navigating = ref(false)
const loaded = ref(false)
const readOnly = ref(true)
const pointIdFilter = ref<string | undefined>(undefined)
const validPointId = computed(() => /^[1-9]\d*$/.test(pointIdFilter.value ?? '') ? pointIdFilter.value! : null)
const activePointName = computed(() => points.value.find(point => point.id === validPointId.value)?.fullPath ?? '')
const canManage = computed(() => auth.user?.permissions?.includes('course:record:manage') ?? false)
const error = ref('')
const savedNotice = ref('')
const source = ref<EvaluationSourceSnapshot>()
const form = ref<RecordForm>(empty())
const mistake = computed(() => tab.value === 'MISTAKE')
const citations = computed(() => draft.value?.citations ?? current.value?.citations ?? [])
const api = computed(() => learningRecords(courseId.value))
const canManagePlan = computed(() => auth.user?.permissions?.includes('course:plan:manage') ?? false)
const canOpenPlanFromMistake = computed(() => !!current.value && current.value.type === 'MISTAKE' && !readOnly.value && canManagePlan.value)
let epoch = 0
let pendingSourceTaskId: string | null = null

function parseRecordTab(value: unknown): RecordForm['type'] {
  return readId(value).toUpperCase() === 'MISTAKE' ? 'MISTAKE' : 'NOTE'
}

function parsePointFilter(query?: Record<string, unknown>): string | undefined {
  if (!query || !Object.prototype.hasOwnProperty.call(query, 'pointId'))
    return undefined
  const raw = query.pointId
  if (raw === undefined || raw === null)
    return undefined
  const value = Array.isArray(raw) ? raw[0] : raw
  return readId(value)
}

function empty(): RecordForm {
  return {
    type: tab.value,
    title: '',
    body: '',
    pointId: !readOnly.value ? validPointId.value : null,
    wrongAnswer: '',
    analysis: '',
  }
}

function close() {
  current.value = undefined
  draft.value = undefined
  form.value = empty()
  editing.value = false
  source.value = undefined
  savedNotice.value = ''
}

function clear() {
  epoch++
  generating.value = false
  busy.value = false
  loaded.value = false
  rows.value = []
  points.value = []
  readOnly.value = true
  error.value = ''
  pendingSourceTaskId = null
  close()
}

const visible = useCoursePage(null, (id, _resource, query) => {
  clear()
  courseId.value = id
  pointIdFilter.value = parsePointFilter(query)
  tab.value = parseRecordTab(query?.tab)
  form.value = empty()
  if (readId(query?.compose) === '1') {
    pendingSourceTaskId = readId(query?.sourceTaskId)
    tab.value = 'MISTAKE'
    form.value = empty()
  }
}, refresh, clear, { queryKeys: ['tab', 'sourceTaskId', 'compose', 'pointId'] })
watch([() => auth.sessionId, () => auth.user?.id, () => auth.isAuthenticated], clear, { flush: 'sync' })

function flatten(nodes: MobileKnowledgeTreeNode[]): MobileKnowledgeTreeNode[] {
  return nodes.flatMap(node => node.nodeType === 'POINT' ? [node] : flatten(node.children))
}

function isAccessLoss(e: unknown) {
  const code = (e as { code?: number })?.code
  return code === 401 || code === 403 || code === 404
}

function fail(e: unknown) {
  const code = (e as { code?: number })?.code
  if (isAccessLoss(e))
    clear()
  if (code && code >= 400401 && code <= 400405) {
    draft.value = undefined
    if (current.value) {
      current.value.generated = undefined
      current.value.citations = []
    }
  }
  error.value = errorMessage(e)
}

function isUsableSourceDetail(detail: MobileTaskDetail, taskId: string) {
  return detail.courseId === courseId.value
    && detail.id === taskId
    && detail.readOnly === false
    && detail.completionMode === 'SUBMISSION'
    && !detail.updatedAfterPublish
    && !!detail.evaluation
}

function takeSourceSnapshot(detail: MobileTaskDetail): EvaluationSourceSnapshot {
  return {
    taskId: detail.id,
    taskVersion: detail.taskVersion,
    publishedAt: detail.evaluation?.publishedAt ?? null,
    updatedAt: detail.evaluation?.updatedAt ?? null,
  }
}

function sourceStillValid(detail: MobileTaskDetail, snapshot: EvaluationSourceSnapshot) {
  return isUsableSourceDetail(detail, snapshot.taskId)
    && detail.taskVersion === snapshot.taskVersion
    && detail.evaluation?.publishedAt === snapshot.publishedAt
    && detail.evaluation?.updatedAt === snapshot.updatedAt
}

async function openSourceMistake(taskId: string) {
  if (!/^[1-9]\d*$/.test(taskId) || !auth.user?.permissions?.includes('course:record:manage') || readOnly.value) {
    if (!error.value)
      error.value = SOURCE_INVALID_MESSAGE
    return
  }
  if (busy.value || editing.value || current.value)
    return
  busy.value = true
  error.value = ''
  const token = epoch
  try {
    const detail = await fetchMobileTaskDetailApi(courseId.value, taskId)
    if (token !== epoch || !visible())
      return
    if (!isUsableSourceDetail(detail, taskId)) {
      error.value = SOURCE_INVALID_MESSAGE
      return
    }
    source.value = takeSourceSnapshot(detail)
    tab.value = 'MISTAKE'
    current.value = undefined
    draft.value = undefined
    savedNotice.value = ''
    form.value = {
      type: 'MISTAKE',
      title: detail.title.slice(0, 120),
      body: '',
      pointId: null,
      wrongAnswer: '',
      analysis: '',
    }
    editing.value = true
  }
  catch (e) {
    if (token !== epoch)
      return
    if (isAccessLoss(e))
      fail(e)
    else
      error.value = SOURCE_INVALID_MESSAGE
  }
  finally {
    if (token === epoch)
      busy.value = false
  }
}

async function refresh() {
  const requestedSource = pendingSourceTaskId
  pendingSourceTaskId = null
  clear()
  const token = epoch
  await run(() => api.value.list(pointIdFilter.value), (records) => {
    rows.value = records.items
    readOnly.value = records.readOnly
    loaded.value = true
  }, true)
  if (token !== epoch || error.value || !visible())
    return
  const treeRequest = auth.user?.permissions?.includes('course:knowledge:list')
    ? fetchMobileKnowledgeTreeApi(courseId.value).catch(() => undefined)
    : Promise.resolve(undefined)
  if (requestedSource !== null && token === epoch && visible())
    await openSourceMistake(requestedSource)
  const tree = await treeRequest
  if (tree && token === epoch && visible())
    points.value = flatten(tree.nodes)
}

async function openRecord(row?: RecordSummary) {
  if (busy.value)
    return
  savedNotice.value = ''
  if (!row) {
    if (!readOnly.value && canManage.value)
      populate()
    return
  }
  // Recheck sources and ownership when opening a previously loaded list item.
  await run(() => api.value.get(row.id), populate, true)
}

function populate(row?: LearningRecord) {
  if (row)
    tab.value = row.type
  current.value = row
  form.value = row ? { type: row.type, body: row.body, title: row.title, pointId: row.pointId, wrongAnswer: row.wrongAnswer ?? '', analysis: row.analysis ?? '' } : empty()
  editing.value = true
  error.value = ''
}

const dirty = computed(() => {
  const saved = current.value
  return !saved || (['title', 'body', 'wrongAnswer', 'analysis', 'pointId'] as const).some(key => (form.value[key] ?? '') !== (saved[key] ?? ''))
})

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

async function verifySourceBeforeSave(snapshot: EvaluationSourceSnapshot) {
  busy.value = true
  error.value = ''
  const token = epoch
  try {
    const detail = await fetchMobileTaskDetailApi(courseId.value, snapshot.taskId)
    if (token !== epoch || !visible())
      return false
    if (!sourceStillValid(detail, snapshot)) {
      source.value = undefined
      error.value = SOURCE_CHANGED_MESSAGE
      return false
    }
    return true
  }
  catch (e) {
    if (token !== epoch)
      return false
    if (isAccessLoss(e)) {
      fail(e)
    }
    else {
      source.value = undefined
      error.value = SOURCE_CHANGED_MESSAGE
    }
    return false
  }
  finally {
    if (token === epoch)
      busy.value = false
  }
}

async function save() {
  if (busy.value || readOnly.value)
    return
  if (!form.value.title.trim() || !form.value.body.trim() || (mistake.value && !form.value.wrongAnswer?.trim())) {
    error.value = '请填写标题、正文和错题的错误作答'
    return
  }
  const activeSource = source.value
  if (activeSource && !(await verifySourceBeforeSave(activeSource)))
    return
  await run(() => api.value.save(form.value, current.value), (row) => {
    const { id, type, title, body } = row
    const summary = { id, type, title, body: body.slice(0, 80) }
    const matchesFilter = pointIdFilter.value === undefined || row.pointId === pointIdFilter.value
    rows.value = matchesFilter
      ? [summary, ...rows.value.filter(item => item.id !== id)]
      : rows.value.filter(item => item.id !== id)
    populate(row)
    if (activeSource) {
      source.value = undefined
      savedNotice.value = SOURCE_SAVED_MESSAGE
    }
  })
}

async function clearPointFilter() {
  if (pointIdFilter.value === undefined || busy.value)
    return
  const nextQuery = { ...route.query }
  delete nextQuery.pointId
  nextQuery.tab = tab.value
  pointIdFilter.value = undefined
  void router.replace({ path: routePath, query: nextQuery })
  await refresh()
}

async function remove() {
  const row = current.value
  const token = epoch
  if (!row || !(await uni.showModal({ title: '删除这条学习记录？', content: '删除后无法恢复。' })).confirm || token !== epoch)
    return
  await run(() => api.value.remove(row.id, row.version), () => {
    rows.value = rows.value.filter(item => item.id !== row.id)
    close()
  })
}

function openStudyPlan() {
  if (!canOpenPlanFromMistake.value || navigating.value)
    return
  navigating.value = true
  uni.navigateTo({
    url: `/pages/course/study-plan?courseId=${encodeURIComponent(courseId.value)}`,
    complete: () => {
      navigating.value = false
    },
  })
}

async function generate() {
  const row = current.value
  if (!row || dirty.value)
    return
  const token = epoch
  const content = mistake.value ? '将题目和错误作答发送给模型，结合本课可见资料分析。' : '将标题和正文发送给模型，仅整理这次笔记。'
  const consent = await uni.showModal({ title: '授权本次 AI 处理？', content: `${content}预览不会改动原文。`, confirmText: '授权生成' })
  if (!consent.confirm || token !== epoch || !visible() || busy.value || current.value !== row)
    return
  generating.value = true
  draft.value = undefined
  row.generated = undefined
  row.citations = []
  await run(() => api.value.generate(row.id, row.version), (preview) => {
    draft.value = preview
  })
  if (token === epoch)
    generating.value = false
}

async function decide(accept: boolean) {
  const preview = draft.value
  const row = current.value
  if (!preview || !row)
    return
  if (accept) {
    await run(() => api.value.confirm(preview.id, row.version, preview.text), () => void refresh())
    return
  }
  const token = epoch
  await run(async () => {
    await api.value.reject(preview.id)
    if (token !== epoch || !visible())
      return
    draft.value = undefined
    return api.value.get(row.id)
  }, populate)
}

function choosePoint(event: { detail: { value: string | number } }) {
  form.value.pointId = points.value[Number(event.detail.value) - 1]?.id ?? null
}
</script>

<template>
  <view class="p-4 text-14px text-[#17211f]">
    <view v-if="error" class="mb-3 text-[#a23c26]" role="alert" data-testid="records-error">
      {{ error }}
    </view>
    <view v-if="savedNotice" class="mb-3 rounded-10px bg-[#edf7f2] p-3 text-12px text-[#1f5e5b]" role="status" data-testid="record-saved-notice">
      {{ savedNotice }}
    </view>
    <view v-if="loaded && readOnly && !busy && !error" class="mb-3 rounded-10px bg-[#f7f8f6] p-3 text-12px text-[#5a6663]" data-testid="records-readonly">
      当前课程已归档或不可编辑，学习记录仅可查看。
    </view>
    <template v-if="!editing">
      <view v-if="pointIdFilter !== undefined" class="mb-3 flex items-center justify-between gap-2 rounded-10px bg-[#e4eeeb] px-3 py-2 text-12px text-[#1f5e5b]" data-testid="records-point-filter">
        <text class="min-w-0 flex-1 truncate">
          知识点筛选：{{ activePointName || '指定知识点' }}
        </text>
        <button size="mini" data-testid="records-clear-point-filter" @click="clearPointFilter">
          清除筛选
        </button>
      </view>
      <view class="mb-4 flex gap-2">
        <button v-for="item in tabs" :key="item.type" :data-testid="`records-${item.type}`" class="flex-1" :class="{ selected: tab === item.type }" @click="tab = item.type">
          {{ item.label }}
        </button>
      </view>
      <view class="mb-4 flex items-center justify-between">
        <text class="text-[#5a6663]">仅自己可见 · {{ visibleRows.length }} 条</text>
        <button v-if="error" size="mini" data-testid="records-refresh" @click="refresh">
          刷新
        </button>
        <button v-if="!readOnly && canManage" size="mini" class="selected" data-testid="record-new" @click="openRecord()">
          ＋ 新建{{ mistake ? '错题' : '笔记' }}
        </button>
      </view>
      <view v-if="!visibleRows.length && !error" class="ll-card p-6 text-center text-[#5a6663]" data-testid="records-empty">
        {{ busy ? '加载中…' : pointIdFilter !== undefined ? '当前知识点下暂无记录' : '暂无记录' }}
      </view>
      <button v-for="row in visibleRows" :key="row.id" class="ll-card mb-3 w-full p-4 text-left" :data-testid="`record-${row.id}`" @click="openRecord(row)">
        <view class="truncate font-600">
          {{ row.title }}
        </view>
        <view class="truncate text-13px text-[#5a6663]">
          {{ row.body }}
        </view>
      </button>
    </template>
    <view v-else class="ll-card flex flex-col gap-3 p-4">
      <view class="flex items-center justify-between">
        <text class="font-600">{{ mistake ? '错题' : '笔记' }} · 仅自己可见</text>
        <button size="mini" :disabled="busy" data-testid="record-close" @click="close">
          {{ source && !current ? '取消' : '返回列表' }}
        </button>
      </view>
      <view v-if="source && !current" class="rounded-10px bg-[#edf7f2] p-3 text-12px" data-testid="record-source-banner">
        <view class="text-[#1f5e5b] font-600">
          来自本人已发布评价
        </view>
        <view class="mt-1 text-[#5a6663] leading-relaxed">
          请自行填写题目、错误作答和分析；不会复制作答或评价内容，保存后仅本人可见，不建立评价来源关联。
        </view>
      </view>
      <wd-input v-model="form.title" placeholder="标题" :maxlength="120" :readonly="readOnly || !!draft || busy" data-testid="record-title" />
      <picker :disabled="readOnly || !!draft || busy" :range="['不关联知识点', ...points.map(p => p.fullPath)]" :value="points.findIndex(p => p.id === form.pointId) + 1" data-testid="record-point" @change="choosePoint">
        <view class="py-2 text-[#176956]">
          {{ points.find(p => p.id === form.pointId)?.fullPath ?? (form.pointId ? '原知识点不可用' : '不关联知识点') }} ▾
        </view>
      </picker>
      <text>{{ mistake ? '题目' : '笔记正文' }}</text>
      <wd-textarea v-model="form.body" auto-height show-word-limit :maxlength="5000" :readonly="readOnly || !!draft || busy" data-testid="record-body" />
      <template v-if="mistake">
        <text>错误作答</text>
        <wd-textarea v-model="form.wrongAnswer" auto-height :maxlength="5000" :readonly="readOnly || !!draft || busy" data-testid="record-wrong" />
        <text>我的分析（可选）</text>
        <wd-textarea v-model="form.analysis" auto-height :maxlength="5000" :readonly="readOnly || !!draft || busy" data-testid="record-analysis" />
      </template>
      <view v-if="generating" role="status" data-testid="record-generating">
        正在生成建议，请稍候…
      </view>
      <view :class="draft ? 'preview-panel' : 'contents'" :role="draft ? 'dialog' : undefined">
        <view v-if="draft" class="rounded-3 bg-[#edf7f2] p-3">
          <view v-if="error" role="alert">
            {{ error }}
          </view>
          <view class="mb-2 font-600">
            AI 建议 · 可编辑
          </view>
          <wd-textarea v-model="draft.text" auto-height :maxlength="5000" :readonly="busy" data-testid="record-preview" />
          <text class="text-12px">采纳后单独保存，保留手写原文，仅自己可见。</text>
        </view>
        <view v-else-if="current?.generated" class="whitespace-pre-wrap rounded-3 bg-[#edf7f2] p-3">
          <view class="font-600">
            已采纳的 AI 内容
          </view>{{ current.generated }}
        </view>
        <view v-for="(citation, index) in citations" :key="index" class="border-l-3 border-[#67a996] pl-3 text-13px text-[#465851]">
          <view class="font-600">
            {{ citation.materialName }} · {{ citation.location }}
          </view>{{ citation.snippet }}
        </view>
        <template v-if="!readOnly">
          <template v-if="draft">
            <button class="selected" :disabled="busy || !draft.text.trim()" data-testid="record-confirm" @click="decide(true)">
              采纳并保存
            </button>
            <button :disabled="busy" data-testid="record-reject" @click="decide(false)">
              拒绝建议
            </button>
          </template>
          <template v-else>
            <text v-if="dirty && current">如已采纳 AI 内容，保存修改后将移除该内容。</text>
            <button class="selected" :disabled="busy || !dirty" data-testid="record-save" @click="save">
              保存原文
            </button>
            <button v-if="current" :disabled="busy" data-testid="record-delete" @click="remove">
              删除记录
            </button>
          </template>
          <button v-if="canOpenPlanFromMistake" :disabled="busy" data-testid="record-open-study-plan" @click="openStudyPlan">
            进入学习计划
          </button>
          <button v-if="current && auth.user?.permissions?.includes('course:agent:record:generate')" :disabled="busy || dirty" data-testid="record-generate" @click="generate">
            {{ generating ? '正在生成…' : draft ? '重新生成' : mistake ? 'AI 分析错题' : 'AI 整理笔记' }}
          </button>
        </template>
      </view>
    </view>
  </view>
</template>

<style scoped>
.preview-panel > * {
  flex-shrink: 0;
}
.preview-panel {
  position: fixed;
  z-index: 20;
  inset: auto 0 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 72vh;
  overflow-y: auto;
  padding: 16px 16px calc(16px + env(safe-area-inset-bottom));
  background: white;
  border-radius: 20px 20px 0 0;
  box-shadow: 0 -8px 32px #15342b26;
}
button {
  margin: 0;
  font-size: 14px;
}
.selected {
  color: white;
  background: #176956;
}
</style>

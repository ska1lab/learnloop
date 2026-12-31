<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  AlertTriangle,
  BarChart3,
  ClipboardList,
  Copy,
  History,
  Loader2,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Send,
  Sparkles,
  Trash2,
  Undo2,
} from 'lucide-vue-next'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import { copyCourseTaskApi, deleteCourseTaskDraftApi, fetchCourseTasksApi } from '@/api/courseTasks'
import TaskGenerationSheet from '@/components/courses/TaskGenerationSheet.vue'
import TaskHistoryDrawer from '@/components/courses/TaskHistoryDrawer.vue'
import TaskPublishPreviewDialog from '@/components/courses/TaskPublishPreviewDialog.vue'
import TaskStatusBadge from '@/components/courses/TaskStatusBadge.vue'
import TaskWithdrawDialog from '@/components/courses/TaskWithdrawDialog.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { usePermission } from '@/composables/usePermission'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import {
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  generateIdempotencyKey,
} from '@/types/course'
import { flattenKnowledgeTree, type KnowledgeTreeNode } from '@/types/courseKnowledge'
import {
  COURSE_TASK_REQUIREMENT_OPTIONS,
  COURSE_TASK_TYPE_OPTIONS,
  COURSE_TASK_WITHDRAWN_CODE,
  formatTaskCompletionMode,
  formatTaskPriority,
  formatTaskRequirement,
  formatTaskType,
  type CourseTaskDetail,
  type CourseTaskListItem,
  type CourseTaskRequirement,
  type CourseTaskStatus,
  type CourseTaskType,
} from '@/types/courseTask'
import { beijingMinuteToUtcIso, formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const route = useRoute()
const router = useRouter()
const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()

const courseId = computed(() => String(route.params.courseId ?? ''))
const course = computed(() => courseContext.currentCourse)
const isCourseWritable = computed(() => course.value?.status !== 'ARCHIVED')
const canCreate = computed(() => isCourseWritable.value && hasPermission('course:task:create'))
const canGenerateWithAgent = computed(
  () =>
    isCourseWritable.value &&
    hasPermission('course:agent:task:generate') &&
    hasPermission('course:task:create'),
)
const generationOpen = ref(false)

const statusTab = ref<CourseTaskStatus | ''>('')
const taskTypeFilter = ref<CourseTaskType | ''>('')
const requirementFilter = ref<CourseTaskRequirement | ''>('')
const pointIdFilter = ref('')
const dueFromBeijing = ref('')
const dueToBeijing = ref('')
const keyword = ref('')
const pageNo = ref(1)
const pageSize = 20

const items = ref<CourseTaskListItem[]>([])
const total = ref(0)
const knowledgeOptions = ref<KnowledgeTreeNode[]>([])
const knowledgeLoadError = ref('')
const loading = ref(false)
const error = ref('')
const actionError = ref('')
const actionMessage = ref('')
const confirmDeleteTask = ref<CourseTaskListItem | null>(null)
const deletingId = ref('')
const copyingId = ref('')
const previewTaskId = ref('')
const previewOpen = ref(false)
const historyOpen = ref(false)
const historyTaskId = ref('')
const withdrawOpen = ref(false)
const withdrawTarget = ref<CourseTaskListItem | null>(null)

let loadSeq = 0
let abortController: AbortController | null = null

const statusTabs: Array<{ value: CourseTaskStatus | ''; label: string }> = [
  { value: '', label: '全部任务' },
  { value: 'DRAFT', label: '草稿' },
  { value: 'PUBLISHED', label: '已发布' },
  { value: 'WITHDRAWN', label: '已撤回' },
]

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

function resetState() {
  abortController?.abort()
  abortController = null
  loadSeq += 1
  items.value = []
  total.value = 0
  knowledgeOptions.value = []
  knowledgeLoadError.value = ''
  error.value = ''
  actionError.value = ''
  actionMessage.value = ''
  confirmDeleteTask.value = null
  copyingId.value = ''
  historyOpen.value = false
  historyTaskId.value = ''
  withdrawOpen.value = false
  withdrawTarget.value = null
}

async function loadKnowledgeOptions(cid: string) {
  knowledgeLoadError.value = ''
  try {
    const tree = await fetchKnowledgeTreeApi(cid, { includeArchived: true })
    if (courseId.value !== cid) return
    knowledgeOptions.value = flattenKnowledgeTree(tree.nodes).filter((n) => n.nodeType === 'POINT')
  } catch (err) {
    if (courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    knowledgeOptions.value = []
    knowledgeLoadError.value =
      err instanceof Error && err.message ? err.message : '知识点筛选选项加载失败'
  }
}

async function loadTasks() {
  const cid = courseId.value
  if (!cid) return
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++loadSeq
  loading.value = true
  error.value = ''

  const dueFromUtc = dueFromBeijing.value ? beijingMinuteToUtcIso(dueFromBeijing.value) : null
  const dueToUtc = dueToBeijing.value ? beijingMinuteToUtcIso(dueToBeijing.value) : null
  if (dueFromUtc && dueToUtc && dueFromUtc > dueToUtc) {
    error.value = '截止时间筛选起点不能晚于终点'
    loading.value = false
    return
  }

  try {
    const result = await fetchCourseTasksApi(
      cid,
      {
        pageNo: pageNo.value,
        pageSize,
        status: statusTab.value,
        taskType: taskTypeFilter.value,
        requirement: requirementFilter.value,
        pointId: pointIdFilter.value || undefined,
        dueFrom: dueFromUtc ?? undefined,
        dueTo: dueToUtc ?? undefined,
        keyword: keyword.value || undefined,
      },
      controller.signal,
    )
    if (seq !== loadSeq || courseId.value !== cid) return
    items.value = result.list
    total.value = result.total
  } catch (err) {
    if (seq !== loadSeq || courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    items.value = []
    total.value = 0
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    error.value = err instanceof Error && err.message ? err.message : '加载教学任务列表失败'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function applyFilters() {
  pageNo.value = 1
  loadTasks()
}

function selectStatusTab(next: CourseTaskStatus | '') {
  if (statusTab.value === next) return
  statusTab.value = next
  pageNo.value = 1
  loadTasks()
}

function resetFilters() {
  taskTypeFilter.value = ''
  requirementFilter.value = ''
  pointIdFilter.value = ''
  dueFromBeijing.value = ''
  dueToBeijing.value = ''
  keyword.value = ''
  pageNo.value = 1
  loadTasks()
}

function openPreview(taskId: string) {
  previewTaskId.value = taskId
  previewOpen.value = true
}

function goCreate() {
  router.push({ name: ROUTE_NAMES.courseTaskNew, params: { courseId: courseId.value } })
}

function goEdit(taskId: string) {
  router.push({
    name: ROUTE_NAMES.courseTaskEdit,
    params: { courseId: courseId.value, taskId },
  })
}

function handleAgentCreated(task: CourseTaskDetail) {
  if (!task?.id) return
  actionError.value = ''
  actionMessage.value = `已确认创建任务草稿「${task.title || '未命名草稿'}」（来源 ${task.source}）；请补齐字段后另行发布。`
  goEdit(task.id)
}

function goProgress(taskId: string) {
  router.push({
    name: ROUTE_NAMES.courseTaskProgress,
    params: { courseId: courseId.value, taskId },
  })
}

function openHistory(taskId: string) {
  historyTaskId.value = taskId
  historyOpen.value = true
}

function openWithdraw(task: CourseTaskListItem) {
  withdrawTarget.value = task
  withdrawOpen.value = true
}

function handleWithdrawn(detail: CourseTaskDetail) {
  withdrawOpen.value = false
  withdrawTarget.value = null
  actionError.value = ''
  actionMessage.value = `任务「${detail.title || '未命名任务'}」已撤回（v${detail.version}），学生端将立即不可见；教师仍可查看进度与变更记录，如需重新发布请复制为新草稿。`
  void loadTasks()
}

function handleWithdrawConflict(message: string) {
  withdrawOpen.value = false
  withdrawTarget.value = null
  actionError.value = message
  const cid = courseId.value
  if (cid) {
    courseContext.loadCourse(cid)
  }
  void loadTasks()
}

async function executeCopy(item: CourseTaskListItem) {
  if (copyingId.value) return
  const cid = courseId.value
  if (!cid) return
  copyingId.value = item.id
  actionError.value = ''
  actionMessage.value = ''
  try {
    const copied = await copyCourseTaskApi(cid, item.id, generateIdempotencyKey())
    if (courseId.value !== cid) return
    actionMessage.value = `已复制为新草稿「${copied.title || '未命名草稿'}」（v${copied.version}）；未继承原任务的分配、进度与变更记录，请进入新草稿核对后重新发布。`
    await loadTasks()
  } catch (err) {
    if (courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    if (isApiError(err) && err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      actionError.value = err.message || '任务版本已变更，已刷新列表，请核对后重试。'
      await loadTasks()
    } else if (isApiError(err) && err.businessCode === COURSE_TASK_WITHDRAWN_CODE) {
      actionError.value = err.message || '任务状态已变更，已刷新列表，请核对后重试。'
      await loadTasks()
    } else if (isApiError(err) && err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      actionError.value = err.message || '课程状态已变更，当前不可复制任务。'
      courseContext.loadCourse(cid)
      await loadTasks()
    } else {
      actionError.value =
        err instanceof Error && err.message ? err.message : '复制任务失败，请稍后重试'
    }
  } finally {
    copyingId.value = ''
  }
}

async function executeDelete() {
  const target = confirmDeleteTask.value
  if (!target || deletingId.value) return
  const cid = courseId.value
  deletingId.value = target.id
  actionError.value = ''
  try {
    await deleteCourseTaskDraftApi(cid, target.id, target.version)
    if (courseId.value !== cid) return
    confirmDeleteTask.value = null
    if (items.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadTasks()
  } catch (err) {
    if (courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'forbidden') {
      actionError.value = err.message || '仅仍有授课资格的创建者或课程负责人可删除草稿。'
    } else if (isApiError(err) && err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      actionError.value = err.message || '任务已被其他教师修改，请刷新后重试。'
      await loadTasks()
    } else if (isApiError(err) && err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      actionError.value = err.message || '课程状态已变更，当前不可删除。'
      courseContext.loadCourse(cid)
    } else {
      actionError.value = err instanceof Error && err.message ? err.message : '删除草稿失败'
    }
    confirmDeleteTask.value = null
  } finally {
    deletingId.value = ''
  }
}

function parseTaskStatusQuery(raw: unknown): CourseTaskStatus | '' {
  if (typeof raw !== 'string') return ''
  const normalized = raw.trim().toUpperCase()
  return normalized === 'DRAFT' || normalized === 'PUBLISHED' || normalized === 'WITHDRAWN'
    ? normalized
    : ''
}

watch(
  courseId,
  (nextId) => {
    resetState()
    if (!nextId) return
    statusTab.value = parseTaskStatusQuery(route.query.status)
    taskTypeFilter.value = ''
    requirementFilter.value = ''
    pointIdFilter.value = ''
    dueFromBeijing.value = ''
    dueToBeijing.value = ''
    keyword.value = ''
    pageNo.value = 1
    loadKnowledgeOptions(nextId)
    loadTasks()
  },
  { immediate: true },
)

watch(
  () => route.query.status,
  (raw) => {
    if (!courseId.value || raw === undefined) return
    const nextStatus = parseTaskStatusQuery(raw)
    if (nextStatus === statusTab.value) return
    statusTab.value = nextStatus
    pageNo.value = 1
    loadTasks()
  },
)

onBeforeUnmount(() => {
  abortController?.abort()
  loadSeq += 1
})
</script>

<template>
  <Card data-testid="course-tasks-view">
    <CardHeader class="flex flex-col gap-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
          <CardTitle class="flex items-center gap-2 text-lg">
            <ClipboardList class="size-4 text-primary" />
            <span>教学任务</span>
          </CardTitle>
          <CardDescription>
            五类学习活动均采用学生自主标记完成；草稿支持教师团队协作编辑。已发布任务仅可纠错、补充、调整时长/优先级或延期，不可改类型、必做要求或知识点；可撤回或复制为新草稿（不继承分配与进度）。
          </CardDescription>
        </div>
        <div class="flex items-center gap-2">
          <Button type="button" variant="outline" size="sm" :disabled="loading" @click="loadTasks">
            <RefreshCw :class="loading ? 'animate-spin' : ''" />
            <span>刷新</span>
          </Button>
          <Button
            v-if="canGenerateWithAgent"
            type="button"
            variant="outline"
            size="sm"
            data-testid="task-ai-generate-btn"
            @click="generationOpen = true"
          >
            <Sparkles />
            <span>AI 生成任务</span>
          </Button>
          <Button
            v-if="canCreate"
            type="button"
            size="sm"
            data-testid="create-task-btn"
            @click="goCreate"
          >
            <Plus />
            <span>新建任务草稿</span>
          </Button>
        </div>
      </div>

      <!-- Status tabs -->
      <div class="flex flex-wrap items-center gap-1 rounded-lg bg-muted/50 p-1">
        <button
          v-for="tab in statusTabs"
          :key="tab.value || 'ALL'"
          type="button"
          :data-testid="`task-status-tab-${tab.value || 'ALL'}`"
          :class="[
            'rounded-md px-3 py-1.5 text-xs font-medium transition-colors',
            statusTab === tab.value
              ? 'bg-background text-foreground shadow-xs'
              : 'text-muted-foreground hover:text-foreground',
          ]"
          @click="selectStatusTab(tab.value)"
        >
          {{ tab.label }}
        </button>
      </div>

      <!-- Filters -->
      <form class="flex flex-wrap items-center gap-2" @submit.prevent="applyFilters">
        <div class="relative min-w-[200px] flex-1">
          <Search
            class="pointer-events-none absolute left-2.5 top-2.5 size-3.5 text-muted-foreground"
          />
          <Input
            v-model="keyword"
            placeholder="搜索任务标题..."
            class="h-8 pl-8 text-xs"
            data-testid="task-search-input"
          />
        </div>
        <select
          v-model="taskTypeFilter"
          class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
          aria-label="按任务类型筛选"
          data-testid="task-type-filter"
          @change="applyFilters"
        >
          <option value="">全部类型</option>
          <option v-for="opt in COURSE_TASK_TYPE_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <select
          v-model="requirementFilter"
          class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
          aria-label="按完成要求筛选"
          data-testid="task-req-filter"
          @change="applyFilters"
        >
          <option value="">必做 / 选做</option>
          <option
            v-for="opt in COURSE_TASK_REQUIREMENT_OPTIONS"
            :key="opt.value"
            :value="opt.value"
          >
            {{ opt.label }}
          </option>
        </select>
        <select
          v-model="pointIdFilter"
          class="h-8 max-w-[220px] rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
          aria-label="按关联知识点筛选"
          data-testid="task-kp-filter"
          @change="applyFilters"
        >
          <option value="">全部知识点</option>
          <option v-for="kp in knowledgeOptions" :key="kp.id" :value="kp.id">
            {{ kp.fullPath }}{{ kp.status === 'ARCHIVED' ? '（已停用）' : '' }}
          </option>
        </select>
        <Input
          v-model="dueFromBeijing"
          type="datetime-local"
          aria-label="截止时间起点（北京时间）"
          class="h-8 w-auto text-xs"
          data-testid="task-due-from-filter"
          @change="applyFilters"
        />
        <span class="text-xs text-muted-foreground">至</span>
        <Input
          v-model="dueToBeijing"
          type="datetime-local"
          aria-label="截止时间终点（北京时间）"
          class="h-8 w-auto text-xs"
          data-testid="task-due-to-filter"
          @change="applyFilters"
        />
        <Button type="submit" variant="outline" size="sm" class="h-8 text-xs">筛选</Button>
        <Button type="button" variant="ghost" size="sm" class="h-8 text-xs" @click="resetFilters">
          重置
        </Button>
      </form>
      <div
        v-if="knowledgeLoadError"
        class="flex flex-wrap items-center justify-between gap-2 rounded-md border border-amber-500/40 bg-amber-500/10 px-3 py-1.5 text-xs text-amber-900 dark:text-amber-200"
        data-testid="task-kp-filter-error"
      >
        <span>知识点筛选项加载失败：{{ knowledgeLoadError }}</span>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-6 px-2 text-xs"
          @click="loadKnowledgeOptions(courseId)"
        >
          重试
        </Button>
      </div>
    </CardHeader>

    <CardContent class="flex flex-col gap-4">
      <Alert v-if="actionError" variant="destructive" data-testid="tasks-action-error">
        <AlertCircle />
        <AlertTitle>操作未完成</AlertTitle>
        <AlertDescription>{{ actionError }}</AlertDescription>
      </Alert>

      <Alert v-if="actionMessage" data-testid="tasks-action-success">
        <AlertDescription>{{ actionMessage }}</AlertDescription>
      </Alert>

      <Alert v-if="error" variant="destructive" data-testid="tasks-load-error">
        <AlertCircle />
        <AlertTitle>加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ error }}</span>
          <Button variant="outline" size="sm" @click="loadTasks">重试</Button>
        </AlertDescription>
      </Alert>

      <!-- Delete draft inline confirmation -->
      <div
        v-if="confirmDeleteTask"
        class="rounded-lg border border-destructive/40 bg-destructive/5 p-4 text-sm"
        data-testid="task-delete-confirm"
      >
        <p class="font-medium text-foreground">
          确认逻辑删除草稿「{{ confirmDeleteTask.title || '未命名草稿' }}」？
        </p>
        <p class="mt-1 text-xs text-muted-foreground">
          删除后将释放其关联知识点的删除保护，且不可恢复。
        </p>
        <div class="mt-3 flex items-center gap-2">
          <Button
            type="button"
            variant="destructive"
            size="sm"
            :disabled="Boolean(deletingId)"
            data-testid="confirm-delete-task-btn"
            @click="executeDelete"
          >
            <Loader2 v-if="deletingId" class="animate-spin" />
            <span>{{ deletingId ? '删除中...' : '确认删除' }}</span>
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="Boolean(deletingId)"
            @click="confirmDeleteTask = null"
          >
            取消
          </Button>
        </div>
      </div>

      <!-- Loading -->
      <div v-if="loading && items.length === 0" class="space-y-2" data-testid="tasks-loading">
        <div v-for="i in 3" :key="i" class="h-14 animate-pulse rounded-lg bg-muted/50" />
      </div>

      <!-- Empty -->
      <div
        v-else-if="!error && items.length === 0"
        class="rounded-lg border border-dashed border-border py-12 text-center"
        data-testid="tasks-empty"
      >
        <ClipboardList class="mx-auto size-8 text-muted-foreground/60" />
        <p class="mt-2 text-sm font-medium text-foreground">暂无符合条件的教学任务</p>
        <p class="mt-1 text-xs text-muted-foreground">
          {{
            canCreate
              ? '点击上方“新建任务草稿”开始与教学团队协作起草。'
              : '当前课程暂未发布教学任务。'
          }}
        </p>
      </div>

      <!-- Table -->
      <div v-else class="overflow-x-auto rounded-lg border border-border">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-border bg-muted/40 text-muted-foreground">
            <tr>
              <th class="px-3.5 py-2.5 font-medium">任务标题与知识点</th>
              <th class="px-3 py-2.5 font-medium">类型 / 要求</th>
              <th class="px-3 py-2.5 font-medium">状态</th>
              <th class="px-3 py-2.5 font-medium">截止时间</th>
              <th class="px-3 py-2.5 font-medium">协作记录</th>
              <th class="px-3.5 py-2.5 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-border">
            <tr
              v-for="item in items"
              :key="item.id"
              :data-testid="`task-row-${item.id}`"
              class="hover:bg-muted/25"
            >
              <td class="px-3.5 py-3">
                <div class="flex flex-col gap-1">
                  <button
                    type="button"
                    class="w-fit text-left text-sm font-medium text-foreground hover:text-primary"
                    @click="goEdit(item.id)"
                  >
                    {{ item.title || '未命名草稿' }}
                  </button>
                  <div class="flex flex-wrap items-center gap-1">
                    <span
                      v-if="item.knowledgePointCount === 0"
                      class="text-[11px] text-muted-foreground"
                    >
                      暂未关联知识点
                    </span>
                    <Badge
                      v-for="kp in item.knowledgePoints.slice(0, 3)"
                      :key="kp.id"
                      :variant="kp.status === 'ARCHIVED' ? 'secondary' : 'outline'"
                      class="h-4 px-1.5 text-[10px]"
                    >
                      {{ kp.name }}{{ kp.status === 'ARCHIVED' ? '（停用）' : '' }}
                    </Badge>
                    <span
                      v-if="item.knowledgePointCount > 3"
                      class="text-[10px] text-muted-foreground"
                    >
                      等 {{ item.knowledgePointCount }} 个
                    </span>
                    <span
                      v-if="item.hasArchivedKnowledgePoint && item.status === 'DRAFT'"
                      class="inline-flex items-center gap-0.5 text-[10px] text-amber-700 dark:text-amber-300"
                    >
                      <AlertTriangle class="size-3" />
                      含停用点
                    </span>
                  </div>
                </div>
              </td>
              <td class="px-3 py-3 whitespace-nowrap">
                <div class="flex flex-col gap-1">
                  <span>{{ formatTaskType(item.taskType) }}</span>
                  <div class="flex items-center gap-1">
                    <Badge
                      :variant="item.requirement === 'OPTIONAL' ? 'secondary' : 'outline'"
                      class="h-4 px-1.5 text-[10px]"
                    >
                      {{ formatTaskRequirement(item.requirement) }}
                    </Badge>
                    <Badge
                      :variant="item.completionMode === 'SUBMISSION' ? 'default' : 'outline'"
                      class="h-4 px-1.5 text-[10px]"
                      :data-testid="`completion-mode-${item.id}`"
                    >
                      {{ formatTaskCompletionMode(item.completionMode) }}
                    </Badge>
                    <span class="text-[10px] text-muted-foreground">
                      {{ formatTaskPriority(item.priority) }}
                    </span>
                  </div>
                </div>
              </td>
              <td class="px-3 py-3 whitespace-nowrap">
                <div class="flex flex-col items-start gap-1">
                  <TaskStatusBadge :status="item.status" />
                  <span class="text-[10px] text-muted-foreground">
                    v{{ item.version }}
                    <template v-if="item.status === 'PUBLISHED'">
                      · 已分配 {{ item.assignedCount }} 人</template
                    >
                  </span>
                </div>
              </td>
              <td class="px-3 py-3 whitespace-nowrap text-muted-foreground">
                {{ formatUtcToBeijingMinute(item.dueAt) }}
              </td>
              <td class="px-3 py-3 whitespace-nowrap text-muted-foreground">
                <div class="flex flex-col gap-0.5 text-[11px]">
                  <span>创建：{{ item.createdBy?.realName || '—' }}</span>
                  <span>修改：{{ item.updatedBy?.realName || '—' }}</span>
                  <span v-if="item.publishedBy">发布：{{ item.publishedBy.realName }}</span>
                </div>
              </td>
              <td class="px-3.5 py-3 text-right whitespace-nowrap">
                <div class="inline-flex flex-wrap items-center justify-end gap-1">
                  <Button
                    v-if="
                      item.status === 'DRAFT' &&
                      item.allowedActions.publish &&
                      hasPermission('course:task:publish')
                    "
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 px-2 text-xs"
                    :data-testid="`publish-task-btn-${item.id}`"
                    @click="openPreview(item.id)"
                  >
                    <Send class="size-3" />
                    <span>发布</span>
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 px-2 text-xs"
                    :disabled="item.status === 'DRAFT' && !item.allowedActions.edit"
                    :data-testid="`edit-task-btn-${item.id}`"
                    @click="goEdit(item.id)"
                  >
                    <Pencil class="size-3" />
                    <span>{{
                      item.status === 'DRAFT' && item.allowedActions.edit
                        ? '编辑'
                        : item.status === 'PUBLISHED' && item.allowedActions.edit
                          ? '纠错'
                          : '查看'
                    }}</span>
                  </Button>
                  <Button
                    v-if="
                      item.status === 'PUBLISHED' &&
                      item.allowedActions.withdraw &&
                      hasPermission('course:task:withdraw')
                    "
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 px-2 text-xs text-destructive hover:bg-destructive/10 hover:text-destructive"
                    :data-testid="`withdraw-task-btn-${item.id}`"
                    @click="openWithdraw(item)"
                  >
                    <Undo2 class="size-3" />
                    <span>撤回</span>
                  </Button>
                  <Button
                    v-if="item.allowedActions.copy && hasPermission('course:task:create')"
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 px-2 text-xs"
                    :disabled="Boolean(copyingId)"
                    :data-testid="`copy-task-btn-${item.id}`"
                    @click="executeCopy(item)"
                  >
                    <Loader2 v-if="copyingId === item.id" class="size-3 animate-spin" />
                    <Copy v-else class="size-3" />
                    <span>{{
                      copyingId === item.id
                        ? '复制中'
                        : item.status === 'WITHDRAWN'
                          ? '复制为新草稿'
                          : '复制'
                    }}</span>
                  </Button>
                  <Button
                    v-if="item.allowedActions.progress && hasPermission('course:task:progress')"
                    type="button"
                    variant="outline"
                    size="sm"
                    class="h-7 px-2 text-xs"
                    :data-testid="`progress-task-btn-${item.id}`"
                    @click="goProgress(item.id)"
                  >
                    <BarChart3 class="size-3" />
                    <span>进度</span>
                  </Button>
                  <Button
                    v-if="item.status === 'PUBLISHED' || item.status === 'WITHDRAWN'"
                    type="button"
                    variant="ghost"
                    size="sm"
                    class="h-7 px-2 text-xs"
                    :data-testid="`history-task-btn-${item.id}`"
                    @click="openHistory(item.id)"
                  >
                    <History class="size-3" />
                    <span>记录</span>
                  </Button>
                  <Button
                    v-if="item.allowedActions.delete && hasPermission('course:task:delete')"
                    type="button"
                    variant="ghost"
                    size="sm"
                    class="h-7 px-2 text-xs text-destructive hover:bg-destructive/10 hover:text-destructive"
                    :data-testid="`delete-task-btn-${item.id}`"
                    @click="confirmDeleteTask = item"
                  >
                    <Trash2 class="size-3" />
                  </Button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- Pagination -->
      <div
        v-if="total > pageSize"
        class="flex items-center justify-between text-xs text-muted-foreground"
      >
        <span>共 {{ total }} 条任务</span>
        <div class="flex items-center gap-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            class="h-7 text-xs"
            :disabled="pageNo <= 1"
            @click="
              () => {
                pageNo -= 1
                loadTasks()
              }
            "
          >
            上一页
          </Button>
          <span>{{ pageNo }} / {{ totalPages }}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            class="h-7 text-xs"
            :disabled="pageNo >= totalPages"
            @click="
              () => {
                pageNo += 1
                loadTasks()
              }
            "
          >
            下一页
          </Button>
        </div>
      </div>
    </CardContent>

    <TaskPublishPreviewDialog
      v-model:open="previewOpen"
      :course-id="courseId"
      :task-id="previewTaskId"
      @published="loadTasks"
      @conflict="loadTasks"
    />

    <TaskWithdrawDialog
      v-model:open="withdrawOpen"
      :course-id="courseId"
      :task="withdrawTarget"
      @withdrawn="handleWithdrawn"
      @conflict="handleWithdrawConflict"
    />

    <TaskGenerationSheet
      v-model:open="generationOpen"
      :course-id="courseId"
      :point-options="knowledgeOptions"
      @created="handleAgentCreated"
    />

    <TaskHistoryDrawer
      v-if="historyTaskId"
      v-model:open="historyOpen"
      :course-id="courseId"
      :task-id="historyTaskId"
    />
  </Card>
</template>

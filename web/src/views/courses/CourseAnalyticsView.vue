<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  AlertCircle,
  BarChart3,
  Download,
  Loader2,
  RefreshCw,
  ShieldAlert,
  ShieldX,
} from 'lucide-vue-next'
import {
  fetchCourseAnalyticsKnowledgePointsApi,
  fetchCourseAnalyticsOverviewApi,
  fetchCourseAnalyticsSnapshotsApi,
  fetchCourseAnalyticsStudentsApi,
  fetchCourseAnalyticsTasksApi,
} from '@/api/courseAnalytics'
import AnalyticsMetaBar from '@/components/courses/analytics/AnalyticsMetaBar.vue'
import AnalyticsSnapshotSelector from '@/components/courses/analytics/AnalyticsSnapshotSelector.vue'
import CourseAnalyticsExportDialog from '@/components/courses/analytics/CourseAnalyticsExportDialog.vue'
import CourseAnalyticsKnowledgePanel from '@/components/courses/analytics/CourseAnalyticsKnowledgePanel.vue'
import CourseAnalyticsOverviewPanel from '@/components/courses/analytics/CourseAnalyticsOverviewPanel.vue'
import CourseAnalyticsStudentDetailSheet from '@/components/courses/analytics/CourseAnalyticsStudentDetailSheet.vue'
import CourseAnalyticsStudentsPanel from '@/components/courses/analytics/CourseAnalyticsStudentsPanel.vue'
import CourseAnalyticsSummaryPanel from '@/components/courses/analytics/CourseAnalyticsSummaryPanel.vue'
import CourseAnalyticsTasksPanel from '@/components/courses/analytics/CourseAnalyticsTasksPanel.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { COURSE_STATUS_NOT_ALLOWED_CODE } from '@/types/course'
import {
  analyticsSourceLabel,
  COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE,
  COURSE_ANALYTICS_EXPORT_PERMISSION,
  COURSE_ANALYTICS_SOURCE_ARCHIVE,
  COURSE_ANALYTICS_SOURCE_LIVE,
  COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE,
  type AnalyticsMeta,
  type CourseAnalyticsKnowledgeList,
  type CourseAnalyticsOverview,
  type CourseAnalyticsSnapshotItem,
  type CourseAnalyticsStudentPage,
  type CourseAnalyticsStudentScope,
  type CourseAnalyticsTaskPage,
} from '@/types/courseAnalytics'
import type { CourseTaskRequirement } from '@/types/courseTask'
import { usePermission } from '@/composables/usePermission'
import { useCourseContextStore } from '@/stores/courseContext'
import { isApiError } from '@/utils/request'

type AnalyticsTab = 'overview' | 'tasks' | 'students' | 'knowledge' | 'summary'
type AnalyticsErrorKind =
  'batch_unavailable' | 'course_status' | 'service_unavailable' | 'other' | null

const route = useRoute()
const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()

const courseId = computed(() => String(route.params.courseId ?? ''))
const pageSize = 20

const tabs: Array<{ key: AnalyticsTab; label: string }> = [
  { key: 'overview', label: '课程概览' },
  { key: 'tasks', label: '任务分析' },
  { key: 'students', label: '学生分析' },
  { key: 'knowledge', label: '知识点分析' },
  { key: 'summary', label: '班级摘要' },
]

const activeTab = ref<AnalyticsTab>('overview')
const loading = ref(false)
const errorKind = ref<AnalyticsErrorKind>(null)
const errorMessage = ref('')

const overview = ref<CourseAnalyticsOverview | null>(null)
const taskPage = ref<CourseAnalyticsTaskPage | null>(null)
const studentPage = ref<CourseAnalyticsStudentPage | null>(null)
const knowledge = ref<CourseAnalyticsKnowledgeList | null>(null)

const snapshots = ref<CourseAnalyticsSnapshotItem[]>([])
const defaultSnapshotId = ref<string | null>(null)
const snapshotSelection = ref<string | null>(null)
const snapshotListLoaded = ref(false)
const snapshotLoadError = ref('')

const taskRequirement = ref<CourseTaskRequirement | ''>('')
const taskKeyword = ref('')
const taskPageNo = ref(1)

const studentScope = ref<CourseAnalyticsStudentScope>('CURRENT')
const studentKeyword = ref('')
const studentPageNo = ref(1)

const selectedUserId = ref<string | null>(null)
const studentViewMode = ref<'list' | 'attention'>('list')
const exportDialogOpen = ref(false)
const summaryRefreshKey = ref(0)

let loadSeq = 0
let abortController: AbortController | null = null
let snapshotSeq = 0
let snapshotAbortController: AbortController | null = null

const effectiveSnapshotId = computed(() => snapshotSelection.value ?? defaultSnapshotId.value)

const canExport = computed(
  () =>
    hasPermission(COURSE_ANALYTICS_EXPORT_PERMISSION) && hasPermission('course:analytics:query'),
)

const headerSourceLabel = computed(() => {
  const source = activeMeta.value?.source
  if (!source) return ''
  if (source === COURSE_ANALYTICS_SOURCE_LIVE) return '实时统计 LIVE'
  if (source === COURSE_ANALYTICS_SOURCE_ARCHIVE) return '归档冻结 ARCHIVE'
  if (source === COURSE_ANALYTICS_SOURCE_UPGRADE_BASELINE) return '升级时补建'
  return analyticsSourceLabel(source)
})

const activeMeta = computed<AnalyticsMeta | null>(() => {
  switch (activeTab.value) {
    case 'overview':
      return overview.value?.meta ?? null
    case 'tasks':
      return taskPage.value?.meta ?? null
    case 'students':
      return studentPage.value?.meta ?? null
    case 'knowledge':
      return knowledge.value?.meta ?? null
    default:
      return null
  }
})

const allowLiveSnapshot = computed(() => {
  if (!snapshotListLoaded.value || defaultSnapshotId.value !== null) return false
  if (snapshots.value.length > 0) return true
  return activeMeta.value?.source === COURSE_ANALYTICS_SOURCE_LIVE
})

const hasActiveData = computed(() => {
  switch (activeTab.value) {
    case 'overview':
      return overview.value !== null
    case 'tasks':
      return taskPage.value !== null
    case 'students':
      return studentPage.value !== null
    case 'knowledge':
      return knowledge.value !== null
    case 'summary':
      return true
    default:
      return false
  }
})

function clearData() {
  overview.value = null
  taskPage.value = null
  studentPage.value = null
  knowledge.value = null
}

function resetResult() {
  abortController?.abort()
  abortController = null
  loadSeq += 1
  loading.value = false
  errorKind.value = null
  errorMessage.value = ''
  clearData()
}

function resetSnapshots() {
  snapshotAbortController?.abort()
  snapshotAbortController = null
  snapshotSeq += 1
  snapshots.value = []
  defaultSnapshotId.value = null
  snapshotSelection.value = null
  snapshotListLoaded.value = false
  snapshotLoadError.value = ''
}

async function loadSnapshots() {
  const cid = courseId.value
  if (!cid) return
  snapshotAbortController?.abort()
  const controller = new AbortController()
  snapshotAbortController = controller
  const seq = ++snapshotSeq
  snapshotLoadError.value = ''
  try {
    const res = await fetchCourseAnalyticsSnapshotsApi(cid, controller.signal)
    if (seq !== snapshotSeq || courseId.value !== cid) return
    snapshots.value = res.items
    defaultSnapshotId.value = res.defaultSnapshotId
    if (snapshotSelection.value && !res.items.some((item) => item.id === snapshotSelection.value)) {
      snapshotSelection.value = null
    }
    snapshotListLoaded.value = true
    snapshotLoadError.value = ''
  } catch (err) {
    if (seq !== snapshotSeq || courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'canceled') return
    snapshotListLoaded.value = false
    if (isApiError(err) && err.kind === 'forbidden') {
      const message = err.message || '无权访问该课程的学情统计'
      courseContext.markForbidden(message)
      return
    }
    const kind = classifyError(err)
    snapshotLoadError.value =
      kind === 'service_unavailable'
        ? '学情批次列表加载失败（503），无法确认或切换统计批次，请稍后重试。'
        : '学情批次列表加载失败，无法确认或切换统计批次，请稍后重试。'
  } finally {
    if (seq === snapshotSeq && snapshotAbortController === controller) {
      snapshotAbortController = null
    }
  }
}

function classifyError(err: unknown): AnalyticsErrorKind {
  if (!isApiError(err)) return 'other'
  if (isApiError(err) && err.businessCode === COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE) {
    return 'batch_unavailable'
  }
  if (isApiError(err) && err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
    return 'course_status'
  }
  if (err.kind === 'service_unavailable' || err.httpStatus === 503 || err.code === 503) {
    return 'service_unavailable'
  }
  return 'other'
}

async function loadActive() {
  const cid = courseId.value
  const tab = activeTab.value
  if (!cid) return
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++loadSeq
  const snapshotId = effectiveSnapshotId.value
  loading.value = true
  errorKind.value = null
  errorMessage.value = ''
  clearData()
  if (tab === 'summary') {
    loading.value = false
    return
  }

  const isStale = () =>
    seq !== loadSeq ||
    courseId.value !== cid ||
    activeTab.value !== tab ||
    effectiveSnapshotId.value !== snapshotId

  try {
    if (tab === 'overview') {
      const res = await fetchCourseAnalyticsOverviewApi(cid, {
        snapshotId,
        signal: controller.signal,
      })
      if (isStale()) return
      overview.value = res
    } else if (tab === 'tasks') {
      const res = await fetchCourseAnalyticsTasksApi(
        cid,
        {
          pageNo: taskPageNo.value,
          pageSize,
          requirement: taskRequirement.value,
          keyword: taskKeyword.value,
        },
        { snapshotId, signal: controller.signal },
      )
      if (isStale()) return
      taskPage.value = res
    } else if (tab === 'students') {
      const res = await fetchCourseAnalyticsStudentsApi(
        cid,
        {
          pageNo: studentPageNo.value,
          pageSize,
          scope: studentScope.value,
          keyword: studentKeyword.value,
        },
        { snapshotId, signal: controller.signal },
      )
      if (isStale()) return
      studentPage.value = res
    } else {
      const res = await fetchCourseAnalyticsKnowledgePointsApi(cid, {
        snapshotId,
        signal: controller.signal,
      })
      if (isStale()) return
      knowledge.value = res
    }
  } catch (err) {
    if (isStale()) return
    if (isApiError(err) && err.kind === 'canceled') return
    clearData()
    if (isApiError(err) && err.kind === 'forbidden') {
      const message = err.message || '无权访问该课程的学情统计'
      courseContext.markForbidden(message)
      return
    }
    const kind = classifyError(err)
    errorKind.value = kind
    if (kind === 'batch_unavailable') {
      errorMessage.value =
        '该统计批次暂不可用：课程暂无可用归档快照或指定批次不存在，不展示实时值、零值或伪造快照。'
    } else if (kind === 'course_status') {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '当前课程状态不提供学情统计。'
    } else if (kind === 'service_unavailable') {
      errorMessage.value = '学情统计服务暂不可用，请稍后重试。'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载学情统计失败，请稍后重试'
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function switchTab(tab: AnalyticsTab) {
  if (activeTab.value === tab) return
  activeTab.value = tab
  resetResult()
  void loadActive()
}

async function refreshAll() {
  await loadSnapshots()
  if (activeTab.value === 'summary') {
    summaryRefreshKey.value += 1
    return
  }
  await loadActive()
}

function refresh() {
  void refreshAll()
}

function onSnapshotChange(value: string | null) {
  if (value === null) {
    if (defaultSnapshotId.value === null && snapshotSelection.value === null) return
    snapshotSelection.value = null
  } else {
    if (value === effectiveSnapshotId.value) return
    snapshotSelection.value = value
  }
  selectedUserId.value = null
  exportDialogOpen.value = false
  void loadActive()
}

async function initialize() {
  await loadSnapshots()
  await loadActive()
}

function onTaskRequirementUpdate(value: CourseTaskRequirement | '') {
  taskRequirement.value = value
}

function onTaskKeywordUpdate(value: string) {
  taskKeyword.value = value
}

function onTaskSearch() {
  taskPageNo.value = 1
  void loadActive()
}

function onTaskPage(pageNo: number) {
  taskPageNo.value = pageNo
  void loadActive()
}

function onStudentScopeUpdate(value: CourseAnalyticsStudentScope) {
  studentScope.value = value
}

function onStudentKeywordUpdate(value: string) {
  studentKeyword.value = value
}

function onStudentSearch() {
  studentPageNo.value = 1
  void loadActive()
}

function onStudentPage(pageNo: number) {
  studentPageNo.value = pageNo
  void loadActive()
}

function openStudentDetail(userId: string) {
  selectedUserId.value = userId
}

function closeStudentDetail() {
  selectedUserId.value = null
}

function onDetailForbidden(message: string) {
  selectedUserId.value = null
  courseContext.markForbidden(message || '无权查看该学生明细')
}

function openExportDialog() {
  if (!canExport.value || !overview.value) return
  exportDialogOpen.value = true
}

function onAnalyticsForbidden(message: string) {
  courseContext.markForbidden(message || '无权查看该课程的学情统计')
}

function onExportForbidden(message: string) {
  courseContext.markForbidden(message || '无权导出该课程学情数据')
}

function parseAnalyticsTabQuery(raw: unknown): AnalyticsTab {
  if (typeof raw !== 'string') return 'overview'
  const normalized = raw.trim().toLowerCase()
  if (
    normalized === 'overview' ||
    normalized === 'tasks' ||
    normalized === 'students' ||
    normalized === 'knowledge' ||
    normalized === 'summary'
  ) {
    return normalized
  }
  return 'overview'
}

watch(
  courseId,
  (nextCid, prevCid) => {
    resetResult()
    resetSnapshots()
    selectedUserId.value = null
    exportDialogOpen.value = false
    studentViewMode.value = 'list'
    if (nextCid === prevCid) return
    activeTab.value = parseAnalyticsTabQuery(route.query.tab)
    taskRequirement.value = ''
    taskKeyword.value = ''
    taskPageNo.value = 1
    studentScope.value = 'CURRENT'
    studentKeyword.value = ''
    studentPageNo.value = 1
    if (!nextCid) return
    void initialize()
  },
  { immediate: true },
)

watch(
  () => route.query.tab,
  (raw) => {
    if (!courseId.value || raw === undefined) return
    const nextTab = parseAnalyticsTabQuery(raw)
    if (nextTab === activeTab.value) return
    switchTab(nextTab)
  },
)

onBeforeUnmount(() => {
  abortController?.abort()
  abortController = null
  loadSeq += 1
  snapshotAbortController?.abort()
  snapshotAbortController = null
  snapshotSeq += 1
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="course-analytics-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div>
        <h2
          class="flex items-center gap-2 text-[17px] font-semibold tracking-[-0.01em] text-foreground"
        >
          <BarChart3 class="size-[18px] text-muted-foreground" :stroke-width="1.5" />
          <span>学情分析</span>
          <Badge
            v-if="activeMeta"
            :variant="activeMeta.source === COURSE_ANALYTICS_SOURCE_LIVE ? 'ok' : 'secondary'"
            data-testid="analytics-header-source"
          >
            {{ headerSourceLabel }}
          </Badge>
        </h2>
        <p class="mt-1 text-[13px] text-[var(--ink-2)]">
          仅统计账号启用且成员有效的当前学生与已发布任务；退出、移除、禁用及历史补学单独展示，不计入当前比例。
        </p>
      </div>
      <div class="flex items-center gap-2">
        <Button type="button" variant="ghost" size="sm" :disabled="loading" @click="refresh">
          <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="activeTab === 'overview' && overview && canExport"
          type="button"
          size="sm"
          data-testid="analytics-export-open"
          @click="openExportDialog"
        >
          <Download :stroke-width="1.75" />
          <span>导出 Excel</span>
        </Button>
      </div>
    </div>

    <nav
      aria-label="学情分析视图"
      class="flex items-center gap-1 overflow-x-auto border-y border-border py-2.5"
      role="tablist"
    >
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        role="tab"
        :aria-selected="activeTab === tab.key"
        :data-testid="`analytics-tab-${tab.key}`"
        class="h-[36px] shrink-0 cursor-pointer rounded-[6px] px-3 text-[13.5px] transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring"
        :class="
          activeTab === tab.key
            ? 'bg-surface-active font-medium text-foreground'
            : 'text-[var(--ink-2)] hover:text-foreground'
        "
        @click="switchTab(tab.key)"
      >
        {{ tab.label }}
      </button>
    </nav>

    <Alert v-if="errorKind === 'batch_unavailable'" data-testid="analytics-batch-unavailable">
      <ShieldX />
      <AlertTitle>统计批次暂不可用</AlertTitle>
      <AlertDescription>
        {{ errorMessage }}
      </AlertDescription>
    </Alert>

    <Alert v-else-if="errorKind === 'course_status'" data-testid="analytics-course-status-alert">
      <ShieldAlert />
      <AlertTitle>当前课程状态暂无学情统计</AlertTitle>
      <AlertDescription>
        {{ errorMessage || '筹备中课程不提供教学统计，开课进入进行中后再查看。' }}
      </AlertDescription>
    </Alert>

    <Alert
      v-else-if="errorKind === 'service_unavailable'"
      variant="destructive"
      data-testid="analytics-service-unavailable"
    >
      <AlertCircle />
      <AlertTitle>学情统计服务暂不可用（503）</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>{{ errorMessage }}</span>
        <Button type="button" variant="outline" size="sm" class="h-7 text-xs" @click="refresh">
          <RefreshCw class="size-3" />
          重试
        </Button>
      </AlertDescription>
    </Alert>

    <Alert v-else-if="errorKind === 'other'" variant="destructive" data-testid="analytics-error">
      <AlertCircle />
      <AlertTitle>加载学情统计失败</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>{{ errorMessage }}</span>
        <Button type="button" variant="outline" size="sm" class="h-7 text-xs" @click="refresh">
          <RefreshCw class="size-3" />
          重试
        </Button>
      </AlertDescription>
    </Alert>

    <div v-if="!errorKind" class="flex flex-col gap-2">
      <AnalyticsMetaBar v-if="activeMeta" :meta="activeMeta" />
      <Alert v-if="snapshotLoadError" variant="destructive" data-testid="analytics-snapshot-error">
        <AlertCircle />
        <AlertTitle>批次列表加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ snapshotLoadError }}</span>
          <Button type="button" variant="outline" size="sm" class="h-7 text-xs" @click="refresh">
            <RefreshCw class="size-3" />
            重试
          </Button>
        </AlertDescription>
      </Alert>
      <AnalyticsSnapshotSelector
        v-if="!snapshotLoadError && (allowLiveSnapshot || snapshots.length > 0)"
        :snapshots="snapshots"
        :model-value="effectiveSnapshotId"
        :allow-live="allowLiveSnapshot"
        @update:model-value="onSnapshotChange"
      />
    </div>

    <div
      v-if="loading && !hasActiveData && !errorKind"
      class="flex flex-col gap-3"
      data-testid="analytics-loading"
    >
      <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Skeleton v-for="i in 4" :key="i" class="h-[168px] rounded-[16px]" />
      </div>
      <Skeleton class="h-56 rounded-[10px]" />
    </div>

    <div
      v-else-if="!errorKind && !hasActiveData && !loading"
      class="flex items-center justify-center gap-2 py-10 text-xs text-muted-foreground"
      data-testid="analytics-idle"
    >
      <Loader2 class="size-4 animate-spin" />
      <span>正在加载学情统计…</span>
    </div>

    <template v-else-if="!errorKind">
      <CourseAnalyticsOverviewPanel
        v-if="activeTab === 'overview' && overview"
        :overview="overview"
        :course-id="courseId"
        :snapshot-id="effectiveSnapshotId"
        @forbidden="onAnalyticsForbidden"
      />

      <CourseAnalyticsTasksPanel
        v-else-if="activeTab === 'tasks' && taskPage"
        :data="taskPage"
        :loading="loading"
        :requirement="taskRequirement"
        :keyword="taskKeyword"
        @update:requirement="onTaskRequirementUpdate"
        @update:keyword="onTaskKeywordUpdate"
        @search="onTaskSearch"
        @page="onTaskPage"
      />

      <CourseAnalyticsStudentsPanel
        v-else-if="activeTab === 'students' && studentPage"
        :data="studentPage"
        :loading="loading"
        :scope="studentScope"
        :keyword="studentKeyword"
        :course-id="courseId"
        :snapshot-id="effectiveSnapshotId"
        :view-mode="studentViewMode"
        @update:scope="onStudentScopeUpdate"
        @update:keyword="onStudentKeywordUpdate"
        @update:view-mode="studentViewMode = $event"
        @search="onStudentSearch"
        @page="onStudentPage"
        @select="openStudentDetail"
        @forbidden="onAnalyticsForbidden"
      />

      <CourseAnalyticsKnowledgePanel
        v-else-if="activeTab === 'knowledge' && knowledge"
        :data="knowledge"
      />

      <CourseAnalyticsSummaryPanel
        v-else-if="activeTab === 'summary'"
        :key="`${courseId}-${summaryRefreshKey}`"
        :course-id="courseId"
        @forbidden="onAnalyticsForbidden"
      />
    </template>

    <CourseAnalyticsStudentDetailSheet
      :course-id="courseId"
      :user-id="selectedUserId"
      :snapshot-id="effectiveSnapshotId"
      @close="closeStudentDetail"
      @forbidden="onDetailForbidden"
    />

    <CourseAnalyticsExportDialog
      :open="exportDialogOpen"
      :course-id="courseId"
      :snapshot-id="effectiveSnapshotId"
      :overview="overview"
      @update:open="exportDialogOpen = $event"
      @forbidden="onExportForbidden"
    />
  </div>
</template>

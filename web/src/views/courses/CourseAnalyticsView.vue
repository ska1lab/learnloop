<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { AlertCircle, BarChart3, Loader2, RefreshCw, ShieldAlert, ShieldX } from 'lucide-vue-next'
import {
  fetchCourseAnalyticsKnowledgePointsApi,
  fetchCourseAnalyticsOverviewApi,
  fetchCourseAnalyticsStudentsApi,
  fetchCourseAnalyticsTasksApi,
} from '@/api/courseAnalytics'
import AnalyticsMetaBar from '@/components/courses/analytics/AnalyticsMetaBar.vue'
import CourseAnalyticsKnowledgePanel from '@/components/courses/analytics/CourseAnalyticsKnowledgePanel.vue'
import CourseAnalyticsOverviewPanel from '@/components/courses/analytics/CourseAnalyticsOverviewPanel.vue'
import CourseAnalyticsStudentDetailSheet from '@/components/courses/analytics/CourseAnalyticsStudentDetailSheet.vue'
import CourseAnalyticsStudentsPanel from '@/components/courses/analytics/CourseAnalyticsStudentsPanel.vue'
import CourseAnalyticsTasksPanel from '@/components/courses/analytics/CourseAnalyticsTasksPanel.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { COURSE_STATUS_NOT_ALLOWED_CODE } from '@/types/course'
import {
  COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE,
  type AnalyticsMeta,
  type CourseAnalyticsKnowledgeList,
  type CourseAnalyticsOverview,
  type CourseAnalyticsStudentPage,
  type CourseAnalyticsStudentScope,
  type CourseAnalyticsTaskPage,
} from '@/types/courseAnalytics'
import type { CourseTaskRequirement } from '@/types/courseTask'
import { useCourseContextStore } from '@/stores/courseContext'
import { isApiError } from '@/utils/request'

type AnalyticsTab = 'overview' | 'tasks' | 'students' | 'knowledge'
type AnalyticsErrorKind =
  'batch_unavailable' | 'course_status' | 'service_unavailable' | 'other' | null

const route = useRoute()
const courseContext = useCourseContextStore()

const courseId = computed(() => String(route.params.courseId ?? ''))
const pageSize = 20

const tabs: Array<{ key: AnalyticsTab; label: string }> = [
  { key: 'overview', label: '课程概览' },
  { key: 'tasks', label: '任务分析' },
  { key: 'students', label: '学生分析' },
  { key: 'knowledge', label: '知识点分析' },
]

const activeTab = ref<AnalyticsTab>('overview')
const loading = ref(false)
const errorKind = ref<AnalyticsErrorKind>(null)
const errorMessage = ref('')

const overview = ref<CourseAnalyticsOverview | null>(null)
const taskPage = ref<CourseAnalyticsTaskPage | null>(null)
const studentPage = ref<CourseAnalyticsStudentPage | null>(null)
const knowledge = ref<CourseAnalyticsKnowledgeList | null>(null)

const taskRequirement = ref<CourseTaskRequirement | ''>('')
const taskKeyword = ref('')
const taskPageNo = ref(1)

const studentScope = ref<CourseAnalyticsStudentScope>('CURRENT')
const studentKeyword = ref('')
const studentPageNo = ref(1)

const selectedUserId = ref<string | null>(null)

let loadSeq = 0
let abortController: AbortController | null = null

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
  loading.value = true
  errorKind.value = null
  errorMessage.value = ''
  clearData()

  const isStale = () => seq !== loadSeq || courseId.value !== cid || activeTab.value !== tab

  try {
    if (tab === 'overview') {
      const res = await fetchCourseAnalyticsOverviewApi(cid, controller.signal)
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
        controller.signal,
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
        controller.signal,
      )
      if (isStale()) return
      studentPage.value = res
    } else {
      const res = await fetchCourseAnalyticsKnowledgePointsApi(cid, controller.signal)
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
      errorMessage.value = '该课程统计批次暂不可用：归档学情快照尚未接入，不展示实时值。'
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

function refresh() {
  void loadActive()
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

watch(
  courseId,
  (nextCid, prevCid) => {
    resetResult()
    selectedUserId.value = null
    if (nextCid === prevCid) return
    taskRequirement.value = ''
    taskKeyword.value = ''
    taskPageNo.value = 1
    studentScope.value = 'CURRENT'
    studentKeyword.value = ''
    studentPageNo.value = 1
    if (!nextCid) return
    void loadActive()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  abortController?.abort()
  abortController = null
  loadSeq += 1
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="course-analytics-view">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div>
        <h2 class="flex items-center gap-2 text-lg font-semibold tracking-tight text-foreground">
          <BarChart3 class="size-5 text-primary" />
          <span>学情分析</span>
          <Badge variant="outline" class="text-[10px]">LIVE 实时</Badge>
        </h2>
        <p class="mt-1 text-xs text-muted-foreground">
          仅统计账号启用且成员有效的当前学生与已发布任务；退出、移除、禁用及历史补学单独展示，不计入当前比例。
        </p>
      </div>
      <Button type="button" variant="outline" size="sm" :disabled="loading" @click="refresh">
        <RefreshCw :class="loading ? 'animate-spin' : ''" />
        <span>刷新</span>
      </Button>
    </div>

    <nav
      aria-label="学情分析视图"
      class="flex items-center gap-1 overflow-x-auto rounded-lg border border-border bg-muted/30 p-1"
      role="tablist"
    >
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        role="tab"
        :aria-selected="activeTab === tab.key"
        :data-testid="`analytics-tab-${tab.key}`"
        class="shrink-0 rounded-md px-3 py-1.5 text-xs font-medium transition-colors"
        :class="
          activeTab === tab.key
            ? 'bg-background text-foreground shadow-sm'
            : 'text-muted-foreground hover:text-foreground'
        "
        @click="switchTab(tab.key)"
      >
        {{ tab.label }}
      </button>
    </nav>

    <Alert v-if="errorKind === 'batch_unavailable'" data-testid="analytics-batch-unavailable">
      <ShieldX />
      <AlertTitle>归档学情快照尚未接入</AlertTitle>
      <AlertDescription>
        该课程已归档。归档学情快照、存量补建与冻结视图将在后续版本（M2.4
        T11）接入，当前不展示实时值、零值或伪造快照。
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

    <AnalyticsMetaBar v-if="activeMeta && !errorKind" :meta="activeMeta" />

    <div
      v-if="loading && !hasActiveData && !errorKind"
      class="flex flex-col gap-3"
      data-testid="analytics-loading"
    >
      <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div v-for="i in 4" :key="i" class="h-24 animate-pulse rounded-xl bg-muted/50" />
      </div>
      <div class="h-56 animate-pulse rounded-xl bg-muted/40" />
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
        @update:scope="onStudentScopeUpdate"
        @update:keyword="onStudentKeywordUpdate"
        @search="onStudentSearch"
        @page="onStudentPage"
        @select="openStudentDetail"
      />

      <CourseAnalyticsKnowledgePanel
        v-else-if="activeTab === 'knowledge' && knowledge"
        :data="knowledge"
      />
    </template>

    <CourseAnalyticsStudentDetailSheet
      :course-id="courseId"
      :user-id="selectedUserId"
      @close="closeStudentDetail"
      @forbidden="onDetailForbidden"
    />
  </div>
</template>

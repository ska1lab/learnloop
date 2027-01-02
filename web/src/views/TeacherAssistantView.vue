<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  ArrowRight,
  BarChart3,
  BookOpen,
  Bot,
  ClipboardCheck,
  Info,
  ListChecks,
  RefreshCw,
  Settings,
  ShieldAlert,
} from 'lucide-vue-next'
import { fetchCourseAgentSettingApi } from '@/api/agent'
import { fetchCoursesApi } from '@/api/courses'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { usePermission } from '@/composables/usePermission'
import { canAccessEntry } from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { COURSE_AGENT_SETTING_PERMISSION, type CourseAgentSetting } from '@/types/agent'
import { formatCourseRole, formatCourseSemester, type CourseCard } from '@/types/course'
import { isApiError } from '@/utils/request'

interface ActionCardItem {
  key: 'tasks' | 'grading' | 'summary'
  title: string
  icon: Component
  badgeLabel: string
  badgeVariant: 'accent' | 'outline'
  summary: string
  buttonLabel: string
  disabled: boolean
  testId: string
  onClick: () => void
}

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const { hasPermission } = usePermission()

const authKey = computed(
  () =>
    `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}:${
      authStore.isAuthenticated ? 'in' : 'out'
    }:${[...(authStore.user?.permissions ?? [])].sort().join(',')}`,
)

const fromApprovals = computed(() => route.query.from === 'approvals')

const courses = ref<CourseCard[]>([])
const total = ref(0)
const pageNo = ref(1)
const loading = ref(false)
const loadingMore = ref(false)
const error = ref('')
const retryMode = ref<'first' | 'more'>('first')

const selectedCourseId = ref('')
const agentSetting = ref<CourseAgentSetting | null>(null)
const settingLoading = ref(false)
const settingError = ref('')
const settingForbidden = ref(false)

let coursesSeq = 0
let settingSeq = 0

const selectedCourse = computed(
  () => courses.value.find((item) => item.id === selectedCourseId.value) ?? null,
)
const isArchived = computed(() => selectedCourse.value?.status === 'ARCHIVED')
const canReadAiSetting = computed(() => hasPermission(COURSE_AGENT_SETTING_PERMISSION))
const isSettingKnown = computed(
  () => agentSetting.value !== null && !settingLoading.value && !settingError.value,
)
const isPlatformAiDisabled = computed(
  () => agentSetting.value !== null && !agentSetting.value.platformAllowed,
)
const isCourseAiDisabled = computed(
  () =>
    agentSetting.value !== null &&
    agentSetting.value.platformAllowed &&
    !agentSetting.value.enabled,
)
const isAiDisabled = computed(() => isPlatformAiDisabled.value || isCourseAiDisabled.value)
const isAiUsable = computed(() => !isArchived.value && isSettingKnown.value && !isAiDisabled.value)

const canListTasks = computed(() => hasPermission('course:task:list'))
const canCreateTask = computed(() => hasPermission('course:task:create'))
const canEnterTaskCreateOnly = computed(
  () => !canListTasks.value && canCreateTask.value && !isArchived.value,
)
const canEnterTaskFlow = computed(() => canListTasks.value || canEnterTaskCreateOnly.value)
const canGenerateTaskAi = computed(
  () => canCreateTask.value && hasPermission('course:agent:task:generate'),
)
const canGradeTask = computed(() => hasPermission('course:task:grade'))
const canGenerateFeedbackAi = computed(
  () => canGradeTask.value && hasPermission('course:agent:feedback:generate'),
)
const canQueryAnalytics = computed(() => hasPermission('course:analytics:query'))
const canGenerateSummaryAi = computed(
  () => canQueryAnalytics.value && hasPermission('course:agent:summary:generate'),
)

function resolveAiBadge(
  canUseAi: boolean,
  fallbackLabel: string,
): { label: string; variant: 'accent' | 'outline' } {
  if (isArchived.value) return { label: '只读', variant: 'outline' }
  if (isAiDisabled.value) return { label: 'AI 停用', variant: 'outline' }
  if (!canUseAi) return { label: fallbackLabel, variant: 'outline' }
  if (isAiUsable.value) return { label: 'AI 可用', variant: 'accent' }
  return { label: '状态待确认', variant: 'outline' }
}

const taskActionSummary = computed(() => {
  if (canEnterTaskCreateOnly.value) {
    return '当前无任务列表权限（course:task:list），但可直接前往新建任务页手动创建草稿。'
  }
  if (!canListTasks.value) return '缺少查看教学任务权限（course:task:list），暂不可进入。'
  if (isArchived.value) return '课程已归档，进入后仅可只读查看任务列表与历史记录。'
  if (isAiDisabled.value) {
    return 'AI 起草已暂停；仍可进入课程任务页手动新建、编辑和预览发布任务。'
  }
  if (!canGenerateTaskAi.value) {
    return '当前无 AI 任务起草权限，仍可进入课程任务页手动管理与发布任务。'
  }
  if (!isSettingKnown.value) {
    return 'AI 开关状态暂未确认；进入课程任务页后可按实际状态使用 AI 起草或手动创建任务。'
  }
  return '进入课程任务页使用「AI 生成任务」或手动创建；确认 AI 草案仅创建草稿，发布需另行确认。'
})

const gradingActionSummary = computed(() => {
  if (!canListTasks.value) return '缺少查看教学任务权限（course:task:list），暂不可进入。'
  if (isArchived.value) return '课程已归档，进入已发布任务后仅可只读查看作业提交与已发布评价。'
  if (isAiDisabled.value) {
    return 'AI 反馈草案已暂停；仍可进入已发布任务手动查看作答、填分并确认发布评价。'
  }
  if (!canGradeTask.value) {
    return '当前无批改权限（course:task:grade），进入后仅可查看已发布任务。'
  }
  if (!canGenerateFeedbackAi.value) {
    return '当前无 AI 反馈权限，进入已发布任务后可手动批改并填分发布评价。'
  }
  if (!isSettingKnown.value) {
    return 'AI 开关状态暂未确认；进入已发布任务后可按实际状态使用 AI 反馈草案或手动评分。'
  }
  return '进入已发布任务并打开作业型任务的「批改作业」面板，可起草 AI 反馈并由教师人工填分确认。'
})

const summaryActionSummary = computed(() => {
  if (!canQueryAnalytics.value) {
    return '缺少查看学情分析权限（course:analytics:query），暂不可进入。'
  }
  if (isArchived.value) {
    return canGenerateSummaryAi.value
      ? '课程已归档，进入后可只读查看归档快照学情与已采纳摘要。'
      : '课程已归档，进入后可只读查看归档快照学情分析。'
  }
  if (isAiDisabled.value) {
    return 'AI 班级摘要生成与待采纳草案确认已暂停；仍可查看实时学情四视图与已采纳摘要。'
  }
  if (!canGenerateSummaryAi.value) {
    return '当前无班级摘要权限，进入后可查看本课学情分析四视图。'
  }
  if (!isSettingKnown.value) {
    return 'AI 开关状态暂未确认；进入本课学情「班级摘要」页签后仅只读加载已有摘要与待审草案。'
  }
  return '进入本课学情「班级摘要」页签，仅只读加载已有摘要与待审草案，不会自动生成。'
})

const actionCards = computed<ActionCardItem[]>(() => {
  const taskBadge = !canEnterTaskFlow.value
    ? { label: '无权限', variant: 'outline' as const }
    : canEnterTaskCreateOnly.value
      ? { label: '仅新建', variant: 'outline' as const }
      : resolveAiBadge(canGenerateTaskAi.value, '仅手动')
  const gradingBadge = !canListTasks.value
    ? { label: '无权限', variant: 'outline' as const }
    : resolveAiBadge(canGenerateFeedbackAi.value, '仅手动')
  const summaryBadge = !canQueryAnalytics.value
    ? { label: '无权限', variant: 'outline' as const }
    : resolveAiBadge(canGenerateSummaryAi.value, '仅学情')

  return [
    {
      key: 'tasks',
      title: '任务起草与管理',
      icon: ListChecks,
      badgeLabel: taskBadge.label,
      badgeVariant: taskBadge.variant,
      summary: taskActionSummary.value,
      buttonLabel: canEnterTaskCreateOnly.value ? '新建教学任务' : '进入教学任务',
      disabled: !canEnterTaskFlow.value,
      testId: 'assistant-action-tasks',
      onClick: openCourseTasks,
    },
    {
      key: 'grading',
      title: '作业批改与反馈',
      icon: ClipboardCheck,
      badgeLabel: gradingBadge.label,
      badgeVariant: gradingBadge.variant,
      summary: gradingActionSummary.value,
      buttonLabel: '前往已发布任务',
      disabled: !canListTasks.value,
      testId: 'assistant-action-grading',
      onClick: openCourseGrading,
    },
    {
      key: 'summary',
      title: '班级学情摘要',
      icon: BarChart3,
      badgeLabel: summaryBadge.label,
      badgeVariant: summaryBadge.variant,
      summary: summaryActionSummary.value,
      buttonLabel: canGenerateSummaryAi.value ? '进入班级摘要' : '进入学情分析',
      disabled: !canQueryAnalytics.value,
      testId: 'assistant-action-summary',
      onClick: openCourseSummary,
    },
  ]
})

function resetSettingState() {
  settingSeq += 1
  agentSetting.value = null
  settingLoading.value = false
  settingError.value = ''
  settingForbidden.value = false
}

async function loadCourseAgentSetting(courseId: string) {
  resetSettingState()
  if (!courseId || !canReadAiSetting.value) return
  const seq = ++settingSeq
  const stamp = authKey.value
  settingLoading.value = true
  try {
    const res = await fetchCourseAgentSettingApi(courseId)
    if (seq !== settingSeq || selectedCourseId.value !== courseId || stamp !== authKey.value) return
    agentSetting.value = res
  } catch (err) {
    if (seq !== settingSeq || selectedCourseId.value !== courseId || stamp !== authKey.value) return
    if (isApiError(err) && err.kind === 'forbidden') {
      settingForbidden.value = true
      settingError.value = err.message || '当前账号无权查看该课程的 AI 开关状态，请刷新课程列表。'
      return
    }
    settingError.value =
      err instanceof Error && err.message
        ? err.message
        : '加载课程 AI 状态失败，可重试或直接进入课程。'
  } finally {
    if (seq === settingSeq) {
      settingLoading.value = false
    }
  }
}

function selectCourse(courseId: string) {
  if (selectedCourseId.value === courseId && (agentSetting.value || settingLoading.value)) return
  selectedCourseId.value = courseId
  void loadCourseAgentSetting(courseId)
}

async function loadCourses(mode: 'first' | 'more' = 'first') {
  if (!canAccessEntry(authStore.user, APP_PAGES[ROUTE_NAMES.agentTeacher])) return
  const loadMore = mode === 'more'
  if (loadMore) {
    if (loading.value || loadingMore.value || courses.value.length >= total.value) return
  } else if (loading.value) {
    return
  }
  const seq = ++coursesSeq
  const stamp = authKey.value
  const targetPage = loadMore ? pageNo.value + 1 : 1
  error.value = ''
  if (loadMore) {
    loadingMore.value = true
  } else {
    loading.value = true
    loadingMore.value = false
  }
  const isCurrent = () => seq === coursesSeq && stamp === authKey.value
  try {
    const res = await fetchCoursesApi({ pageNo: targetPage, pageSize: 50 })
    if (!isCurrent()) return
    pageNo.value = targetPage
    total.value = res.total
    courses.value = loadMore
      ? [
          ...courses.value,
          ...res.list.filter((item) => !courses.value.some((existing) => existing.id === item.id)),
        ]
      : res.list
    retryMode.value = 'first'
    if (!loadMore) {
      if (res.list.length === 1 && res.total === 1) {
        const onlyCourseId = res.list[0]!.id
        selectedCourseId.value = onlyCourseId
        void loadCourseAgentSetting(onlyCourseId)
      } else if (selectedCourseId.value) {
        if (courses.value.some((item) => item.id === selectedCourseId.value)) {
          void loadCourseAgentSetting(selectedCourseId.value)
        } else {
          selectedCourseId.value = ''
          resetSettingState()
        }
      }
    }
  } catch (err) {
    if (!isCurrent()) return
    retryMode.value = loadMore ? 'more' : 'first'
    error.value = err instanceof Error && err.message ? err.message : '加载授课课程失败'
    if (!loadMore) {
      courses.value = []
      total.value = 0
      selectedCourseId.value = ''
      resetSettingState()
    }
  } finally {
    if (seq === coursesSeq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function retryCourses() {
  void loadCourses(retryMode.value)
}

function openCourseTasks() {
  if (!selectedCourse.value || !canEnterTaskFlow.value) return
  if (canEnterTaskCreateOnly.value) {
    void router.push({
      name: ROUTE_NAMES.courseTaskNew,
      params: { courseId: selectedCourse.value.id },
    })
    return
  }
  void router.push({
    name: ROUTE_NAMES.courseTasks,
    params: { courseId: selectedCourse.value.id },
  })
}

function openCourseGrading() {
  if (!selectedCourse.value || !canListTasks.value) return
  void router.push({
    name: ROUTE_NAMES.courseTasks,
    params: { courseId: selectedCourse.value.id },
    query: { status: 'PUBLISHED' },
  })
}

function openCourseSummary() {
  if (!selectedCourse.value || !canQueryAnalytics.value) return
  void router.push({
    name: ROUTE_NAMES.courseAnalytics,
    params: { courseId: selectedCourse.value.id },
    ...(canGenerateSummaryAi.value ? { query: { tab: 'summary' } } : {}),
  })
}

function openCourseSettings() {
  if (!selectedCourse.value) return
  void router.push({
    name: ROUTE_NAMES.courseSettings,
    params: { courseId: selectedCourse.value.id },
  })
}

watch(authKey, () => {
  coursesSeq += 1
  courses.value = []
  total.value = 0
  pageNo.value = 1
  error.value = ''
  loading.value = false
  loadingMore.value = false
  retryMode.value = 'first'
  selectedCourseId.value = ''
  resetSettingState()
  if (authStore.isAuthenticated) void loadCourses('first')
})

onMounted(() => {
  void loadCourses('first')
})

onBeforeUnmount(() => {
  coursesSeq += 1
  settingSeq += 1
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="teacher-assistant-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1
          class="flex items-center gap-2 text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground"
        >
          <Bot class="size-[18px] text-foreground" :stroke-width="1.5" />
          <span>教师助手</span>
        </h1>
        <p class="text-[14px] text-[var(--ink-2)]">
          先选择一门授权授课课程，再进入课程内完成任务起草、作业批改与班级学情摘要的人工确认。
        </p>
      </div>
      <Button
        type="button"
        variant="ghost"
        size="sm"
        :disabled="loading"
        data-testid="assistant-refresh-courses"
        @click="loadCourses()"
      >
        <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
        <span>刷新课程</span>
      </Button>
    </div>

    <Alert v-if="fromApprovals" variant="default" data-testid="approvals-redirect-banner">
      <Info />
      <AlertTitle>集中确认队列已下线</AlertTitle>
      <AlertDescription>
        人工确认已全部收敛至各课程内完成（不设跨课程集中队列）。请先选择授权课程，再进入对应页面审阅与确认。
      </AlertDescription>
    </Alert>

    <Alert v-if="error" variant="destructive" data-testid="assistant-courses-error">
      <AlertCircle />
      <AlertTitle>加载课程列表失败</AlertTitle>
      <AlertDescription class="flex items-center justify-between gap-2">
        <span>{{ error }}</span>
        <Button
          variant="outline"
          size="sm"
          data-testid="assistant-courses-retry"
          @click="retryCourses"
        >
          重试
        </Button>
      </AlertDescription>
    </Alert>

    <div v-if="loading && courses.length === 0" class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <div
        v-for="i in 3"
        :key="i"
        class="h-32 animate-pulse rounded-xl border border-border bg-muted/40"
      />
    </div>

    <Card v-else-if="courses.length === 0 && !error" data-testid="assistant-courses-empty">
      <CardContent class="py-12 text-center">
        <BookOpen class="mx-auto size-8 text-muted-foreground/60" />
        <p class="mt-2 text-sm font-medium text-foreground">当前没有可管理的授课课程</p>
        <p class="mt-1 text-xs text-muted-foreground">
          请先前往课程列表创建课程或由负责人添加为协作教师。
        </p>
        <Button variant="outline" size="sm" class="mt-4" as-child>
          <RouterLink :to="{ name: ROUTE_NAMES.courses }" data-testid="assistant-go-courses">
            前往课程列表
          </RouterLink>
        </Button>
      </CardContent>
    </Card>

    <template v-else-if="courses.length > 0">
      <section class="flex flex-col gap-3">
        <div class="flex items-center justify-between gap-2">
          <h2 class="text-sm font-medium text-muted-foreground">第一步：选择授权课程</h2>
          <span class="text-xs text-muted-foreground">共 {{ total }} 门</span>
        </div>
        <div class="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
          <Card
            v-for="item in courses"
            :key="item.id"
            :data-testid="`assistant-course-${item.id}`"
            class="cursor-pointer transition-colors"
            :class="
              selectedCourseId === item.id
                ? 'border-primary ring-2 ring-primary/20'
                : 'hover:border-primary/40'
            "
            @click="selectCourse(item.id)"
          >
            <CardHeader class="pb-3">
              <div class="flex items-start justify-between gap-2">
                <CardTitle class="text-base">{{ item.name }}</CardTitle>
                <CourseStatusBadge :status="item.status" />
              </div>
              <CardDescription>
                {{ item.className }} · {{ formatCourseSemester(item.academicYear, item.term) }}
              </CardDescription>
            </CardHeader>
            <CardContent class="flex items-center justify-between gap-2 pt-0">
              <Badge variant="outline" class="text-[11px]">
                {{ formatCourseRole(item.myCourseRole) }}
              </Badge>
              <Badge v-if="selectedCourseId === item.id" variant="accent" class="text-[11px]">
                已选择
              </Badge>
            </CardContent>
          </Card>
        </div>
        <div v-if="courses.length < total" class="flex justify-center">
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="loadingMore"
            data-testid="assistant-load-more"
            @click="loadCourses('more')"
          >
            {{ loadingMore ? '加载中…' : '加载更多课程' }}
          </Button>
        </div>
      </section>

      <section v-if="selectedCourse" class="flex flex-col gap-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-sm font-medium text-muted-foreground">
            第二步：进入「{{ selectedCourse.name }}」真实业务页（跳转不会触发生成、采纳或发布）
          </h2>
        </div>

        <Alert v-if="isArchived" variant="default" data-testid="assistant-status-archived">
          <ShieldAlert />
          <AlertTitle>课程已归档（只读）</AlertTitle>
          <AlertDescription>
            课程已归档，处于只读状态；不可发起 AI
            任务起草或作业批改，仍可进入课程只读查看任务与归档学情/已采纳摘要。
          </AlertDescription>
        </Alert>

        <Alert v-if="settingLoading" variant="default" data-testid="assistant-setting-loading">
          <Info />
          <AlertDescription>正在检查本课 AI 开关状态…</AlertDescription>
        </Alert>

        <Alert
          v-else-if="settingError"
          :variant="settingForbidden ? 'destructive' : 'default'"
          data-testid="assistant-setting-error"
        >
          <AlertCircle />
          <AlertTitle>{{
            settingForbidden ? '无权访问课程设置（403）' : 'AI 状态暂不可查'
          }}</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ settingError }}</span>
            <Button
              v-if="!settingForbidden"
              type="button"
              variant="outline"
              size="sm"
              data-testid="assistant-setting-retry"
              @click="loadCourseAgentSetting(selectedCourse.id)"
            >
              重试
            </Button>
          </AlertDescription>
        </Alert>

        <Alert
          v-else-if="isAiDisabled"
          variant="default"
          data-testid="assistant-status-ai-disabled"
        >
          <ShieldAlert />
          <AlertTitle>
            {{ isPlatformAiDisabled ? '平台已停用 AI 助手' : '本课已停用 AI 助手' }}
          </AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>
              AI
              生成与待采纳草案确认已暂停，但手动新建任务、手写批改评分、查看学情分析等手动路径仍保持可达。
            </span>
            <Button
              v-if="agentSetting?.canManage"
              type="button"
              variant="outline"
              size="sm"
              data-testid="assistant-goto-settings"
              @click="openCourseSettings"
            >
              <Settings class="size-3.5" />
              <span>前往课程设置</span>
            </Button>
          </AlertDescription>
        </Alert>

        <div
          v-else-if="!canReadAiSetting"
          class="rounded-lg border border-border bg-muted/40 px-3 py-2 text-xs text-muted-foreground"
          data-testid="assistant-setting-skipped"
        >
          当前账号无查看课程 AI
          开关权限，未探测开关状态；进入对应课程页面后将按实际权限展示可用操作。
        </div>

        <div class="grid gap-4 md:grid-cols-3">
          <Card v-for="card in actionCards" :key="card.key" class="flex flex-col justify-between">
            <CardHeader class="pb-3">
              <div class="flex items-center justify-between gap-2">
                <CardTitle class="flex items-center gap-2 text-base">
                  <component :is="card.icon" class="size-4 text-primary" />
                  <span>{{ card.title }}</span>
                </CardTitle>
                <Badge :variant="card.badgeVariant" class="text-[11px]">
                  {{ card.badgeLabel }}
                </Badge>
              </div>
              <CardDescription class="leading-relaxed">
                {{ card.summary }}
              </CardDescription>
            </CardHeader>
            <CardContent class="pt-0">
              <Button
                type="button"
                variant="outline"
                size="sm"
                class="w-full"
                :disabled="card.disabled"
                :data-testid="card.testId"
                @click="card.onClick"
              >
                <span>{{ card.buttonLabel }}</span>
                <ArrowRight class="size-3.5" />
              </Button>
            </CardContent>
          </Card>
        </div>
      </section>
    </template>
  </div>
</template>

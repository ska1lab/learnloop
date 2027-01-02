<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, type Component } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  Archive,
  ArrowRight,
  BookOpen,
  CalendarClock,
  ClipboardList,
  Clock3,
  FileEdit,
  PlayCircle,
  Plus,
  RefreshCw,
  ShieldCheck,
  Users,
} from 'lucide-vue-next'
import { fetchTeachingOverviewApi } from '@/api/courses'
import { fetchPendingHandoversApi } from '@/api/courseTeam'
import CourseCoverBanner from '@/components/courses/CourseCoverBanner.vue'
import CourseFormSheet from '@/components/courses/CourseFormSheet.vue'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { usePermission } from '@/composables/usePermission'
import { formatIdentityLabel, getVisibleWorkbenchShortcuts } from '@/config/navigation'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import {
  formatCourseDateReminder,
  formatCourseRole,
  formatCourseSemester,
  formatCourseStatus,
  type CourseDetail,
  type TeachingOverview,
  type UpcomingArrangement,
} from '@/types/course'
import {
  formatTaskPriority,
  formatTaskRequirement,
  formatTaskType,
  type CourseTaskPriority,
  type CourseTaskRequirement,
  type CourseTaskType,
} from '@/types/courseTask'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const router = useRouter()
const authStore = useAuthStore()
const { isIndependentAdmin, isDualRoleTeacher, hasPermission } = usePermission()

const overview = ref<TeachingOverview | null>(null)
const pendingHandoverCount = ref<number | null>(null)
const handoverCountFailed = ref(false)
const loading = ref(false)
const errorMessage = ref('')
const isServiceUnavailable = ref(false)
const isForbidden = ref(false)
const createSheetOpen = ref(false)

let abortController: AbortController | null = null
let requestSeq = 0

const isTeacherView = computed(() => !isIndependentAdmin.value)
const canCreateCourse = computed(() => isTeacherView.value && hasPermission('course:course:create'))
const canViewHandovers = computed(
  () => isIndependentAdmin.value && hasPermission('system:course-handover:list'),
)

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 12) return '早上好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const roleText = computed(() => formatIdentityLabel(authStore.user))
const displayName = computed(
  () =>
    authStore.user?.realName || authStore.user?.displayName || authStore.user?.username || '用户',
)

const adminShortcuts = computed(() =>
  getVisibleWorkbenchShortcuts(authStore.user).filter((item) =>
    item.requiredPermission?.startsWith('system:'),
  ),
)

interface DashboardStatCard {
  key: string
  label: string
  value: string
  hint: string
  pending: boolean
  icon: Component
  iconColor: string
  sharePercent?: number
  barColor?: string
}

const statCards = computed<DashboardStatCard[]>(() => {
  if (!overview.value) return []
  const data = overview.value
  const tasksReady = data.capabilities.tasksReady
  const totalCourses =
    data.ongoingCourseCount + data.preparingCourseCount + data.archivedCourseCount
  const shareOf = (n: number) => (totalCourses > 0 ? Math.round((n / totalCourses) * 100) : 0)

  return [
    {
      key: 'ongoing',
      label: '进行中课程',
      value: String(data.ongoingCourseCount),
      hint: '当前正在授课的课程',
      pending: false,
      icon: PlayCircle,
      iconColor: 'var(--accent-green)',
      sharePercent: shareOf(data.ongoingCourseCount),
      barColor: 'var(--accent-green)',
    },
    {
      key: 'preparing',
      label: '筹备中课程',
      value: String(data.preparingCourseCount),
      hint: '可继续完善信息后开启',
      pending: false,
      icon: Clock3,
      iconColor: 'var(--accent-purple)',
      sharePercent: shareOf(data.preparingCourseCount),
      barColor: 'var(--accent-purple)',
    },
    {
      key: 'archived',
      label: '已归档课程',
      value: String(data.archivedCourseCount),
      hint: '支持只读查阅或恢复',
      pending: false,
      icon: Archive,
      iconColor: 'var(--muted-foreground)',
      sharePercent: shareOf(data.archivedCourseCount),
      barColor: 'var(--muted-foreground)',
    },
    {
      key: 'draft-tasks',
      label: '待发布草稿',
      value:
        tasksReady && data.pendingDraftTaskCount !== null
          ? String(data.pendingDraftTaskCount)
          : '待接入',
      hint: tasksReady ? '可写课程中尚未发布的草稿任务' : '教学任务统计接入后汇总',
      pending: !tasksReady || data.pendingDraftTaskCount === null,
      icon: FileEdit,
      iconColor: 'var(--accent-orange)',
    },
    {
      key: 'upcoming-tasks',
      label: '近期截止任务',
      value:
        tasksReady && data.upcomingDueTaskCount !== null
          ? String(data.upcomingDueTaskCount)
          : '待接入',
      hint: tasksReady ? '进行中课程未来 7 天内到期的已发布任务' : '教学任务统计接入后汇总',
      pending: !tasksReady || data.upcomingDueTaskCount === null,
      icon: CalendarClock,
      iconColor: 'var(--chart-blue)',
    },
  ]
})

function arrangementTypeLabel(type: string): string {
  if (type === 'TASK_DUE') return '任务截止'
  if (type === 'COURSE_START') return '课程开始'
  if (type === 'COURSE_END') return '课程结束'
  return type
}

function arrangementTaskType(item: UpcomingArrangement): string {
  return formatTaskType((item.taskType as CourseTaskType | null) ?? null)
}

function arrangementTaskRequirement(item: UpcomingArrangement): string {
  return formatTaskRequirement((item.requirement as CourseTaskRequirement | null) ?? null)
}

function arrangementTaskPriority(item: UpcomingArrangement): string {
  return formatTaskPriority((item.priority as CourseTaskPriority | null) ?? null)
}

function arrangementTime(item: UpcomingArrangement): string {
  if (item.type === 'TASK_DUE') {
    return formatUtcToBeijingMinute(item.dueAt)
  }
  return item.date ? `${item.date}（北京时间）` : '—'
}

async function loadOverview() {
  if (!isTeacherView.value) return
  if (abortController) {
    abortController.abort()
  }
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
  overview.value = null
  errorMessage.value = ''
  isServiceUnavailable.value = false
  isForbidden.value = false

  try {
    const data = await fetchTeachingOverviewApi(controller.signal)
    if (seq !== requestSeq) return
    overview.value = data
  } catch (err) {
    if (seq !== requestSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    overview.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      isForbidden.value = true
      errorMessage.value = err.message || '当前账号无权访问教学工作台，登录会话已保留。'
    } else if (isApiError(err) && err.kind === 'service_unavailable') {
      isServiceUnavailable.value = true
      errorMessage.value = err.message || '教学工作台服务暂不可用，请稍后重试'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载工作台概览失败，请重试'
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function handleCourseCreated(course: CourseDetail) {
  router.push({
    name: ROUTE_NAMES.courseOverview,
    params: { courseId: course.id },
  })
}

async function loadAdminHandoverCount() {
  if (!canViewHandovers.value) return
  handoverCountFailed.value = false
  try {
    const res = await fetchPendingHandoversApi({ pageNo: 1, pageSize: 1 })
    pendingHandoverCount.value = res.total
  } catch {
    pendingHandoverCount.value = null
    handoverCountFailed.value = true
  }
}

onMounted(() => {
  if (isTeacherView.value) {
    loadOverview()
  } else if (canViewHandovers.value) {
    loadAdminHandoverCount()
  }
})

onBeforeUnmount(() => {
  requestSeq += 1
  if (abortController) {
    abortController.abort()
    abortController = null
  }
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Fintrack Page Head: compact 18/600 title so stat numbers lead -->
    <section class="flex flex-col justify-between gap-4 sm:flex-row sm:items-start">
      <div class="flex flex-col gap-1">
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
            {{ greeting }}，{{ displayName }}
          </h1>
          <Badge variant="secondary">{{ roleText }}</Badge>
        </div>
        <p class="text-[14px] text-[var(--ink-2)]">
          {{
            isIndependentAdmin
              ? '在此进入授权范围内的平台管理功能与系统安全审计入口。'
              : '查看本人授课课程状态、待批改作业与近期教学安排。'
          }}
        </p>
      </div>

      <!-- One primary blue button; secondary action is plain ghost icon + text -->
      <div class="flex items-center gap-2">
        <Button
          v-if="isTeacherView"
          variant="ghost"
          size="sm"
          :disabled="loading"
          data-testid="dashboard-refresh-btn"
          @click="loadOverview"
        >
          <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canCreateCourse"
          size="sm"
          data-testid="dashboard-create-course-btn"
          @click="createSheetOpen = true"
        >
          <Plus :stroke-width="1.75" />
          <span>创建课程</span>
        </Button>
      </div>
    </section>

    <!-- Independent Admin Dashboard -->
    <template v-if="isIndependentAdmin">
      <!-- Handover stat highlight card -->
      <section
        v-if="canViewHandovers"
        class="rounded-[16px] border border-border bg-card p-5"
        data-testid="admin-handover-card"
      >
        <div class="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
          <div class="flex flex-col gap-2">
            <div class="flex items-center gap-2 text-[14px] text-[var(--ink-2)]">
              <ShieldCheck
                class="size-4 shrink-0"
                style="color: var(--accent-orange)"
                :stroke-width="1.5"
                aria-hidden="true"
              />
              <span>课程异常交接</span>
              <Badge
                :variant="
                  handoverCountFailed
                    ? 'bad'
                    : pendingHandoverCount !== null && pendingHandoverCount > 0
                      ? 'wait'
                      : 'secondary'
                "
              >
                {{
                  handoverCountFailed
                    ? '待交接数加载失败'
                    : pendingHandoverCount !== null
                      ? `待交接 ${pendingHandoverCount} 门`
                      : '仅独立管理员'
                }}
              </Badge>
            </div>
            <div v-if="pendingHandoverCount !== null" class="unslop-stat-num text-foreground">
              {{ pendingHandoverCount }}
            </div>
            <p class="max-w-2xl text-[13px] text-muted-foreground">
              仅展示原负责人账号已被禁用的待交接课程最少标识信息，不影响教师日常教学权限隔离。
            </p>
          </div>
          <Button size="sm" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.systemCourseHandovers }">
              <span>前往处理</span>
              <ArrowRight />
            </RouterLink>
          </Button>
        </div>
      </section>

      <!-- Platform Management Shortcuts -->
      <section class="flex flex-col gap-3" data-testid="admin-dashboard-section">
        <div class="flex items-center justify-between border-y border-border py-3.5">
          <div class="flex items-center gap-2">
            <h2 class="text-[17px] font-medium tracking-[-0.01em] text-foreground">平台管理入口</h2>
            <span class="unslop-count-chip">{{ adminShortcuts.length }}</span>
          </div>
          <Badge variant="outline">独立管理员</Badge>
        </div>

        <div
          v-if="adminShortcuts.length > 0"
          class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3"
          data-testid="admin-shortcuts-grid"
        >
          <RouterLink
            v-for="mod in adminShortcuts"
            :key="mod.routeName"
            :to="{ name: mod.routeName }"
            class="group flex items-start gap-3 rounded-[10px] border border-border bg-card p-4 transition-colors outline-none hover:border-[var(--line-deep)] hover:bg-surface-column focus-visible:ring-2 focus-visible:ring-ring"
          >
            <div
              class="flex size-8 shrink-0 items-center justify-center rounded-[6px] border border-border bg-surface-column text-foreground"
            >
              <component :is="mod.icon" class="size-4" :stroke-width="1.5" />
            </div>
            <div class="flex min-w-0 flex-1 flex-col gap-1">
              <div class="flex items-center justify-between gap-2">
                <span class="text-[15px] font-medium text-foreground">{{ mod.title }}</span>
                <ArrowRight
                  class="size-3.5 shrink-0 text-muted-foreground transition-transform group-hover:translate-x-0.5 group-hover:text-foreground"
                  :stroke-width="1.5"
                />
              </div>
              <p class="text-[13px] leading-relaxed text-muted-foreground">{{ mod.description }}</p>
            </div>
          </RouterLink>
        </div>

        <Alert v-else variant="default">
          <ShieldCheck />
          <AlertTitle>暂无已授权管理入口</AlertTitle>
          <AlertDescription>请联系平台超级管理员确认您的角色权限分配。</AlertDescription>
        </Alert>
      </section>
    </template>

    <!-- Teacher & Dual-Role Teacher Dashboard -->
    <template v-else>
      <Alert v-if="errorMessage" variant="destructive" data-testid="dashboard-error-alert">
        <AlertCircle />
        <AlertTitle>
          {{
            isForbidden
              ? '无权访问教学工作台（403）'
              : isServiceUnavailable
                ? '服务暂不可用'
                : '加载工作台数据失败'
          }}
        </AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
          <span>{{ errorMessage }}</span>
          <Button
            v-if="!isForbidden"
            variant="outline"
            size="sm"
            data-testid="dashboard-retry-btn"
            @click="loadOverview"
          >
            <RefreshCw />
            <span>重试</span>
          </Button>
        </AlertDescription>
      </Alert>

      <!-- Stats Skeleton -->
      <section
        v-if="loading && !overview"
        class="grid gap-3 sm:grid-cols-2 lg:grid-cols-5"
        aria-label="加载统计中"
        data-testid="dashboard-loading-skeleton"
      >
        <Skeleton v-for="n in 5" :key="n" class="h-[164px] rounded-[16px]" />
      </section>

      <!-- Fintrack Stat Cards (16px radius, 38px/600 tabular-nums, real share bars) -->
      <section
        v-else-if="overview"
        class="grid gap-3 sm:grid-cols-2 lg:grid-cols-5"
        data-testid="teacher-stats-grid"
      >
        <section
          v-for="card in statCards"
          :key="card.key"
          :data-testid="`stat-${card.key}`"
          class="flex min-h-[164px] flex-col rounded-[16px] border border-border bg-card px-5 pt-4 pb-4"
        >
          <div class="flex min-h-[24px] items-center gap-1.5 text-[14px] text-[var(--ink-2)]">
            <component
              :is="card.icon"
              class="size-[15px] shrink-0"
              :style="{ color: card.iconColor }"
              :stroke-width="1.5"
              aria-hidden="true"
            />
            <span class="truncate">{{ card.label }}</span>
            <span
              v-if="card.sharePercent !== undefined"
              class="ml-auto shrink-0 rounded-[5px] bg-surface-chip px-1.5 py-0.5 text-[11px] font-medium text-foreground tabular-nums"
            >
              {{ card.sharePercent }}%
            </span>
          </div>

          <div
            :class="[
              'mt-3.5',
              card.pending
                ? 'text-[20px] leading-snug font-medium text-muted-foreground'
                : 'unslop-stat-num text-foreground',
            ]"
          >
            {{ card.value }}
          </div>

          <p class="mt-1 text-[12.5px] leading-snug text-muted-foreground">{{ card.hint }}</p>

          <div v-if="card.sharePercent !== undefined" class="mt-auto pt-3">
            <div
              class="unslop-bar"
              role="progressbar"
              :aria-valuenow="card.sharePercent"
              aria-valuemin="0"
              aria-valuemax="100"
              :aria-label="`${card.label}占比 ${card.sharePercent}%`"
            >
              <span
                class="unslop-bar-fill"
                :style="{
                  width: `${card.sharePercent}%`,
                  '--bar-color': card.barColor,
                }"
              />
            </div>
          </div>
        </section>
      </section>

      <!-- Pending Grading -->
      <section v-if="overview" class="flex flex-col gap-3" data-testid="pending-grading-section">
        <div
          class="flex flex-wrap items-center justify-between gap-2 border-y border-border py-3.5"
        >
          <div class="flex items-center gap-2">
            <h2 class="text-[17px] font-medium tracking-[-0.01em] text-foreground">待批改作业</h2>
            <span
              v-if="overview.capabilities.gradingReady && overview.pendingGradingCount !== null"
              class="unslop-count-chip"
            >
              {{ overview.pendingGradingTasks.length }}
            </span>
            <Badge
              v-if="overview.capabilities.gradingReady && overview.pendingGradingCount !== null"
              :variant="overview.pendingGradingCount > 0 ? 'bad' : 'ok'"
            >
              待批改 {{ overview.pendingGradingCount }}
            </Badge>
          </div>
          <span
            v-if="overview.capabilities.gradingReady && overview.pendingGradingCount !== null"
            class="text-xs text-muted-foreground tabular-nums"
          >
            共 {{ overview.pendingGradingTasks.length }} 项任务
          </span>
        </div>

        <Card
          v-if="!overview.capabilities.gradingReady"
          data-testid="pending-grading-no-permission"
        >
          <CardContent class="flex flex-col items-center justify-center gap-1.5 py-8 text-center">
            <ClipboardList class="size-5 text-muted-foreground" :stroke-width="1.5" />
            <p class="text-sm font-medium text-foreground">当前账号暂无批改权限</p>
            <p class="text-xs text-muted-foreground">
              缺少作业批改权限，无法查看待批改作业数量；如需批改请联系课程负责人或管理员授权。
            </p>
          </CardContent>
        </Card>

        <Card
          v-else-if="overview.pendingGradingCount === null"
          data-testid="pending-grading-unavailable"
        >
          <CardContent class="flex flex-col items-center justify-center gap-1.5 py-8 text-center">
            <ClipboardList class="size-5 text-muted-foreground" :stroke-width="1.5" />
            <p class="text-sm font-medium text-foreground">待批改数量暂不可用</p>
            <p class="text-xs text-muted-foreground">请稍后点击刷新重新加载工作台概览。</p>
          </CardContent>
        </Card>

        <Card v-else-if="overview.pendingGradingCount === 0" data-testid="pending-grading-empty">
          <CardContent class="flex flex-col items-center justify-center gap-1.5 py-8 text-center">
            <ClipboardList class="size-5 text-muted-foreground" :stroke-width="1.5" />
            <p class="text-sm font-medium text-foreground">暂无待批改作业</p>
            <p class="text-xs text-muted-foreground">
              进行中课程已发布的作业任务中，没有待评价的学生提交。
            </p>
          </CardContent>
        </Card>

        <div
          v-else
          class="rounded-[12px] bg-surface-column p-1.5"
          data-testid="pending-grading-list"
        >
          <div class="grid gap-1.5 sm:grid-cols-2 lg:grid-cols-3">
            <RouterLink
              v-for="item in overview.pendingGradingTasks"
              :key="`${item.courseId}-${item.taskId}`"
              :to="{
                name: ROUTE_NAMES.courseTaskEdit,
                params: { courseId: item.courseId, taskId: item.taskId },
                query: { grading: '1' },
              }"
              :data-testid="`pending-grading-task-${item.taskId}`"
              class="group flex flex-col rounded-[10px] border border-border bg-card px-3.5 py-3 transition-colors outline-none hover:border-[var(--line-deep)] focus-visible:ring-2 focus-visible:ring-ring"
            >
              <div class="flex items-center justify-between gap-2">
                <span class="truncate text-[12px] font-medium text-muted-foreground">
                  {{ item.courseName }}
                </span>
                <Badge variant="bad">{{ item.pendingCount }} 份待批改</Badge>
              </div>
              <h3 class="mt-3 line-clamp-2 text-[15px] leading-snug font-medium text-foreground">
                {{ item.title || '未命名任务' }}
              </h3>
              <p class="mt-1 line-clamp-1 text-[12.5px] text-muted-foreground">
                {{ item.className }}
                <template v-if="item.taskType">
                  · {{ formatTaskType(item.taskType as CourseTaskType | null) }}
                </template>
              </p>
              <div
                class="mt-3.5 flex items-center justify-between gap-2 border-t border-border pt-2.5 text-[11.5px]"
              >
                <span
                  v-if="item.dueAt"
                  class="inline-flex items-center gap-1 text-foreground tabular-nums"
                >
                  <CalendarClock class="size-3 shrink-0" :stroke-width="1.5" aria-hidden="true" />
                  截止 {{ formatUtcToBeijingMinute(item.dueAt) }}
                </span>
                <span v-else class="text-muted-foreground">未设置截止时间</span>
                <span class="inline-flex items-center gap-1 font-medium text-primary">
                  进入批改
                  <ArrowRight class="size-3" :stroke-width="1.75" aria-hidden="true" />
                </span>
              </div>
            </RouterLink>
          </div>
        </div>
      </section>

      <!-- Recent Courses -->
      <section class="flex flex-col gap-3" data-testid="recent-courses-section">
        <div class="flex items-center justify-between gap-2 border-y border-border py-3.5">
          <div class="flex items-center gap-2">
            <h2 class="text-[17px] font-medium tracking-[-0.01em] text-foreground">本人授课课程</h2>
            <span v-if="overview" class="unslop-count-chip">
              {{ overview.recentCourses.length }}
            </span>
          </div>
          <Button variant="ghost" size="sm" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.courses }">
              <span>查看全部</span>
              <ArrowRight :stroke-width="1.5" />
            </RouterLink>
          </Button>
        </div>

        <div
          v-if="loading && !overview"
          class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3"
          aria-hidden="true"
        >
          <Skeleton v-for="n in 3" :key="n" class="h-40 rounded-[10px]" />
        </div>

        <div
          v-else-if="overview && overview.recentCourses.length > 0"
          class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3"
        >
          <RouterLink
            v-for="course in overview.recentCourses"
            :key="course.id"
            :to="{ name: ROUTE_NAMES.courseOverview, params: { courseId: course.id } }"
            class="group flex flex-col overflow-hidden rounded-[10px] border border-border bg-card transition-colors outline-none hover:border-[var(--line-deep)] focus-visible:ring-2 focus-visible:ring-ring"
          >
            <CourseCoverBanner :cover-key="course.coverKey" :course-no="course.courseNo" compact>
              <template #badge>
                <Badge variant="secondary">
                  {{ formatCourseRole(course.myCourseRole) }}
                </Badge>
              </template>
            </CourseCoverBanner>
            <div class="flex flex-1 flex-col gap-2 p-3.5">
              <div class="flex items-start justify-between gap-2">
                <h3 class="line-clamp-1 text-[15px] font-medium text-foreground">
                  {{ course.name }}
                </h3>
                <CourseStatusBadge :status="course.status" />
              </div>
              <p class="line-clamp-1 text-[12.5px] text-muted-foreground">
                {{ course.className }} ·
                {{ formatCourseSemester(course.academicYear, course.term) }}
              </p>
              <div
                class="mt-auto flex items-center justify-between gap-2 border-t border-border pt-2.5 text-[11.5px]"
              >
                <span class="inline-flex items-center gap-1 text-foreground tabular-nums">
                  <Users class="size-3 shrink-0" :stroke-width="1.5" aria-hidden="true" />
                  {{ course.studentCount }} 名学生
                </span>
                <span
                  v-if="course.dateReminder"
                  class="inline-flex items-center gap-1 font-medium text-status-wait"
                >
                  <CalendarClock class="size-3" :stroke-width="1.5" aria-hidden="true" />
                  {{ formatCourseDateReminder(course.dateReminder) }}
                </span>
              </div>
            </div>
          </RouterLink>
        </div>

        <Card v-else-if="overview" data-testid="dashboard-courses-empty">
          <CardContent class="flex flex-col items-center justify-center gap-3 py-10 text-center">
            <BookOpen class="size-6 text-muted-foreground" :stroke-width="1.5" aria-hidden="true" />
            <div class="flex flex-col gap-1">
              <p class="text-sm font-medium text-foreground">您还没有授课课程</p>
              <p class="text-xs text-muted-foreground">
                创建一门筹备中的课程后，即可进入课程工作空间管理课程信息与后续教学内容。
              </p>
            </div>
            <Button v-if="canCreateCourse" size="sm" @click="createSheetOpen = true">
              <Plus />
              <span>创建第一门课程</span>
            </Button>
          </CardContent>
        </Card>
      </section>

      <!-- Upcoming Arrangements -->
      <section
        v-if="overview || loading"
        class="flex flex-col gap-3"
        data-testid="upcoming-arrangements-section"
      >
        <div
          class="flex flex-wrap items-center justify-between gap-2 border-y border-border py-3.5"
        >
          <div class="flex items-center gap-2">
            <h2 class="text-[17px] font-medium tracking-[-0.01em] text-foreground">近期教学安排</h2>
            <span v-if="overview" class="unslop-count-chip">
              {{ overview.upcomingArrangements.length }}
            </span>
            <Badge variant="secondary">未来 7 天</Badge>
          </div>
          <span v-if="overview" class="text-xs text-muted-foreground tabular-nums">
            共 {{ overview.upcomingArrangements.length }} 项
          </span>
        </div>

        <div
          v-if="loading && !overview"
          class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3"
          aria-label="加载近期安排中"
          data-testid="upcoming-arrangements-loading"
        >
          <Skeleton v-for="n in 3" :key="n" class="h-28 rounded-[10px]" />
        </div>

        <Card
          v-else-if="overview && overview.upcomingArrangements.length === 0"
          data-testid="upcoming-arrangements-empty"
        >
          <CardContent class="flex flex-col items-center justify-center gap-1.5 py-8 text-center">
            <CalendarClock class="size-5 text-muted-foreground" :stroke-width="1.5" />
            <p class="text-sm font-medium text-foreground">未来 7 天内暂无教学安排</p>
            <p class="text-xs text-muted-foreground">
              窗口内没有已发布任务到期，也没有筹备课程开课或进行中课程结课日期。
            </p>
          </CardContent>
        </Card>

        <div
          v-else-if="overview"
          class="rounded-[12px] bg-surface-column p-1.5"
          data-testid="upcoming-arrangements-list"
        >
          <div class="grid gap-1.5 sm:grid-cols-2 lg:grid-cols-3">
            <RouterLink
              v-for="(item, idx) in overview.upcomingArrangements"
              :key="`${item.type}-${item.taskId ?? item.courseId}-${idx}`"
              :to="
                item.type === 'TASK_DUE'
                  ? { name: ROUTE_NAMES.courseTasks, params: { courseId: item.courseId } }
                  : { name: ROUTE_NAMES.courseOverview, params: { courseId: item.courseId } }
              "
              :data-testid="`upcoming-arrangement-${item.type}-${item.taskId ?? item.courseId}`"
              class="flex flex-col rounded-[10px] border border-border bg-card px-3.5 py-3 transition-colors outline-none hover:border-[var(--line-deep)] focus-visible:ring-2 focus-visible:ring-ring"
            >
              <div class="flex items-center justify-between gap-2">
                <span class="truncate text-[12px] font-medium text-muted-foreground">
                  {{ item.courseName }}
                </span>
                <Badge :variant="item.type === 'TASK_DUE' ? 'wait' : 'track'">
                  {{ arrangementTypeLabel(item.type) }}
                </Badge>
              </div>
              <h3 class="mt-3 line-clamp-2 text-[15px] leading-snug font-medium text-foreground">
                {{ item.type === 'TASK_DUE' ? item.title || '未命名任务' : item.courseName }}
              </h3>
              <p class="mt-1 line-clamp-1 text-[12.5px] text-muted-foreground">
                {{
                  item.type === 'TASK_DUE'
                    ? `${item.className} · 任务截止`
                    : `${item.className} · 课程${formatCourseStatus(item.courseStatus)}`
                }}
              </p>
              <div v-if="item.type === 'TASK_DUE'" class="mt-2.5 flex flex-wrap gap-1">
                <Badge variant="secondary">{{ arrangementTaskType(item) }}</Badge>
                <Badge variant="secondary">{{ arrangementTaskRequirement(item) }}</Badge>
                <Badge variant="secondary">{{ arrangementTaskPriority(item) }}</Badge>
              </div>
              <div
                class="mt-auto flex items-center gap-1.5 border-t border-border pt-2.5 text-[11.5px] text-foreground tabular-nums"
                :class="item.type === 'TASK_DUE' ? 'mt-3' : 'mt-3.5'"
              >
                <CalendarClock class="size-3 shrink-0" :stroke-width="1.5" aria-hidden="true" />
                <span>{{ arrangementTime(item) }}</span>
              </div>
            </RouterLink>
          </div>
        </div>
      </section>

      <!-- Dual-role teacher extra management shortcuts -->
      <section
        v-if="isDualRoleTeacher && adminShortcuts.length > 0"
        class="flex flex-col gap-3"
        data-testid="dual-role-admin-shortcuts"
      >
        <div class="flex items-center justify-between gap-2 border-y border-border py-3.5">
          <div class="flex items-center gap-2">
            <h2 class="text-[17px] font-medium tracking-[-0.01em] text-foreground">
              系统管理快捷入口
            </h2>
            <span class="unslop-count-chip">{{ adminShortcuts.length }}</span>
          </div>
          <Badge variant="outline">兼任管理员</Badge>
        </div>
        <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <RouterLink
            v-for="mod in adminShortcuts"
            :key="mod.routeName"
            :to="{ name: mod.routeName }"
            class="group flex items-start gap-3 rounded-[10px] border border-border bg-card p-4 transition-colors outline-none hover:border-[var(--line-deep)] hover:bg-surface-column focus-visible:ring-2 focus-visible:ring-ring"
          >
            <div
              class="flex size-8 shrink-0 items-center justify-center rounded-[6px] border border-border bg-surface-column text-foreground"
            >
              <component :is="mod.icon" class="size-4" :stroke-width="1.5" />
            </div>
            <div class="flex min-w-0 flex-1 flex-col gap-1">
              <div class="flex items-center justify-between gap-2">
                <span class="text-[15px] font-medium text-foreground">{{ mod.title }}</span>
                <ArrowRight
                  class="size-3.5 shrink-0 text-muted-foreground transition-transform group-hover:translate-x-0.5 group-hover:text-foreground"
                  :stroke-width="1.5"
                />
              </div>
              <p class="text-[13px] leading-relaxed text-muted-foreground">{{ mod.description }}</p>
            </div>
          </RouterLink>
        </div>
      </section>

      <CourseFormSheet v-model:open="createSheetOpen" mode="create" @saved="handleCourseCreated" />
    </template>
  </div>
</template>

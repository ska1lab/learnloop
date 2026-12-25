<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  ArrowRight,
  BookOpen,
  CalendarClock,
  ClipboardList,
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
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { usePermission } from '@/composables/usePermission'
import { formatIdentityLabel, getVisibleWorkbenchShortcuts } from '@/config/navigation'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import {
  formatCourseDateReminder,
  formatCourseRole,
  formatCourseSemester,
  type CourseDetail,
  type TeachingOverview,
} from '@/types/course'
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

const statCards = computed(() => {
  if (!overview.value) return []
  const data = overview.value
  return [
    {
      key: 'ongoing',
      label: '进行中课程',
      value: String(data.ongoingCourseCount),
      hint: '当前正在授课的课程',
      pending: false,
    },
    {
      key: 'preparing',
      label: '筹备中课程',
      value: String(data.preparingCourseCount),
      hint: '可继续完善信息后开启',
      pending: false,
    },
    {
      key: 'archived',
      label: '已归档课程',
      value: String(data.archivedCourseCount),
      hint: '支持只读查阅或恢复',
      pending: false,
    },
    {
      key: 'draft-tasks',
      label: '待发布草稿',
      value: data.pendingDraftTaskCount !== null ? String(data.pendingDraftTaskCount) : '待接入',
      hint: data.capabilities.tasksReady ? '尚未确认发布的任务' : 'M2.3 教学任务接入后汇总',
      pending: data.pendingDraftTaskCount === null,
    },
    {
      key: 'upcoming-tasks',
      label: '近期截止任务',
      value: data.upcomingDueTaskCount !== null ? String(data.upcomingDueTaskCount) : '待接入',
      hint: data.capabilities.tasksReady ? '近期即将截止的必做任务' : 'M2.3 教学任务接入后汇总',
      pending: data.upcomingDueTaskCount === null,
    },
  ]
})

async function loadOverview() {
  if (!isTeacherView.value) return
  if (abortController) {
    abortController.abort()
  }
  const controller = new AbortController()
  abortController = controller
  const seq = ++requestSeq
  loading.value = true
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
    <!-- Greeting Header -->
    <section
      class="flex flex-col justify-between gap-4 border-b border-border pb-5 sm:flex-row sm:items-end"
    >
      <div class="flex flex-col gap-1.5">
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-2xl font-semibold tracking-tight text-foreground">
            {{ greeting }}，{{ displayName }}
          </h1>
          <Badge variant="accent">{{ roleText }}</Badge>
        </div>
        <p class="max-w-2xl text-sm leading-relaxed text-muted-foreground">
          {{
            isIndependentAdmin
              ? '在此进入授权范围内的平台管理功能与系统安全审计入口。'
              : '查看本人授课课程状态、快速创建新课程并进入课程工作空间。'
          }}
        </p>
      </div>

      <div class="flex items-center gap-2">
        <Button
          v-if="isTeacherView"
          variant="outline"
          size="sm"
          :disabled="loading"
          @click="loadOverview"
        >
          <RefreshCw :class="loading ? 'animate-spin' : ''" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canCreateCourse"
          size="sm"
          data-testid="dashboard-create-course-btn"
          @click="createSheetOpen = true"
        >
          <Plus />
          <span>创建课程</span>
        </Button>
      </div>
    </section>

    <!-- Independent Admin Dashboard -->
    <template v-if="isIndependentAdmin">
      <section class="flex flex-col gap-3" data-testid="admin-dashboard-section">
        <div class="flex items-center justify-between">
          <h2 class="text-base font-semibold tracking-tight text-foreground">平台管理入口</h2>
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
            class="group flex items-start gap-3.5 rounded-xl border border-border bg-card p-4 transition-colors outline-none hover:border-primary/40 hover:bg-accent/40 focus-visible:ring-2 focus-visible:ring-ring"
          >
            <div
              class="flex size-9 shrink-0 items-center justify-center rounded-lg bg-accent text-primary"
            >
              <component :is="mod.icon" class="size-4" />
            </div>
            <div class="flex min-w-0 flex-col gap-1">
              <div class="flex items-center gap-2">
                <span class="text-sm font-medium text-foreground">{{ mod.title }}</span>
                <Badge variant="accent" class="px-1.5 py-0 text-[11px]">已上线</Badge>
              </div>
              <p class="text-xs leading-relaxed text-muted-foreground">{{ mod.description }}</p>
            </div>
          </RouterLink>
        </div>

        <Alert v-else variant="default">
          <ShieldCheck />
          <AlertTitle>暂无已授权管理入口</AlertTitle>
          <AlertDescription>请联系平台超级管理员确认您的角色权限分配。</AlertDescription>
        </Alert>
      </section>

      <Card v-if="canViewHandovers" data-testid="admin-handover-card">
        <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div class="flex flex-col gap-1">
            <div class="flex items-center gap-2">
              <ShieldCheck class="size-4 text-primary" aria-hidden="true" />
              <CardTitle class="text-sm">课程异常交接</CardTitle>
              <Badge
                :variant="handoverCountFailed ? 'destructive' : 'accent'"
                class="px-1.5 py-0 text-[11px]"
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
            <CardDescription>
              仅展示原负责人账号已被禁用的待交接课程最少标识信息，不影响教师日常教学权限隔离。
            </CardDescription>
          </div>
          <Button size="sm" variant="outline" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.systemCourseHandovers }">
              <span>前往处理</span>
              <ArrowRight />
            </RouterLink>
          </Button>
        </CardHeader>
      </Card>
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
        <div
          v-for="n in 5"
          :key="n"
          class="h-24 animate-pulse rounded-xl border border-border bg-muted/50"
        />
      </section>

      <!-- Real Stats -->
      <section
        v-else-if="overview"
        class="grid gap-3 sm:grid-cols-2 lg:grid-cols-5"
        data-testid="teacher-stats-grid"
      >
        <Card
          v-for="card in statCards"
          :key="card.key"
          class="gap-1.5 py-4"
          :data-testid="`stat-${card.key}`"
        >
          <CardHeader class="px-4 pb-0">
            <CardDescription class="text-xs font-medium">{{ card.label }}</CardDescription>
          </CardHeader>
          <CardContent class="flex flex-col gap-1 px-4 pt-0">
            <span
              :class="[
                'text-2xl font-semibold tracking-tight',
                card.pending ? 'text-base text-muted-foreground' : 'text-foreground',
              ]"
            >
              {{ card.value }}
            </span>
            <span class="text-[11px] text-muted-foreground">{{ card.hint }}</span>
          </CardContent>
        </Card>
      </section>

      <!-- Recent Courses -->
      <section class="flex flex-col gap-3" data-testid="recent-courses-section">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <BookOpen class="size-4 text-primary" aria-hidden="true" />
            <h2 class="text-base font-semibold tracking-tight text-foreground">本人授课课程</h2>
          </div>
          <Button variant="ghost" size="sm" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.courses }">
              <span>查看全部</span>
              <ArrowRight />
            </RouterLink>
          </Button>
        </div>

        <div
          v-if="loading && !overview"
          class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3"
          aria-hidden="true"
        >
          <div
            v-for="n in 3"
            :key="n"
            class="h-44 animate-pulse rounded-xl border border-border bg-muted/50"
          />
        </div>

        <div
          v-else-if="overview && overview.recentCourses.length > 0"
          class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3"
        >
          <RouterLink
            v-for="course in overview.recentCourses"
            :key="course.id"
            :to="{ name: ROUTE_NAMES.courseOverview, params: { courseId: course.id } }"
            class="group overflow-hidden rounded-xl border border-border bg-card transition-all outline-none hover:border-primary/40 hover:shadow-sm focus-visible:ring-2 focus-visible:ring-ring"
          >
            <CourseCoverBanner :cover-key="course.coverKey" :course-no="course.courseNo" compact>
              <template #badge>
                <Badge
                  variant="outline"
                  class="border-white/25 bg-black/25 text-[11px] text-white backdrop-blur-[2px]"
                >
                  {{ formatCourseRole(course.myCourseRole) }}
                </Badge>
              </template>
            </CourseCoverBanner>
            <div class="flex flex-col gap-2 p-4">
              <div class="flex items-start justify-between gap-2">
                <h3 class="line-clamp-1 text-sm font-semibold text-foreground">
                  {{ course.name }}
                </h3>
                <CourseStatusBadge :status="course.status" />
              </div>
              <p class="line-clamp-1 text-xs text-muted-foreground">
                {{ course.className }} ·
                {{ formatCourseSemester(course.academicYear, course.term) }}
              </p>
              <div
                class="flex items-center justify-between gap-2 pt-1 text-xs text-muted-foreground"
              >
                <span class="inline-flex items-center gap-1">
                  <Users class="size-3.5" aria-hidden="true" />
                  {{ course.studentCount }} 名学生
                </span>
                <span
                  v-if="course.dateReminder"
                  class="inline-flex items-center gap-1 text-[11px] text-amber-700 dark:text-amber-300"
                >
                  <CalendarClock class="size-3" aria-hidden="true" />
                  {{ formatCourseDateReminder(course.dateReminder) }}
                </span>
              </div>
            </div>
          </RouterLink>
        </div>

        <Card v-else-if="overview" data-testid="dashboard-courses-empty">
          <CardContent class="flex flex-col items-center justify-center gap-3 py-10 text-center">
            <BookOpen class="size-8 text-muted-foreground/60" aria-hidden="true" />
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

      <!-- Upcoming Arrangements Placeholder -->
      <section class="flex flex-col gap-3" data-testid="upcoming-arrangements-section">
        <div class="flex items-center gap-2">
          <ClipboardList class="size-4 text-primary" aria-hidden="true" />
          <h2 class="text-base font-semibold tracking-tight text-foreground">近期教学安排</h2>
          <Badge variant="outline" class="px-1.5 py-0 text-[11px]">待 M2.3 接入</Badge>
        </div>
        <Card>
          <CardContent class="flex flex-col items-center justify-center gap-1.5 py-8 text-center">
            <p class="text-sm font-medium text-muted-foreground">
              近期教学安排将在 M2.3 教学任务接入后展示
            </p>
            <p class="text-xs text-muted-foreground">当前不展示虚构任务或截止提醒数据。</p>
          </CardContent>
        </Card>
      </section>

      <!-- Dual-role teacher extra management shortcuts -->
      <section
        v-if="isDualRoleTeacher && adminShortcuts.length > 0"
        class="flex flex-col gap-3 border-t border-border pt-6"
        data-testid="dual-role-admin-shortcuts"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <ShieldCheck class="size-4 text-primary" aria-hidden="true" />
            <h2 class="text-base font-semibold tracking-tight text-foreground">系统管理快捷入口</h2>
          </div>
          <Badge variant="outline">兼任管理员</Badge>
        </div>
        <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <RouterLink
            v-for="mod in adminShortcuts"
            :key="mod.routeName"
            :to="{ name: mod.routeName }"
            class="group flex items-start gap-3.5 rounded-xl border border-border bg-card p-4 transition-colors outline-none hover:border-primary/40 hover:bg-accent/40 focus-visible:ring-2 focus-visible:ring-ring"
          >
            <div
              class="flex size-9 shrink-0 items-center justify-center rounded-lg bg-accent text-primary"
            >
              <component :is="mod.icon" class="size-4" />
            </div>
            <div class="flex min-w-0 flex-col gap-1">
              <div class="flex items-center gap-2">
                <span class="text-sm font-medium text-foreground">{{ mod.title }}</span>
                <Badge variant="accent" class="px-1.5 py-0 text-[11px]">已上线</Badge>
              </div>
              <p class="text-xs leading-relaxed text-muted-foreground">{{ mod.description }}</p>
            </div>
          </RouterLink>
        </div>
      </section>

      <CourseFormSheet v-model:open="createSheetOpen" mode="create" @saved="handleCourseCreated" />
    </template>
  </div>
</template>

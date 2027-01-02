<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  AlertCircle,
  ArrowLeft,
  BarChart3,
  BookOpen,
  CalendarClock,
  ClipboardList,
  FileText,
  GitFork,
  MessageCircleQuestion,
  RefreshCw,
  Settings,
  ShieldAlert,
  Users,
} from 'lucide-vue-next'
import CourseCoverBanner from '@/components/courses/CourseCoverBanner.vue'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { canAccessEntry, getPageAccessRule } from '@/config/navigation'
import { ROUTE_NAMES, type AppRouteName } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import { formatCourseDateReminder, formatCourseRole, formatCourseSemester } from '@/types/course'

const route = useRoute()
const courseContext = useCourseContextStore()
const authStore = useAuthStore()

const courseId = computed(() => String(route.params.courseId ?? ''))
const course = computed(() => courseContext.currentCourse)

const workspaceTabs: Array<{
  name: AppRouteName
  label: string
  icon: typeof BookOpen
}> = [
  { name: ROUTE_NAMES.courseOverview, label: '概览', icon: BookOpen },
  { name: ROUTE_NAMES.courseMembers, label: '成员管理', icon: Users },
  { name: ROUTE_NAMES.courseKnowledge, label: '知识点', icon: GitFork },
  { name: ROUTE_NAMES.courseMaterials, label: '教学资料', icon: FileText },
  { name: ROUTE_NAMES.courseQa, label: '课程问答', icon: MessageCircleQuestion },
  { name: ROUTE_NAMES.courseTasks, label: '教学任务', icon: ClipboardList },
  { name: ROUTE_NAMES.courseAnalytics, label: '学情分析', icon: BarChart3 },
  { name: ROUTE_NAMES.courseSettings, label: '课程设置', icon: Settings },
]
const visibleTabs = computed(() =>
  workspaceTabs.filter((tab) => canAccessEntry(authStore.user, getPageAccessRule(tab.name))),
)

function isTabActive(tabName: AppRouteName): boolean {
  if (route.name === tabName) return true
  if (
    tabName === ROUTE_NAMES.courseTasks &&
    (route.name === ROUTE_NAMES.courseTaskNew ||
      route.name === ROUTE_NAMES.courseTaskEdit ||
      route.name === ROUTE_NAMES.courseTaskProgress)
  ) {
    return true
  }
  return false
}

let lastForegroundRefreshAt = 0
const FOREGROUND_REFRESH_COOLDOWN_MS = 3000

function refreshCourseOnForeground() {
  if (!courseId.value || courseContext.loading) return
  if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return
  const now = Date.now()
  if (now - lastForegroundRefreshAt < FOREGROUND_REFRESH_COOLDOWN_MS) return
  lastForegroundRefreshAt = now
  courseContext.loadCourse(courseId.value)
}

watch(
  courseId,
  (nextId) => {
    lastForegroundRefreshAt = Date.now()
    courseContext.loadCourse(nextId)
  },
  { immediate: true },
)

onMounted(() => {
  if (typeof window !== 'undefined') {
    window.addEventListener('focus', refreshCourseOnForeground)
  }
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', refreshCourseOnForeground)
  }
})

onBeforeUnmount(() => {
  if (typeof window !== 'undefined') {
    window.removeEventListener('focus', refreshCourseOnForeground)
  }
  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', refreshCourseOnForeground)
  }
  courseContext.reset()
})
</script>

<template>
  <div class="flex flex-col gap-5">
    <!-- Top back link -->
    <div>
      <Button variant="ghost" size="sm" as-child class="-ml-2">
        <RouterLink :to="{ name: ROUTE_NAMES.courses }">
          <ArrowLeft />
          <span>返回课程列表</span>
        </RouterLink>
      </Button>
    </div>

    <!-- Loading skeleton -->
    <div
      v-if="courseContext.loading && !course"
      class="flex flex-col gap-4"
      data-testid="workspace-loading"
    >
      <Skeleton class="h-32 rounded-[10px]" />
      <Skeleton class="h-10 rounded-[8px]" />
      <Skeleton class="h-56 rounded-[10px]" />
    </div>

    <!-- Forbidden (403) state — session preserved -->
    <Alert
      v-else-if="courseContext.errorKind === 'forbidden'"
      variant="destructive"
      data-testid="workspace-forbidden-alert"
    >
      <ShieldAlert />
      <AlertTitle>无权访问该课程（403）</AlertTitle>
      <AlertDescription class="flex flex-col gap-3">
        <span>
          {{ courseContext.forbiddenMessage || '您无权访问该课程，或已不再是该课程的教师成员。' }}
          当前登录会话保持有效。
        </span>
        <div>
          <Button variant="outline" size="sm" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.courses }">返回可访问课程列表</RouterLink>
          </Button>
        </div>
      </AlertDescription>
    </Alert>

    <!-- Generic / 503 error state -->
    <Alert
      v-else-if="courseContext.error"
      variant="destructive"
      data-testid="workspace-error-alert"
    >
      <AlertCircle />
      <AlertTitle>
        {{
          courseContext.errorKind === 'service_unavailable'
            ? '课程服务暂不可用'
            : '加载课程信息失败'
        }}
      </AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
        <span>{{ courseContext.error }}</span>
        <Button
          variant="outline"
          size="sm"
          data-testid="workspace-retry-btn"
          @click="courseContext.loadCourse(courseId)"
        >
          <RefreshCw />
          <span>重试</span>
        </Button>
      </AlertDescription>
    </Alert>

    <!-- Workspace loaded -->
    <template v-else-if="course">
      <section
        class="overflow-hidden rounded-[10px] border border-border bg-card"
        data-testid="workspace-header"
      >
        <CourseCoverBanner :cover-key="course.coverKey" :course-no="course.courseNo" compact>
          <template #badge>
            <div class="flex items-center gap-1.5">
              <Badge variant="secondary">
                {{ formatCourseRole(course.myCourseRole) }}
              </Badge>
              <Badge variant="outline" class="font-mono">v{{ course.version }}</Badge>
            </div>
          </template>
        </CourseCoverBanner>

        <div class="flex flex-col gap-3 px-5 py-4">
          <div class="flex flex-wrap items-start justify-between gap-3">
            <div class="flex min-w-0 flex-col gap-1">
              <div class="flex flex-wrap items-center gap-2">
                <h1
                  class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground"
                >
                  {{ course.name }}
                </h1>
                <CourseStatusBadge :status="course.status" />
              </div>
              <p class="text-[13.5px] text-[var(--ink-2)]">
                {{ course.className }} ·
                {{ formatCourseSemester(course.academicYear, course.term) }} · 编号
                <span class="font-mono text-xs text-foreground">{{ course.courseNo }}</span>
              </p>
            </div>
            <div class="flex items-center gap-2 text-xs text-muted-foreground">
              <span>负责人：{{ course.owner.realName }}</span>
            </div>
          </div>

          <!-- Date reminder alert -->
          <Alert
            v-if="course.dateReminder"
            variant="accent"
            class="border-status-wait/25 bg-status-wait-bg text-status-wait [&>svg]:text-status-wait"
            data-testid="workspace-date-reminder"
          >
            <CalendarClock />
            <AlertTitle>
              {{ course.dateReminder === 'READY_TO_OPEN' ? '开课提醒' : '结课归档提醒' }}
            </AlertTitle>
            <AlertDescription class="text-status-wait/90">
              {{
                formatCourseDateReminder(course.dateReminder)
              }}。日期仅作提醒，不会自动变更课程状态。
            </AlertDescription>
          </Alert>
        </div>

        <!-- Fintrack Workspace navigation tabs -->
        <nav
          aria-label="课程工作空间导航"
          class="flex items-center gap-1 overflow-x-auto border-t border-border px-4 py-2"
        >
          <RouterLink
            v-for="tab in visibleTabs"
            :key="tab.name"
            :to="{ name: tab.name, params: { courseId: course.id } }"
            :aria-current="isTabActive(tab.name) ? 'page' : undefined"
            :data-testid="`workspace-tab-${tab.name}`"
            :class="[
              'inline-flex h-[36px] shrink-0 items-center gap-1.5 rounded-[6px] px-2.5 text-[13.5px] transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
              isTabActive(tab.name)
                ? 'bg-surface-active font-medium text-foreground'
                : 'text-[var(--ink-2)] hover:text-foreground',
            ]"
          >
            <component
              :is="tab.icon"
              :class="[
                'size-4',
                isTabActive(tab.name) ? 'text-foreground' : 'text-muted-foreground',
              ]"
              :stroke-width="1.5"
              aria-hidden="true"
            />
            <span>{{ tab.label }}</span>
          </RouterLink>
        </nav>
      </section>

      <RouterView />
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  BookOpen,
  CalendarClock,
  ChevronLeft,
  ChevronRight,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  Users,
} from 'lucide-vue-next'
import { fetchCoursesApi } from '@/api/courses'
import CourseCoverBanner from '@/components/courses/CourseCoverBanner.vue'
import CourseFormSheet from '@/components/courses/CourseFormSheet.vue'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { usePermission } from '@/composables/usePermission'
import { ROUTE_NAMES } from '@/config/pages'
import {
  buildAcademicYearOptions,
  COURSE_ROLE_OPTIONS,
  COURSE_STATUS_OPTIONS,
  COURSE_TERM_OPTIONS,
  formatCourseDateReminder,
  formatCourseRole,
  formatCourseSemester,
  type CourseCard,
  type CourseDetail,
  type CourseRole,
  type CourseStatus,
  type CourseTerm,
} from '@/types/course'
import { isApiError } from '@/utils/request'

const router = useRouter()
const { hasPermission } = usePermission()

const PAGE_SIZE = 12

const filters = reactive({
  keyword: '',
  academicYear: '' as string,
  term: '' as CourseTerm | '',
  courseRole: '' as CourseRole | '',
  status: '' as CourseStatus | '',
})

const pageNo = ref(1)
const total = ref(0)
const courses = ref<CourseCard[]>([])
const loading = ref(false)
const errorMessage = ref('')
const isServiceUnavailable = ref(false)
const isForbidden = ref(false)
const createSheetOpen = ref(false)

let abortController: AbortController | null = null
let requestSeq = 0

const academicYearOptions = buildAcademicYearOptions()
const canCreateCourse = computed(() => hasPermission('course:course:create'))
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))
const hasActiveFilters = computed(() =>
  Boolean(
    filters.keyword.trim() ||
    filters.academicYear ||
    filters.term ||
    filters.courseRole ||
    filters.status,
  ),
)

async function loadCourses() {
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
    const academicYearNum = filters.academicYear ? Number(filters.academicYear) : undefined
    const res = await fetchCoursesApi(
      {
        pageNo: pageNo.value,
        pageSize: PAGE_SIZE,
        keyword: filters.keyword,
        academicYear: Number.isFinite(academicYearNum) ? academicYearNum : undefined,
        term: filters.term,
        courseRole: filters.courseRole,
        status: filters.status,
      },
      controller.signal,
    )
    if (seq !== requestSeq) return
    courses.value = res.list
    total.value = res.total
  } catch (err) {
    if (seq !== requestSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    courses.value = []
    total.value = 0
    if (isApiError(err) && err.kind === 'forbidden') {
      isForbidden.value = true
      errorMessage.value = err.message || '当前账号无权查看课程列表，登录会话已保留。'
    } else if (isApiError(err) && err.kind === 'service_unavailable') {
      isServiceUnavailable.value = true
      errorMessage.value = err.message || '课程服务暂不可用，请稍后重试'
    } else {
      errorMessage.value =
        err instanceof Error && err.message ? err.message : '加载课程列表失败，请重试'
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

function handleSearch() {
  pageNo.value = 1
  loadCourses()
}

function handleResetFilters() {
  filters.keyword = ''
  filters.academicYear = ''
  filters.term = ''
  filters.courseRole = ''
  filters.status = ''
  pageNo.value = 1
  loadCourses()
}

function goToPage(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value || nextPage === pageNo.value) return
  pageNo.value = nextPage
  loadCourses()
}

function handleCourseCreated(course: CourseDetail) {
  router.push({
    name: ROUTE_NAMES.courseOverview,
    params: { courseId: course.id },
  })
}

onMounted(() => {
  loadCourses()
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
  <div class="flex flex-col gap-5">
    <!-- Page Header -->
    <section
      class="flex flex-col justify-between gap-3 border-b border-border pb-4 sm:flex-row sm:items-end"
    >
      <div class="flex flex-col gap-1">
        <div class="flex items-center gap-2">
          <h1 class="text-xl font-semibold tracking-tight text-foreground">课程列表</h1>
          <Badge variant="outline" data-testid="courses-total-badge">{{ total }} 门</Badge>
        </div>
        <p class="text-sm text-muted-foreground">
          按课程名称、编号或教学班筛选本人授课课程。优先展示进行中课程，已归档课程可单独筛选并恢复。
        </p>
      </div>
      <div class="flex items-center gap-2">
        <Button variant="outline" size="sm" :disabled="loading" @click="loadCourses">
          <RefreshCw :class="loading ? 'animate-spin' : ''" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canCreateCourse"
          size="sm"
          data-testid="create-course-btn"
          @click="createSheetOpen = true"
        >
          <Plus />
          <span>创建课程</span>
        </Button>
      </div>
    </section>

    <!-- Filters Bar -->
    <form
      class="grid gap-2.5 rounded-xl border border-border bg-card p-3.5 sm:grid-cols-2 lg:grid-cols-6"
      data-testid="courses-filter-form"
      @submit.prevent="handleSearch"
    >
      <div class="relative sm:col-span-2 lg:col-span-2">
        <Search
          class="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground"
          aria-hidden="true"
        />
        <Input
          v-model="filters.keyword"
          class="pl-8"
          placeholder="搜索课程名称、编号或教学班"
          aria-label="搜索课程关键词"
          data-testid="courses-keyword-input"
        />
      </div>

      <select
        v-model="filters.academicYear"
        aria-label="筛选学年"
        data-testid="courses-year-select"
        class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
        @change="handleSearch"
      >
        <option value="">全部学年</option>
        <option v-for="year in academicYearOptions" :key="year" :value="String(year)">
          {{ year }}–{{ year + 1 }} 学年
        </option>
      </select>

      <select
        v-model="filters.term"
        aria-label="筛选学期"
        data-testid="courses-term-select"
        class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
        @change="handleSearch"
      >
        <option value="">全部学期</option>
        <option v-for="opt in COURSE_TERM_OPTIONS" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </option>
      </select>

      <select
        v-model="filters.courseRole"
        aria-label="筛选本人身份"
        data-testid="courses-role-select"
        class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
        @change="handleSearch"
      >
        <option value="">全部身份</option>
        <option v-for="opt in COURSE_ROLE_OPTIONS" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </option>
      </select>

      <div class="flex items-center gap-2">
        <select
          v-model="filters.status"
          aria-label="筛选课程状态"
          data-testid="courses-status-select"
          class="h-9 min-w-0 flex-1 rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
          @change="handleSearch"
        >
          <option value="">全部状态</option>
          <option v-for="opt in COURSE_STATUS_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <Button type="submit" size="sm" variant="secondary" data-testid="courses-search-btn">
          查询
        </Button>
        <Button
          v-if="hasActiveFilters"
          type="button"
          size="icon-sm"
          variant="ghost"
          aria-label="重置筛选条件"
          data-testid="courses-reset-btn"
          @click="handleResetFilters"
        >
          <RotateCcw />
        </Button>
      </div>
    </form>

    <!-- Error State -->
    <Alert v-if="errorMessage" variant="destructive" data-testid="courses-error-alert">
      <AlertCircle />
      <AlertTitle>
        {{
          isForbidden
            ? '无权访问课程列表（403）'
            : isServiceUnavailable
              ? '服务暂不可用'
              : '加载课程列表失败'
        }}
      </AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
        <span>{{ errorMessage }}</span>
        <Button
          v-if="!isForbidden"
          variant="outline"
          size="sm"
          data-testid="courses-retry-btn"
          @click="loadCourses"
        >
          <RefreshCw />
          <span>重试</span>
        </Button>
      </AlertDescription>
    </Alert>

    <!-- Loading Skeleton Grid -->
    <div
      v-else-if="loading && courses.length === 0"
      class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3"
      data-testid="courses-loading"
    >
      <div
        v-for="n in 6"
        :key="n"
        class="h-56 animate-pulse rounded-xl border border-border bg-muted/50"
      />
    </div>

    <!-- Course Card Grid -->
    <div
      v-else-if="courses.length > 0"
      class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3"
      data-testid="courses-card-grid"
    >
      <RouterLink
        v-for="course in courses"
        :key="course.id"
        :to="{ name: ROUTE_NAMES.courseOverview, params: { courseId: course.id } }"
        class="group flex flex-col overflow-hidden rounded-xl border border-border bg-card transition-all outline-none hover:border-primary/40 hover:shadow-sm focus-visible:ring-2 focus-visible:ring-ring"
        :data-testid="`course-card-${course.id}`"
      >
        <CourseCoverBanner :cover-key="course.coverKey" :course-no="course.courseNo">
          <template #badge>
            <Badge
              variant="outline"
              class="border-white/25 bg-black/25 text-[11px] text-white backdrop-blur-[2px]"
            >
              {{ formatCourseRole(course.myCourseRole) }}
            </Badge>
          </template>
        </CourseCoverBanner>

        <div class="flex flex-1 flex-col gap-2.5 p-4">
          <div class="flex items-start justify-between gap-2">
            <h2 class="line-clamp-2 text-base font-semibold leading-snug text-foreground">
              {{ course.name }}
            </h2>
            <CourseStatusBadge :status="course.status" />
          </div>

          <div class="flex flex-col gap-1 text-xs text-muted-foreground">
            <p class="truncate font-medium text-foreground/85">{{ course.className }}</p>
            <p class="truncate">{{ formatCourseSemester(course.academicYear, course.term) }}</p>
          </div>

          <div
            v-if="course.dateReminder"
            class="inline-flex w-fit items-center gap-1.5 rounded-md border border-amber-500/30 bg-amber-500/10 px-2 py-1 text-[11px] font-medium text-amber-800 dark:border-amber-400/30 dark:bg-amber-400/15 dark:text-amber-200"
          >
            <CalendarClock class="size-3 shrink-0" aria-hidden="true" />
            <span>{{ formatCourseDateReminder(course.dateReminder) }}</span>
          </div>

          <div
            class="mt-auto flex items-center justify-between gap-2 border-t border-border pt-2.5 text-xs text-muted-foreground"
          >
            <span class="truncate">负责人：{{ course.owner.realName }}</span>
            <span class="inline-flex shrink-0 items-center gap-1">
              <Users class="size-3.5" aria-hidden="true" />
              {{ course.studentCount }} 学生
            </span>
          </div>
        </div>
      </RouterLink>
    </div>

    <!-- Empty State -->
    <Card v-else data-testid="courses-empty-state">
      <CardContent class="flex flex-col items-center justify-center gap-3 py-14 text-center">
        <BookOpen class="size-10 text-muted-foreground/55" aria-hidden="true" />
        <div class="flex flex-col gap-1">
          <p class="text-sm font-medium text-foreground">
            {{ hasActiveFilters ? '没有符合筛选条件的课程' : '暂无授课课程' }}
          </p>
          <p class="max-w-md text-xs text-muted-foreground">
            {{
              hasActiveFilters
                ? '请尝试调整搜索关键词或清空筛选条件。'
                : '创建课程后将自动进入课程概览，您可在筹备阶段完善信息并手动开启课程。'
            }}
          </p>
        </div>
        <div class="flex items-center gap-2">
          <Button v-if="hasActiveFilters" variant="outline" size="sm" @click="handleResetFilters">
            <RotateCcw />
            <span>重置筛选</span>
          </Button>
          <Button v-if="canCreateCourse" size="sm" @click="createSheetOpen = true">
            <Plus />
            <span>创建课程</span>
          </Button>
        </div>
      </CardContent>
    </Card>

    <!-- Pagination -->
    <div
      v-if="total > 0"
      class="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4 text-xs text-muted-foreground"
      data-testid="courses-pagination"
    >
      <span>共 {{ total }} 门课程，第 {{ pageNo }} / {{ totalPages }} 页</span>
      <div class="flex items-center gap-2">
        <Button
          variant="outline"
          size="sm"
          :disabled="loading || pageNo <= 1"
          data-testid="courses-prev-page"
          @click="goToPage(pageNo - 1)"
        >
          <ChevronLeft />
          <span>上一页</span>
        </Button>
        <Button
          variant="outline"
          size="sm"
          :disabled="loading || pageNo >= totalPages"
          data-testid="courses-next-page"
          @click="goToPage(pageNo + 1)"
        >
          <span>下一页</span>
          <ChevronRight />
        </Button>
      </div>
    </div>

    <CourseFormSheet v-model:open="createSheetOpen" mode="create" @saved="handleCourseCreated" />
  </div>
</template>

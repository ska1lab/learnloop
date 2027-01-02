<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  ArrowRight,
  BookOpen,
  MessageCircleQuestion,
  RefreshCw,
} from 'lucide-vue-next'
import { fetchCoursesApi } from '@/api/courses'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { canAccessEntry } from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { formatCourseRole, formatCourseSemester, type CourseCard } from '@/types/course'

const router = useRouter()
const authStore = useAuthStore()
const authKey = computed(
  () =>
    `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}:${
      authStore.isAuthenticated ? 'in' : 'out'
    }:${[...(authStore.user?.permissions ?? [])].sort().join(',')}`,
)
const courses = ref<CourseCard[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const error = ref('')
const total = ref(0)
const pageNo = ref(1)
const retryMode = ref<'first' | 'more'>('first')
let loadSeq = 0

async function loadCourses(mode: 'first' | 'more' = 'first') {
  if (!canAccessEntry(authStore.user, APP_PAGES[ROUTE_NAMES.qa])) return
  const loadMore = mode === 'more'
  if (loadMore) {
    if (loading.value || loadingMore.value || courses.value.length >= total.value) return
  } else if (loading.value) {
    return
  }
  const seq = ++loadSeq
  const stamp = authKey.value
  const targetPage = loadMore ? pageNo.value + 1 : 1
  if (loadMore) {
    loadingMore.value = true
  } else {
    loading.value = true
    loadingMore.value = false
  }
  error.value = ''
  const isCurrent = () => seq === loadSeq && stamp === authKey.value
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
  } catch (err) {
    if (!isCurrent()) return
    retryMode.value = loadMore ? 'more' : 'first'
    error.value = err instanceof Error && err.message ? err.message : '加载授课课程失败'
    if (!loadMore) {
      courses.value = []
      total.value = 0
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function retryCourses() {
  void loadCourses(retryMode.value)
}

function enterCourseQa(courseId: string) {
  router.push({ name: ROUTE_NAMES.courseQa, params: { courseId } })
}

watch(authKey, () => {
  loadSeq += 1
  courses.value = []
  total.value = 0
  pageNo.value = 1
  error.value = ''
  loading.value = false
  loadingMore.value = false
  retryMode.value = 'first'
  if (authStore.isAuthenticated) void loadCourses('first')
})

onMounted(() => {
  void loadCourses('first')
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="global-qa-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1
          class="flex items-center gap-2 text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground"
        >
          <MessageCircleQuestion class="size-[18px] text-muted-foreground" :stroke-width="1.5" />
          <span>课程问答</span>
        </h1>
        <p class="text-[14px] text-[var(--ink-2)]">
          先选择授权课程，再进入课程问答查看历史、追问、引用原文与检索诊断。
        </p>
      </div>
      <Button type="button" variant="ghost" size="sm" :disabled="loading" @click="loadCourses()">
        <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
        <span>刷新课程</span>
      </Button>
    </div>

    <Alert v-if="error" variant="destructive" data-testid="global-qa-error">
      <AlertCircle />
      <AlertTitle>加载课程列表失败</AlertTitle>
      <AlertDescription class="flex items-center justify-between gap-2">
        <span>{{ error }}</span>
        <Button variant="outline" size="sm" data-testid="global-qa-retry" @click="retryCourses"
          >重试</Button
        >
      </AlertDescription>
    </Alert>

    <div v-if="loading && courses.length === 0" class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <div
        v-for="i in 3"
        :key="i"
        class="h-32 animate-pulse rounded-xl border border-border bg-muted/40"
      />
    </div>

    <Card v-else-if="courses.length === 0 && !error">
      <CardContent class="py-12 text-center" data-testid="global-qa-empty">
        <BookOpen class="mx-auto size-8 text-muted-foreground/60" />
        <p class="mt-2 text-sm font-medium text-foreground">当前没有可访问的授课课程</p>
        <p class="mt-1 text-xs text-muted-foreground">
          请先前往课程列表创建课程或由负责人添加为协作教师。
        </p>
        <Button variant="outline" size="sm" class="mt-4" as-child>
          <RouterLink :to="{ name: ROUTE_NAMES.courses }">前往课程列表</RouterLink>
        </Button>
      </CardContent>
    </Card>

    <div v-else class="flex flex-col gap-4">
      <div class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
        <Card
          v-for="item in courses"
          :key="item.id"
          :data-testid="`global-qa-course-${item.id}`"
          class="flex flex-col justify-between transition-colors hover:border-primary/40"
        >
          <CardHeader class="pb-3">
            <div class="flex items-start justify-between gap-2">
              <CardTitle class="text-base">{{ item.name }}</CardTitle>
              <CourseStatusBadge :status="item.status" />
            </div>
            <CardDescription
              >{{ item.className }} ·
              {{ formatCourseSemester(item.academicYear, item.term) }}</CardDescription
            >
          </CardHeader>
          <CardContent class="flex items-center justify-between gap-2 pt-0">
            <Badge variant="outline" class="text-[11px]">{{
              formatCourseRole(item.myCourseRole)
            }}</Badge>
            <Button
              type="button"
              variant="outline"
              size="sm"
              :data-testid="`enter-course-qa-${item.id}`"
              @click="enterCourseQa(item.id)"
            >
              <span>进入课程问答</span>
              <ArrowRight class="size-3.5" />
            </Button>
          </CardContent>
        </Card>
      </div>
      <div v-if="courses.length < total" class="flex justify-center">
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="loadingMore"
          data-testid="global-qa-load-more"
          @click="loadCourses('more')"
        >
          {{ loadingMore ? '加载中…' : '加载更多课程' }}
        </Button>
      </div>
    </div>
  </div>
</template>

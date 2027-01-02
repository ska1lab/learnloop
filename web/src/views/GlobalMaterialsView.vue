<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { AlertCircle, ArrowRight, BookOpen, FileText, RefreshCw } from 'lucide-vue-next'
import { fetchCoursesApi } from '@/api/courses'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { formatCourseRole, formatCourseSemester, type CourseCard } from '@/types/course'

const router = useRouter()

const courses = ref<CourseCard[]>([])
const loading = ref(false)
const error = ref('')

async function loadCourses() {
  loading.value = true
  error.value = ''
  try {
    const res = await fetchCoursesApi({ pageNo: 1, pageSize: 50 })
    courses.value = res.list
  } catch (err) {
    error.value = err instanceof Error && err.message ? err.message : '加载授课课程失败'
    courses.value = []
  } finally {
    loading.value = false
  }
}

function enterCourseMaterials(courseId: string) {
  router.push({ name: ROUTE_NAMES.courseMaterials, params: { courseId } })
}

onMounted(() => {
  loadCourses()
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="global-materials-view">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1
          class="flex items-center gap-2 text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground"
        >
          <FileText class="size-[18px] text-muted-foreground" :stroke-width="1.5" />
          <span>课程资料</span>
        </h1>
        <p class="text-[14px] text-[var(--ink-2)]">
          先选择一门授权授课课程，再进入该课程管理资料原件、可见性、知识点关联与回收站。
        </p>
      </div>
      <Button type="button" variant="ghost" size="sm" :disabled="loading" @click="loadCourses">
        <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
        <span>刷新课程</span>
      </Button>
    </div>

    <Alert v-if="error" variant="destructive" data-testid="global-materials-error">
      <AlertCircle />
      <AlertTitle>加载课程列表失败</AlertTitle>
      <AlertDescription class="flex items-center justify-between gap-2">
        <span>{{ error }}</span>
        <Button variant="outline" size="sm" @click="loadCourses">重试</Button>
      </AlertDescription>
    </Alert>

    <div v-if="loading && courses.length === 0" class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <div
        v-for="i in 3"
        :key="i"
        class="h-32 animate-pulse rounded-xl border border-border bg-muted/40"
      />
    </div>

    <Card v-else-if="courses.length === 0">
      <CardContent class="py-12 text-center" data-testid="global-materials-empty">
        <BookOpen class="mx-auto size-8 text-muted-foreground/60" />
        <p class="mt-2 text-sm font-medium text-foreground">当前没有可管理的授课课程</p>
        <p class="mt-1 text-xs text-muted-foreground">
          请先前往课程列表创建课程或由负责人添加为协作教师。
        </p>
        <Button variant="outline" size="sm" class="mt-4" as-child>
          <RouterLink :to="{ name: ROUTE_NAMES.courses }">前往课程列表</RouterLink>
        </Button>
      </CardContent>
    </Card>

    <div v-else class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <Card
        v-for="item in courses"
        :key="item.id"
        :data-testid="`global-material-course-${item.id}`"
        class="flex flex-col justify-between transition-colors hover:border-primary/40"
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
          <Button
            type="button"
            variant="outline"
            size="sm"
            :data-testid="`enter-course-materials-${item.id}`"
            @click="enterCourseMaterials(item.id)"
          >
            <span>进入课程资料</span>
            <ArrowRight class="size-3.5" />
          </Button>
        </CardContent>
      </Card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import {
  AlertCircle,
  ArrowRight,
  Calendar,
  ClipboardList,
  GitFork,
  Loader2,
  PlayCircle,
  Settings,
  Users,
} from 'lucide-vue-next'
import { openCourseApi } from '@/api/courses'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const courseContext = useCourseContextStore()
const course = computed(() => courseContext.currentCourse)

const confirmOpenVisible = ref(false)
const opening = ref(false)
const actionError = ref('')
let unmounted = false

onBeforeUnmount(() => {
  unmounted = true
})

const onboardingSteps = computed(() => {
  if (!course.value) return []
  return [
    {
      key: 'members',
      title: '组织教师团队与学生成员',
      detail: '添加协作教师、导入学生名单或配置邀请码（待 M2.1 T02/T03 接入）。',
      to: { name: ROUTE_NAMES.courseMembers, params: { courseId: course.value.id } },
      icon: Users,
    },
    {
      key: 'knowledge',
      title: '维护课程知识点体系',
      detail: '搭建章节目录树、录入知识点与前置关系（待 M2.2 接入）。',
      to: { name: ROUTE_NAMES.courseKnowledge, params: { courseId: course.value.id } },
      icon: GitFork,
    },
    {
      key: 'tasks',
      title: '准备教学任务草稿',
      detail: '起草任务并关联知识点，开课后可确认发布（待 M2.3 接入）。',
      to: { name: ROUTE_NAMES.courseTasks, params: { courseId: course.value.id } },
      icon: ClipboardList,
    },
  ]
})

async function handleOpenCourse() {
  if (!course.value || opening.value) return
  const targetId = course.value.id
  const targetVersion = course.value.version
  opening.value = true
  actionError.value = ''
  try {
    const updated = await openCourseApi(targetId, targetVersion)
    if (unmounted || courseContext.activeCourseId !== targetId) return
    courseContext.setCourse(updated)
    confirmOpenVisible.value = false
  } catch (err) {
    if (unmounted || courseContext.activeCourseId !== targetId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        actionError.value = err.message || '课程已被其他操作更新（版本冲突），请刷新后重试。'
      } else if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        actionError.value = err.message || '当前课程状态不允许执行开启操作，请刷新后查看。'
      } else {
        actionError.value = err.message || '开启课程失败，请稍后重试'
      }
    } else {
      actionError.value = err instanceof Error && err.message ? err.message : '开启课程失败'
    }
  } finally {
    if (!unmounted && courseContext.activeCourseId === targetId) {
      opening.value = false
    }
  }
}
</script>

<template>
  <div v-if="course" class="flex flex-col gap-5" data-testid="course-overview-view">
    <Alert v-if="actionError" variant="destructive" data-testid="overview-action-error">
      <AlertCircle />
      <AlertTitle>操作未完成</AlertTitle>
      <AlertDescription>{{ actionError }}</AlertDescription>
    </Alert>

    <!-- Preparing onboarding checklist -->
    <Card
      v-if="course.status === 'PREPARING'"
      class="border-sky-500/25 bg-sky-500/5"
      data-testid="preparing-onboarding-card"
    >
      <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div class="flex flex-col gap-1">
          <div class="flex items-center gap-2">
            <CardTitle class="text-base">筹备课程引导</CardTitle>
            <Badge variant="outline" class="text-[11px]">筹备中</Badge>
          </div>
          <CardDescription>
            您可以按需完成以下准备项；也可以随时直接开启课程，无须等待全部完成。
          </CardDescription>
        </div>

        <Button
          v-if="course.allowedActions.open"
          size="sm"
          data-testid="overview-open-course-btn"
          @click="confirmOpenVisible = true"
        >
          <PlayCircle />
          <span>开启课程</span>
        </Button>
      </CardHeader>

      <CardContent class="flex flex-col gap-4">
        <div
          v-if="confirmOpenVisible"
          class="rounded-lg border border-primary/30 bg-background p-4"
          data-testid="overview-open-confirm"
        >
          <p class="text-sm font-medium text-foreground">确认开启课程「{{ course.name }}」？</p>
          <p class="mt-1 text-xs text-muted-foreground">
            开启后课程将进入“进行中”状态，此后无法退回“筹备中”。
          </p>
          <div class="mt-3 flex items-center gap-2">
            <Button
              size="sm"
              :disabled="opening"
              data-testid="overview-confirm-open-submit"
              @click="handleOpenCourse"
            >
              <Loader2 v-if="opening" class="animate-spin" />
              <span>{{ opening ? '正在开启...' : '确认开启' }}</span>
            </Button>
            <Button
              size="sm"
              variant="outline"
              :disabled="opening"
              @click="confirmOpenVisible = false"
            >
              取消
            </Button>
          </div>
        </div>

        <div class="grid gap-3 md:grid-cols-3">
          <RouterLink
            v-for="step in onboardingSteps"
            :key="step.key"
            :to="step.to"
            class="flex flex-col gap-2 rounded-lg border border-border bg-background p-3.5 transition-colors outline-none hover:border-primary/40 focus-visible:ring-2 focus-visible:ring-ring"
          >
            <div class="flex items-center justify-between">
              <component :is="step.icon" class="size-4 text-primary" aria-hidden="true" />
              <ArrowRight class="size-3.5 text-muted-foreground" aria-hidden="true" />
            </div>
            <p class="text-sm font-medium text-foreground">{{ step.title }}</p>
            <p class="text-xs leading-relaxed text-muted-foreground">{{ step.detail }}</p>
          </RouterLink>
        </div>
      </CardContent>
    </Card>

    <!-- Core info & metadata -->
    <div class="grid gap-5 lg:grid-cols-3">
      <Card class="lg:col-span-2">
        <CardHeader class="flex flex-row items-center justify-between">
          <div>
            <CardTitle class="text-base">课程说明与目标</CardTitle>
            <CardDescription>课程目标供后续教学任务草拟与学习计划参考</CardDescription>
          </div>
          <Button variant="outline" size="sm" as-child>
            <RouterLink :to="{ name: ROUTE_NAMES.courseSettings, params: { courseId: course.id } }">
              <Settings />
              <span>课程设置</span>
            </RouterLink>
          </Button>
        </CardHeader>
        <CardContent class="flex flex-col gap-5 text-sm">
          <div class="flex flex-col gap-1.5">
            <h3 class="text-xs font-semibold text-muted-foreground">课程简介</h3>
            <p
              v-if="course.description"
              class="whitespace-pre-wrap leading-relaxed text-foreground"
            >
              {{ course.description }}
            </p>
            <p v-else class="text-muted-foreground">暂未填写课程简介。</p>
          </div>

          <div class="flex flex-col gap-1.5 border-t border-border pt-4">
            <h3 class="text-xs font-semibold text-muted-foreground">课程目标</h3>
            <p v-if="course.objective" class="whitespace-pre-wrap leading-relaxed text-foreground">
              {{ course.objective }}
            </p>
            <p v-else class="text-muted-foreground">暂未填写课程目标。</p>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle class="text-base">课程档案</CardTitle>
        </CardHeader>
        <CardContent>
          <dl class="flex flex-col gap-3 text-sm">
            <div class="flex items-center justify-between gap-2">
              <dt class="text-muted-foreground">负责人</dt>
              <dd class="font-medium text-foreground">
                {{ course.owner.realName }}
                <span class="font-mono text-xs text-muted-foreground">
                  ({{ course.owner.username }})
                </span>
              </dd>
            </div>
            <div class="flex items-center justify-between gap-2">
              <dt class="text-muted-foreground">学生成员</dt>
              <dd class="font-medium text-foreground">{{ course.studentCount }} 人</dd>
            </div>
            <div class="flex items-center justify-between gap-2">
              <dt class="text-muted-foreground">教师团队</dt>
              <dd class="font-medium text-foreground">{{ course.teacherCount }} 人</dd>
            </div>
            <div class="flex items-center justify-between gap-2 border-t border-border pt-3">
              <dt class="inline-flex items-center gap-1 text-muted-foreground">
                <Calendar class="size-3.5" aria-hidden="true" />
                开课日期
              </dt>
              <dd class="font-mono text-xs text-foreground">{{ course.startDate || '未设置' }}</dd>
            </div>
            <div class="flex items-center justify-between gap-2">
              <dt class="inline-flex items-center gap-1 text-muted-foreground">
                <Calendar class="size-3.5" aria-hidden="true" />
                结课日期
              </dt>
              <dd class="font-mono text-xs text-foreground">{{ course.endDate || '未设置' }}</dd>
            </div>
            <div class="flex items-center justify-between gap-2 border-t border-border pt-3">
              <dt class="text-muted-foreground">创建时间</dt>
              <dd class="text-xs text-foreground">{{ formatDateTime(course.createTime) }}</dd>
            </div>
            <div class="flex items-center justify-between gap-2">
              <dt class="text-muted-foreground">开启时间</dt>
              <dd class="text-xs text-foreground">{{ formatDateTime(course.openedAt) }}</dd>
            </div>
            <div v-if="course.archivedAt" class="flex items-center justify-between gap-2">
              <dt class="text-muted-foreground">归档时间</dt>
              <dd class="text-xs text-foreground">{{ formatDateTime(course.archivedAt) }}</dd>
            </div>
          </dl>
        </CardContent>
      </Card>
    </div>
  </div>
</template>

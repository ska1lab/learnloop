<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { BarChart3, ClipboardList, GitFork, Info } from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import { formatCourseSemester } from '@/types/course'

const route = useRoute()
const courseContext = useCourseContextStore()
const course = computed(() => courseContext.currentCourse)

const moduleInfo = computed(() => {
  switch (route.name) {
    case ROUTE_NAMES.courseKnowledge:
      return {
        phase: 'M2.2 待接入',
        title: '知识点管理',
        description:
          '接入后将提供课程章节与知识点目录树、前置知识点关系维护以及 Excel 批量导入预览。',
        icon: GitFork,
      }
    case ROUTE_NAMES.courseTasks:
      return {
        phase: 'M2.3 待接入',
        title: '教学任务',
        description: '接入后将提供教学任务起草、预览确认发布、撤回、复制及学生完成进度查看。',
        icon: ClipboardList,
      }
    case ROUTE_NAMES.courseAnalytics:
      return {
        phase: 'M2.4 待接入',
        title: '学情分析',
        description:
          '接入后将展示本课程的实时/归档学情概览、任务与知识点统计、待关注名单及 Excel 导出。',
        icon: BarChart3,
      }
    default:
      return {
        phase: '待接入',
        title: route.meta.title || '课程模块',
        description: route.meta.summary || '该功能模块将在后续阶段接入。',
        icon: Info,
      }
  }
})
</script>

<template>
  <Card v-if="course" data-testid="course-module-placeholder">
    <CardHeader>
      <div class="flex flex-wrap items-center gap-2">
        <component :is="moduleInfo.icon" class="size-4 text-primary" aria-hidden="true" />
        <CardTitle class="text-base">{{ moduleInfo.title }}</CardTitle>
        <Badge variant="outline" class="text-[11px]">{{ moduleInfo.phase }}</Badge>
      </div>
      <CardDescription>
        当前课程：{{ course.name }} · {{ course.className }} ·
        {{ formatCourseSemester(course.academicYear, course.term) }}
      </CardDescription>
    </CardHeader>
    <CardContent class="flex flex-col gap-3 text-sm">
      <p class="leading-relaxed text-muted-foreground">{{ moduleInfo.description }}</p>
      <div
        v-if="route.meta.constraint"
        class="rounded-lg border border-border bg-muted/40 px-4 py-3 text-xs text-muted-foreground"
      >
        权限与隔离约束：{{ route.meta.constraint }}
      </div>
      <p class="text-xs text-muted-foreground">当前模块尚未接入业务数据，不展示虚构统计数值。</p>
    </CardContent>
  </Card>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { History, UserCheck, Users } from 'lucide-vue-next'
import CourseMemberEventsPanel from '@/components/courses/CourseMemberEventsPanel.vue'
import CourseStudentMembersPanel from '@/components/courses/CourseStudentMembersPanel.vue'
import CourseTeacherTeamPanel from '@/components/courses/CourseTeacherTeamPanel.vue'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'

type MemberTab = 'students' | 'teachers' | 'events'

const router = useRouter()
const courseContext = useCourseContextStore()
const course = computed(() => courseContext.currentCourse)
const activeTab = ref<MemberTab>('students')

const tabs: Array<{ key: MemberTab; label: string; icon: typeof Users }> = [
  { key: 'students', label: '学生成员', icon: Users },
  { key: 'teachers', label: '教师团队', icon: UserCheck },
  { key: 'events', label: '成员变更记录', icon: History },
]

function handleMembersChanged() {
  if (course.value) {
    courseContext.loadCourse(course.value.id)
  }
}

function handleForbidden(message: string) {
  courseContext.markForbidden(message)
}

function handleTeacherLeft() {
  courseContext.reset()
  router.replace({ name: ROUTE_NAMES.courses })
}
</script>

<template>
  <Card v-if="course" data-testid="course-members-view">
    <CardHeader
      class="flex flex-col gap-3 border-b border-border pb-4 sm:flex-row sm:items-center sm:justify-between"
    >
      <div class="flex flex-col gap-1">
        <div class="flex items-center gap-2">
          <CardTitle class="text-base">成员管理</CardTitle>
        </div>
        <CardDescription>
          当前课程：{{ course.name }}（{{ course.className }}），学生
          {{ course.studentCount }} 人，教师 {{ course.teacherCount }} 人。
        </CardDescription>
      </div>
    </CardHeader>

    <div
      role="tablist"
      aria-label="成员管理页签"
      class="flex items-center gap-1 overflow-x-auto border-b border-border bg-muted/20 px-4 py-2"
    >
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        role="tab"
        :aria-selected="activeTab === tab.key"
        :data-testid="`members-tab-${tab.key}`"
        :class="[
          'inline-flex shrink-0 items-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring',
          activeTab === tab.key
            ? 'bg-background text-foreground shadow-xs'
            : 'text-muted-foreground hover:bg-background/60 hover:text-foreground',
        ]"
        @click="activeTab = tab.key"
      >
        <component :is="tab.icon" class="size-3.5" aria-hidden="true" />
        <span>{{ tab.label }}</span>
      </button>
    </div>

    <CardContent class="py-6">
      <div v-if="activeTab === 'students'" data-testid="members-panel-students">
        <CourseStudentMembersPanel
          :course-id="course.id"
          :course-name="course.name"
          :class-name="course.className"
          :course-status="course.status"
          @changed="handleMembersChanged"
          @forbidden="handleForbidden"
        />
      </div>

      <div v-else-if="activeTab === 'teachers'" data-testid="members-panel-teachers">
        <CourseTeacherTeamPanel
          :course-id="course.id"
          @changed="handleMembersChanged"
          @left="handleTeacherLeft"
        />
      </div>

      <div v-else data-testid="members-panel-events">
        <CourseMemberEventsPanel :course-id="course.id" @forbidden="handleForbidden" />
      </div>
    </CardContent>
  </Card>
</template>

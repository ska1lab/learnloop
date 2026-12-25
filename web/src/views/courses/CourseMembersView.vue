<script setup lang="ts">
import { computed, ref } from 'vue'
import { History, UserCheck, Users } from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { useCourseContextStore } from '@/stores/courseContext'

type MemberTab = 'students' | 'teachers' | 'events'

const courseContext = useCourseContextStore()
const course = computed(() => courseContext.currentCourse)
const activeTab = ref<MemberTab>('students')

const tabs: Array<{ key: MemberTab; label: string; icon: typeof Users }> = [
  { key: 'students', label: '学生成员', icon: Users },
  { key: 'teachers', label: '教师团队', icon: UserCheck },
  { key: 'events', label: '成员变更记录', icon: History },
]
</script>

<template>
  <Card v-if="course" data-testid="course-members-view">
    <CardHeader
      class="flex flex-col gap-3 border-b border-border pb-4 sm:flex-row sm:items-center sm:justify-between"
    >
      <div class="flex flex-col gap-1">
        <div class="flex items-center gap-2">
          <CardTitle class="text-base">成员管理</CardTitle>
          <Badge variant="outline" class="text-[11px]">M2.1 T02 / T03 待接入</Badge>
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

    <CardContent class="py-10">
      <div
        v-if="activeTab === 'students'"
        class="mx-auto flex max-w-lg flex-col items-center gap-2 text-center"
        data-testid="members-panel-students"
      >
        <Users class="size-8 text-muted-foreground/60" aria-hidden="true" />
        <p class="text-sm font-medium text-foreground">学生成员管理待 M2.1 T03 接入</p>
        <p class="text-xs leading-relaxed text-muted-foreground">
          接入后将支持本课程内按姓名/学号搜索、行政班级与状态筛选、单个学号核对添加、Excel
          批量导入以及邀请码管理。
        </p>
      </div>

      <div
        v-else-if="activeTab === 'teachers'"
        class="mx-auto flex max-w-lg flex-col items-center gap-2 text-center"
        data-testid="members-panel-teachers"
      >
        <UserCheck class="size-8 text-muted-foreground/60" aria-hidden="true" />
        <p class="text-sm font-medium text-foreground">教师团队管理待 M2.1 T02 接入</p>
        <p class="text-xs leading-relaxed text-muted-foreground">
          接入后将展示课程负责人（当前：{{
            course.owner.realName
          }}）与协作教师，并按权限提供添加、移除、负责人转让与协作退出操作。
        </p>
      </div>

      <div
        v-else
        class="mx-auto flex max-w-lg flex-col items-center gap-2 text-center"
        data-testid="members-panel-events"
      >
        <History class="size-8 text-muted-foreground/60" aria-hidden="true" />
        <p class="text-sm font-medium text-foreground">成员变更记录待 M2.1 T02 / T03 接入</p>
        <p class="text-xs leading-relaxed text-muted-foreground">
          接入后将分页展示加入、退出、移除、重新加入及教师团队变更记录（不暴露平台管理审计详情）。
        </p>
      </div>
    </CardContent>
  </Card>
</template>

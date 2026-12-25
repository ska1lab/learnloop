<script setup lang="ts">
import { computed } from 'vue'
import { Archive, Clock3, PlayCircle } from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { formatCourseStatus, type CourseStatus } from '@/types/course'

const props = defineProps<{
  status: CourseStatus
}>()

const meta = computed(() => {
  switch (props.status) {
    case 'ONGOING':
      return {
        label: formatCourseStatus('ONGOING'),
        icon: PlayCircle,
        classes:
          'border-emerald-500/25 bg-emerald-500/12 text-emerald-700 dark:border-emerald-400/30 dark:bg-emerald-400/15 dark:text-emerald-300',
      }
    case 'PREPARING':
      return {
        label: formatCourseStatus('PREPARING'),
        icon: Clock3,
        classes:
          'border-sky-500/25 bg-sky-500/12 text-sky-700 dark:border-sky-400/30 dark:bg-sky-400/15 dark:text-sky-300',
      }
    case 'ARCHIVED':
    default:
      return {
        label: formatCourseStatus('ARCHIVED'),
        icon: Archive,
        classes: 'border-border bg-muted text-muted-foreground dark:border-border dark:bg-muted/80',
      }
  }
})
</script>

<template>
  <Badge variant="outline" :class="meta.classes" :data-status="status">
    <component :is="meta.icon" aria-hidden="true" />
    <span>{{ meta.label }}</span>
  </Badge>
</template>

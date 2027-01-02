<script setup lang="ts">
import { computed } from 'vue'
import { Archive, Clock3, PlayCircle } from 'lucide-vue-next'
import { Badge, type BadgeVariants } from '@/components/ui/badge'
import { formatCourseStatus, type CourseStatus } from '@/types/course'

const props = defineProps<{
  status: CourseStatus
}>()

const meta = computed<{
  label: string
  icon: typeof PlayCircle
  variant: NonNullable<BadgeVariants['variant']>
}>(() => {
  switch (props.status) {
    case 'ONGOING':
      return {
        label: formatCourseStatus('ONGOING'),
        icon: PlayCircle,
        variant: 'ok',
      }
    case 'PREPARING':
      return {
        label: formatCourseStatus('PREPARING'),
        icon: Clock3,
        variant: 'track',
      }
    case 'ARCHIVED':
    default:
      return {
        label: formatCourseStatus('ARCHIVED'),
        icon: Archive,
        variant: 'secondary',
      }
  }
})
</script>

<template>
  <Badge :variant="meta.variant" :data-status="status">
    <component :is="meta.icon" aria-hidden="true" />
    <span>{{ meta.label }}</span>
  </Badge>
</template>

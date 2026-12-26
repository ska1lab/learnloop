<script setup lang="ts">
import { Badge } from '@/components/ui/badge'
import { formatTaskStatus, type CourseTaskStatus } from '@/types/courseTask'

const props = defineProps<{
  status: CourseTaskStatus
}>()

const variantClass: Record<CourseTaskStatus, string> = {
  DRAFT: 'border-sky-500/30 bg-sky-500/10 text-sky-800 dark:border-sky-400/30 dark:text-sky-200',
  PUBLISHED:
    'border-emerald-500/30 bg-emerald-500/10 text-emerald-800 dark:border-emerald-400/30 dark:text-emerald-200',
  WITHDRAWN: 'border-border bg-muted text-muted-foreground',
}
</script>

<template>
  <Badge variant="outline" :class="['text-[11px] font-medium', variantClass[props.status]]">
    {{ formatTaskStatus(props.status) }}
  </Badge>
</template>

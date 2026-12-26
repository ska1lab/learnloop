<script setup lang="ts">
import type { MobileTaskSummary } from '@/api/courseTasks'
import { formatBeijingDateTime } from '@/utils/beijingTime'

defineProps<{
  task: Pick<MobileTaskSummary, 'updatedAfterPublish' | 'latestUpdateAt'>
}>()
</script>

<template>
  <view
    v-if="task.updatedAfterPublish"
    class="inline-flex items-center rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b] font-500"
    data-testid="task-updated-badge"
  >
    <text>任务已更新</text>
    <text v-if="task.latestUpdateAt" class="ml-1 text-[#5a6663] font-400">
      {{ formatBeijingDateTime(task.latestUpdateAt) }}
    </text>
  </view>
</template>

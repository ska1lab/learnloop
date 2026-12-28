<script setup lang="ts">
import type { MobileQaCitation } from '@/api/qa'
import { computed } from 'vue'
import { splitMobileQaAnswerCitations } from '@/utils/qaFormat'

const props = defineProps<{
  text: string
  citations: MobileQaCitation[]
}>()

const emit = defineEmits<{
  select: [citation: MobileQaCitation]
}>()

const segments = computed(() => splitMobileQaAnswerCitations(props.text, props.citations))
</script>

<template>
  <view class="whitespace-pre-wrap break-words text-13px text-[#17211f] leading-relaxed" data-testid="qa-chat-answer-body">
    <template v-for="(segment, index) in segments" :key="index">
      <text
        v-if="segment.type === 'citation' && segment.citation"
        class="mx-1 inline-block rounded-6px bg-[#e4eeeb] px-1.5 py-0.5 align-baseline text-11px text-[#1f5e5b] font-500"
        :data-testid="`qa-chat-citation-${segment.number}`"
        @click="emit('select', segment.citation)"
      >
        [{{ segment.number }}] {{ segment.citation.materialName || '查看引用' }}
      </text>
      <text v-else>{{ segment.text }}</text>
    </template>
  </view>
</template>

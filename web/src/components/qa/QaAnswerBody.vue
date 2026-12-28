<script setup lang="ts">
import { computed } from 'vue'
import type { QaCitationVO } from '@/types/qa'
import { splitQaAnswerCitations } from '@/utils/qa'

const props = defineProps<{
  text: string
  citations: QaCitationVO[]
}>()

const emit = defineEmits<{
  select: [citation: QaCitationVO]
}>()

const segments = computed(() => splitQaAnswerCitations(props.text, props.citations))
</script>

<template>
  <div
    class="whitespace-pre-wrap break-words text-sm leading-relaxed text-foreground"
    data-testid="qa-answer-body"
  >
    <template v-for="(segment, index) in segments" :key="index">
      <button
        v-if="segment.type === 'citation' && segment.citation"
        type="button"
        class="mx-0.5 inline-flex items-center rounded-md border border-primary/30 bg-primary/10 px-1.5 py-0.5 align-baseline text-[11px] font-medium text-primary hover:bg-primary/20"
        :data-testid="`qa-citation-chip-${segment.number}`"
        @click="emit('select', segment.citation)"
      >
        [{{ segment.number }}] {{ segment.citation.materialName || '查看引用' }}
      </button>
      <span v-else>{{ segment.text }}</span>
    </template>
  </div>
</template>

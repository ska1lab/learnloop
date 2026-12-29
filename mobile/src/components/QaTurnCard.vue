<script setup lang="ts">
import type { MobileQaCitation, MobileQaTurn } from '@/api/qa'
import { computed } from 'vue'
import QaAnswerBody from '@/components/QaAnswerBody.vue'
import {
  isActiveMobileQaTurn,
  MOBILE_QA_BUSINESS_RESULT_LABELS,
  MOBILE_QA_EXECUTION_STATUS_LABELS,
  MOBILE_QA_PROTECTION_REASON_LABELS,
} from '@/utils/qaFormat'

const props = withDefaults(
  defineProps<{
    turn: MobileQaTurn
    canRetry?: boolean
    canStop?: boolean
    canCopy?: boolean
    busy?: boolean
  }>(),
  { canCopy: true },
)

const emit = defineEmits<{
  citation: [citation: MobileQaCitation]
  copy: [withSources: boolean]
  retry: []
  stop: []
}>()

const active = computed(() => isActiveMobileQaTurn(props.turn))
const hasAnswer = computed(
  () =>
    !props.turn.protectedContent
    && props.turn.executionStatus === 'COMPLETED'
    && (props.turn.businessResult === 'ANSWERED' || props.turn.businessResult === 'PARTIALLY_ANSWERED')
    && Boolean(props.turn.answerText),
)
const businessLabel = computed(() =>
  props.turn.businessResult ? MOBILE_QA_BUSINESS_RESULT_LABELS[props.turn.businessResult] : '',
)
const protectionText = computed(() => {
  if (!props.turn.protectedContent)
    return ''
  return props.turn.protectionMessage
    || (props.turn.protectionReason
      ? MOBILE_QA_PROTECTION_REASON_LABELS[props.turn.protectionReason]
      : '回答内容受保护，当前不可查看原文')
})
const refusalHint = computed(() => {
  const result = props.turn.businessResult
  if (result === 'INSUFFICIENT_EVIDENCE')
    return '当前课程资料中未找到足够依据，系统已拒答；可调整提问范围或补充资料。'
  if (result === 'NO_AVAILABLE_MATERIAL')
    return '当前提问范围内没有可用的课程资料。'
  if (result === 'INDEX_NOT_READY')
    return '当前资料仍在建立索引，请稍后再试。'
  if (result === 'INDEX_REBUILD_REQUIRED')
    return '资料索引需要教师重建后才会恢复问答。'
  if (result === 'EVIDENCE_CHANGED')
    return '回答依据的资料已发生变化，请重新提问获取最新回答。'
  if (result === 'MODEL_UNAVAILABLE')
    return '问答模型暂不可用，这不是资料不足导致的拒答。'
  return ''
})
const failureText = computed(() => {
  if (props.turn.executionStatus === 'CANCELLED')
    return '本次问答已停止，可重新提问。'
  if (props.turn.executionStatus === 'TIMED_OUT')
    return '本次问答超时，请重试。'
  if (props.turn.executionStatus === 'FAILED')
    return '本次问答执行失败，请稍后重试。'
  return ''
})
</script>

<template>
  <view
    class="mb-3 rounded-14px bg-white p-4 shadow-sm"
    :data-testid="`qa-chat-turn-${turn.id}`"
  >
    <view class="flex items-start justify-between gap-2">
      <view class="min-w-0 flex-1">
        <view class="text-11px text-[#5a6663]">
          提问
        </view>
        <view class="mt-0.5 whitespace-pre-wrap break-words text-14px text-[#17211f] font-600 leading-snug" data-testid="qa-chat-turn-question">
          {{ turn.question }}
        </view>
      </view>
      <view class="shrink-0 rounded-full bg-[#eef2f0] px-2 py-0.5 text-10px text-[#5a6663]" data-testid="qa-chat-turn-status">
        {{ MOBILE_QA_EXECUTION_STATUS_LABELS[turn.executionStatus] || turn.executionStatus }}
      </view>
    </view>

    <view v-if="active" class="mt-2 flex items-center justify-between gap-2 text-11px text-[#5a6663]" data-testid="qa-chat-turn-progress">
      <span>正在处理，请稍候…</span>
      <button
        v-if="canStop"
        class="m-0 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
        :disabled="busy"
        data-testid="qa-chat-stop-btn"
        @click="emit('stop')"
      >
        停止
      </button>
    </view>

    <view
      v-if="turn.protectedContent"
      class="mt-3 rounded-10px bg-[#fef3e2] px-3 py-2.5 text-12px text-[#9a5b13] leading-relaxed"
      data-testid="qa-chat-protected-banner"
    >
      <view class="font-600">
        受保护的历史回答
      </view>
      <view class="mt-1">
        {{ protectionText }}
      </view>
      <view class="mt-1">
        回答正文、原文片段与展开操作均不可用；复制与追问不会携带该轮受限内容。
      </view>
      <view v-if="turn.citations.length > 0" class="mt-1 flex flex-wrap gap-1.5" data-testid="qa-chat-protected-citations">
        <text
          v-for="c in turn.citations"
          :key="c.number"
          class="border border-[#9a5b13]/40 rounded px-1.5 py-0.5 text-11px"
        >
          [{{ c.number }}] v{{ c.versionNo ?? '?' }}
        </text>
      </view>
    </view>

    <template v-else>
      <view v-if="hasAnswer" class="mt-3">
        <view v-if="businessLabel" class="mb-2 inline-block rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]" data-testid="qa-chat-business-result">
          {{ businessLabel }}
        </view>
        <QaAnswerBody :text="turn.answerText || ''" :citations="turn.citations" @select="emit('citation', $event)" />
        <view v-if="turn.citations.some(item => !item.masked)" class="mt-2 flex flex-wrap gap-1.5" data-testid="qa-chat-citation-list">
          <button
            v-for="citation in turn.citations.filter(item => !item.masked)"
            :key="citation.id || citation.number"
            class="m-0 border border-[#cfd8d4] rounded-8px bg-white px-2 py-1 text-11px text-[#17211f]"
            :data-testid="`qa-chat-citation-${citation.number}`"
            @click="emit('citation', citation)"
          >
            [{{ citation.number }}] {{ citation.materialName }} · {{ citation.displayLocation }}
          </button>
        </view>
        <view v-if="canCopy !== false" class="mt-2 flex flex-wrap gap-2">
          <button
            class="m-0 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
            data-testid="qa-chat-copy-btn"
            @click="emit('copy', false)"
          >
            复制回答
          </button>
          <button
            v-if="turn.citations.some(item => !item.masked)"
            class="m-0 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
            data-testid="qa-chat-copy-sources-btn"
            @click="emit('copy', true)"
          >
            复制回答与来源
          </button>
        </view>
      </view>

      <view
        v-else-if="refusalHint || businessLabel"
        class="mt-3 rounded-10px bg-[#f7f8f6] px-3 py-2.5 text-12px text-[#5a6663] leading-relaxed"
        data-testid="qa-chat-business-message"
      >
        <view class="text-[#17211f] font-600">
          {{ businessLabel }}
        </view>
        <view v-if="refusalHint" class="mt-1">
          {{ refusalHint }}
        </view>
      </view>

      <view v-if="failureText" class="mt-2 text-12px text-[#b43e32]" data-testid="qa-chat-turn-failure">
        {{ failureText }}
      </view>
    </template>

    <button
      v-if="canRetry && !active"
      class="m-0 mt-2 h-32px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
      :disabled="busy"
      data-testid="qa-chat-retry-btn"
      @click="emit('retry')"
    >
      重试
    </button>
  </view>
</template>

<script setup lang="ts">
import type {
  MobileQaCitation,
  MobileQaFeedbackPayload,
  MobileQaFeedbackReason,
  MobileQaTurn,
} from '@/api/qa'
import { computed, ref, watch } from 'vue'
import { MOBILE_QA_FEEDBACK_REASONS } from '@/api/qa'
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
    canFeedback?: boolean
    busy?: boolean
  }>(),
  { canCopy: true, canFeedback: false },
)

const emit = defineEmits<{
  citation: [citation: MobileQaCitation]
  copy: [withSources: boolean]
  feedbackSubmit: [payload: MobileQaFeedbackPayload]
  feedbackWithdraw: []
  retry: []
  stop: []
}>()

const feedbackOpen = ref(false)
const feedbackRating = ref<'HELPFUL' | 'UNHELPFUL'>('HELPFUL')
const feedbackReason = ref<MobileQaFeedbackReason>('INACCURATE')
const feedbackComment = ref('')
const feedbackLocalError = ref('')

const canShowFeedback = computed(
  () =>
    props.canFeedback
    && !props.turn.protectedContent
    && props.turn.executionStatus === 'COMPLETED'
    && (props.turn.businessResult === 'ANSWERED'
      || props.turn.businessResult === 'PARTIALLY_ANSWERED'
      || props.turn.businessResult === 'INSUFFICIENT_EVIDENCE'),
)

const feedbackReasonLabel = computed(() => {
  const code = props.turn.feedback?.reasonCode
  if (!code)
    return ''
  return MOBILE_QA_FEEDBACK_REASONS.find(item => item.value === code)?.label ?? code
})

function openFeedbackForm(rating: 'HELPFUL' | 'UNHELPFUL') {
  feedbackRating.value = rating
  feedbackReason.value = props.turn.feedback?.reasonCode ?? 'INACCURATE'
  feedbackComment.value = props.turn.feedback?.comment ?? ''
  feedbackLocalError.value = ''
  feedbackOpen.value = true
}

function submitFeedback() {
  feedbackLocalError.value = ''
  const comment = feedbackComment.value.trim()
  if (comment.length > 300) {
    feedbackLocalError.value = '反馈说明不能超过 300 字'
    return
  }
  const payload: MobileQaFeedbackPayload = feedbackRating.value === 'UNHELPFUL'
    ? { rating: 'UNHELPFUL', reasonCode: feedbackReason.value, comment: comment || null }
    : { rating: 'HELPFUL', reasonCode: null, comment: comment || null }
  emit('feedbackSubmit', payload)
}

watch(
  () => [props.turn.feedback?.version, props.turn.feedback?.updatedAt],
  ([nextVersion, nextUpdatedAt], [prevVersion, prevUpdatedAt]) => {
    if (nextVersion !== prevVersion || nextUpdatedAt !== prevUpdatedAt) {
      feedbackOpen.value = false
      feedbackLocalError.value = ''
    }
  },
)

watch(
  () => [props.turn.id, props.turn.protectedContent, props.canFeedback],
  () => {
    if (props.turn.protectedContent || !props.canFeedback) {
      feedbackOpen.value = false
      feedbackComment.value = ''
      feedbackLocalError.value = ''
    }
  },
)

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

      <view
        v-if="canShowFeedback"
        class="mt-3 border-t border-[#e5eae8] pt-2.5 text-12px"
        :data-testid="`qa-chat-feedback-section-${turn.id}`"
      >
        <view class="flex flex-wrap items-center gap-2">
          <template v-if="turn.feedback">
            <view class="rounded-full bg-[#e4eeeb] px-2.5 py-0.5 text-11px text-[#1f5e5b]" :data-testid="`qa-chat-feedback-badge-${turn.id}`">
              {{ turn.feedback.rating === 'HELPFUL' ? '已评价：有帮助' : '已评价：无帮助' }}
              <template v-if="feedbackReasonLabel">
                （{{ feedbackReasonLabel }}）
              </template>
            </view>
            <button
              class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-edit-${turn.id}`"
              @click="openFeedbackForm(turn.feedback.rating)"
            >
              修改
            </button>
            <button
              class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-withdraw-${turn.id}`"
              @click="emit('feedbackWithdraw')"
            >
              撤回
            </button>
          </template>
          <template v-else>
            <text class="text-[#5a6663]">有帮助吗？</text>
            <button
              class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-helpful-${turn.id}`"
              @click="openFeedbackForm('HELPFUL')"
            >
              有帮助
            </button>
            <button
              class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-unhelpful-${turn.id}`"
              @click="openFeedbackForm('UNHELPFUL')"
            >
              无帮助
            </button>
          </template>
        </view>

        <view
          v-if="feedbackOpen"
          class="mt-2 rounded-10px bg-[#f7f8f6] p-2.5"
          :data-testid="`qa-chat-feedback-form-${turn.id}`"
        >
          <view class="flex gap-2">
            <button
              class="m-0 h-28px rounded-8px px-3 text-11px"
              :class="feedbackRating === 'HELPFUL' ? 'bg-[#1f5e5b] text-white' : 'border border-[#cfd8d4] bg-white text-[#17211f]'"
              :data-testid="`qa-chat-feedback-rating-helpful-${turn.id}`"
              @click="feedbackRating = 'HELPFUL'"
            >
              有帮助
            </button>
            <button
              class="m-0 h-28px rounded-8px px-3 text-11px"
              :class="feedbackRating === 'UNHELPFUL' ? 'bg-[#1f5e5b] text-white' : 'border border-[#cfd8d4] bg-white text-[#17211f]'"
              :data-testid="`qa-chat-feedback-rating-unhelpful-${turn.id}`"
              @click="feedbackRating = 'UNHELPFUL'"
            >
              无帮助
            </button>
          </view>
          <view v-if="feedbackRating === 'UNHELPFUL'" class="mt-2 flex flex-wrap gap-1.5">
            <button
              v-for="reason in MOBILE_QA_FEEDBACK_REASONS"
              :key="reason.value"
              class="m-0 rounded-full px-2.5 py-1 text-11px"
              :class="feedbackReason === reason.value ? 'bg-[#1f5e5b] text-white' : 'border border-[#cfd8d4] bg-white text-[#17211f]'"
              :data-testid="`qa-chat-feedback-reason-${reason.value}`"
              @click="feedbackReason = reason.value"
            >
              {{ reason.label }}
            </button>
          </view>
          <textarea
            v-model="feedbackComment"
            :maxlength="300"
            class="mt-2 box-border h-64px w-full border border-[#cfd8d4] rounded-8px bg-white p-2 text-12px text-[#17211f]"
            placeholder="可选说明（最多 300 字）"
            :data-testid="`qa-chat-feedback-comment-${turn.id}`"
          />
          <view v-if="feedbackLocalError" class="mt-1 text-11px text-[#b43e32]" :data-testid="`qa-chat-feedback-error-${turn.id}`">
            {{ feedbackLocalError }}
          </view>
          <view class="mt-2 flex gap-2">
            <button
              class="m-0 h-30px rounded-8px bg-[#1f5e5b] px-3 text-12px text-white"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-submit-${turn.id}`"
              @click="submitFeedback"
            >
              提交反馈
            </button>
            <button
              class="m-0 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
              :disabled="busy"
              :data-testid="`qa-chat-feedback-cancel-${turn.id}`"
              @click="feedbackOpen = false"
            >
              取消
            </button>
          </view>
        </view>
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

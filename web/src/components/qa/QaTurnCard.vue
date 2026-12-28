<script setup lang="ts">
import { computed } from 'vue'
import { AlertCircle, Check, Copy, RefreshCw, ShieldAlert, Square } from 'lucide-vue-next'
import QaAnswerBody from '@/components/qa/QaAnswerBody.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import type { QaCitationVO, QaTurnVO } from '@/types/qa'
import {
  QA_BUSINESS_RESULT_LABELS,
  QA_EXECUTION_STATUS_LABELS,
  QA_PROTECTION_REASON_LABELS,
  isActiveQaTurn,
} from '@/utils/qa'

const props = withDefaults(
  defineProps<{
    turn: QaTurnVO
    canRetry?: boolean
    canStop?: boolean
    canCopy?: boolean
    busy?: boolean
  }>(),
  { canCopy: true },
)

const emit = defineEmits<{
  citation: [citation: QaCitationVO]
  copy: [withSources: boolean]
  retry: []
  stop: []
}>()

const active = computed(() => isActiveQaTurn(props.turn))
const hasAnswer = computed(
  () =>
    !props.turn.protectedContent &&
    props.turn.executionStatus === 'COMPLETED' &&
    (props.turn.businessResult === 'ANSWERED' ||
      props.turn.businessResult === 'PARTIALLY_ANSWERED') &&
    Boolean(props.turn.answerText),
)
const businessLabel = computed(() =>
  props.turn.businessResult ? QA_BUSINESS_RESULT_LABELS[props.turn.businessResult] : '',
)
const protectionText = computed(() => {
  if (!props.turn.protectedContent) return ''
  return (
    props.turn.protectionMessage ||
    (props.turn.protectionReason
      ? QA_PROTECTION_REASON_LABELS[props.turn.protectionReason]
      : '回答内容受保护，当前不可查看原文')
  )
})
const failureText = computed(() => {
  if (props.turn.executionStatus === 'COMPLETED') return ''
  if (props.turn.executionStatus === 'CANCELLED') return '本次问答已停止，可重新提问。'
  if (props.turn.executionStatus === 'TIMED_OUT') return '本次问答超时，请重试。'
  if (props.turn.executionStatus === 'FAILED') return '本次问答执行失败，请稍后重试。'
  return ''
})
const refusalHint = computed(() => {
  const result = props.turn.businessResult
  if (result === 'INSUFFICIENT_EVIDENCE') {
    return '当前课程资料中未找到足够依据，系统已拒答；可调整提问范围或补充资料。'
  }
  if (result === 'NO_AVAILABLE_MATERIAL') return '当前提问范围内没有可用的课程资料。'
  if (result === 'INDEX_NOT_READY') return '当前资料仍在建立索引，请稍后再试。'
  if (result === 'INDEX_REBUILD_REQUIRED') return '资料索引需要教师重建后才会恢复问答。'
  if (result === 'EVIDENCE_CHANGED') return '回答依据的资料已发生变化，请重新提问获取最新回答。'
  if (result === 'MODEL_UNAVAILABLE') return '问答模型暂不可用，这不是资料不足导致的拒答。'
  return ''
})
</script>

<template>
  <article
    class="flex flex-col gap-3 rounded-xl border border-border bg-card p-4"
    :data-testid="`qa-turn-${turn.id}`"
  >
    <div class="flex items-start justify-between gap-3">
      <div class="min-w-0 flex-1">
        <p class="text-xs text-muted-foreground">提问</p>
        <p
          class="whitespace-pre-wrap break-words text-sm font-medium text-foreground"
          data-testid="qa-turn-question"
        >
          {{ turn.question }}
        </p>
      </div>
      <Badge :variant="active ? 'secondary' : 'outline'" data-testid="qa-turn-status">
        {{ QA_EXECUTION_STATUS_LABELS[turn.executionStatus] || turn.executionStatus }}
      </Badge>
    </div>

    <div v-if="active" class="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
      <span data-testid="qa-turn-progress">正在处理，请稍候…</span>
      <Button
        v-if="canStop"
        type="button"
        variant="outline"
        size="sm"
        :disabled="busy"
        data-testid="qa-stop-btn"
        @click="emit('stop')"
      >
        <Square class="size-3" />
        <span>停止</span>
      </Button>
    </div>

    <div
      v-if="turn.protectedContent"
      class="flex items-start gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 p-3 text-xs text-amber-900 dark:text-amber-200"
      data-testid="qa-protected-banner"
    >
      <ShieldAlert class="mt-0.5 size-4 shrink-0" />
      <div class="flex flex-col gap-1">
        <span class="font-medium">受保护的历史回答</span>
        <span>{{ protectionText }}</span>
        <span>回答正文、原文片段与展开操作均不可用；复制与追问不会携带该轮受限内容。</span>
        <span
          v-if="turn.citations.length > 0"
          class="flex flex-wrap gap-1.5 pt-1"
          data-testid="qa-protected-citations"
        >
          <span
            v-for="c in turn.citations"
            :key="c.number"
            class="rounded border border-amber-500/40 px-1.5 py-0.5 font-mono text-[11px]"
          >
            [{{ c.number }}] v{{ c.versionNo ?? '?' }}
          </span>
        </span>
      </div>
    </div>

    <template v-else>
      <div v-if="hasAnswer" class="flex flex-col gap-2">
        <div class="flex flex-wrap items-center gap-2">
          <Badge v-if="businessLabel" variant="secondary" data-testid="qa-business-result">
            {{ businessLabel }}
          </Badge>
        </div>
        <QaAnswerBody
          :text="turn.answerText || ''"
          :citations="turn.citations"
          @select="emit('citation', $event)"
        />
        <div
          v-if="turn.citations.length > 0"
          class="flex flex-wrap gap-1.5"
          data-testid="qa-citation-list"
        >
          <button
            v-for="citation in turn.citations.filter((item) => !item.masked)"
            :key="citation.id || citation.number"
            type="button"
            class="rounded-md border border-border bg-muted/40 px-2 py-1 text-xs text-foreground hover:bg-muted"
            :data-testid="`qa-citation-chip-${citation.number}`"
            @click="emit('citation', citation)"
          >
            [{{ citation.number }}] {{ citation.materialName }} · {{ citation.displayLocation }}
          </button>
        </div>
        <div v-if="canCopy !== false" class="flex flex-wrap items-center gap-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            data-testid="qa-copy-answer-btn"
            @click="emit('copy', false)"
          >
            <Copy class="size-3.5" />
            <span>复制回答</span>
          </Button>
          <Button
            v-if="turn.citations.some((item) => !item.masked)"
            type="button"
            variant="outline"
            size="sm"
            data-testid="qa-copy-with-sources-btn"
            @click="emit('copy', true)"
          >
            <Check class="size-3.5" />
            <span>复制回答与来源</span>
          </Button>
        </div>
      </div>

      <div
        v-else-if="refusalHint || businessLabel"
        class="flex items-start gap-2 rounded-lg border border-border bg-muted/30 p-3 text-xs text-muted-foreground"
        data-testid="qa-business-message"
      >
        <AlertCircle class="mt-0.5 size-4 shrink-0" />
        <div class="flex flex-col gap-1">
          <span class="font-medium text-foreground">{{ businessLabel }}</span>
          <span v-if="refusalHint">{{ refusalHint }}</span>
          <span v-if="turn.citations.length > 0">
            <template v-for="c in turn.citations" :key="c.number">
              <span class="mr-1">[{{ c.number }}] v{{ c.versionNo ?? '?' }}</span>
            </template>
          </span>
        </div>
      </div>

      <p v-if="failureText" class="text-xs text-destructive" data-testid="qa-turn-failure">
        {{ failureText }}
      </p>
    </template>

    <div v-if="canRetry && !active" class="flex">
      <Button
        type="button"
        variant="outline"
        size="sm"
        :disabled="busy"
        data-testid="qa-retry-btn"
        @click="emit('retry')"
      >
        <RefreshCw class="size-3.5" />
        <span>重试</span>
      </Button>
    </div>
  </article>
</template>

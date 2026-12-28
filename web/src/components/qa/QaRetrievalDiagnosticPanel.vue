<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { Loader2, Search } from 'lucide-vue-next'
import { runQaRetrievalTestApi } from '@/api/qa'
import QaScopePicker from '@/components/qa/QaScopePicker.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { useAuthStore } from '@/stores/auth'
import type { MaterialListItem } from '@/types/material'
import type { KnowledgeTreeNode } from '@/types/courseKnowledge'
import type { QaRetrievalTestResult, QaScope } from '@/types/qa'
import { describeQaError, validateQaQuestion, validateQaScope } from '@/utils/qa'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  materials: MaterialListItem[]
  knowledgePoints: KnowledgeTreeNode[]
}>()

const authStore = useAuthStore()
const authContextKey = computed(
  () =>
    `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}:${
      authStore.isAuthenticated ? 'in' : 'out'
    }`,
)
const permissionsKey = computed(() => [...(authStore.user?.permissions ?? [])].sort().join(','))
const question = ref('')
const scope = ref<QaScope>({ type: 'ALL_COURSE' })
const loading = ref(false)
const error = ref('')
const result = ref<QaRetrievalTestResult | null>(null)

const scopeError = computed(() => validateQaScope(scope.value))
const emit = defineEmits<{ forbidden: [message?: string] }>()
let runSeq = 0
let unmounted = false

function permissionsLost(previous: string, next: string): boolean {
  const nextSet = new Set(next.split(',').filter(Boolean))
  return previous
    .split(',')
    .filter(Boolean)
    .some((item) => !nextSet.has(item))
}

function resetPanel() {
  runSeq += 1
  question.value = ''
  scope.value = { type: 'ALL_COURSE' }
  result.value = null
  error.value = ''
  loading.value = false
}

watch(
  () => [authContextKey.value, permissionsKey.value, props.courseId] as const,
  ([nextAuth, nextPermissions, nextCourse], [prevAuth, prevPermissions, prevCourse]) => {
    if (nextAuth === prevAuth && nextCourse === prevCourse && nextPermissions === prevPermissions)
      return
    if (
      nextAuth !== prevAuth ||
      nextCourse !== prevCourse ||
      permissionsLost(prevPermissions, nextPermissions)
    ) {
      resetPanel()
    }
  },
  { flush: 'sync' },
)

onBeforeUnmount(() => {
  unmounted = true
  runSeq += 1
})

async function run() {
  if (loading.value) return
  const questionError = validateQaQuestion(question.value)
  if (questionError) {
    error.value = questionError
    return
  }
  if (scopeError.value) {
    error.value = scopeError.value
    return
  }
  const seq = ++runSeq
  const targetCourse = props.courseId
  const targetAuth = authContextKey.value
  const targetPermissions = permissionsKey.value
  const isCurrent = () =>
    !unmounted &&
    seq === runSeq &&
    props.courseId === targetCourse &&
    authContextKey.value === targetAuth &&
    permissionsKey.value === targetPermissions
  loading.value = true
  error.value = ''
  try {
    const res = await runQaRetrievalTestApi(targetCourse, {
      question: question.value.trim(),
      scope: scope.value,
    })
    if (!isCurrent()) return
    result.value = res
  } catch (err) {
    if (!isCurrent()) return
    result.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      emit('forbidden', err.message)
      return
    }
    error.value = describeQaError(err, '检索诊断失败')
  } finally {
    if (seq === runSeq && authContextKey.value === targetAuth && props.courseId === targetCourse)
      loading.value = false
  }
}

function formatScore(value: number | null | undefined): string {
  return typeof value === 'number' && Number.isFinite(value) ? value.toFixed(4) : '—'
}
</script>

<template>
  <section
    class="flex flex-col gap-3 rounded-xl border border-border bg-card p-4"
    data-testid="qa-diag-panel"
  >
    <div>
      <h3 class="flex items-center gap-1.5 text-sm font-semibold text-foreground">
        <Search class="size-4" />
        <span>检索诊断（仅教师，不含生成）</span>
      </h3>
      <p class="mt-1 text-xs text-muted-foreground">
        直接调用受权检索，查看阈值、候选片段是否入选及跳过生成原因。
      </p>
    </div>

    <label class="flex flex-col gap-1 text-xs text-muted-foreground">
      <span>诊断问题</span>
      <textarea
        v-model="question"
        rows="2"
        maxlength="2000"
        class="rounded-md border border-input bg-background px-2 py-1.5 text-sm text-foreground"
        placeholder="输入要诊断的课程问题..."
        data-testid="qa-diag-question-input"
      />
    </label>

    <QaScopePicker
      v-model="scope"
      :materials="materials"
      :knowledge-points="knowledgePoints"
      :disabled="loading"
    />

    <div class="flex items-center gap-2">
      <Button
        type="button"
        size="sm"
        :disabled="loading"
        data-testid="qa-diag-run-btn"
        @click="run"
      >
        <Loader2 v-if="loading" class="size-3.5 animate-spin" />
        <span>{{ loading ? '检索中…' : '运行检索诊断' }}</span>
      </Button>
      <span class="text-[11px] text-muted-foreground">每分钟最多 20 次</span>
    </div>

    <Alert v-if="error" variant="destructive" data-testid="qa-diag-error">
      <AlertTitle>诊断失败</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <div v-if="result" class="flex flex-col gap-2" data-testid="qa-diag-result">
      <div class="flex flex-wrap items-center gap-1.5 text-xs">
        <Badge variant="secondary" data-testid="qa-diag-status">{{ result.status }}</Badge>
        <Badge v-if="result.refusalReason" variant="outline" data-testid="qa-diag-refusal-reason">{{
          result.refusalReason
        }}</Badge>
        <Badge v-if="result.generationSkipped" variant="outline">已跳过生成</Badge>
        <span>阈值 {{ formatScore(result.threshold) }}</span>
        <span>最高相似度 {{ formatScore(result.topSimilarity) }}</span>
        <span>耗时 {{ result.durationMs ?? '—' }} ms</span>
      </div>
      <p
        v-if="result.retrievalText"
        class="rounded-md bg-muted/40 p-2 text-xs text-muted-foreground"
      >
        检索文本：{{ result.retrievalText }}
      </p>
      <p
        v-if="result.candidates.length === 0"
        class="text-xs text-muted-foreground"
        data-testid="qa-diag-empty"
      >
        没有召回候选片段
      </p>
      <ol v-else class="flex flex-col gap-2">
        <li
          v-for="candidate in result.candidates"
          :key="candidate.rank"
          class="rounded-md border border-border p-2 text-xs"
          :data-testid="`qa-diag-candidate-${candidate.rank}`"
        >
          <div class="flex flex-wrap items-center gap-1.5">
            <span class="font-medium text-foreground"
              >#{{ candidate.rank }} {{ candidate.materialName }} v{{ candidate.versionNo }}</span
            >
            <Badge :variant="candidate.selected ? 'secondary' : 'outline'">
              {{ candidate.selected ? '已入选' : '未入选' }}
            </Badge>
            <Badge v-if="candidate.aboveThreshold" variant="outline">高于阈值</Badge>
            <span>相似度 {{ formatScore(candidate.score) }}</span>
            <span>阈值 {{ formatScore(candidate.threshold) }}</span>
            <span>{{ candidate.selectionReason }}</span>
          </div>
          <p class="mt-1 text-muted-foreground">{{ candidate.displayLocation }}</p>
          <p class="mt-1 whitespace-pre-wrap break-words text-foreground">
            {{ candidate.content }}
          </p>
        </li>
      </ol>
    </div>
  </section>
</template>

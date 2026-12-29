<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, BarChart3, Loader2, RefreshCw, ShieldAlert } from 'lucide-vue-next'
import { fetchCourseQaQualityApi } from '@/api/qa'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useAuthStore } from '@/stores/auth'
import type { CourseQaQualityPreset, CourseQaQualityVO } from '@/types/qa'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  forbidden: [message?: string]
}>()

const authStore = useAuthStore()
const canViewQuality = computed(
  () =>
    authStore.user?.userType === 'teacher' &&
    (authStore.user?.permissions ?? []).includes('course:qa:quality'),
)
const authScopeKey = computed(() =>
  [
    authStore.user?.id ?? '',
    authStore.loginEpoch,
    authStore.user?.userType ?? '',
    [...(authStore.user?.roles ?? [])].sort().join(','),
    canViewQuality.value ? '1' : '0',
  ].join('|'),
)
let unmounted = false

const preset = ref<CourseQaQualityPreset>('LAST_7_DAYS')
const fromDate = ref('')
const toDate = ref('')
const loading = ref(false)
const error = ref('')
const filterError = ref('')
const quality = ref<CourseQaQualityVO | null>(null)

let seq = 0
let abortController: AbortController | null = null

const presets: Array<{ value: CourseQaQualityPreset; label: string }> = [
  { value: 'LAST_7_DAYS', label: '最近 7 天' },
  { value: 'LAST_30_DAYS', label: '最近 30 天' },
  { value: 'SEMESTER', label: '本学期' },
  { value: 'CUSTOM', label: '自定义' },
]

function formatRate(value: number | null): string {
  if (value === null || value === undefined || Number.isNaN(value)) return '暂无数据'
  return `${(value * 100).toFixed(1)}%`
}

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  seq += 1
}

async function loadQuality() {
  filterError.value = ''
  error.value = ''
  if (!props.courseId || !canViewQuality.value) {
    abortInFlight()
    quality.value = null
    return
  }
  if (preset.value === 'CUSTOM') {
    if (!fromDate.value || !toDate.value) {
      filterError.value = '请选择完整的开始与结束日期'
      return
    }
    if (toDate.value < fromDate.value) {
      filterError.value = '结束日期不能早于开始日期'
      return
    }
  }
  abortInFlight()
  const mySeq = seq
  const stamp = authScopeKey.value
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  try {
    const data = await fetchCourseQaQualityApi(
      props.courseId,
      preset.value === 'CUSTOM'
        ? { preset: 'CUSTOM', fromDate: fromDate.value, toDate: toDate.value }
        : { preset: preset.value },
      controller.signal,
    )
    if (unmounted || mySeq !== seq || stamp !== authScopeKey.value) return
    quality.value = data
  } catch (err) {
    if (unmounted || mySeq !== seq || stamp !== authScopeKey.value || controller.signal.aborted)
      return
    if (isApiError(err) && err.kind === 'forbidden') {
      quality.value = null
      emit('forbidden', err.message || '无权查看本课程问答质量汇总')
      return
    }
    quality.value = null
    error.value = isApiError(err) ? err.message : '加载课程问答质量汇总失败，请稍后重试'
  } finally {
    if (!unmounted && mySeq === seq) {
      loading.value = false
      abortController = null
    }
  }
}

function selectPreset(next: CourseQaQualityPreset) {
  preset.value = next
  error.value = ''
  filterError.value = ''
  if (next === 'CUSTOM') {
    abortInFlight()
    loading.value = false
    quality.value = null
    return
  }
  void loadQuality()
}

const hasAnyQa = computed(() => (quality.value?.effectiveTurnCount ?? 0) > 0)

watch(
  [() => props.courseId, authScopeKey],
  () => {
    abortInFlight()
    quality.value = null
    error.value = ''
    filterError.value = ''
    if (!props.courseId || !canViewQuality.value) return
    void loadQuality()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortInFlight()
})
</script>

<template>
  <section class="flex flex-col gap-4" data-testid="qa-quality-panel">
    <Card>
      <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <CardTitle class="flex items-center gap-2 text-base">
            <BarChart3 class="size-4" />
            <span>课程问答质量汇总</span>
          </CardTitle>
          <CardDescription>
            仅统计本课程学生的有效问答（排除教师个人试问、技术故障、超时和取消）；独立于 M2
            学情快照，不展示个人身份、正文或自由文本说明。
          </CardDescription>
        </div>
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="loading"
          data-testid="qa-quality-refresh-btn"
          @click="loadQuality"
        >
          <Loader2 v-if="loading" class="size-3.5 animate-spin" />
          <RefreshCw v-else class="size-3.5" />
          <span>刷新</span>
        </Button>
      </CardHeader>
      <CardContent class="flex flex-col gap-4">
        <div class="flex flex-wrap items-center gap-2">
          <Button
            v-for="item in presets"
            :key="item.value"
            type="button"
            size="sm"
            :variant="preset === item.value ? 'default' : 'outline'"
            :data-testid="`qa-quality-preset-${item.value}`"
            @click="selectPreset(item.value)"
          >
            {{ item.label }}
          </Button>
          <template v-if="preset === 'CUSTOM'">
            <div class="flex items-center gap-1.5">
              <Label for="qa-quality-from" class="text-xs">开始</Label>
              <Input
                id="qa-quality-from"
                v-model="fromDate"
                type="date"
                class="h-8 w-36"
                data-testid="qa-quality-from-date"
              />
            </div>
            <div class="flex items-center gap-1.5">
              <Label for="qa-quality-to" class="text-xs">结束</Label>
              <Input
                id="qa-quality-to"
                v-model="toDate"
                type="date"
                class="h-8 w-36"
                data-testid="qa-quality-to-date"
              />
            </div>
            <Button
              type="button"
              size="sm"
              data-testid="qa-quality-apply-custom-btn"
              @click="loadQuality"
            >
              查询
            </Button>
          </template>
        </div>

        <p
          v-if="filterError"
          class="text-xs text-destructive"
          data-testid="qa-quality-filter-error"
        >
          {{ filterError }}
        </p>

        <Alert v-if="error" variant="destructive" data-testid="qa-quality-error">
          <AlertCircle class="size-4" />
          <AlertTitle>加载失败</AlertTitle>
          <AlertDescription>{{ error }}</AlertDescription>
        </Alert>

        <div
          v-else-if="loading && !quality"
          class="flex items-center gap-2 py-8 text-sm text-muted-foreground"
        >
          <Loader2 class="size-4 animate-spin" />
          <span>正在加载质量汇总…</span>
        </div>

        <template v-else-if="quality">
          <div class="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
            <Badge variant="outline"
              >统计区间：{{ quality.fromDate }} 至 {{ quality.toDate }}</Badge
            >
            <Badge variant="outline">隐私阈值：≥ {{ quality.privacyThreshold }} 名去重学生</Badge>
            <Badge variant="secondary" data-testid="qa-quality-effective-count">
              有效问答：{{ quality.effectiveTurnCount }} 轮
            </Badge>
            <Badge variant="secondary" data-testid="qa-quality-feedback-count">
              有效反馈：{{ quality.feedbackCount }} 条
            </Badge>
          </div>

          <Alert v-if="!hasAnyQa" data-testid="qa-quality-empty">
            <AlertCircle class="size-4" />
            <AlertTitle>暂无数据</AlertTitle>
            <AlertDescription>当前统计范围内没有符合条件的学生有效问答记录。</AlertDescription>
          </Alert>

          <template v-else>
            <div class="flex flex-col gap-3">
              <h4 class="text-sm font-semibold text-foreground">回答结果分布</h4>
              <Alert v-if="quality.qaPrivacySuppressed" data-testid="qa-quality-qa-suppressed">
                <ShieldAlert class="size-4" />
                <AlertTitle
                  >参与学生不足 {{ quality.privacyThreshold }} 人，已隐藏回答细分</AlertTitle
                >
                <AlertDescription>
                  为保护学生隐私，当前区间仅展示有效问答总数；不以 0 替代受保护细分指标。
                </AlertDescription>
              </Alert>
              <div v-else-if="quality.qaBreakdownVisible" class="grid gap-3 sm:grid-cols-3">
                <div
                  class="rounded-lg border border-border p-3"
                  data-testid="qa-quality-answered-card"
                >
                  <p class="text-xs text-muted-foreground">完整回答率</p>
                  <p class="mt-1 text-xl font-semibold">{{ formatRate(quality.answeredRate) }}</p>
                  <p class="text-xs text-muted-foreground">{{ quality.answeredCount }} 轮</p>
                </div>
                <div
                  class="rounded-lg border border-border p-3"
                  data-testid="qa-quality-partial-card"
                >
                  <p class="text-xs text-muted-foreground">部分回答率</p>
                  <p class="mt-1 text-xl font-semibold">
                    {{ formatRate(quality.partiallyAnsweredRate) }}
                  </p>
                  <p class="text-xs text-muted-foreground">
                    {{ quality.partiallyAnsweredCount }} 轮
                  </p>
                </div>
                <div
                  class="rounded-lg border border-border p-3"
                  data-testid="qa-quality-refusal-card"
                >
                  <p class="text-xs text-muted-foreground">依据不足拒答率</p>
                  <p class="mt-1 text-xl font-semibold">{{ formatRate(quality.refusalRate) }}</p>
                  <p class="text-xs text-muted-foreground">{{ quality.refusalCount }} 轮</p>
                </div>
              </div>
            </div>

            <div class="flex flex-col gap-3">
              <h4 class="text-sm font-semibold text-foreground">学生反馈汇总</h4>
              <Alert v-if="quality.feedbackCount === 0" data-testid="qa-quality-feedback-empty">
                <AlertCircle class="size-4" />
                <AlertTitle>暂无数据</AlertTitle>
                <AlertDescription>当前统计范围内暂无有效学生反馈。</AlertDescription>
              </Alert>
              <Alert
                v-else-if="quality.feedbackPrivacySuppressed"
                data-testid="qa-quality-feedback-suppressed"
              >
                <ShieldAlert class="size-4" />
                <AlertTitle
                  >反馈学生不足 {{ quality.privacyThreshold }} 人，已隐藏反馈细分</AlertTitle
                >
                <AlertDescription>
                  为保护学生隐私，仅当至少
                  {{ quality.privacyThreshold }}
                  名不同学生提供有效反馈后才展示有帮助率与负面原因分布。
                </AlertDescription>
              </Alert>
              <template v-else-if="quality.feedbackBreakdownVisible">
                <div class="grid gap-3 sm:grid-cols-2">
                  <div
                    class="rounded-lg border border-border p-3"
                    data-testid="qa-quality-helpful-card"
                  >
                    <p class="text-xs text-muted-foreground">有帮助率</p>
                    <p class="mt-1 text-xl font-semibold">{{ formatRate(quality.helpfulRate) }}</p>
                    <p class="text-xs text-muted-foreground">
                      有帮助 {{ quality.helpfulCount }} / 无帮助 {{ quality.unhelpfulCount }}
                    </p>
                  </div>
                  <div
                    class="rounded-lg border border-border p-3"
                    data-testid="qa-quality-participation-card"
                  >
                    <p class="text-xs text-muted-foreground">反馈参与率</p>
                    <p class="mt-1 text-xl font-semibold">
                      {{ formatRate(quality.feedbackParticipationRate) }}
                    </p>
                    <p class="text-xs text-muted-foreground">
                      {{ quality.feedbackCount }} / {{ quality.effectiveTurnCount }} 轮
                    </p>
                  </div>
                </div>
                <div
                  v-if="quality.unhelpfulReasons && quality.unhelpfulReasons.length > 0"
                  class="rounded-lg border border-border p-3"
                  data-testid="qa-quality-reasons"
                >
                  <p class="mb-2 text-xs font-medium text-foreground">负面原因分布</p>
                  <div class="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
                    <div
                      v-for="item in quality.unhelpfulReasons"
                      :key="item.reasonCode"
                      class="flex items-center justify-between rounded-md bg-muted/40 px-2.5 py-1.5 text-xs"
                    >
                      <span>{{ item.label }}</span>
                      <span class="font-mono font-medium">{{ item.count }}</span>
                    </div>
                  </div>
                </div>
              </template>
            </div>
          </template>
        </template>
      </CardContent>
    </Card>
  </section>
</template>

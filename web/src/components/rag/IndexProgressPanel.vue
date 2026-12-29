<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  cancelRagIndexJobApi,
  excludeRagIndexTargetApi,
  fetchRagIndexOverviewApi,
  rebuildRagIndexApi,
  retryRagIndexJobApi,
} from '@/api/ragIndex'
import { Button } from '@/components/ui/button'
import type { RagIndexOverview, RagIndexVersionProgress } from '@/types/ragIndex'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = withDefaults(
  defineProps<{
    courseId: string
    canRebuild?: boolean
    canRetry?: boolean
    canCancel?: boolean
    canExclude?: boolean
  }>(),
  { canRebuild: true, canRetry: true, canCancel: true, canExclude: true },
)

const emit = defineEmits<{ forbidden: [message?: string] }>()

const POLL_INTERVAL_MS = 3000

const overview = ref<RagIndexOverview | null>(null)
const loading = ref(false)
const busy = ref(false)
const errorMessage = ref('')
const actionError = ref('')

let pollTimer: ReturnType<typeof setTimeout> | null = null
let abortController: AbortController | null = null
let courseToken = 0
let unmounted = false

const isPaused = computed(() => overview.value?.state === 'REBUILD_REQUIRED')
const hasActiveJobs = computed(
  () => overview.value?.versions.some((version) => version.activeJob) ?? false,
)
const targets = computed(() => overview.value?.targets ?? [])
const versions = computed(() => overview.value?.versions ?? [])
const counts = computed(
  () =>
    overview.value?.targetCounts ?? {
      total: 0,
      pending: 0,
      ready: 0,
      failed: 0,
      excluded: 0,
    },
)

function clearPoll() {
  if (pollTimer !== null) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

function schedulePoll() {
  clearPoll()
  if (unmounted || !hasActiveJobs.value) return
  const token = courseToken
  pollTimer = setTimeout(() => {
    pollTimer = null
    if (!unmounted && token === courseToken) {
      void loadOverview(false)
    }
  }, POLL_INTERVAL_MS)
}

async function loadOverview(showLoading = true) {
  const courseId = props.courseId.trim()
  if (!courseId) return
  clearPoll()
  if (showLoading && overview.value === null) {
    loading.value = true
  }
  if (abortController) {
    abortController.abort()
  }
  const controller = new AbortController()
  abortController = controller
  const token = courseToken
  let succeeded = false
  try {
    const result = await fetchRagIndexOverviewApi(courseId, controller.signal)
    if (unmounted || token !== courseToken) return
    overview.value = result
    errorMessage.value = ''
    succeeded = true
  } catch (error) {
    if (unmounted || token !== courseToken) return
    if (isApiError(error) && error.kind === 'canceled') return
    if (isApiError(error) && error.kind === 'forbidden') {
      overview.value = null
      emit('forbidden', error.message)
    }
    errorMessage.value =
      error instanceof Error && error.message ? error.message : '加载索引进度失败，请重试'
  } finally {
    if (!unmounted && token === courseToken) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
      if (succeeded) {
        schedulePoll()
      }
    }
  }
}

function refresh() {
  void loadOverview(true)
}

function resetForCourseSwitch() {
  courseToken += 1
  clearPoll()
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  overview.value = null
  loading.value = false
  busy.value = false
  errorMessage.value = ''
  actionError.value = ''
}

function actionErrorMessage(error: unknown, fallback: string): string {
  return error instanceof Error && error.message ? error.message : fallback
}

async function runAction(action: () => Promise<unknown>) {
  if (busy.value) return
  const token = courseToken
  busy.value = true
  actionError.value = ''
  clearPoll()
  try {
    await action()
    if (unmounted || token !== courseToken) return
    await loadOverview(false)
  } catch (error) {
    if (unmounted || token !== courseToken) return
    if (isApiError(error) && error.kind === 'forbidden') {
      overview.value = null
      emit('forbidden', error.message)
      return
    }
    actionError.value = actionErrorMessage(error, '操作失败，请重试')
  } finally {
    if (!unmounted && token === courseToken) {
      busy.value = false
    }
  }
}

function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `rag-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

function confirmAction(message: string): boolean {
  if (typeof window === 'undefined' || typeof window.confirm !== 'function') {
    return true
  }
  return window.confirm(message)
}

function rebuildCourse() {
  if (!confirmAction('确认重建整课索引？重建期间不会改变已有资料版本。')) return
  const courseId = props.courseId.trim()
  void runAction(() => rebuildRagIndexApi(courseId, { scope: 'COURSE' }, createIdempotencyKey()))
}

function rebuildMaterial(materialId: string, label: string) {
  if (!confirmAction(`确认重建「${label}」的当前版本索引？`)) return
  const courseId = props.courseId.trim()
  void runAction(() =>
    rebuildRagIndexApi(courseId, { scope: 'MATERIAL', materialId }, createIdempotencyKey()),
  )
}

function canRetryJob(version: RagIndexVersionProgress): boolean {
  if (!version.jobId) return false
  if (version.jobStatus === 'FAILED') return true
  return version.jobStatus === 'CANCELLED' && version.failureCode === 'VECTOR_SPACE_SWITCHED'
}

function retryJob(jobId: string) {
  if (!confirmAction('确认重试该任务？将创建新的同类型任务。')) return
  const courseId = props.courseId.trim()
  void runAction(() => retryRagIndexJobApi(courseId, jobId))
}

function retryVersionJob(version: RagIndexVersionProgress) {
  if (version.jobId) {
    retryJob(version.jobId)
  }
}

function cancelJob(jobId: string) {
  if (!confirmAction('确认取消该候选版本的索引任务？取消后候选版本不会自动发布。')) return
  const courseId = props.courseId.trim()
  void runAction(() => cancelRagIndexJobApi(courseId, jobId))
}

function excludeTarget(targetId: string) {
  if (!confirmAction('确认排除该失败重建目标？排除后该资料不再参与本次重建。')) return
  const courseId = props.courseId.trim()
  void runAction(() => excludeRagIndexTargetApi(courseId, targetId))
}

function formatTargetState(state: string): string {
  switch (state) {
    case 'PENDING':
      return '待重建'
    case 'READY':
      return '已重建'
    case 'FAILED':
      return '重建失败'
    case 'EXCLUDED':
      return '已排除'
    default:
      return state
  }
}

function formatJobStatus(status: string | null): string {
  switch (status) {
    case 'PENDING':
      return '排队中'
    case 'BLOCKED':
      return '已阻塞'
    case 'RUNNING':
      return '执行中'
    case 'RETRY_WAIT':
      return '等待重试'
    case 'SUCCEEDED':
      return '已完成'
    case 'FAILED':
      return '失败'
    case 'CANCELLED':
      return '已取消'
    default:
      return status ?? '—'
  }
}

function formatStage(stage: string | null): string {
  switch (stage) {
    case 'SAFETY_CHECK':
      return '安全检查'
    case 'PARSING':
      return '解析分段'
    case 'EMBEDDING':
      return '向量生成'
    case 'PUBLISH':
      return '发布切换'
    default:
      return stage ?? '—'
  }
}

function formatHiddenContent(version: RagIndexVersionProgress): string {
  if (version.hiddenConfirmed) return '已确认'
  switch (version.hiddenContentStatus) {
    case 'CLEAR':
      return '未检测到隐藏内容'
    case 'HIDDEN_DETECTED':
      return '检测到隐藏内容，待教师确认'
    case 'INDETERMINATE':
      return '检测结果不可靠，不能向全课开放'
    default:
      return version.hiddenContentStatus
  }
}

function versionLabel(version: RagIndexVersionProgress): string {
  return `${version.materialName}（v${version.versionNo}）`
}

function targetLabel(materialId: string, versionId: string): string {
  return `资料 ${materialId} / 版本 ${versionId}`
}

watch(
  () => props.courseId,
  () => {
    resetForCourseSwitch()
    void loadOverview(true)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  courseToken += 1
  clearPoll()
  if (abortController) {
    abortController.abort()
    abortController = null
  }
})
</script>

<template>
  <section
    class="flex flex-col gap-4 rounded-lg border border-border bg-card p-4 text-card-foreground"
    data-testid="rag-index-panel"
  >
    <header class="flex flex-wrap items-center justify-between gap-2">
      <div>
        <h2 class="text-base font-semibold">课程索引进度</h2>
        <p class="text-sm text-muted-foreground">
          查看资料向量化阶段、重建目标与脱敏失败原因；仅在有活动任务时自动刷新。
        </p>
      </div>
      <Button
        type="button"
        variant="outline"
        size="sm"
        :disabled="loading || busy"
        data-testid="rag-index-refresh-btn"
        @click="refresh"
      >
        刷新
      </Button>
    </header>

    <p v-if="loading" class="text-sm text-muted-foreground" data-testid="rag-index-loading">
      正在加载索引进度…
    </p>
    <p v-else-if="errorMessage" class="text-sm text-destructive" data-testid="rag-index-error">
      {{ errorMessage }}
    </p>
    <template v-else-if="overview">
      <div
        v-if="isPaused"
        class="flex flex-col gap-2 rounded-md border border-amber-300 bg-amber-50 p-3 text-sm text-amber-950"
        data-testid="rag-index-paused-banner"
      >
        <p class="font-medium">
          向量空间已切换，课程问答已暂停，请重建受影响资料或排除失败目标后恢复。
        </p>
        <p data-testid="rag-index-target-counts">
          重建目标 {{ counts.total }} 项：待重建 {{ counts.pending }}，已重建
          {{ counts.ready }}，失败 {{ counts.failed }}，已排除 {{ counts.excluded }}
        </p>
        <p v-if="overview.requiredSpaceId" class="text-xs">
          目标向量空间：{{ overview.requiredSpaceId }} · 触发时间：{{
            formatDateTime(overview.requiredAt)
          }}
        </p>
      </div>

      <div class="flex flex-wrap items-center gap-2">
        <Button
          v-if="props.canRebuild"
          type="button"
          size="sm"
          :disabled="busy || loading"
          data-testid="rag-rebuild-course-btn"
          @click="rebuildCourse"
        >
          重建整课索引
        </Button>
        <span v-if="overview.resumedAt" class="text-xs text-muted-foreground">
          上次恢复：{{ formatDateTime(overview.resumedAt) }}
        </span>
      </div>

      <p v-if="actionError" class="text-sm text-destructive" data-testid="rag-index-action-error">
        {{ actionError }}
      </p>

      <div v-if="targets.length > 0" class="flex flex-col gap-2">
        <h3 class="text-sm font-medium">重建目标</h3>
        <ul class="flex flex-col gap-2">
          <li
            v-for="target in targets"
            :key="target.id"
            class="flex flex-wrap items-center justify-between gap-2 rounded-md border border-border p-2 text-sm"
            :data-testid="`rag-target-${target.id}`"
          >
            <div class="flex flex-col gap-1">
              <span class="font-medium">
                {{ targetLabel(target.materialId, target.versionId) }} ·
                {{ formatTargetState(target.state) }}
              </span>
              <span
                v-if="target.failureReason"
                class="text-xs text-destructive"
                :data-testid="`rag-target-failure-${target.id}`"
              >
                {{ target.failureReason }}
                <span v-if="target.failureCode">（{{ target.failureCode }}）</span>
              </span>
            </div>
            <div class="flex flex-wrap gap-2">
              <Button
                v-if="props.canRebuild && (target.state === 'PENDING' || target.state === 'FAILED')"
                type="button"
                variant="outline"
                size="sm"
                :disabled="busy"
                :data-testid="`rag-target-rebuild-btn-${target.id}`"
                @click="
                  rebuildMaterial(
                    target.materialId,
                    targetLabel(target.materialId, target.versionId),
                  )
                "
              >
                重建该资料
              </Button>
              <Button
                v-if="props.canExclude && target.state === 'FAILED'"
                type="button"
                variant="outline"
                size="sm"
                :disabled="busy"
                :data-testid="`rag-exclude-target-btn-${target.id}`"
                @click="excludeTarget(target.id)"
              >
                排除目标
              </Button>
            </div>
          </li>
        </ul>
      </div>

      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-medium">资料版本进度</h3>
        <p
          v-if="versions.length === 0"
          class="text-sm text-muted-foreground"
          data-testid="rag-index-empty"
        >
          暂无资料版本
        </p>
        <ul v-else class="flex flex-col gap-2">
          <li
            v-for="version in versions"
            :key="`${version.materialId}-${version.versionId}`"
            class="flex flex-col gap-2 rounded-md border border-border p-3 text-sm"
            :data-testid="`rag-version-${version.materialId}-${version.versionId}`"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex flex-wrap items-center gap-2">
                <span class="font-medium">{{ versionLabel(version) }}</span>
                <span class="text-xs text-muted-foreground">
                  {{ version.visibility }} · {{ version.versionState }} · 索引
                  {{ version.indexStatus }}
                </span>
              </div>
              <div class="flex flex-wrap gap-2">
                <Button
                  v-if="
                    props.canRebuild && version.versionState === 'CURRENT' && !version.activeJob
                  "
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="busy"
                  :data-testid="`rag-rebuild-material-btn-${version.materialId}`"
                  @click="rebuildMaterial(version.materialId, versionLabel(version))"
                >
                  重建该资料
                </Button>
                <Button
                  v-if="props.canRetry && canRetryJob(version)"
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="busy"
                  :data-testid="`rag-retry-job-btn-${version.jobId}`"
                  @click="retryVersionJob(version)"
                >
                  重试任务
                </Button>
                <Button
                  v-if="
                    props.canCancel &&
                    version.jobId &&
                    version.versionState === 'CANDIDATE' &&
                    version.activeJob
                  "
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="busy"
                  :data-testid="`rag-cancel-job-btn-${version.jobId}`"
                  @click="cancelJob(version.jobId)"
                >
                  取消任务
                </Button>
              </div>
            </div>

            <div v-if="version.jobId" class="flex flex-wrap gap-x-4 gap-y-1 text-xs">
              <span data-testid="rag-version-job-status">
                {{ version.jobKind ?? '—' }} · {{ formatJobStatus(version.jobStatus) }} · 阶段
                {{ formatStage(version.stage) }}
              </span>
              <span>
                进度 {{ version.completedChunks }}/{{ version.totalChunks }} · 重试
                {{ version.retryCount }}/{{ version.maxRetries }}
              </span>
              <span v-if="version.nextAttemptAt">
                下次尝试：{{ formatDateTime(version.nextAttemptAt) }}
              </span>
              <span v-if="version.jobUpdatedAt">
                最近更新：{{ formatDateTime(version.jobUpdatedAt) }}
              </span>
            </div>

            <p
              v-if="version.failureReason"
              class="text-xs text-destructive"
              :data-testid="`rag-version-failure-${version.versionId}`"
            >
              {{ version.failureReason }}
              <span v-if="version.failureCode">（{{ version.failureCode }}）</span>
            </p>
            <p class="text-xs text-muted-foreground">
              隐藏内容：{{ formatHiddenContent(version) }}
            </p>
          </li>
        </ul>
      </div>
    </template>
  </section>
</template>

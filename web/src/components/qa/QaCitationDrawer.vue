<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, ChevronLeft, ChevronRight, Loader2, X } from 'lucide-vue-next'
import { fetchQaCitationApi } from '@/api/qa'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import type { QaCitationDetail, QaCitationVO, QaExpandDirection } from '@/types/qa'
import { describeQaError } from '@/utils/qa'
import { isApiError } from '@/utils/request'

const props = withDefaults(
  defineProps<{
    open: boolean
    courseId: string
    conversationId: string
    turnId: string
    citation: QaCitationVO | null
    canPreviewMaterial?: boolean
  }>(),
  { canPreviewMaterial: false },
)

const emit = defineEmits<{
  close: []
  forbidden: [message?: string]
  restricted: []
}>()

const detail = ref<QaCitationDetail | null>(null)
const loading = ref(false)
const error = ref('')
let seq = 0
let controller: AbortController | null = null

const title = computed(() => `[${props.citation?.number ?? detail.value?.number ?? ''}] 引用原文`)

function abort() {
  seq += 1
  if (controller) {
    controller.abort()
    controller = null
  }
}

function isValidCitationDetail(
  detail: QaCitationDetail | null | undefined,
  citationId: string,
  citationNumber?: number,
): boolean {
  if (!detail || typeof detail !== 'object') return false
  if (typeof detail.id !== 'string' || detail.id !== citationId) return false
  if (typeof citationNumber === 'number' && detail.number !== citationNumber) return false
  if (
    typeof detail.materialId !== 'string' ||
    !detail.materialId.trim() ||
    typeof detail.materialName !== 'string' ||
    typeof detail.versionId !== 'string' ||
    !detail.versionId.trim() ||
    typeof detail.versionNo !== 'number' ||
    typeof detail.displayLocation !== 'string' ||
    typeof detail.snippet !== 'string' ||
    typeof detail.currentVersion !== 'boolean' ||
    typeof detail.oldVersion !== 'boolean'
  ) {
    return false
  }
  const validExcerpt = (value: unknown) =>
    value == null ||
    (typeof value === 'object' &&
      typeof (value as { displayLocation?: unknown }).displayLocation === 'string' &&
      typeof (value as { snippet?: unknown }).snippet === 'string')
  return (
    validExcerpt(detail.previous) &&
    validExcerpt(detail.next) &&
    (detail.expand == null || detail.expand === 'PREV' || detail.expand === 'NEXT')
  )
}

async function load(expand?: QaExpandDirection) {
  abort()
  const citationId = props.citation?.id
  if (!props.open || !citationId) {
    detail.value = null
    loading.value = false
    error.value = ''
    return
  }
  const currentSeq = seq
  const abortController = new AbortController()
  controller = abortController
  const targetCourse = props.courseId
  const targetConversation = props.conversationId
  const targetTurn = props.turnId
  loading.value = true
  error.value = ''
  try {
    const res = await fetchQaCitationApi(
      targetCourse,
      targetConversation,
      targetTurn,
      citationId,
      expand,
      abortController.signal,
    )
    if (
      currentSeq !== seq ||
      targetCourse !== props.courseId ||
      targetConversation !== props.conversationId ||
      targetTurn !== props.turnId
    )
      return
    if (!isValidCitationDetail(res, citationId, props.citation?.number)) {
      detail.value = null
      error.value = '服务端返回的引用数据与当前请求不一致'
      return
    }
    detail.value = res
  } catch (err) {
    if (currentSeq !== seq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      detail.value = null
      emit('forbidden', err.message)
      return
    }
    if (isApiError(err) && err.businessCode === 300408) {
      detail.value = null
      emit('restricted')
      return
    }
    detail.value = null
    error.value = describeQaError(err, '加载引用原文失败')
  } finally {
    if (currentSeq === seq) {
      loading.value = false
      if (controller === abortController) controller = null
    }
  }
}

watch(
  () =>
    [props.open, props.citation?.id, props.courseId, props.conversationId, props.turnId] as const,
  () => {
    void load()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  abort()
})
</script>

<template>
  <aside
    v-if="open && citation"
    class="fixed right-4 top-4 bottom-4 z-50 flex w-[min(420px,calc(100vw-2rem))] flex-col gap-3 overflow-y-auto rounded-xl border border-border bg-card p-4 shadow-xl"
    data-testid="qa-citation-drawer"
  >
    <header class="flex items-center justify-between gap-2">
      <h3 class="text-sm font-semibold text-foreground">{{ title }}</h3>
      <Button
        type="button"
        variant="ghost"
        size="icon-sm"
        data-testid="qa-citation-close"
        @click="emit('close')"
      >
        <X class="size-4" />
      </Button>
    </header>

    <div
      v-if="loading"
      class="flex items-center gap-2 text-xs text-muted-foreground"
      data-testid="qa-citation-loading"
    >
      <Loader2 class="size-4 animate-spin" />
      <span>正在按 citationId 读取原文…</span>
    </div>

    <div
      v-else-if="error"
      class="flex flex-col gap-2 rounded-lg border border-destructive/30 bg-destructive/10 p-3 text-xs text-destructive"
      data-testid="qa-citation-error"
    >
      <div class="flex items-start gap-1.5">
        <AlertCircle class="mt-0.5 size-4 shrink-0" />
        <span>{{ error }}</span>
      </div>
      <div>
        <Button type="button" variant="outline" size="sm" @click="load()">重试</Button>
      </div>
    </div>

    <template v-else-if="detail">
      <div class="flex flex-col gap-2" data-testid="qa-citation-detail">
        <div class="flex flex-wrap items-center gap-1.5">
          <span class="text-sm font-medium text-foreground">{{ detail.materialName }}</span>
          <Badge variant="outline">v{{ detail.versionNo }}</Badge>
          <Badge v-if="detail.oldVersion" variant="outline" data-testid="qa-citation-old-version"
            >历史版本</Badge
          >
          <Badge v-else variant="secondary" data-testid="qa-citation-current-version"
            >当前版本</Badge
          >
        </div>
        <p class="text-xs text-muted-foreground" data-testid="qa-citation-location">
          原文位置：{{ detail.displayLocation }}
        </p>
        <p
          class="whitespace-pre-wrap break-words rounded-lg bg-muted/40 p-3 text-sm leading-relaxed text-foreground"
          data-testid="qa-citation-snippet"
        >
          {{ detail.snippet }}
        </p>
        <div class="flex flex-wrap gap-2">
          <RouterLink
            v-if="canPreviewMaterial && detail.currentVersion && !detail.oldVersion"
            :to="{
              name: 'course-materials',
              params: { courseId: props.courseId },
              query: { materialId: detail.materialId },
            }"
            class="inline-flex h-8 items-center rounded-md border border-input bg-background px-3 text-xs font-medium shadow-xs hover:bg-accent"
            data-testid="qa-citation-open-material"
          >
            查看当前版本资料
          </RouterLink>
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="loading"
            data-testid="qa-citation-expand-prev"
            @click="load('PREV')"
          >
            <ChevronLeft class="size-3.5" />
            <span>上一片段</span>
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            :disabled="loading"
            data-testid="qa-citation-expand-next"
            @click="load('NEXT')"
          >
            <span>下一片段</span>
            <ChevronRight class="size-3.5" />
          </Button>
        </div>
        <div
          v-if="detail.previous"
          class="rounded-lg border border-border p-3"
          data-testid="qa-citation-previous"
        >
          <p class="mb-1 text-xs font-medium text-muted-foreground">
            上一片段 · {{ detail.previous.displayLocation }}
          </p>
          <p class="whitespace-pre-wrap break-words text-xs leading-relaxed text-foreground">
            {{ detail.previous.snippet }}
          </p>
        </div>
        <div
          v-if="detail.next"
          class="rounded-lg border border-border p-3"
          data-testid="qa-citation-next"
        >
          <p class="mb-1 text-xs font-medium text-muted-foreground">
            下一片段 · {{ detail.next.displayLocation }}
          </p>
          <p class="whitespace-pre-wrap break-words text-xs leading-relaxed text-foreground">
            {{ detail.next.snippet }}
          </p>
        </div>
        <p v-if="detail.oldVersion" class="text-[11px] text-muted-foreground">
          该引用指向历史版本，仅展示已保存片段与相邻片段，不提供原件下载。
        </p>
      </div>
    </template>
  </aside>
</template>

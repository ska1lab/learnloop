<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { fetchRagIndexPreviewApi } from '@/api/ragIndex'
import type { RagIndexPreview, RagIndexPreviewBlock } from '@/types/ragIndex'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  materialId: string
  versionId: string
}>()

const emit = defineEmits<{ forbidden: [message?: string] }>()

const NO_PREVIEW_CODE = 300209
const preview = ref<RagIndexPreview | null>(null)
const loading = ref(false)
const empty = ref(false)
const error = ref('')
let seq = 0
let controller: AbortController | null = null

const coverageText = computed(() => {
  const coverage = preview.value?.coverage
  if (!coverage) return ''
  const parts: string[] = []
  if (typeof coverage.totalPages === 'number') parts.push(`总页数 ${coverage.totalPages}`)
  if (typeof coverage.pagesWithText === 'number') parts.push(`含文本页 ${coverage.pagesWithText}`)
  if (coverage.emptyPages?.length) parts.push(`空白页 ${coverage.emptyPages.join('、')}`)
  return parts.join(' · ')
})

function abort() {
  seq += 1
  if (controller) {
    controller.abort()
    controller = null
  }
}

async function load() {
  abort()
  preview.value = null
  empty.value = false
  error.value = ''
  if (!props.courseId || !props.materialId || !props.versionId) return
  const currentSeq = seq
  const abortController = new AbortController()
  controller = abortController
  loading.value = true
  try {
    const res = await fetchRagIndexPreviewApi(
      props.courseId,
      props.materialId,
      props.versionId,
      abortController.signal,
    )
    if (currentSeq !== seq) return
    if (!res.units || res.units.length === 0) {
      preview.value = res
      empty.value = true
      return
    }
    preview.value = res
  } catch (err) {
    if (currentSeq !== seq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.businessCode === NO_PREVIEW_CODE) {
      empty.value = true
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      preview.value = null
      emit('forbidden', err.message)
      return
    }
    preview.value = null
    error.value = err instanceof Error && err.message ? err.message : '加载结构化预览失败'
  } finally {
    if (currentSeq === seq) {
      loading.value = false
      if (controller === abortController) controller = null
    }
  }
}

function blockLabel(block: RagIndexPreviewBlock): string {
  switch (block.type) {
    case 'HEADING':
      return '标题'
    case 'TABLE':
      return '表格'
    case 'CODE':
      return block.language ? `代码（${block.language}）` : '代码'
    case 'LIST_ITEM':
      return '列表项'
    case 'PARAGRAPH':
      return '段落'
    default:
      return '纯文本'
  }
}

watch(
  () => [props.courseId, props.materialId, props.versionId] as const,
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
  <section
    class="flex flex-col gap-2 rounded-lg border border-border bg-muted/20 p-3"
    data-testid="rag-preview-panel"
  >
    <h4 class="text-xs font-semibold text-foreground">结构化内容预览</h4>
    <p v-if="loading" class="text-xs text-muted-foreground" data-testid="rag-preview-loading">
      正在加载结构化预览…
    </p>
    <div
      v-else-if="error"
      class="flex flex-col gap-1 text-xs text-destructive"
      data-testid="rag-preview-error"
    >
      <span>{{ error }}</span>
      <button type="button" class="self-start underline" @click="load">重试</button>
    </div>
    <p v-else-if="empty" class="text-xs text-muted-foreground" data-testid="rag-preview-empty">
      当前版本暂无可用的结构化预览
    </p>
    <template v-else-if="preview">
      <p
        v-if="coverageText"
        class="text-[11px] text-muted-foreground"
        data-testid="rag-preview-coverage"
      >
        {{ coverageText }}
      </p>
      <ul
        v-if="preview.warnings.length > 0"
        class="flex flex-col gap-1"
        data-testid="rag-preview-warnings"
      >
        <li
          v-for="warning in preview.warnings"
          :key="warning.code"
          class="text-[11px] text-amber-800 dark:text-amber-200"
        >
          {{ warning.code }}<template v-if="warning.message">：{{ warning.message }}</template>
        </li>
      </ul>
      <div class="flex max-h-80 flex-col gap-2 overflow-y-auto" data-testid="rag-preview-units">
        <article
          v-for="unit in preview.units"
          :key="unit.unitIndex"
          class="rounded-md border border-border bg-background p-2.5 text-xs"
          :data-testid="`rag-preview-unit-${unit.unitIndex}`"
        >
          <p class="mb-1 text-[11px] text-muted-foreground">
            {{ unit.kind }} · {{ unit.displayLocation }}
          </p>
          <div class="flex flex-col gap-1.5">
            <template v-for="(block, blockIndex) in unit.blocks" :key="blockIndex">
              <div
                v-if="block.type === 'TABLE' && block.rows"
                :data-testid="`rag-preview-table-${unit.unitIndex}-${blockIndex}`"
              >
                <p class="mb-0.5 text-[10px] text-muted-foreground">{{ blockLabel(block) }}</p>
                <table class="w-full border-collapse text-[11px]">
                  <tbody>
                    <tr v-for="(row, rowIndex) in block.rows" :key="rowIndex">
                      <td
                        v-for="(cell, cellIndex) in row"
                        :key="cellIndex"
                        class="border border-border px-1.5 py-1 align-top"
                      >
                        {{ cell }}
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <div
                v-else-if="block.type === 'CODE'"
                :data-testid="`rag-preview-code-${unit.unitIndex}-${blockIndex}`"
              >
                <p class="mb-0.5 text-[10px] text-muted-foreground">{{ blockLabel(block) }}</p>
                <pre
                  class="overflow-x-auto whitespace-pre-wrap break-words rounded bg-muted/50 p-2 text-[11px]"
                  >{{ block.text }}</pre>
              </div>
              <p
                v-else
                class="whitespace-pre-wrap break-words text-foreground"
                :class="block.type === 'HEADING' ? 'font-semibold' : ''"
                :data-testid="`rag-preview-block-${unit.unitIndex}-${blockIndex}`"
              >
                {{ block.text }}
              </p>
            </template>
          </div>
        </article>
      </div>
    </template>
  </section>
</template>

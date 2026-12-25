<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Loader2, X } from 'lucide-vue-next'
import { moveKnowledgePointApi } from '@/api/courseKnowledge'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  collectValidMoveParentChapters,
  KNOWLEDGE_POINT_DUPLICATE_NAME_CODE,
  KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
  type KnowledgePointDetail,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  node: KnowledgeTreeNode | null
  allNodesFlat: KnowledgeTreeNode[]
  rootNodes: KnowledgeTreeNode[]
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  moved: [detail: KnowledgePointDetail]
  forbidden: [message: string]
  statusChanged: []
}>()

const targetParentId = ref('')
const targetIndex = ref(0)
const submitting = ref(false)
const errorMessage = ref('')
let submitSeq = 0
let unmounted = false

onBeforeUnmount(() => {
  unmounted = true
  submitSeq += 1
})

const validParentChapters = computed(() => {
  if (!props.node) return []
  return collectValidMoveParentChapters(props.node, props.allNodesFlat)
})

const targetSiblings = computed(() => {
  if (!props.node) return []
  const list = targetParentId.value
    ? (props.allNodesFlat.find((n) => n.id === targetParentId.value)?.children ?? [])
    : props.rootNodes
  return list.filter((n) => n.id !== props.node!.id)
})

const positionOptions = computed(() => {
  const count = targetSiblings.value.length + 1
  return Array.from({ length: count }, (_, idx) => {
    if (idx === 0) return { index: 0, label: '第 1 位（最前）' }
    if (idx === count - 1) return { index: idx, label: `第 ${idx + 1} 位（末尾）` }
    const before = targetSiblings.value[idx - 1]
    const suffix = before?.status === 'ARCHIVED' ? '（已停用）' : ''
    return { index: idx, label: `第 ${idx + 1} 位（在「${before?.name ?? ''}${suffix}」之后）` }
  })
})

watch(
  [() => props.open, () => props.node?.id],
  ([isOpen]) => {
    if (!isOpen || !props.node) {
      errorMessage.value = ''
      return
    }
    targetParentId.value = props.node.parentId ?? ''
    const fullList = targetParentId.value
      ? (props.allNodesFlat.find((n) => n.id === targetParentId.value)?.children ?? [])
      : props.rootNodes
    const currentPos = fullList.findIndex((n) => n.id === props.node!.id)
    targetIndex.value =
      currentPos >= 0
        ? Math.min(currentPos, targetSiblings.value.length)
        : Math.min(props.node.sortOrder, targetSiblings.value.length)
    errorMessage.value = ''
  },
  { immediate: true },
)

watch(targetParentId, () => {
  if (targetIndex.value > targetSiblings.value.length) {
    targetIndex.value = targetSiblings.value.length
  }
})

async function handleSubmit() {
  if (!props.node || submitting.value) return
  const cid = props.courseId
  const movingId = props.node.id
  const seq = ++submitSeq
  submitting.value = true
  errorMessage.value = ''
  try {
    const moved = await moveKnowledgePointApi(cid, movingId, {
      version: props.node.version,
      targetParentId: targetParentId.value ? targetParentId.value : null,
      targetIndex: targetIndex.value,
    })
    if (unmounted || seq !== submitSeq || props.courseId !== cid || props.node?.id !== movingId) {
      return
    }
    emit('moved', moved)
    emit('update:open', false)
  } catch (err) {
    if (unmounted || seq !== submitSeq || props.courseId !== cid || props.node?.id !== movingId) {
      return
    }
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        emit('forbidden', err.message || '无权移动该节点（403）')
        emit('update:open', false)
        return
      }
      if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        emit('statusChanged')
        errorMessage.value = err.message || '课程已归档，禁止调整目录结构。'
      } else if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        errorMessage.value = err.message || '节点版本已变更，请刷新目录后重试。'
      } else if (err.businessCode === KNOWLEDGE_POINT_DUPLICATE_NAME_CODE) {
        errorMessage.value = err.message || '目标层级下已存在同名节点，请先重命名。'
      } else if (err.businessCode === KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE) {
        errorMessage.value = err.message || '移动后超出三级目录限制或产生非法层级。'
      } else {
        errorMessage.value = err.message || '移动节点失败，请重试'
      }
    } else {
      errorMessage.value = err instanceof Error && err.message ? err.message : '移动节点失败'
    }
  } finally {
    if (seq === submitSeq) {
      submitting.value = false
    }
  }
}
</script>

<template>
  <div
    v-if="open && node"
    class="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
    role="dialog"
    aria-modal="true"
    aria-labelledby="move-kp-title"
    data-testid="kp-move-dialog"
  >
    <div class="w-full max-w-md rounded-xl border border-border bg-background p-5 shadow-xl">
      <div class="flex items-start justify-between gap-3">
        <div>
          <h2 id="move-kp-title" class="text-base font-semibold text-foreground">
            移动「{{ node.name }}」
          </h2>
          <p class="mt-0.5 text-xs text-muted-foreground">
            移动和排序保留原节点标识及全部前置引用；已自动排除非法目标章节。
          </p>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="icon"
          class="size-7"
          aria-label="关闭移动弹窗"
          :disabled="submitting"
          @click="emit('update:open', false)"
        >
          <X class="size-4" />
        </Button>
      </div>

      <Alert v-if="errorMessage" variant="destructive" class="mt-4" data-testid="kp-move-error">
        <AlertCircle />
        <AlertTitle>无法移动</AlertTitle>
        <AlertDescription>{{ errorMessage }}</AlertDescription>
      </Alert>

      <div class="mt-4 flex flex-col gap-4">
        <div class="flex flex-col gap-1.5">
          <Label for="move-target-parent">目标所属章节</Label>
          <select
            id="move-target-parent"
            v-model="targetParentId"
            data-testid="kp-move-parent-select"
            :disabled="submitting"
            class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
          >
            <option value="">课程根目录（第一级）</option>
            <option v-for="ch in validParentChapters" :key="ch.id" :value="ch.id">
              {{ ch.fullPath }}（第{{ ch.depth }}级）
            </option>
          </select>
        </div>

        <div class="flex flex-col gap-1.5">
          <Label for="move-target-index">目标同级位置</Label>
          <select
            id="move-target-index"
            v-model.number="targetIndex"
            data-testid="kp-move-index-select"
            :disabled="submitting"
            class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
          >
            <option v-for="opt in positionOptions" :key="opt.index" :value="opt.index">
              {{ opt.label }}
            </option>
          </select>
        </div>
      </div>

      <div class="mt-5 flex items-center justify-end gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="submitting"
          @click="emit('update:open', false)"
        >
          取消
        </Button>
        <Button
          type="button"
          size="sm"
          :disabled="submitting"
          data-testid="kp-move-submit"
          @click="handleSubmit"
        >
          <Loader2 v-if="submitting" class="animate-spin" />
          <span>{{ submitting ? '正在移动...' : '确认移动' }}</span>
        </Button>
      </div>
    </div>
  </div>
</template>

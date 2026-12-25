<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Loader2, Search, X } from 'lucide-vue-next'
import { updateKnowledgePointPrerequisitesApi } from '@/api/courseKnowledge'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
  type KnowledgePointDetail,
  type KnowledgePointRef,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  detail: KnowledgePointDetail
  allNodesFlat: KnowledgeTreeNode[]
}>()

const emit = defineEmits<{
  saved: [detail: KnowledgePointDetail]
  cancel: []
  forbidden: [message: string]
  statusChanged: []
  dirtyChange: [dirty: boolean]
}>()

const searchKeyword = ref('')
const selectedIds = ref<string[]>([])
const saving = ref(false)
const errorMessage = ref('')
let saveSeq = 0
let unmounted = false

const isCurrentArchived = computed(() => props.detail.status === 'ARCHIVED')

const isDirty = computed(() => {
  const initial = [...props.detail.prerequisites.map((p) => p.id)].sort()
  const current = [...selectedIds.value].sort()
  if (initial.length !== current.length) return true
  return initial.some((id, idx) => id !== current[idx])
})

watch(
  isDirty,
  (dirty) => {
    emit('dirtyChange', dirty)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  saveSeq += 1
  emit('dirtyChange', false)
})

watch(
  () => [props.detail.id, props.detail.version],
  () => {
    selectedIds.value = props.detail.prerequisites.map((p) => p.id)
    errorMessage.value = ''
  },
  { immediate: true },
)

const existingArchivedMap = computed(() => {
  const map = new Map<string, KnowledgePointRef>()
  for (const p of props.detail.prerequisites) {
    if (p.status === 'ARCHIVED') {
      map.set(p.id, p)
    }
  }
  return map
})

const candidateList = computed<KnowledgePointRef[]>(() => {
  const result: KnowledgePointRef[] = []
  const seen = new Set<string>()

  // 已停用节点本身禁止新增关联，仅允许保留或解除已有前置
  if (isCurrentArchived.value) {
    for (const pre of props.detail.prerequisites) {
      if (!seen.has(pre.id)) {
        seen.add(pre.id)
        result.push(pre)
      }
    }
    return result
  }

  // 已有停用前置放在列表前方，允许教师保留或取消，禁止新增其他停用节点
  for (const archivedRef of existingArchivedMap.value.values()) {
    seen.add(archivedRef.id)
    result.push(archivedRef)
  }

  for (const node of props.allNodesFlat) {
    if (node.nodeType !== 'POINT') continue
    if (node.id === props.detail.id) continue
    if (node.status !== 'ACTIVE') continue
    if (seen.has(node.id)) continue
    seen.add(node.id)
    result.push({
      id: node.id,
      name: node.name,
      fullPath: node.fullPath,
      status: node.status,
    })
  }
  return result
})

const filteredCandidates = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return candidateList.value
  return candidateList.value.filter(
    (item) => item.name.toLowerCase().includes(kw) || item.fullPath.toLowerCase().includes(kw),
  )
})

const selectedRefs = computed(() => {
  const byId = new Map(candidateList.value.map((c) => [c.id, c]))
  return selectedIds.value
    .map((id) => byId.get(id))
    .filter((item): item is KnowledgePointRef => Boolean(item))
})

function toggleSelection(id: string) {
  if (selectedIds.value.includes(id)) {
    selectedIds.value = selectedIds.value.filter((item) => item !== id)
  } else {
    selectedIds.value = [...selectedIds.value, id]
  }
}

async function handleSave() {
  if (saving.value) return
  const cid = props.courseId
  const targetId = props.detail.id
  const seq = ++saveSeq
  saving.value = true
  errorMessage.value = ''
  try {
    const updated = await updateKnowledgePointPrerequisitesApi(cid, targetId, {
      version: props.detail.version,
      pointIds: selectedIds.value,
    })
    if (unmounted || seq !== saveSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    emit('dirtyChange', false)
    emit('saved', updated)
  } catch (err) {
    if (unmounted || seq !== saveSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        emit('forbidden', err.message || '无权维护前置知识点（403）')
        return
      }
      if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        emit('statusChanged')
        errorMessage.value = err.message || '课程已归档，当前处于只读状态。'
      } else if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        errorMessage.value = err.message || '节点已被其他教师更新，请刷新后重试。'
      } else if (err.businessCode === KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE) {
        errorMessage.value =
          err.message || '前置关系不能自引用或形成直接/间接循环依赖，请调整选择。'
      } else {
        errorMessage.value = err.message || '保存前置知识点失败'
      }
    } else {
      errorMessage.value = err instanceof Error && err.message ? err.message : '保存前置知识点失败'
    }
  } finally {
    if (seq === saveSeq) {
      saving.value = false
    }
  }
}
</script>

<template>
  <div
    class="flex flex-col gap-3 rounded-lg border border-primary/30 bg-muted/20 p-4"
    data-testid="kp-prereq-editor"
  >
    <div class="flex items-center justify-between gap-2">
      <div>
        <p class="text-sm font-medium text-foreground">编辑前置知识点</p>
        <p class="text-xs text-muted-foreground">
          {{
            isCurrentArchived
              ? '当前知识点已停用，仅允许保留或解除已有前置关联，恢复使用后可新增前置。'
              : '前置关系仅用于学习建议，不限制学生浏览顺序；保存时自动校验同课无环。'
          }}
        </p>
      </div>
      <Button
        v-if="selectedIds.length > 0"
        type="button"
        variant="ghost"
        size="sm"
        :disabled="saving"
        data-testid="kp-prereq-clear"
        @click="selectedIds = []"
      >
        清空全部
      </Button>
    </div>

    <Alert v-if="errorMessage" variant="destructive" data-testid="kp-prereq-error">
      <AlertCircle />
      <AlertTitle>前置关系保存失败</AlertTitle>
      <AlertDescription>{{ errorMessage }}</AlertDescription>
    </Alert>

    <!-- Selected tags -->
    <div v-if="selectedRefs.length > 0" class="flex flex-wrap gap-1.5">
      <Badge
        v-for="item in selectedRefs"
        :key="item.id"
        variant="secondary"
        class="flex items-center gap-1 pr-1 text-xs"
      >
        <span>{{ item.fullPath }}</span>
        <span v-if="item.status === 'ARCHIVED'" class="text-[10px] text-muted-foreground">
          (已停用)
        </span>
        <button
          type="button"
          class="ml-0.5 rounded p-0.5 hover:bg-muted"
          :aria-label="`移除前置${item.name}`"
          :disabled="saving"
          @click="toggleSelection(item.id)"
        >
          <X class="size-3" />
        </button>
      </Badge>
    </div>

    <!-- Search box -->
    <div class="relative">
      <Search
        class="pointer-events-none absolute top-1/2 left-2.5 size-3.5 -translate-y-1/2 text-muted-foreground"
      />
      <Input
        v-model="searchKeyword"
        class="h-8 pl-8 text-xs"
        placeholder="按名称或完整路径搜索同课有效知识点..."
        data-testid="kp-prereq-search"
        :disabled="saving"
      />
    </div>

    <!-- Candidate checklist -->
    <div
      class="flex max-h-52 flex-col gap-1 overflow-y-auto rounded-md border border-border bg-background p-2"
    >
      <p
        v-if="filteredCandidates.length === 0"
        class="py-4 text-center text-xs text-muted-foreground"
      >
        {{
          candidateList.length === 0 ? '当前课程暂无其他可选的有效知识点。' : '未找到匹配的知识点。'
        }}
      </p>
      <label
        v-for="item in filteredCandidates"
        :key="item.id"
        :data-testid="`kp-prereq-option-${item.id}`"
        class="flex cursor-pointer items-start gap-2 rounded px-2 py-1.5 text-xs hover:bg-muted/60"
      >
        <input
          type="checkbox"
          :checked="selectedIds.includes(item.id)"
          :disabled="saving"
          class="mt-0.5 size-3.5 accent-primary"
          @change="toggleSelection(item.id)"
        />
        <span class="flex min-w-0 flex-1 flex-col">
          <span class="flex items-center gap-1.5 font-medium text-foreground">
            <span>{{ item.name }}</span>
            <Badge
              v-if="item.status === 'ARCHIVED'"
              variant="secondary"
              class="h-4 px-1 text-[10px]"
            >
              已停用（历史关联）
            </Badge>
          </span>
          <span class="truncate text-[11px] text-muted-foreground">{{ item.fullPath }}</span>
        </span>
      </label>
    </div>

    <div class="flex items-center justify-end gap-2">
      <Button type="button" variant="outline" size="sm" :disabled="saving" @click="emit('cancel')">
        取消
      </Button>
      <Button
        type="button"
        size="sm"
        :disabled="saving"
        data-testid="kp-prereq-save"
        @click="handleSave"
      >
        <Loader2 v-if="saving" class="animate-spin" />
        <span>{{ saving ? '正在校验并保存...' : '保存前置关系' }}</span>
      </Button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { AlertTriangle, Check, Search, X } from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import type { KnowledgeTreeNode } from '@/types/courseKnowledge'
import type { CourseTaskKnowledgeRef } from '@/types/courseTask'

const props = defineProps<{
  modelValue: string[]
  allNodesFlat: KnowledgeTreeNode[]
  existingRefs: CourseTaskKnowledgeRef[]
  disabled?: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [ids: string[]]
}>()

const keyword = ref('')

const existingArchivedIds = computed(
  () => new Set(props.existingRefs.filter((r) => r.status === 'ARCHIVED').map((r) => r.id)),
)

const pointNodes = computed(() => props.allNodesFlat.filter((n) => n.nodeType === 'POINT'))

const nodeById = computed(() => {
  const map = new Map<string, { id: string; name: string; fullPath: string; status: string }>()
  for (const r of props.existingRefs) {
    map.set(r.id, r)
  }
  for (const n of pointNodes.value) {
    map.set(n.id, { id: n.id, name: n.name, fullPath: n.fullPath, status: n.status })
  }
  return map
})

const selectedItems = computed(() =>
  props.modelValue.map(
    (id) => nodeById.value.get(id) ?? { id, name: id, fullPath: `知识点 ${id}`, status: 'ACTIVE' },
  ),
)

const filteredCandidates = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return pointNodes.value.filter((node) => {
    // Allow showing ACTIVE nodes, or already-selected/existing ARCHIVED nodes so user can remove them
    const isArchived = node.status === 'ARCHIVED'
    if (
      isArchived &&
      !props.modelValue.includes(node.id) &&
      !existingArchivedIds.value.has(node.id)
    ) {
      return false
    }
    if (!kw) return true
    return node.name.toLowerCase().includes(kw) || node.fullPath.toLowerCase().includes(kw)
  })
})

function toggle(id: string, status: string) {
  if (props.disabled) return
  const exists = props.modelValue.includes(id)
  if (exists) {
    emit(
      'update:modelValue',
      props.modelValue.filter((item) => item !== id),
    )
    return
  }
  if (status === 'ARCHIVED' && !existingArchivedIds.value.has(id)) {
    return
  }
  emit('update:modelValue', [...props.modelValue, id])
}
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="task-kp-picker">
    <!-- Selected badges -->
    <div v-if="selectedItems.length > 0" class="flex flex-wrap gap-2">
      <div
        v-for="item in selectedItems"
        :key="item.id"
        :data-testid="`selected-kp-${item.id}`"
        :class="[
          'inline-flex items-center gap-1.5 rounded-md border px-2.5 py-1 text-xs',
          item.status === 'ARCHIVED'
            ? 'border-amber-500/40 bg-amber-500/10 text-amber-900 dark:text-amber-200'
            : 'border-border bg-muted/40 text-foreground',
        ]"
      >
        <AlertTriangle v-if="item.status === 'ARCHIVED'" class="size-3.5 shrink-0" />
        <span>{{ item.fullPath }}</span>
        <Badge v-if="item.status === 'ARCHIVED'" variant="outline" class="h-4 px-1 text-[10px]">
          已停用·发布前须移除
        </Badge>
        <button
          v-if="!disabled"
          type="button"
          class="ml-0.5 rounded p-0.5 hover:bg-background/80"
          :aria-label="`移除 ${item.fullPath}`"
          :data-testid="`remove-kp-${item.id}`"
          @click="toggle(item.id, item.status)"
        >
          <X class="size-3" />
        </button>
      </div>
    </div>
    <p v-else class="text-xs text-muted-foreground">
      尚未关联知识点（草稿可暂不关联；确认发布前至少需关联 1 个本课有效知识点，不能关联章节）。
    </p>

    <!-- Search and candidate list -->
    <div v-if="!disabled" class="rounded-lg border border-border bg-background p-2.5">
      <div class="relative mb-2">
        <Search
          class="pointer-events-none absolute left-2.5 top-2.5 size-3.5 text-muted-foreground"
        />
        <Input
          v-model="keyword"
          placeholder="搜索知识点名称或完整路径..."
          class="h-8 pl-8 text-xs"
          data-testid="task-kp-search-input"
        />
      </div>
      <div class="max-h-52 space-y-1 overflow-y-auto pr-1">
        <button
          v-for="node in filteredCandidates"
          :key="node.id"
          type="button"
          :data-testid="`kp-candidate-${node.id}`"
          :class="[
            'flex w-full items-center justify-between gap-2 rounded-md px-2.5 py-1.5 text-left text-xs transition-colors',
            modelValue.includes(node.id)
              ? 'bg-primary/10 text-foreground'
              : 'hover:bg-muted/60 text-foreground',
          ]"
          @click="toggle(node.id, node.status)"
        >
          <span class="truncate">{{ node.fullPath }}</span>
          <span class="flex shrink-0 items-center gap-1.5">
            <Badge
              v-if="node.status === 'ARCHIVED'"
              variant="secondary"
              class="h-4 px-1 text-[10px]"
            >
              已停用
            </Badge>
            <Check v-if="modelValue.includes(node.id)" class="size-3.5 text-primary" />
          </span>
        </button>
        <p
          v-if="filteredCandidates.length === 0"
          class="py-4 text-center text-xs text-muted-foreground"
        >
          没有可选知识点，请先在课程「知识点」页维护。
        </p>
      </div>
      <div v-if="modelValue.length > 0" class="mt-2 flex justify-end border-t border-border pt-2">
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-7 text-xs"
          @click="emit('update:modelValue', [])"
        >
          清空已选
        </Button>
      </div>
    </div>
  </div>
</template>

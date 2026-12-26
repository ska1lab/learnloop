<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  ArrowDown,
  ArrowUp,
  ChevronDown,
  ChevronRight,
  Folder,
  FolderOpen,
  GripVertical,
  Move,
  Plus,
  Sparkles,
  Star,
} from 'lucide-vue-next'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  canMoveNodeToParent,
  formatKnowledgeDifficulty,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'

export type DropPosition = 'before' | 'inside' | 'after'

const props = defineProps<{
  node: KnowledgeTreeNode
  siblingsCount: number
  siblingIndex: number
  selectedId: string | null
  expandedIds: Set<string>
  writable: boolean
  canCreate: boolean
  canMove: boolean
  disableInlineReorder?: boolean
  draggingNode: KnowledgeTreeNode | null
  allNodesMap: Map<string, KnowledgeTreeNode>
  showFullPath?: boolean
}>()

const emit = defineEmits<{
  select: [nodeId: string]
  toggleExpand: [nodeId: string]
  createChild: [parentNode: KnowledgeTreeNode]
  moveStep: [node: KnowledgeTreeNode, delta: -1 | 1]
  openMoveDialog: [node: KnowledgeTreeNode]
  dragStart: [node: KnowledgeTreeNode]
  dragEnd: []
  dropMove: [sourceNode: KnowledgeTreeNode, targetNode: KnowledgeTreeNode, position: DropPosition]
}>()

const activeDropZone = ref<DropPosition | null>(null)

const isChapter = computed(() => props.node.nodeType === 'CHAPTER')
const isExpanded = computed(() => props.expandedIds.has(props.node.id))
const isSelected = computed(() => props.selectedId === props.node.id)
const isArchived = computed(() => props.node.status === 'ARCHIVED')
const hasChildren = computed(() => props.node.children.length > 0)
const canAddChild = computed(
  () => props.writable && props.canCreate && isChapter.value && props.node.depth < 3,
)
const isDraggingSelf = computed(() => props.draggingNode?.id === props.node.id)
const canInlineReorder = computed(
  () => props.writable && props.canMove && !props.disableInlineReorder,
)

function isDropAllowed(position: DropPosition): boolean {
  const source = props.draggingNode
  if (!source || !canInlineReorder.value) return false
  if (source.id === props.node.id) return false

  if (position === 'inside') {
    return isChapter.value && canMoveNodeToParent(source, props.node)
  }
  const targetParent = props.node.parentId
    ? (props.allNodesMap.get(props.node.parentId) ?? null)
    : null
  return canMoveNodeToParent(source, targetParent)
}

function handleDragStart(event: DragEvent) {
  if (!canInlineReorder.value) {
    event.preventDefault()
    return
  }
  event.stopPropagation()
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', props.node.id)
  }
  emit('dragStart', props.node)
}

function handleDragOver(event: DragEvent) {
  if (!props.draggingNode || !props.writable || !props.canMove) return
  event.stopPropagation()
  const rect = (event.currentTarget as HTMLElement | null)?.getBoundingClientRect()
  if (!rect) return
  const ratio = (event.clientY - rect.top) / Math.max(rect.height, 1)
  let candidate: DropPosition
  if (isChapter.value && ratio > 0.28 && ratio < 0.72) {
    candidate = 'inside'
  } else if (ratio <= 0.5) {
    candidate = 'before'
  } else {
    candidate = 'after'
  }
  if (isDropAllowed(candidate)) {
    event.preventDefault()
    if (event.dataTransfer) {
      event.dataTransfer.dropEffect = 'move'
    }
    activeDropZone.value = candidate
  } else {
    activeDropZone.value = null
  }
}

function handleDragLeave(event: DragEvent) {
  event.stopPropagation()
  activeDropZone.value = null
}

function handleDrop(event: DragEvent) {
  event.stopPropagation()
  const zone = activeDropZone.value
  activeDropZone.value = null
  if (!zone || !props.draggingNode) return
  event.preventDefault()
  if (isDropAllowed(zone)) {
    emit('dropMove', props.draggingNode, props.node, zone)
  }
}

function handleDragEnd(event: DragEvent) {
  event.stopPropagation()
  activeDropZone.value = null
  emit('dragEnd')
}
</script>

<template>
  <div class="flex flex-col" :data-testid="`knowledge-tree-branch-${node.id}`">
    <div
      :draggable="canInlineReorder"
      :data-testid="`knowledge-tree-row-${node.id}`"
      :class="[
        'group relative flex items-center gap-1.5 rounded-lg border px-2 py-1.5 text-sm transition-colors',
        isSelected
          ? 'border-primary/40 bg-primary/8 text-foreground'
          : 'border-transparent hover:bg-muted/60 text-foreground',
        isArchived ? 'opacity-65' : '',
        isDraggingSelf ? 'opacity-40' : '',
        activeDropZone === 'before' ? 'border-t-2 border-t-primary' : '',
        activeDropZone === 'after' ? 'border-b-2 border-b-primary' : '',
        activeDropZone === 'inside' ? 'border-primary bg-primary/12 ring-1 ring-primary/40' : '',
      ]"
      :style="{ paddingLeft: `${(node.depth - 1) * 18 + 8}px` }"
      @dragstart="handleDragStart"
      @dragover="handleDragOver"
      @dragleave="handleDragLeave"
      @drop="handleDrop"
      @dragend="handleDragEnd"
    >
      <!-- Drag grip -->
      <span
        v-if="canInlineReorder"
        class="hidden cursor-grab text-muted-foreground/60 hover:text-foreground sm:inline-flex"
        title="拖拽调整顺序或章节"
        aria-hidden="true"
      >
        <GripVertical class="size-3.5" />
      </span>

      <!-- Expand/collapse for chapters -->
      <button
        v-if="isChapter"
        type="button"
        class="inline-flex size-5 shrink-0 items-center justify-center rounded text-muted-foreground hover:bg-muted hover:text-foreground"
        :aria-label="isExpanded ? `折叠${node.name}` : `展开${node.name}`"
        :data-testid="`tree-toggle-${node.id}`"
        @click.stop="emit('toggleExpand', node.id)"
      >
        <ChevronDown v-if="isExpanded && hasChildren" class="size-3.5" />
        <ChevronRight v-else-if="hasChildren" class="size-3.5" />
        <span v-else class="size-1.5 rounded-full bg-muted-foreground/40" />
      </button>
      <span v-else class="inline-flex size-5 shrink-0 items-center justify-center">
        <Sparkles class="size-3.5 text-primary/80" aria-hidden="true" />
      </span>

      <!-- Node main button -->
      <button
        type="button"
        class="flex min-w-0 flex-1 items-center gap-1.5 text-left outline-none focus-visible:underline"
        :data-testid="`tree-select-${node.id}`"
        @click="emit('select', node.id)"
      >
        <component
          :is="isExpanded ? FolderOpen : Folder"
          v-if="isChapter"
          class="size-4 shrink-0 text-amber-600 dark:text-amber-400"
          aria-hidden="true"
        />
        <span class="flex min-w-0 flex-1 flex-col">
          <span class="flex items-center gap-1.5">
            <span
              :class="[
                'truncate',
                isChapter ? 'font-medium' : 'font-normal',
                node.matched ? 'rounded bg-amber-200/70 px-1 dark:bg-amber-400/25' : '',
              ]"
            >
              {{ node.name }}
            </span>
            <Star
              v-if="node.isKeyPoint"
              class="size-3.5 shrink-0 fill-amber-500 text-amber-500"
              aria-label="教学重点"
            />
            <Badge
              v-if="isArchived"
              variant="secondary"
              class="h-4 px-1.5 text-[10px] font-normal"
              :data-testid="`tree-archived-badge-${node.id}`"
            >
              已停用
            </Badge>
            <Badge
              v-else-if="!isChapter && node.difficulty"
              variant="outline"
              class="hidden h-4 px-1.5 text-[10px] font-normal xl:inline-flex"
            >
              {{ formatKnowledgeDifficulty(node.difficulty) }}
            </Badge>
          </span>
          <span
            v-if="showFullPath && node.matched"
            class="truncate text-[11px] text-muted-foreground"
          >
            {{ node.fullPath }}
          </span>
        </span>
      </button>

      <!-- Quick action buttons (always keyboard & narrow-screen accessible) -->
      <div
        v-if="writable"
        class="flex shrink-0 items-center gap-0.5 opacity-100 transition-opacity sm:opacity-0 sm:group-hover:opacity-100 sm:group-focus-within:opacity-100"
      >
        <Button
          v-if="canAddChild"
          type="button"
          variant="ghost"
          size="icon"
          class="size-6"
          title="在此章节下新建"
          :aria-label="`在${node.name}下新建子节点`"
          :data-testid="`tree-add-child-${node.id}`"
          @click.stop="emit('createChild', node)"
        >
          <Plus class="size-3.5" />
        </Button>
        <Button
          v-if="canMove"
          type="button"
          variant="ghost"
          size="icon"
          class="size-6"
          :title="disableInlineReorder ? '搜索筛选中请清空搜索后再调整顺序' : '上移'"
          :aria-label="`上移${node.name}`"
          :disabled="disableInlineReorder || siblingIndex <= 0"
          :data-testid="`tree-move-up-${node.id}`"
          @click.stop="emit('moveStep', node, -1)"
        >
          <ArrowUp class="size-3.5" />
        </Button>
        <Button
          v-if="canMove"
          type="button"
          variant="ghost"
          size="icon"
          class="size-6"
          :title="disableInlineReorder ? '搜索筛选中请清空搜索后再调整顺序' : '下移'"
          :aria-label="`下移${node.name}`"
          :disabled="disableInlineReorder || siblingIndex >= siblingsCount - 1"
          :data-testid="`tree-move-down-${node.id}`"
          @click.stop="emit('moveStep', node, 1)"
        >
          <ArrowDown class="size-3.5" />
        </Button>
        <Button
          v-if="canMove"
          type="button"
          variant="ghost"
          size="icon"
          class="size-6"
          title="移动到其他章节或位置"
          :aria-label="`移动${node.name}`"
          :data-testid="`tree-move-dialog-${node.id}`"
          @click.stop="emit('openMoveDialog', node)"
        >
          <Move class="size-3.5" />
        </Button>
      </div>
    </div>

    <!-- Children -->
    <div v-if="isChapter && isExpanded && hasChildren" class="flex flex-col gap-0.5 pt-0.5">
      <KnowledgeTreeItem
        v-for="(child, idx) in node.children"
        :key="child.id"
        :node="child"
        :siblings-count="node.children.length"
        :sibling-index="idx"
        :selected-id="selectedId"
        :expanded-ids="expandedIds"
        :writable="writable"
        :can-create="canCreate"
        :can-move="canMove"
        :disable-inline-reorder="disableInlineReorder"
        :dragging-node="draggingNode"
        :all-nodes-map="allNodesMap"
        :show-full-path="showFullPath"
        @select="emit('select', $event)"
        @toggle-expand="emit('toggleExpand', $event)"
        @create-child="emit('createChild', $event)"
        @move-step="(n, delta) => emit('moveStep', n, delta)"
        @open-move-dialog="emit('openMoveDialog', $event)"
        @drag-start="emit('dragStart', $event)"
        @drag-end="emit('dragEnd')"
        @drop-move="(s, t, p) => emit('dropMove', s, t, p)"
      />
    </div>
  </div>
</template>

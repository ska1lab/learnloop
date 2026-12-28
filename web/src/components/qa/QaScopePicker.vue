<script setup lang="ts">
import { computed } from 'vue'
import type { MaterialListItem } from '@/types/material'
import type { KnowledgeTreeNode } from '@/types/courseKnowledge'
import type { QaScope, QaScopeType } from '@/types/qa'
import { normalizeQaScope, validateQaScope } from '@/utils/qa'

const props = defineProps<{
  modelValue: QaScope
  materials: MaterialListItem[]
  knowledgePoints: KnowledgeTreeNode[]
  disabled?: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [scope: QaScope] }>()

const selectedMaterialIds = computed(() => props.modelValue.materialIds ?? [])
const validation = computed(() => validateQaScope(props.modelValue))

function setType(type: QaScopeType) {
  if (props.disabled) return
  if (type === 'ALL_COURSE') {
    emit('update:modelValue', { type })
  } else if (type === 'MATERIALS') {
    emit('update:modelValue', {
      type,
      materialIds: selectedMaterialIds.value.length > 0 ? [...selectedMaterialIds.value] : [],
    })
  } else {
    emit('update:modelValue', {
      type,
      knowledgePointId: props.modelValue.knowledgePointId || props.knowledgePoints[0]?.id || '',
    })
  }
}

function toggleMaterial(materialId: string) {
  if (props.disabled) return
  const current = selectedMaterialIds.value
  if (current.includes(materialId)) {
    emit(
      'update:modelValue',
      normalizeQaScope({
        type: 'MATERIALS',
        materialIds: current.filter((id) => id !== materialId),
      }),
    )
    return
  }
  if (current.length >= 5) return
  emit(
    'update:modelValue',
    normalizeQaScope({ type: 'MATERIALS', materialIds: [...current, materialId] }),
  )
}

function setKnowledgePoint(event: Event) {
  if (props.disabled) return
  const value = (event.target as HTMLSelectElement).value
  emit('update:modelValue', normalizeQaScope({ type: 'KNOWLEDGE_POINT', knowledgePointId: value }))
}
</script>

<template>
  <fieldset
    class="flex flex-col gap-2 rounded-lg border border-border p-3"
    data-testid="qa-scope-picker"
  >
    <legend class="px-1 text-xs font-medium text-muted-foreground">
      提问范围（会话内固定，不扩大范围）
    </legend>
    <div class="flex flex-wrap gap-2">
      <button
        type="button"
        class="rounded-md border px-2.5 py-1 text-xs"
        :class="
          modelValue.type === 'ALL_COURSE'
            ? 'border-primary bg-primary text-primary-foreground'
            : 'border-border bg-background'
        "
        :disabled="disabled"
        data-testid="qa-scope-all"
        @click="setType('ALL_COURSE')"
      >
        全课资料
      </button>
      <button
        type="button"
        class="rounded-md border px-2.5 py-1 text-xs"
        :class="
          modelValue.type === 'MATERIALS'
            ? 'border-primary bg-primary text-primary-foreground'
            : 'border-border bg-background'
        "
        :disabled="disabled"
        data-testid="qa-scope-materials"
        @click="setType('MATERIALS')"
      >
        指定资料（1–5 份）
      </button>
      <button
        type="button"
        class="rounded-md border px-2.5 py-1 text-xs"
        :class="
          modelValue.type === 'KNOWLEDGE_POINT'
            ? 'border-primary bg-primary text-primary-foreground'
            : 'border-border bg-background'
        "
        :disabled="disabled"
        data-testid="qa-scope-knowledge"
        @click="setType('KNOWLEDGE_POINT')"
      >
        指定知识点
      </button>
    </div>

    <div
      v-if="modelValue.type === 'MATERIALS'"
      class="flex max-h-36 flex-col gap-1 overflow-y-auto"
      data-testid="qa-material-options"
    >
      <label
        v-for="item in materials"
        :key="item.id"
        class="flex items-center gap-2 text-xs text-foreground"
        :data-testid="`qa-material-option-${item.id}`"
      >
        <input
          type="checkbox"
          :checked="selectedMaterialIds.includes(item.id)"
          :disabled="
            disabled || (!selectedMaterialIds.includes(item.id) && selectedMaterialIds.length >= 5)
          "
          @change="toggleMaterial(item.id)"
        />
        <span>{{ item.name }}</span>
      </label>
      <p v-if="materials.length === 0" class="text-xs text-muted-foreground">暂无可选资料</p>
    </div>

    <div v-if="modelValue.type === 'KNOWLEDGE_POINT'" class="flex flex-col gap-1">
      <select
        class="h-8 rounded-md border border-input bg-background px-2 text-xs"
        :value="modelValue.knowledgePointId || ''"
        :disabled="disabled"
        data-testid="qa-knowledge-option"
        @change="setKnowledgePoint"
      >
        <option value="">请选择知识点</option>
        <option v-for="point in knowledgePoints" :key="point.id" :value="point.id">
          {{ point.fullPath }}
        </option>
      </select>
    </div>

    <p v-if="validation" class="text-xs text-destructive" data-testid="qa-scope-validation">
      {{ validation }}
    </p>
  </fieldset>
</template>

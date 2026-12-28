<script setup lang="ts">
import type { MobileQaMaterialOption, MobileQaScope, MobileQaScopeType } from '@/api/qa'
import { computed, ref, watch } from 'vue'
import { normalizeMobileQaScope, validateMobileQaScope } from '@/utils/qaFormat'

export interface MobileQaKnowledgeOption {
  id: string
  name: string
  fullPath: string
}

const props = defineProps<{
  open: boolean
  materials: MobileQaMaterialOption[]
  knowledgePoints: MobileQaKnowledgeOption[]
  loading?: boolean
}>()

const emit = defineEmits<{
  close: []
  confirm: [scope: MobileQaScope, materialName?: string, knowledgePointName?: string]
}>()

const scopeType = ref<MobileQaScopeType>('ALL_COURSE')
const selectedMaterialIds = ref<string[]>([])
const selectedKnowledgePointId = ref('')

const scope = computed<MobileQaScope>(() => {
  if (scopeType.value === 'MATERIALS')
    return { type: 'MATERIALS', materialIds: [...selectedMaterialIds.value] }
  if (scopeType.value === 'KNOWLEDGE_POINT')
    return { type: 'KNOWLEDGE_POINT', knowledgePointId: selectedKnowledgePointId.value }
  return { type: 'ALL_COURSE' }
})
const validation = computed(() => validateMobileQaScope(scope.value))

watch(
  () => props.open,
  (open) => {
    if (!open)
      return
    scopeType.value = 'ALL_COURSE'
    selectedMaterialIds.value = []
    selectedKnowledgePointId.value = props.knowledgePoints[0]?.id ?? ''
  },
)

function selectType(type: MobileQaScopeType) {
  scopeType.value = type
  if (type === 'KNOWLEDGE_POINT' && !selectedKnowledgePointId.value) {
    selectedKnowledgePointId.value = props.knowledgePoints[0]?.id ?? ''
  }
}

function toggleMaterial(id: string) {
  if (selectedMaterialIds.value.includes(id)) {
    selectedMaterialIds.value = selectedMaterialIds.value.filter(item => item !== id)
    return
  }
  if (selectedMaterialIds.value.length >= 5)
    return
  selectedMaterialIds.value = [...selectedMaterialIds.value, id]
}

function confirm() {
  if (validation.value)
    return
  const normalized = normalizeMobileQaScope(scope.value)
  const materialName = normalized.type === 'MATERIALS'
    ? props.materials.find(item => item.id === normalized.materialIds?.[0])?.name
    : undefined
  const knowledgePointName = normalized.type === 'KNOWLEDGE_POINT'
    ? props.knowledgePoints.find(item => item.id === normalized.knowledgePointId)?.name
    : undefined
  emit('confirm', normalized, materialName, knowledgePointName)
}
</script>

<template>
  <view v-if="open" class="fixed inset-0 z-50 flex flex-col justify-end bg-black/45" data-testid="qa-scope-sheet" @click.self="emit('close')">
    <view class="max-h-75vh overflow-y-auto rounded-t-16px bg-white px-4 pb-6 pt-4" @touchmove.stop>
      <view class="mb-3 flex items-center justify-between">
        <view class="text-15px text-[#17211f] font-600">
          选择提问范围
        </view>
        <button class="m-0 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" data-testid="qa-scope-cancel" @click="emit('close')">
          取消
        </button>
      </view>
      <view class="flex gap-2">
        <button
          class="m-0 h-32px flex-1 border rounded-8px text-12px"
          :class="scopeType === 'ALL_COURSE' ? 'border-[#1f5e5b] bg-[#1f5e5b] text-white' : 'border-[#cfd8d4] bg-white text-[#17211f]'"
          data-testid="qa-scope-all"
          @click="selectType('ALL_COURSE')"
        >
          全课
        </button>
        <button
          class="m-0 h-32px flex-1 border rounded-8px text-12px"
          :class="scopeType === 'MATERIALS' ? 'border-[#1f5e5b] bg-[#1f5e5b] text-white' : 'border-[#cfd8d4] bg-white text-[#17211f]'"
          data-testid="qa-scope-materials"
          @click="selectType('MATERIALS')"
        >
          资料（1–5）
        </button>
        <button
          class="m-0 h-32px flex-1 border rounded-8px text-12px"
          :class="scopeType === 'KNOWLEDGE_POINT' ? 'border-[#1f5e5b] bg-[#1f5e5b] text-white' : 'border-[#cfd8d4] bg-white text-[#17211f]'"
          data-testid="qa-scope-knowledge"
          @click="selectType('KNOWLEDGE_POINT')"
        >
          知识点
        </button>
      </view>

      <view v-if="loading" class="mt-3 text-12px text-[#5a6663]">
        正在加载范围选项…
      </view>

      <view v-else-if="scopeType === 'MATERIALS'" class="mt-3 flex flex-col gap-1">
        <view
          v-for="item in materials"
          :key="item.id"
          class="flex items-center gap-2 border border-[#eef2f0] rounded-8px px-2.5 py-2 text-12px text-[#17211f]"
          :class="selectedMaterialIds.includes(item.id) ? 'bg-[#e4eeeb]' : 'bg-white'"
          :data-testid="`qa-material-option-${item.id}`"
          @click="toggleMaterial(item.id)"
        >
          <text>{{ selectedMaterialIds.includes(item.id) ? '✓' : '○' }}</text>
          <text class="min-w-0 flex-1">{{ item.name }}</text>
        </view>
        <view v-if="materials.length === 0" class="text-12px text-[#5a6663]">
          暂无可选资料
        </view>
      </view>

      <view v-else-if="scopeType === 'KNOWLEDGE_POINT'" class="mt-3 max-h-44 flex flex-col gap-1 overflow-y-auto">
        <view
          v-for="point in knowledgePoints"
          :key="point.id"
          class="border rounded-8px px-2.5 py-2 text-12px text-[#17211f]"
          :class="selectedKnowledgePointId === point.id ? 'border-[#1f5e5b] bg-[#e4eeeb]' : 'border-[#eef2f0] bg-white'"
          :data-testid="`qa-knowledge-option-${point.id}`"
          @click="selectedKnowledgePointId = point.id"
        >
          {{ point.fullPath }}
        </view>
        <view v-if="knowledgePoints.length === 0" class="text-12px text-[#5a6663]">
          暂无可选知识点
        </view>
      </view>

      <view v-if="validation" class="mt-2 text-12px text-[#b43e32]" data-testid="qa-scope-validation">
        {{ validation }}
      </view>

      <button
        class="m-0 mt-4 h-40px w-full rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
        :disabled="Boolean(validation)"
        data-testid="qa-scope-confirm"
        @click="confirm"
      >
        开始提问
      </button>
    </view>
  </view>
</template>

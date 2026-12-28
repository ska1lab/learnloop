<script setup lang="ts">
import type { MobileKnowledgeTreeNode } from '@/api/courseKnowledge'
import type { MobileMaterialListItem } from '@/api/materials'
import { computed, onMounted, ref, watch } from 'vue'
import {
  fetchMobileKnowledgeTreeApi,
} from '@/api/courseKnowledge'
import {
  formatMobileMaterialSize,
  isMobileMaterialForbidden,
  MOBILE_MATERIAL_CATEGORY_OPTIONS,
  mobileMaterialCategoryLabel,
  mobileMaterialFormatLabel,
} from '@/api/materials'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'
import { formatBeijingDateTime } from '@/utils/beijingTime'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const materialsStore = useMobileMaterialsStore()
let loadToken = 0
let knowledgeToken = 0
const knowledgePoints = ref<Array<{ id: string, label: string }>>([])
const knowledgeLoading = ref(false)
const knowledgeError = ref('')

const isCurrentCourse = computed(() => materialsStore.listCourseId === props.courseId)
const items = computed(() => (isCurrentCourse.value ? materialsStore.items : []))
const total = computed(() => (isCurrentCourse.value ? materialsStore.total : 0))
const loading = computed(() => isCurrentCourse.value && materialsStore.loadingList)
const loadingMore = computed(() => isCurrentCourse.value && materialsStore.loadingMore)
const listError = computed(() => (isCurrentCourse.value ? materialsStore.listError : ''))
const listErrorType = computed(() => (isCurrentCourse.value ? materialsStore.listErrorType : null))
const hasMore = computed(() => isCurrentCourse.value && materialsStore.hasMore)
const hasActiveFilters = computed(
  () => Boolean(
    materialsStore.appliedKeyword.trim()
    || materialsStore.appliedCategory
    || materialsStore.appliedKnowledgePointId,
  ),
)
const hasDraftFilters = computed(
  () => Boolean(
    materialsStore.keyword.trim()
    || materialsStore.category
    || materialsStore.knowledgePointId,
  ),
)

const categoryOptions = computed(() => [
  { value: '', label: '全部分类' },
  ...MOBILE_MATERIAL_CATEGORY_OPTIONS.map(option => ({ value: option.value as string, label: option.label })),
])

const knowledgeRange = computed(() => [
  '全部知识点',
  ...knowledgePoints.value.map(item => item.label),
])
const knowledgeIndex = computed(() => {
  const index = knowledgeRange.value.findIndex((label, idx) =>
    (idx === 0 && !materialsStore.knowledgePointId)
    || (idx > 0 && knowledgePoints.value[idx - 1]?.id === materialsStore.knowledgePointId),
  )
  return index >= 0 ? index : 0
})
const selectedKnowledgeLabel = computed(() => knowledgeRange.value[knowledgeIndex.value] ?? '全部知识点')

function collectKnowledgePoints(
  nodes: MobileKnowledgeTreeNode[],
  output: Array<{ id: string, label: string }>,
) {
  for (const node of nodes) {
    if (node.nodeType === 'POINT') {
      output.push({ id: node.id, label: node.fullPath || node.name })
    }
    if (node.children?.length) {
      collectKnowledgePoints(node.children, output)
    }
  }
}

async function loadKnowledgePoints() {
  const cid = props.courseId
  if (!cid || knowledgeLoading.value)
    return
  const token = ++knowledgeToken
  knowledgeLoading.value = true
  knowledgeError.value = ''
  try {
    const tree = await fetchMobileKnowledgeTreeApi(cid)
    if (token !== knowledgeToken || props.courseId !== cid)
      return
    const points: Array<{ id: string, label: string }> = []
    collectKnowledgePoints(tree.nodes ?? [], points)
    knowledgePoints.value = points
    if (
      materialsStore.knowledgePointId
      && !points.some(point => point.id === materialsStore.knowledgePointId)
    ) {
      const vanishedId = materialsStore.knowledgePointId
      materialsStore.knowledgePointId = ''
      if (materialsStore.appliedKnowledgePointId === vanishedId) {
        void load()
      }
    }
  }
  catch (err) {
    if (token !== knowledgeToken || props.courseId !== cid)
      return
    knowledgePoints.value = []
    if (isMobileMaterialForbidden(err)) {
      emit('forbidden', err instanceof Error && err.message ? err.message : '无权访问该课程知识点')
      return
    }
    knowledgeError.value = '加载知识点筛选失败'
  }
  finally {
    if (token === knowledgeToken) {
      knowledgeLoading.value = false
    }
  }
}

async function load() {
  const cid = props.courseId
  if (!cid)
    return
  const token = ++loadToken
  const result = await materialsStore.loadList(cid)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result && materialsStore.listCourseId === cid && materialsStore.listErrorType === 'forbidden') {
    emit('forbidden', materialsStore.listError || '无权访问该课程资料')
  }
}

function handleSearch() {
  void load()
}

function handleClearFilters() {
  materialsStore.keyword = ''
  materialsStore.category = ''
  materialsStore.knowledgePointId = ''
  void load()
}

function handleCategorySelect(value: string) {
  if (materialsStore.category === value)
    return
  materialsStore.category = value
  void load()
}

function handleKnowledgeChange(event: { detail?: { value?: number | string } }) {
  const rawIndex = Number(event?.detail?.value ?? 0)
  const index = Number.isInteger(rawIndex) && rawIndex >= 0 && rawIndex < knowledgeRange.value.length
    ? rawIndex
    : 0
  const nextId = index > 0 ? knowledgePoints.value[index - 1]?.id ?? '' : ''
  if (materialsStore.knowledgePointId === nextId)
    return
  materialsStore.knowledgePointId = nextId
  void load()
}

async function handleLoadMore() {
  const cid = props.courseId
  if (!cid)
    return
  const token = loadToken
  const result = await materialsStore.loadMore(cid)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result && materialsStore.listCourseId === cid && materialsStore.listErrorType === 'forbidden') {
    emit('forbidden', materialsStore.listError || '无权访问该课程资料')
  }
}

function openDetail(item: MobileMaterialListItem) {
  if (!props.courseId)
    return
  uni.navigateTo({
    url: `/pages/course/material-detail?courseId=${encodeURIComponent(props.courseId)}&materialId=${encodeURIComponent(item.id)}`,
  })
}

watch(
  () => props.courseId,
  (nextId) => {
    knowledgeToken += 1
    knowledgeLoading.value = false
    knowledgePoints.value = []
    knowledgeError.value = ''
    if (nextId) {
      materialsStore.keyword = ''
      materialsStore.category = ''
      materialsStore.knowledgePointId = ''
      void load()
      void loadKnowledgePoints()
    }
  },
)

onMounted(() => {
  if (props.courseId) {
    void load()
    void loadKnowledgePoints()
  }
})
</script>

<template>
  <view class="flex flex-col gap-3" data-testid="mobile-material-tab">
    <!-- 搜索与分类筛选 -->
    <view class="ll-card p-3">
      <view class="flex items-center gap-2">
        <input
          v-model="materialsStore.keyword"
          class="h-36px flex-1 border border-[#dfe6e3] rounded-10px bg-[#f7f8f6] px-3 text-13px text-[#17211f]"
          placeholder="搜索资料名称或简介"
          :maxlength="100"
          confirm-type="search"
          data-testid="material-search-input"
          @confirm="handleSearch"
        >
        <button
          v-if="hasDraftFilters || hasActiveFilters"
          class="m-0 h-36px border border-[#cfd8d4] rounded-10px bg-white px-2.5 text-12px text-[#5a6663] leading-36px"
          data-testid="material-clear-btn"
          @click="handleClearFilters"
        >
          清空
        </button>
        <button
          class="m-0 h-36px rounded-10px border-none bg-[#1f5e5b] px-3 text-12px text-white font-500 leading-36px"
          data-testid="material-search-btn"
          @click="handleSearch"
        >
          搜索
        </button>
      </view>

      <view class="mt-2.5 flex flex-wrap items-center gap-1.5">
        <button
          v-for="option in categoryOptions"
          :key="option.value || 'ALL'"
          class="m-0 border rounded-full px-2.5 py-1 text-11px leading-none"
          :class="materialsStore.category === option.value
            ? 'border-[#1f5e5b] bg-[#e4eeeb] text-[#1f5e5b] font-500'
            : 'border-[#dfe6e3] bg-white text-[#5a6663]'"
          :data-testid="`material-category-chip-${option.value || 'ALL'}`"
          @click="handleCategorySelect(option.value)"
        >
          {{ option.label }}
        </button>
      </view>

      <view class="mt-2 flex items-center justify-between text-11px text-[#5a6663]">
        <text v-if="isCurrentCourse && !loading">
          共 {{ total }} 份资料
        </text>
        <text v-else>
          &nbsp;
        </text>
        <text v-if="hasActiveFilters">
          已应用筛选
        </text>
      </view>

      <view class="mt-2 flex items-center gap-2">
        <text class="shrink-0 text-12px text-[#5a6663]">
          知识点
        </text>
        <picker
          class="min-w-0 flex-1"
          mode="selector"
          :range="knowledgeRange"
          :value="knowledgeIndex"
          data-testid="material-kp-picker"
          @change="handleKnowledgeChange"
        >
          <view
            class="h-32px flex items-center justify-between border border-[#dfe6e3] rounded-8px bg-[#f7f8f6] px-2.5 text-12px text-[#17211f]"
            data-testid="material-kp-current"
          >
            <text class="truncate">{{ selectedKnowledgeLabel }}</text>
            <text class="ml-2 shrink-0 text-[#5a6663]">
              {{ knowledgeLoading ? '加载中...' : '选择' }}
            </text>
          </view>
        </picker>
        <button
          v-if="knowledgeError"
          class="m-0 h-32px shrink-0 border border-[#cfd8d4] rounded-8px bg-white px-2 text-11px text-[#1f5e5b]"
          data-testid="material-kp-retry"
          @click="loadKnowledgePoints"
        >
          重试
        </button>
      </view>
      <view v-if="knowledgeError" class="mt-1 text-11px text-[#b43e32]" data-testid="material-kp-error">
        {{ knowledgeError }}
      </view>
    </view>

    <!-- 首次加载态 -->
    <view v-if="loading && items.length === 0" class="flex flex-col gap-2" data-testid="material-list-loading">
      <view v-for="n in 4" :key="n" class="h-64px rounded-12px bg-[#eef2f0]" />
    </view>

    <!-- 加载失败 -->
    <view
      v-else-if="listError && items.length === 0 && listErrorType !== 'forbidden'"
      class="ll-card p-5"
      data-testid="material-list-error"
    >
      <view class="text-14px text-[#17211f] font-600">
        {{ listErrorType === 'service_unavailable' ? '服务暂不可用' : '加载课程资料失败' }}
      </view>
      <view class="mt-1 text-12px text-[#b43e32] leading-relaxed">
        {{ listError }}
      </view>
      <button
        class="mt-3 h-36px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        data-testid="material-list-retry-btn"
        @click="load"
      >
        重试
      </button>
    </view>

    <!-- 403 兜底展示（父页应已切换到无权状态） -->
    <view
      v-else-if="listError && items.length === 0 && listErrorType === 'forbidden'"
      class="ll-card p-5"
      data-testid="material-list-forbidden"
    >
      <view class="text-14px text-[#b43e32] font-600">
        无权访问课程资料（403）
      </view>
      <view class="mt-1 text-12px text-[#5a6663] leading-relaxed">
        {{ listError }}
      </view>
    </view>

    <!-- 空态 -->
    <view v-else-if="items.length === 0" class="ll-card px-5 py-8 text-center" data-testid="material-list-empty">
      <view class="text-14px text-[#17211f] font-600">
        {{ hasActiveFilters ? '未找到符合条件的资料' : '暂无可查阅的课程资料' }}
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        {{ hasActiveFilters ? '请尝试更换关键词、分类或清空筛选条件。' : '授课教师暂未对本课程开放资料。' }}
      </view>
    </view>

    <!-- 资料列表 -->
    <view v-else class="ll-card overflow-hidden divide-y divide-[#eef2f0]" data-testid="material-list">
      <view
        v-for="item in items"
        :key="item.id"
        class="flex items-start justify-between gap-2 px-3.5 py-3 active:bg-[#f7f8f6]"
        :data-testid="`material-item-${item.id}`"
        @click="openDetail(item)"
      >
        <view class="min-w-0 flex-1">
          <view class="flex flex-wrap items-center gap-1.5">
            <text class="text-14px text-[#17211f] font-500 leading-snug">
              {{ item.name }}
            </text>
            <view class="rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]">
              {{ mobileMaterialCategoryLabel(item.category) }}
            </view>
          </view>
          <view v-if="item.description" class="line-clamp-2 mt-1 text-12px text-[#5a6663] leading-relaxed">
            {{ item.description }}
          </view>
          <view class="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-11px text-[#5a6663]">
            <text>{{ mobileMaterialFormatLabel(item.fileFormat) }} · {{ formatMobileMaterialSize(item.sizeBytes) }}</text>
            <text>v{{ item.versionNo }}</text>
          </view>
          <view class="mt-0.5 text-11px text-[#5a6663]">
            更新于 {{ formatBeijingDateTime(item.updateTime, '—') }}
          </view>
        </view>
        <text class="shrink-0 text-12px text-[#1f5e5b]">
          查看 →
        </text>
      </view>
    </view>

    <!-- 加载更多 -->
    <view v-if="isCurrentCourse && items.length > 0" class="flex flex-col gap-2">
      <view
        v-if="listError"
        class="rounded-10px bg-[#fdf2f0] px-3 py-2 text-12px text-[#b43e32]"
        :data-testid="listErrorType === 'forbidden' ? 'material-load-more-forbidden' : 'material-load-more-error'"
      >
        {{ listError }}
      </view>
      <button
        v-if="hasMore"
        class="m-0 h-38px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        :disabled="loadingMore"
        data-testid="material-load-more-btn"
        @click="handleLoadMore"
      >
        {{ loadingMore ? '加载中...' : '加载更多' }}
      </button>
      <view v-else class="text-center text-11px text-[#5a6663]" data-testid="material-list-end">
        已加载全部资料
      </view>
    </view>

    <view class="px-1 text-11px text-[#5a6663] leading-relaxed" data-testid="material-preview-hint">
      支持 PDF 在线分页预览与 TXT/Markdown 纯文本预览；PPTX/DOCX 请下载原件后查看。
    </view>
  </view>
</template>

<script setup lang="ts">
import type { MobileKnowledgeTreeNode } from '@/api/courseKnowledge'
import { computed, onMounted, watch } from 'vue'
import { formatMobileKnowledgeDifficulty } from '@/api/courseKnowledge'
import { useMobileKnowledgeStore } from '@/store/mobileKnowledge'

const props = defineProps<{
  courseId: string
  readOnly: boolean
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const knowledgeStore = useMobileKnowledgeStore()

interface DisplayRow {
  node: MobileKnowledgeTreeNode
  indent: number
  isExpanded: boolean
}

const isSearching = computed(() => Boolean(knowledgeStore.appliedKeyword.trim()))

const visibleRows = computed<DisplayRow[]>(() => {
  const rows: DisplayRow[] = []
  function walk(nodes: MobileKnowledgeTreeNode[], indent: number) {
    for (const node of nodes) {
      const expanded = isSearching.value || knowledgeStore.expandedIds.has(node.id)
      rows.push({ node, indent, isExpanded: expanded })
      if (node.nodeType === 'CHAPTER' && expanded && node.children?.length) {
        walk(node.children, indent + 1)
      }
    }
  }
  if (knowledgeStore.treeCourseId === props.courseId && knowledgeStore.tree) {
    walk(knowledgeStore.tree.nodes, 0)
  }
  return rows
})

const hasAnyChapters = computed(() =>
  knowledgeStore.treeCourseId === props.courseId && (knowledgeStore.tree?.chapterCount ?? 0) > 0,
)

let loadToken = 0

async function load(keyword?: string) {
  if (!props.courseId)
    return
  const token = ++loadToken
  const cid = props.courseId
  const result = await knowledgeStore.loadTree(cid, keyword)
  if (token !== loadToken || props.courseId !== cid)
    return
  if (!result && knowledgeStore.treeCourseId === cid && knowledgeStore.treeErrorType === 'forbidden') {
    emit('forbidden', knowledgeStore.treeError || '无权访问该课程知识点目录')
  }
}

function handleSearch() {
  void load(knowledgeStore.keyword)
}

function handleClearSearch() {
  knowledgeStore.keyword = ''
  void load('')
}

function handleRowClick(node: MobileKnowledgeTreeNode) {
  if (node.nodeType === 'CHAPTER') {
    if (!isSearching.value) {
      knowledgeStore.toggleExpand(node.id)
    }
    return
  }
  uni.navigateTo({
    url: `/pages/course/knowledge-detail?courseId=${encodeURIComponent(props.courseId)}&pointId=${encodeURIComponent(node.id)}`,
  })
}

watch(
  () => props.courseId,
  (nextId) => {
    if (nextId) {
      void load('')
    }
  },
)

onMounted(() => {
  if (props.courseId) {
    void load()
  }
})
</script>

<template>
  <view class="flex flex-col gap-3">
    <!-- 搜索框 -->
    <view class="ll-card p-3">
      <view class="flex items-center gap-2">
        <input
          v-model="knowledgeStore.keyword"
          class="h-36px flex-1 border border-[#dfe6e3] rounded-10px bg-[#f7f8f6] px-3 text-13px text-[#17211f]"
          placeholder="搜索章节或知识点名称"
          confirm-type="search"
          @confirm="handleSearch"
        >
        <button
          v-if="knowledgeStore.keyword || isSearching"
          class="m-0 h-36px border border-[#cfd8d4] rounded-10px bg-white px-2.5 text-12px text-[#5a6663] leading-36px"
          @click="handleClearSearch"
        >
          清空
        </button>
        <button
          class="m-0 h-36px rounded-10px border-none bg-[#1f5e5b] px-3 text-12px text-white font-500 leading-36px"
          @click="handleSearch"
        >
          搜索
        </button>
      </view>

      <view class="mt-2.5 flex items-center justify-between text-11px text-[#5a6663]">
        <text v-if="knowledgeStore.tree && knowledgeStore.treeCourseId === courseId">
          <template v-if="isSearching">
            命中 {{ knowledgeStore.tree.matchedCount }} 个节点（已展示完整路径以区分同名节点）
          </template>
          <template v-else>
            共 {{ knowledgeStore.tree.chapterCount }} 章 · {{ knowledgeStore.tree.pointCount }} 个知识点
          </template>
        </text>
        <text v-else>
          &nbsp;
        </text>
        <view v-if="hasAnyChapters && !isSearching" class="flex items-center gap-3">
          <text class="text-[#1f5e5b]" @click="knowledgeStore.expandAll()">
            展开全部
          </text>
          <text class="text-[#5a6663]" @click="knowledgeStore.collapseAll()">
            收起全部
          </text>
        </view>
      </view>
    </view>

    <!-- 加载态 -->
    <view v-if="knowledgeStore.loadingTree && visibleRows.length === 0" class="flex flex-col gap-2">
      <view v-for="n in 4" :key="n" class="h-52px rounded-12px bg-[#eef2f0]" />
    </view>

    <!-- 503 或一般错误 -->
    <view v-else-if="knowledgeStore.treeError && knowledgeStore.treeErrorType !== 'forbidden'" class="ll-card p-5">
      <view class="text-14px text-[#17211f] font-600">
        {{ knowledgeStore.treeErrorType === 'service_unavailable' ? '服务暂不可用' : '加载知识点目录失败' }}
      </view>
      <view class="mt-1 text-12px text-[#b43e32] leading-relaxed">
        {{ knowledgeStore.treeError }}
      </view>
      <button
        class="mt-3 h-36px w-full border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
        @click="load()"
      >
        重试
      </button>
    </view>

    <!-- 空状态 -->
    <view v-else-if="visibleRows.length === 0" class="ll-card px-5 py-8 text-center">
      <view class="text-14px text-[#17211f] font-600">
        {{ isSearching ? '未找到匹配的章节或知识点' : '暂无知识点内容' }}
      </view>
      <view class="mt-1.5 text-12px text-[#5a6663] leading-relaxed">
        {{ isSearching ? '请尝试更换关键词或清空搜索查看完整目录。' : '授课教师暂未发布本课程的知识点目录。' }}
      </view>
    </view>

    <!-- 目录树列表 -->
    <view v-else class="ll-card overflow-hidden divide-y divide-[#eef2f0]">
      <view
        v-for="row in visibleRows"
        :key="row.node.id"
        class="flex items-center justify-between gap-2 px-3.5 py-3 active:bg-[#f7f8f6]"
        :style="{ paddingLeft: `${14 + row.indent * 16}px` }"
        @click="handleRowClick(row.node)"
      >
        <view class="min-w-0 flex-1">
          <view class="flex flex-wrap items-center gap-1.5">
            <text
              v-if="row.node.nodeType === 'CHAPTER'"
              class="text-12px text-[#5a6663]"
            >
              {{ row.isExpanded ? '▾' : '▸' }}
            </text>
            <text
              class="text-14px leading-snug"
              :class="[
                row.node.nodeType === 'CHAPTER' ? 'font-600 text-[#17211f]' : 'font-500 text-[#17211f]',
                isSearching && row.node.matched ? 'text-[#1f5e5b]' : '',
              ]"
            >
              {{ row.node.name }}
            </text>
            <view
              v-if="row.node.isKeyPoint"
              class="rounded-full bg-[#fef3e2] px-2 py-0.5 text-10px text-[#9a5b13]"
            >
              重点
            </view>
            <view
              v-if="row.node.nodeType === 'POINT' && row.node.difficulty"
              class="rounded-full bg-[#eef2f0] px-2 py-0.5 text-10px text-[#5a6663]"
            >
              {{ formatMobileKnowledgeDifficulty(row.node.difficulty) }}
            </view>
            <view
              v-if="row.node.nodeType === 'POINT' && row.node.prerequisiteCount > 0"
              class="rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]"
            >
              前置 {{ row.node.prerequisiteCount }}
            </view>
          </view>

          <!-- 搜索态展示完整路径以区分同名章节或知识点 -->
          <view v-if="isSearching && row.node.matched" class="mt-1 text-11px text-[#5a6663]">
            路径：{{ row.node.fullPath }}
          </view>
          <view
            v-else-if="row.node.nodeType === 'POINT' && row.node.estimatedMinutes"
            class="mt-0.5 text-11px text-[#5a6663]"
          >
            预计学习 {{ row.node.estimatedMinutes }} 分钟
          </view>
        </view>

        <text v-if="row.node.nodeType === 'POINT'" class="shrink-0 text-12px text-[#1f5e5b]">
          详情 →
        </text>
      </view>
    </view>

    <view v-if="readOnly" class="px-1 text-11px text-[#5a6663]">
      该课程已归档，知识点目录仅支持只读查阅。
    </view>
  </view>
</template>

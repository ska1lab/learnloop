<script setup lang="ts">
import type { MobileCourseCard } from '@/api/courses'
import type { MobileQaConversationSummary, MobileQaMaterialOption, MobileQaScope } from '@/api/qa'
import { onShow } from '@dcloudio/uni-app'
import { computed, ref, watch } from 'vue'

import { fetchMobileCoursesApi } from '@/api/courses'
import { fetchMobileKnowledgeTreeApi } from '@/api/courseKnowledge'
import { fetchMobileQaMaterialOptionsApi } from '@/api/qaOptions'
import QaScopeSheet from '@/components/QaScopeSheet.vue'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileQaStore } from '@/store/mobileQa'
import { formatBeijingDateTime } from '@/utils/beijingTime'
import { describeMobileQaError, mobileQaScopeLabel } from '@/utils/qaFormat'

definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '答疑',
  },
})

const LAST_COURSE_KEY = 'learnloop-mobile-qa-course'
const qaStore = useMobileQaStore()
const authStore = useAuthStore()

const courses = ref<MobileCourseCard[]>([])
const coursesLoading = ref(false)
const coursesLoadingMore = ref(false)
const coursesError = ref('')
const coursesTotal = ref(0)
const coursesPage = ref(1)
const selectedCourseId = ref('')
let coursesSeq = 0
const canList = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:list'))
const canQuery = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:query'))
const canAsk = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:ask'))
const canUpdate = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:update'))
const canDelete = computed(() => (authStore.user?.permissions ?? []).includes('course:qa:delete'))
const optionsLoading = ref(false)
const scopeSheetOpen = ref(false)
const materialOptions = ref<MobileQaMaterialOption[]>([])
const knowledgeOptions = ref<Array<{ id: string, name: string, fullPath: string }>>([])
const optionsError = ref('')
const pendingDeleteId = ref('')
const pendingRenameId = ref('')
const renameTitle = ref('')
const renaming = ref(false)

const selectedCourse = computed(() => courses.value.find(item => item.id === selectedCourseId.value) ?? null)
const optionsLoadingFor = ref('')
let optionsSeq = 0

function clearScopeOptions() {
  optionsSeq += 1
  materialOptions.value = []
  knowledgeOptions.value = []
  optionsError.value = ''
  optionsLoading.value = false
}

function readStoredCourse(): string {
  try {
    const value = uni.getStorageSync(LAST_COURSE_KEY)
    return typeof value === 'string' ? value : ''
  }
  catch {
    return ''
  }
}

function rememberCourse(courseId: string) {
  try {
    uni.setStorageSync(LAST_COURSE_KEY, courseId)
  }
  catch {
    // 本地偏好写入失败不影响问答
  }
}

async function loadCourses(loadMore = false) {
  if (!canList.value)
    return
  const seq = ++coursesSeq
  const identity = `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}`
  const targetPage = loadMore ? coursesPage.value + 1 : 1
  if (loadMore) {
    if (coursesLoadingMore.value || courses.value.length >= coursesTotal.value)
      return
    coursesLoadingMore.value = true
  }
  else {
    coursesLoading.value = true
  }
  coursesError.value = ''
  const isCurrent = () =>
    seq === coursesSeq
    && identity === `${authStore.loginEpoch}:${authStore.user?.id ?? authStore.user?.username ?? ''}`
  try {
    const res = await fetchMobileCoursesApi({ pageNo: targetPage, pageSize: 50 })
    if (!isCurrent())
      return
    coursesPage.value = targetPage
    coursesTotal.value = res.total
    courses.value = loadMore
      ? [...courses.value, ...res.list.filter(item => !courses.value.some(existing => existing.id === item.id))]
      : res.list
    if (qaStore.forbidden && qaStore.forbiddenCourseId) {
      courses.value = courses.value.filter(item => item.id !== qaStore.forbiddenCourseId)
      selectedCourseId.value = ''
      return
    }
    if (loadMore)
      return
    const remembered = readStoredCourse()
    const rememberedValid = courses.value.some(item => item.id === remembered)
    if (remembered && !rememberedValid) {
      try {
        uni.removeStorageSync(LAST_COURSE_KEY)
      }
      catch {
        // 忽略本地清理失败
      }
    }
    const nextId = rememberedValid
      ? remembered
      : selectedCourseId.value && courses.value.some(item => item.id === selectedCourseId.value)
        ? selectedCourseId.value
        : courses.value[0]?.id ?? ''
    if (nextId !== selectedCourseId.value) {
      await selectCourse(nextId)
    }
    else if (nextId) {
      qaStore.pageNo = 1
      await qaStore.loadConversations(nextId)
    }
  }
  catch (err) {
    if (!isCurrent())
      return
    if (!loadMore) {
      courses.value = []
      coursesError.value = describeMobileQaError(err, '加载课程列表失败')
    }
  }
  finally {
    if (isCurrent()) {
      coursesLoading.value = false
      coursesLoadingMore.value = false
    }
  }
}

async function selectCourse(courseId: string) {
  if (courseId && !canQuery.value)
    return
  selectedCourseId.value = courseId
  pendingDeleteId.value = ''
  pendingRenameId.value = ''
  renameTitle.value = ''
  scopeSheetOpen.value = false
  clearScopeOptions()
  if (!courseId) {
    qaStore.reset()
    return
  }
  rememberCourse(courseId)
  qaStore.setCourse(courseId)
  await qaStore.loadConversations(courseId)
}

async function searchConversations() {
  if (!selectedCourseId.value)
    return
  qaStore.pageNo = 1
  await qaStore.loadConversations(selectedCourseId.value)
}

async function loadMoreConversations() {
  if (!selectedCourseId.value || qaStore.listLoading || qaStore.pageNo >= qaStore.totalPages)
    return
  qaStore.pageNo += 1
  await qaStore.loadConversations(selectedCourseId.value)
}

function resetCourseSelection() {
  try {
    uni.removeStorageSync(LAST_COURSE_KEY)
  }
  catch {
    // 忽略本地清理失败
  }
  selectedCourseId.value = ''
  pendingDeleteId.value = ''
  pendingRenameId.value = ''
  scopeSheetOpen.value = false
  clearScopeOptions()
  qaStore.reset()
  void loadCourses()
}

function handleForbiddenState() {
  const forbiddenCourse = qaStore.forbiddenCourseId
  pendingDeleteId.value = ''
  pendingRenameId.value = ''
  scopeSheetOpen.value = false
  clearScopeOptions()
  courses.value = courses.value.filter(item => item.id !== forbiddenCourse)
  if (selectedCourseId.value === forbiddenCourse) {
    try {
      if (uni.getStorageSync(LAST_COURSE_KEY) === forbiddenCourse)
        uni.removeStorageSync(LAST_COURSE_KEY)
    }
    catch {
      // 忽略本地清理失败
    }
    selectedCourseId.value = ''
  }
}

async function openScopeSheet() {
  if (!canAsk.value || !selectedCourseId.value || qaStore.forbidden)
    return
  pendingDeleteId.value = ''
  pendingRenameId.value = ''
  optionsError.value = ''
  scopeSheetOpen.value = true
  const targetCourse = selectedCourseId.value
  if (optionsLoadingFor.value === targetCourse && (materialOptions.value.length > 0 || knowledgeOptions.value.length > 0))
    return
  const seq = ++optionsSeq
  optionsLoadingFor.value = targetCourse
  optionsLoading.value = true
  try {
    const [materialOutcome, treeOutcome] = await Promise.allSettled([
      fetchMobileQaMaterialOptionsApi(targetCourse),
      fetchMobileKnowledgeTreeApi(targetCourse),
    ])
    if (seq !== optionsSeq || selectedCourseId.value !== targetCourse || qaStore.forbidden)
      return
    const outcomes = [materialOutcome, treeOutcome]
    const forbiddenOutcome = outcomes.find(
      outcome =>
        outcome.status === 'rejected'
        && isMobileApiError(outcome.reason)
        && (outcome.reason.statusCode === 403 || outcome.reason.code === 403),
    )
    if (forbiddenOutcome && forbiddenOutcome.status === 'rejected') {
      scopeSheetOpen.value = false
      qaStore.handleForbidden(describeMobileQaError(forbiddenOutcome.reason), targetCourse)
      return
    }
    const rejected = outcomes.find(outcome => outcome.status === 'rejected')
    if (rejected && rejected.status === 'rejected')
      throw rejected.reason
    const materials = materialOutcome.status === 'fulfilled' ? materialOutcome.value : []
    const tree = treeOutcome.status === 'fulfilled' ? treeOutcome.value : null
    materialOptions.value = materials
    const points: Array<{ id: string, name: string, fullPath: string }> = []
    const walk = (nodes: Array<{ id: string, nodeType: string, name: string, fullPath: string, children: any[] }>) => {
      for (const node of nodes) {
        if (node.nodeType === 'POINT')
          points.push({ id: node.id, name: node.name, fullPath: node.fullPath })
        if (node.children?.length)
          walk(node.children)
      }
    }
    if (tree)
      walk(tree.nodes as any)
    knowledgeOptions.value = points
  }
  catch (err) {
    if (seq !== optionsSeq || selectedCourseId.value !== targetCourse)
      return
    materialOptions.value = []
    knowledgeOptions.value = []
    if (isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)) {
      scopeSheetOpen.value = false
      qaStore.handleForbidden(describeMobileQaError(err), targetCourse)
      return
    }
    optionsError.value = describeMobileQaError(err, '加载提问范围选项失败')
  }
  finally {
    if (seq === optionsSeq)
      optionsLoading.value = false
  }
}

function buildChatUrl(params: Record<string, string>) {
  const query = Object.entries(params)
    .filter(([, value]) => value !== '')
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(value)}`)
    .join('&')
  return `/pages/qa/chat?${query}`
}

function handleScopeConfirm(scope: MobileQaScope, materialName?: string, knowledgePointName?: string) {
  if (!selectedCourseId.value)
    return
  scopeSheetOpen.value = false
  const params: Record<string, string> = {
    courseId: selectedCourseId.value,
    scopeType: scope.type,
    fresh: '1',
  }
  if (scope.type === 'MATERIALS') {
    params.materialIds = (scope.materialIds ?? []).join(',')
    if (materialName)
      params.materialName = materialName
  }
  else if (scope.type === 'KNOWLEDGE_POINT') {
    params.knowledgePointId = scope.knowledgePointId ?? ''
    if (knowledgePointName)
      params.knowledgePointName = knowledgePointName
  }
  uni.navigateTo({ url: buildChatUrl(params) })
}

function openConversation(item: MobileQaConversationSummary) {
  if (!selectedCourseId.value || !canQuery.value)
    return
  uni.navigateTo({
    url: buildChatUrl({
      courseId: selectedCourseId.value,
      conversationId: item.id,
    }),
  })
}

function askDelete(item: MobileQaConversationSummary) {
  pendingDeleteId.value = item.id
}

async function confirmDelete(item: MobileQaConversationSummary) {
  if (!canDelete.value || !selectedCourseId.value)
    return
  const ok = await qaStore.deleteConversation(selectedCourseId.value, item.id)
  if (ok)
    pendingDeleteId.value = ''
}

function startRename(item: MobileQaConversationSummary) {
  if (!canUpdate.value || qaStore.forbidden)
    return
  pendingDeleteId.value = ''
  pendingRenameId.value = item.id
  renameTitle.value = item.title
}

function cancelRename() {
  pendingRenameId.value = ''
  renameTitle.value = ''
}

async function confirmRename(item: MobileQaConversationSummary) {
  if (!canUpdate.value || !selectedCourseId.value || renaming.value)
    return
  const trimmed = renameTitle.value.trim()
  if (trimmed.length < 1 || trimmed.length > 50) {
    qaStore.actionError = '会话标题需为 1–50 个字符'
    return
  }
  renaming.value = true
  try {
    const ok = await qaStore.renameConversation(selectedCourseId.value, item.id, trimmed)
    if (ok) {
      pendingRenameId.value = ''
      renameTitle.value = ''
    }
  }
  finally {
    renaming.value = false
  }
}

function scopeLabel(item: MobileQaConversationSummary): string {
  return mobileQaScopeLabel({
    type: item.scopeType,
    materialIds: item.materialIds,
    knowledgePointId: item.scopeKnowledgePointId ?? undefined,
  })
}

watch(
  () => qaStore.forbidden,
  (isForbidden) => {
    if (isForbidden)
      handleForbiddenState()
  },
)

watch(
  () => [authStore.loginEpoch, authStore.user?.id ?? authStore.user?.username ?? ''],
  () => {
    coursesSeq += 1
    optionsSeq += 1
    selectedCourseId.value = ''
    pendingDeleteId.value = ''
    pendingRenameId.value = ''
    renameTitle.value = ''
    scopeSheetOpen.value = false
    clearScopeOptions()
    courses.value = []
    coursesTotal.value = 0
    coursesPage.value = 1
  },
)

onShow(() => {
  void loadCourses()
})
</script>

<template>
  <view class="ll-page px-4 pb-10 pt-12" data-testid="qa-hub">
    <view class="mb-4 flex items-center justify-between">
      <view class="text-22px text-[#17211f] font-600">
        课程答疑
      </view>
      <button
        v-if="canAsk"
        class="m-0 h-34px rounded-10px border-none bg-[#1f5e5b] px-3 text-12px text-white font-500"
        :disabled="!selectedCourseId || qaStore.forbidden"
        data-testid="qa-new-btn"
        @click="openScopeSheet"
      >
        新提问
      </button>
    </view>

    <!-- 课程选择 -->
    <view class="ll-card mb-3 p-4" data-testid="qa-course-picker">
      <view class="mb-2 text-13px text-[#17211f] font-600">
        选择课程
      </view>
      <view v-if="coursesLoading" class="text-12px text-[#5a6663]" data-testid="qa-courses-loading">
        正在加载课程…
      </view>
      <view v-else-if="coursesError" class="rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-courses-error">
        <view>{{ coursesError }}</view>
        <button class="m-0 mt-2 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" @click="loadCourses">
          重试
        </button>
      </view>
      <view v-else-if="courses.length === 0" class="text-12px text-[#5a6663]" data-testid="qa-courses-empty">
        当前没有可访问的课程
      </view>
      <view v-else class="flex flex-wrap gap-2">
        <view
          v-for="course in courses"
          :key="course.id"
          class="border rounded-10px px-3 py-2 text-12px"
          :class="selectedCourseId === course.id ? 'border-[#1f5e5b] bg-[#e4eeeb] text-[#1f5e5b] font-600' : 'border-[#dce5e2] bg-white text-[#17211f]'"
          :data-testid="`qa-course-option-${course.id}`"
          @click="selectCourse(course.id)"
        >
          {{ course.name }}
          <text v-if="course.status === 'ARCHIVED'" class="ml-1 text-10px text-[#9a5b13]">已归档</text>
        </view>
      </view>
      <view v-if="selectedCourse" class="mt-2 text-11px text-[#5a6663]">
        {{ selectedCourse.className }} · 问答仅检索本课程资料
      </view>
      <button
        v-if="courses.length < coursesTotal"
        class="m-0 mt-2 h-32px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
        :disabled="coursesLoadingMore"
        data-testid="qa-courses-more"
        @click="loadCourses(true)"
      >
        {{ coursesLoadingMore ? '加载中…' : '加载更多课程' }}
      </button>
    </view>

    <!-- 403 失权 -->
    <view v-if="qaStore.forbidden" class="ll-card mb-3 p-5" data-testid="qa-hub-forbidden">
      <view class="text-15px text-[#b43e32] font-600">
        无法访问该课程问答（403）
      </view>
      <view class="mt-2 text-12px text-[#5a6663] leading-relaxed">
        {{ qaStore.forbiddenMessage }}；本课程问答缓存已清空，其他课程不受影响。
      </view>
      <button class="m-0 mt-3 h-36px rounded-10px border-none bg-[#1f5e5b] px-3 text-12px text-white" @click="resetCourseSelection">
        重新选择课程
      </button>
    </view>

    <template v-else>
      <!-- 搜索 -->
      <view class="ll-card mb-3 flex items-center gap-2 p-3">
        <input
          v-model="qaStore.keyword"
          class="h-36px min-w-0 flex-1 rounded-10px bg-[#f7f8f6] px-3 text-13px text-[#17211f]"
          :maxlength="100"
          placeholder="搜索历史会话..."
          data-testid="qa-search-input"
          @confirm="searchConversations"
        >
        <button class="m-0 h-36px border border-[#cfd8d4] rounded-10px bg-white px-3 text-12px text-[#17211f]" data-testid="qa-search-btn" @click="searchConversations">
          搜索
        </button>
      </view>

      <view v-if="qaStore.listError" class="mb-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-history-error">
        <view>{{ qaStore.listError }}</view>
        <button class="m-0 mt-2 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" @click="searchConversations">
          重试
        </button>
      </view>
      <view v-if="qaStore.actionError" class="mb-3 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-action-error">
        {{ qaStore.actionError }}
      </view>
      <view v-if="qaStore.notice" class="mb-3 rounded-10px bg-[#e4eeeb] px-3 py-2.5 text-12px text-[#1f5e5b]" data-testid="qa-notice">
        {{ qaStore.notice }}
      </view>

      <view class="ll-card p-4" data-testid="qa-recent-list">
        <view class="mb-2 flex items-center justify-between">
          <view class="text-14px text-[#17211f] font-600">
            历史会话
          </view>
          <text class="text-11px text-[#5a6663]">共 {{ qaStore.total }} 条</text>
        </view>
        <view v-if="qaStore.listLoading && qaStore.conversations.length === 0" class="py-4 text-center text-12px text-[#5a6663]" data-testid="qa-history-loading">
          正在加载历史会话…
        </view>
        <view v-else-if="qaStore.conversations.length === 0" class="py-4 text-center text-12px text-[#5a6663]" data-testid="qa-history-empty">
          暂无历史会话，点击“新提问”开始课程问答。
        </view>
        <view v-else class="flex flex-col divide-y divide-[#eef2f0]">
          <view
            v-for="item in qaStore.conversations"
            :key="item.id"
            class="py-3"
            :data-testid="`qa-conversation-item-${item.id}`"
          >
            <view class="flex items-start justify-between gap-2" @click="canQuery && openConversation(item)">
              <view class="min-w-0 flex-1">
                <view class="text-14px text-[#17211f] font-500 leading-snug" :data-testid="`qa-history-item-${item.id}`">
                  {{ item.title }}
                </view>
                <view class="mt-1 flex flex-wrap items-center gap-1.5 text-11px text-[#5a6663]">
                  <text class="rounded-full bg-[#eef2f0] px-2 py-0.5">{{ scopeLabel(item) }}</text>
                  <text>{{ item.turnCount }} 轮</text>
                  <text v-if="item.lastTurnAt">{{ formatBeijingDateTime(item.lastTurnAt, '') }}</text>
                </view>
              </view>
              <text class="shrink-0 text-12px text-[#1f5e5b]">进入 →</text>
            </view>
            <view v-if="pendingRenameId === item.id" class="mt-1.5 flex items-center gap-2">
              <input
                v-model="renameTitle"
                class="h-28px min-w-0 flex-1 rounded-8px bg-[#f7f8f6] px-2 text-12px text-[#17211f]"
                :maxlength="50"
                data-testid="qa-rename-input"
              >
              <button class="m-0 h-28px rounded-8px border-none bg-[#1f5e5b] px-2.5 text-11px text-white" :disabled="renaming" :data-testid="`qa-rename-confirm-${item.id}`" @click="confirmRename(item)">
                保存
              </button>
              <button class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]" data-testid="qa-rename-cancel" @click="cancelRename">
                取消
              </button>
            </view>
            <view class="mt-1.5 flex items-center gap-2">
              <button
                v-if="canDelete && pendingDeleteId !== item.id"
                class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#b43e32]"
                :data-testid="`qa-delete-conversation-${item.id}`"
                @click="askDelete(item)"
              >
                删除会话
              </button>
              <template v-else>
                <text class="text-11px text-[#b43e32]">确认删除该会话？</text>
                <button class="m-0 h-28px rounded-8px border-none bg-[#b43e32] px-2.5 text-11px text-white" :data-testid="`qa-delete-confirm-${item.id}`" @click="confirmDelete(item)">
                  确认删除
                </button>
                <button class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#17211f]" data-testid="qa-delete-cancel" @click="pendingDeleteId = ''">
                  取消
                </button>
              </template>
              <button
                v-if="canUpdate && pendingRenameId !== item.id"
                class="m-0 h-28px border border-[#cfd8d4] rounded-8px bg-white px-2.5 text-11px text-[#1f5e5b]"
                :data-testid="`qa-rename-conversation-${item.id}`"
                @click="startRename(item)"
              >
                重命名
              </button>
            </view>
          </view>
        </view>
        <button
          v-if="qaStore.pageNo < qaStore.totalPages"
          class="m-0 mt-3 h-34px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]"
          data-testid="qa-load-more"
          @click="loadMoreConversations"
        >
          加载更多
        </button>
      </view>
    </template>

    <view v-if="optionsError" class="fixed left-4 right-4 top-4 z-60 rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-scope-options-error">
      {{ optionsError }}
    </view>
    <QaScopeSheet
      :open="scopeSheetOpen"
      :materials="materialOptions"
      :knowledge-points="knowledgeOptions"
      :loading="optionsLoading"
      @close="scopeSheetOpen = false"
      @confirm="handleScopeConfirm"
    />
  </view>
</template>

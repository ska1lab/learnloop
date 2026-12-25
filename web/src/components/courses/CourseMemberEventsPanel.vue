<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, RefreshCw } from 'lucide-vue-next'
import { fetchCourseMemberEventsApi } from '@/api/courseStudents'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  MEMBER_EVENT_TYPE_OPTIONS,
  MEMBER_ROLE_OPTIONS,
  formatMemberEventSource,
  formatMemberEventType,
  formatMemberStatus,
  type CourseMemberEventItem,
  type CourseMemberRole,
} from '@/types/courseStudents'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  forbidden: [message: string]
}>()

const PAGE_SIZE = 15

const memberRoleFilter = ref<CourseMemberRole | ''>('')
const eventTypeFilter = ref('')
const pageNo = ref(1)
const rows = ref<CourseMemberEventItem[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')

let seqCounter = 0
let abortController: AbortController | null = null
let activeCourseToken = 0

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))

function resetForCourseSwitch() {
  activeCourseToken += 1
  seqCounter += 1
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  memberRoleFilter.value = ''
  eventTypeFilter.value = ''
  pageNo.value = 1
  rows.value = []
  total.value = 0
  loading.value = false
  errorMessage.value = ''
}

async function loadEvents() {
  const courseId = props.courseId.trim()
  if (!courseId) return
  if (abortController) {
    abortController.abort()
  }
  const controller = new AbortController()
  abortController = controller
  const seq = ++seqCounter
  const courseToken = activeCourseToken
  loading.value = true
  errorMessage.value = ''

  try {
    const res = await fetchCourseMemberEventsApi(
      courseId,
      {
        pageNo: pageNo.value,
        pageSize: PAGE_SIZE,
        memberRole: memberRoleFilter.value,
        eventType: eventTypeFilter.value || undefined,
      },
      controller.signal,
    )
    if (seq !== seqCounter || courseToken !== activeCourseToken) return
    rows.value = res.list
    total.value = res.total
  } catch (err) {
    if (seq !== seqCounter || courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'canceled') return
    rows.value = []
    total.value = 0
    if (isApiError(err) && err.kind === 'forbidden') {
      emit('forbidden', err.message || '无权查看成员变更记录')
      return
    }
    errorMessage.value =
      err instanceof Error && err.message ? err.message : '加载成员变更记录失败，请重试'
  } finally {
    if (seq === seqCounter && courseToken === activeCourseToken) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function handleFilterChange() {
  pageNo.value = 1
  void loadEvents()
}

function changePage(next: number) {
  if (next < 1 || next > totalPages.value || next === pageNo.value) return
  pageNo.value = next
  void loadEvents()
}

watch(
  () => props.courseId,
  () => {
    resetForCourseSwitch()
    void loadEvents()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  seqCounter += 1
  activeCourseToken += 1
  if (abortController) {
    abortController.abort()
    abortController = null
  }
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="member-events-panel">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex flex-wrap items-center gap-2">
        <select
          v-model="memberRoleFilter"
          aria-label="筛选成员角色"
          class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
          data-testid="events-role-select"
          @change="handleFilterChange"
        >
          <option value="">全部身份</option>
          <option v-for="opt in MEMBER_ROLE_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>

        <select
          v-model="eventTypeFilter"
          aria-label="筛选变更事件类型"
          class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
          data-testid="events-type-select"
          @change="handleFilterChange"
        >
          <option value="">全部事件</option>
          <option v-for="opt in MEMBER_EVENT_TYPE_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
      </div>

      <Button
        variant="outline"
        size="sm"
        :disabled="loading"
        data-testid="events-refresh-btn"
        @click="loadEvents"
      >
        <RefreshCw :class="loading ? 'animate-spin' : ''" />
        <span>刷新</span>
      </Button>
    </div>

    <Alert v-if="errorMessage" variant="destructive" data-testid="events-error-alert">
      <AlertCircle />
      <AlertTitle>加载变更记录失败</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>{{ errorMessage }}</span>
        <Button variant="outline" size="sm" @click="loadEvents">重试</Button>
      </AlertDescription>
    </Alert>

    <div
      v-else-if="loading && rows.length === 0"
      class="flex flex-col gap-2 py-6"
      data-testid="events-loading"
    >
      <div v-for="n in 4" :key="n" class="h-10 animate-pulse rounded-md bg-muted/50" />
    </div>

    <div
      v-else-if="rows.length === 0"
      class="rounded-lg border border-dashed border-border py-10 text-center text-sm text-muted-foreground"
      data-testid="events-empty"
    >
      暂无成员变更记录
    </div>

    <div v-else class="overflow-x-auto rounded-lg border border-border">
      <table class="w-full text-left text-sm" data-testid="member-events-table">
        <thead class="bg-muted/40 text-xs text-muted-foreground">
          <tr>
            <th class="px-3 py-2.5 font-medium">时间</th>
            <th class="px-3 py-2.5 font-medium">事件</th>
            <th class="px-3 py-2.5 font-medium">受影响成员</th>
            <th class="px-3 py-2.5 font-medium">状态流转</th>
            <th class="px-3 py-2.5 font-medium">来源</th>
            <th class="px-3 py-2.5 font-medium">操作者</th>
          </tr>
        </thead>
        <tbody class="divide-y divide-border">
          <tr v-for="evt in rows" :key="evt.id">
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-muted-foreground">
              {{ formatDateTime(evt.occurredAt) }}
            </td>
            <td class="whitespace-nowrap px-3 py-2.5">
              <Badge variant="outline" class="text-[11px]">
                {{ formatMemberEventType(evt.eventType) }}
              </Badge>
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-foreground">
              <span>{{ evt.realName }}</span>
              <span class="ml-1 font-mono text-muted-foreground">({{ evt.username }})</span>
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-muted-foreground">
              {{ formatMemberStatus(evt.beforeStatus) }} →
              <span class="font-medium text-foreground">{{
                formatMemberStatus(evt.afterStatus)
              }}</span>
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-muted-foreground">
              {{ formatMemberEventSource(evt.source) }}
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-muted-foreground">
              {{ evt.actorRealName }} ({{ evt.actorUsername }})
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div
      v-if="total > 0"
      class="flex items-center justify-between text-xs text-muted-foreground"
      data-testid="events-pagination"
    >
      <span>共 {{ total }} 条变更记录</span>
      <div class="flex items-center gap-2">
        <Button
          variant="outline"
          size="sm"
          :disabled="pageNo <= 1 || loading"
          @click="changePage(pageNo - 1)"
        >
          上一页
        </Button>
        <span>第 {{ pageNo }} / {{ totalPages }} 页</span>
        <Button
          variant="outline"
          size="sm"
          :disabled="pageNo >= totalPages || loading"
          @click="changePage(pageNo + 1)"
        >
          下一页
        </Button>
      </div>
    </div>
  </div>
</template>

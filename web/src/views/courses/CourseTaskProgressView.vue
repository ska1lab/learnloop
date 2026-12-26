<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  ArrowLeft,
  BarChart3,
  Eye,
  Loader2,
  RefreshCw,
  ShieldCheck,
} from 'lucide-vue-next'
import { fetchCourseTaskProgressApi } from '@/api/courseTasks'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import { formatCourseStatus } from '@/types/course'
import {
  formatTaskPriority,
  formatTaskProgressScope,
  formatTaskProgressState,
  formatTaskRequirement,
  formatTaskStatus,
  formatTaskType,
  type CourseTaskProgress,
  type CourseTaskProgressCompletionFilter,
  type CourseTaskProgressScopeFilter,
} from '@/types/courseTask'
import { formatUtcToBeijingMinute } from '@/utils/date'
import { isApiError } from '@/utils/request'

const route = useRoute()
const router = useRouter()
const courseContext = useCourseContextStore()

const courseId = computed(() => String(route.params.courseId ?? ''))
const taskId = computed(() => String(route.params.taskId ?? ''))
const pageSize = 20

const completion = ref<CourseTaskProgressCompletionFilter>('')
const scope = ref<CourseTaskProgressScopeFilter>('')
const pageNo = ref(1)
const progress = ref<CourseTaskProgress | null>(null)
const loading = ref(false)
const error = ref('')

let loadSeq = 0
let abortController: AbortController | null = null

const totalPages = computed(() => {
  const total = progress.value?.total ?? 0
  return Math.max(1, Math.ceil(total / pageSize))
})

const items = computed(() => progress.value?.items ?? [])

function resetState() {
  abortController?.abort()
  abortController = null
  loadSeq += 1
  progress.value = null
  loading.value = false
  error.value = ''
}

async function loadProgress() {
  const cid = courseId.value
  const tid = taskId.value
  if (!cid || !tid) return
  abortController?.abort()
  const controller = new AbortController()
  abortController = controller
  const seq = ++loadSeq
  loading.value = true
  error.value = ''

  try {
    const res = await fetchCourseTaskProgressApi(
      cid,
      tid,
      {
        pageNo: pageNo.value,
        pageSize,
        completion: completion.value,
        scope: scope.value,
      },
      controller.signal,
    )
    if (seq !== loadSeq || courseId.value !== cid || taskId.value !== tid) return
    progress.value = res
  } catch (err) {
    if (seq !== loadSeq || courseId.value !== cid || taskId.value !== tid) return
    if (isApiError(err) && err.kind === 'canceled') return
    progress.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    error.value = err instanceof Error && err.message ? err.message : '加载任务进度失败，请稍后重试'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function applyFilters() {
  pageNo.value = 1
  void loadProgress()
}

function resetFilters() {
  completion.value = ''
  scope.value = ''
  pageNo.value = 1
  void loadProgress()
}

function goPage(next: number) {
  if (next < 1 || next > totalPages.value) return
  pageNo.value = next
  void loadProgress()
}

function goBackTasks() {
  router.push({ name: ROUTE_NAMES.courseTasks, params: { courseId: courseId.value } })
}

watch(
  [courseId, taskId],
  ([nextCid, nextTid]) => {
    resetState()
    if (!nextCid || !nextTid) return
    completion.value = ''
    scope.value = ''
    pageNo.value = 1
    void loadProgress()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  abortController?.abort()
  abortController = null
  loadSeq += 1
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="course-task-progress-view">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <Button type="button" variant="ghost" size="sm" class="-ml-2" @click="goBackTasks">
        <ArrowLeft />
        <span>返回任务列表</span>
      </Button>
      <Button type="button" variant="outline" size="sm" :disabled="loading" @click="loadProgress">
        <RefreshCw :class="loading ? 'animate-spin' : ''" />
        <span>刷新</span>
      </Button>
    </div>

    <Card>
      <CardHeader class="flex flex-col gap-2">
        <div class="flex flex-wrap items-center gap-2">
          <CardTitle class="flex items-center gap-2 text-lg">
            <BarChart3 class="size-4 text-primary" />
            <span>教学任务进度</span>
          </CardTitle>
          <Badge v-if="progress" variant="outline">{{ formatTaskStatus(progress.status) }}</Badge>
          <Badge v-if="progress?.readOnly" variant="secondary">只读追溯</Badge>
          <span v-if="progress" class="text-xs text-muted-foreground"
            >v{{ progress.taskVersion }}</span
          >
        </div>
        <CardDescription v-if="progress">
          {{ progress.title || '未命名任务' }} · {{ progress.courseName }} ·
          {{ progress.className }} · 课程{{ formatCourseStatus(progress.courseStatus) }}
        </CardDescription>
      </CardHeader>

      <CardContent class="flex flex-col gap-4">
        <Alert v-if="error" variant="destructive" data-testid="task-progress-error">
          <AlertCircle />
          <AlertTitle>加载失败</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ error }}</span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7 text-xs"
              @click="loadProgress"
            >
              重试
            </Button>
          </AlertDescription>
        </Alert>

        <div v-if="loading && !progress" class="space-y-3" data-testid="task-progress-loading">
          <div class="h-20 animate-pulse rounded-lg bg-muted/50" />
          <div class="h-48 animate-pulse rounded-lg bg-muted/40" />
        </div>

        <template v-else-if="progress">
          <Alert v-if="progress.readOnly" data-testid="task-progress-readonly-alert">
            <ShieldCheck />
            <AlertTitle>
              {{
                progress.status === 'WITHDRAWN'
                  ? '任务已撤回（只读追溯）'
                  : '课程已归档（只读追溯）'
              }}
            </AlertTitle>
            <AlertDescription>
              {{
                progress.status === 'WITHDRAWN'
                  ? '该任务已撤回，学生端不可见且不计入当前统计与待办；以下保留历史分配与完成事实，仅支持只读查看。'
                  : '课程已归档，以下进度仅支持只读查看，不可修改学生进度。'
              }}
            </AlertDescription>
          </Alert>

          <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4" data-testid="task-progress-summary">
            <div class="rounded-lg border border-border bg-muted/20 p-3">
              <p class="text-[11px] text-muted-foreground">已分配人数</p>
              <p
                class="mt-0.5 text-xl font-semibold text-foreground"
                data-testid="progress-assigned-count"
              >
                {{ progress.assignedCount }}
              </p>
            </div>
            <div class="rounded-lg border border-border bg-muted/20 p-3">
              <p class="text-[11px] text-muted-foreground">已完成人数</p>
              <p
                class="mt-0.5 text-xl font-semibold text-primary"
                data-testid="progress-completed-count"
              >
                {{ progress.completedCount }}
              </p>
            </div>
            <div class="rounded-lg border border-border bg-muted/20 p-3">
              <p class="text-[11px] text-muted-foreground">未完成人数</p>
              <p
                class="mt-0.5 text-xl font-semibold text-foreground"
                data-testid="progress-incomplete-count"
              >
                {{ progress.incompleteCount }}
              </p>
            </div>
            <div class="rounded-lg border border-border bg-muted/20 p-3">
              <p class="text-[11px] text-muted-foreground">已查看人数</p>
              <p
                class="mt-0.5 flex items-center gap-1 text-xl font-semibold text-foreground"
                data-testid="progress-viewed-count"
              >
                <Eye class="size-4 text-muted-foreground" />
                {{ progress.viewedCount }}
              </p>
            </div>
          </div>

          <div class="flex flex-col gap-2 rounded-lg border border-border bg-muted/10 p-3 text-xs">
            <div class="flex flex-wrap items-center gap-x-5 gap-y-1 text-muted-foreground">
              <span>任务类型：{{ formatTaskType(progress.taskType) }}</span>
              <span>完成要求：{{ formatTaskRequirement(progress.requirement) }}</span>
              <span>优先级：{{ formatTaskPriority(progress.priority) }}</span>
              <span data-testid="progress-due-at"
                >当前截止：{{ formatUtcToBeijingMinute(progress.dueAt) }}</span
              >
              <span v-if="progress.withdrawnAt" data-testid="progress-withdrawn-at">
                撤回时间：{{ formatUtcToBeijingMinute(progress.withdrawnAt) }}
              </span>
            </div>
            <p class="text-[11px] text-muted-foreground">
              本页仅只读查看，不提供代标完成、撤销完成或修改学生进度入口；学生进度仅由学生本人在 H5
              端操作。
            </p>
          </div>

          <form class="flex flex-wrap items-center gap-2" @submit.prevent="applyFilters">
            <select
              v-model="completion"
              class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
              aria-label="按完成状态筛选"
              data-testid="progress-completion-filter"
              @change="applyFilters"
            >
              <option value="">全部完成状态</option>
              <option value="COMPLETED">已完成</option>
              <option value="INCOMPLETE">未完成</option>
            </select>
            <select
              v-model="scope"
              class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
              aria-label="按分配范围筛选"
              data-testid="progress-scope-filter"
              @change="applyFilters"
            >
              <option value="">全部范围</option>
              <option value="REQUIRED">必做</option>
              <option value="OPTIONAL">选做</option>
              <option value="HISTORICAL">历史补学</option>
            </select>
            <Button type="submit" variant="outline" size="sm" class="h-8 text-xs">筛选</Button>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              class="h-8 text-xs"
              @click="resetFilters"
            >
              重置
            </Button>
            <span class="ml-auto text-xs text-muted-foreground" data-testid="progress-total">
              共 {{ progress.total }} 条记录
            </span>
          </form>

          <div
            v-if="items.length === 0"
            class="rounded-lg border border-dashed border-border py-10 text-center text-xs text-muted-foreground"
            data-testid="task-progress-empty"
          >
            暂无符合条件的分配或进度记录。
          </div>

          <div v-else class="overflow-x-auto rounded-lg border border-border">
            <table class="w-full text-left text-xs" data-testid="task-progress-table">
              <thead class="border-b border-border bg-muted/40 text-muted-foreground">
                <tr>
                  <th class="px-3 py-2.5 font-medium">学生</th>
                  <th class="px-3 py-2.5 font-medium">成员状态</th>
                  <th class="px-3 py-2.5 font-medium">分配快照</th>
                  <th class="px-3 py-2.5 font-medium">当前状态</th>
                  <th class="px-3 py-2.5 font-medium">完成事实</th>
                  <th class="px-3 py-2.5 font-medium">查看见证</th>
                  <th class="px-3 py-2.5 font-medium">进度版本</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-border">
                <tr
                  v-for="item in items"
                  :key="item.studentId"
                  :data-testid="`progress-row-${item.studentId}`"
                >
                  <td class="px-3 py-2.5">
                    <div class="font-medium text-foreground">{{ item.realName || '—' }}</div>
                    <div class="text-[11px] text-muted-foreground">
                      {{ item.username || item.studentId }}
                    </div>
                  </td>
                  <td class="px-3 py-2.5 text-muted-foreground">
                    {{ item.memberStatus || '历史记录' }}
                  </td>
                  <td class="px-3 py-2.5 text-[11px] text-muted-foreground">
                    <div class="flex flex-wrap items-center gap-1">
                      <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
                        {{ formatTaskProgressScope(item.assignmentScope) }}
                      </Badge>
                      <span>{{ item.requiredForStudent ? '计入必做' : '不计必做' }}</span>
                    </div>
                    <div class="mt-0.5">
                      原截止：{{ formatUtcToBeijingMinute(item.dueAtAssignment) }}
                    </div>
                    <div v-if="item.assignedAt">
                      分配于 {{ formatUtcToBeijingMinute(item.assignedAt) }}
                    </div>
                  </td>
                  <td class="px-3 py-2.5 whitespace-nowrap">
                    <Badge
                      v-if="item.progressState"
                      :variant="item.overdue ? 'destructive' : 'outline'"
                      class="h-4 px-1.5 text-[10px]"
                    >
                      {{ formatTaskProgressState(item.progressState) }}
                    </Badge>
                    <span v-else class="text-muted-foreground">—</span>
                  </td>
                  <td class="px-3 py-2.5 whitespace-nowrap">
                    <template v-if="item.completed">
                      <div class="text-primary">已完成</div>
                      <div v-if="item.completedAt" class="text-[11px] text-muted-foreground">
                        {{ formatUtcToBeijingMinute(item.completedAt) }}
                      </div>
                    </template>
                    <span v-else class="text-muted-foreground">未完成</span>
                  </td>
                  <td class="px-3 py-2.5 text-[11px] text-muted-foreground">
                    <template v-if="item.firstViewedAt">
                      <div>首次：{{ formatUtcToBeijingMinute(item.firstViewedAt) }}</div>
                      <div v-if="item.lastViewedAt">
                        最近：{{ formatUtcToBeijingMinute(item.lastViewedAt) }}
                      </div>
                    </template>
                    <span v-else>未查看</span>
                  </td>
                  <td class="px-3 py-2.5 whitespace-nowrap text-muted-foreground">
                    v{{ item.progressVersion }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div
            v-if="progress.total > pageSize"
            class="flex items-center justify-between text-xs text-muted-foreground"
          >
            <span>共 {{ progress.total }} 条记录</span>
            <div class="flex items-center gap-2">
              <Button
                type="button"
                variant="outline"
                size="sm"
                class="h-7 text-xs"
                :disabled="pageNo <= 1 || loading"
                @click="goPage(pageNo - 1)"
              >
                上一页
              </Button>
              <span>{{ pageNo }} / {{ totalPages }}</span>
              <Button
                type="button"
                variant="outline"
                size="sm"
                class="h-7 text-xs"
                :disabled="pageNo >= totalPages || loading"
                @click="goPage(pageNo + 1)"
              >
                下一页
              </Button>
            </div>
          </div>
        </template>

        <div
          v-else-if="!error && loading"
          class="flex items-center justify-center gap-2 py-8 text-xs text-muted-foreground"
        >
          <Loader2 class="size-4 animate-spin" />
          <span>正在加载任务进度…</span>
        </div>
      </CardContent>
    </Card>
  </div>
</template>

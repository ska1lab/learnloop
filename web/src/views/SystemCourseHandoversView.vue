<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  AlertCircle,
  ArrowLeftRight,
  Loader2,
  RefreshCw,
  Search,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-vue-next'
import {
  executeHandoverApi,
  fetchPendingHandoversApi,
  lookupHandoverTargetApi,
} from '@/api/courseTeam'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { formatCourseSemester } from '@/types/course'
import {
  COURSE_HANDOVER_CONDITION_CHANGED_CODE,
  COURSE_HANDOVER_DUPLICATE_OFFERING_CODE,
  COURSE_MEMBER_CONDITION_NOT_MET_CODE,
  type HandoverTargetLookupResult,
  type PendingHandoverCourse,
} from '@/types/courseTeam'
import { COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import { isApiError } from '@/utils/request'

const items = ref<PendingHandoverCourse[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 20
const keyword = ref('')
const loading = ref(false)
const listError = ref('')
const forbiddenError = ref('')

// 当前选中的待交接课程
const selectedCourse = ref<PendingHandoverCourse | null>(null)
const lookupUsername = ref('')
const lookupLoading = ref(false)
const lookupError = ref('')
const lookupResult = ref<HandoverTargetLookupResult | null>(null)
const handoverReason = ref('')
const confirming = ref(false)
const submitting = ref(false)
const actionSuccess = ref('')
const actionError = ref('')

let requestSeq = 0
let abortController: AbortController | null = null
let unmounted = false

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

watch(lookupUsername, () => {
  lookupResult.value = null
  lookupError.value = ''
  confirming.value = false
})
const trimmedReason = computed(() => handoverReason.value.trim())
const isReasonValid = computed(
  () => trimmedReason.value.length >= 5 && trimmedReason.value.length <= 500,
)

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
}

async function loadList() {
  abortInFlight()
  const seq = ++requestSeq
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  listError.value = ''
  forbiddenError.value = ''

  try {
    const res = await fetchPendingHandoversApi(
      { pageNo: pageNo.value, pageSize, keyword: keyword.value },
      controller.signal,
    )
    if (unmounted || seq !== requestSeq) return
    items.value = res.list
    total.value = res.total
  } catch (err) {
    if (unmounted || seq !== requestSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    items.value = []
    total.value = 0
    if (isApiError(err) && err.kind === 'forbidden') {
      forbiddenError.value =
        err.message || '仅独立管理员可执行课程负责人异常交接，兼任管理员的教师无此权限。'
    } else {
      listError.value = isApiError(err)
        ? err.message || '加载待交接课程清单失败'
        : '加载待交接课程清单失败，请重试'
    }
  } finally {
    if (!unmounted && seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function openHandover(course: PendingHandoverCourse) {
  selectedCourse.value = course
  lookupUsername.value = ''
  lookupResult.value = null
  lookupError.value = ''
  handoverReason.value = ''
  confirming.value = false
  actionError.value = ''
  actionSuccess.value = ''
}

function closeHandover() {
  if (submitting.value) return
  selectedCourse.value = null
  lookupResult.value = null
  lookupError.value = ''
  handoverReason.value = ''
  confirming.value = false
  actionError.value = ''
}

async function handleLookup() {
  if (!selectedCourse.value) return
  const raw = lookupUsername.value.trim()
  lookupError.value = ''
  lookupResult.value = null
  confirming.value = false
  actionError.value = ''
  if (!raw) {
    lookupError.value = '请输入完整工号'
    return
  }

  const courseId = selectedCourse.value.courseId
  lookupLoading.value = true
  try {
    const res = await lookupHandoverTargetApi(courseId, raw)
    if (unmounted || selectedCourse.value?.courseId !== courseId) return
    lookupResult.value = res
  } catch (err) {
    if (unmounted || selectedCourse.value?.courseId !== courseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        forbiddenError.value = err.message || '无权执行异常交接操作'
        selectedCourse.value = null
        return
      }
      if (err.businessCode === COURSE_HANDOVER_CONDITION_CHANGED_CODE) {
        lookupError.value = '原负责人状态已变化，请关闭后刷新待交接清单'
      } else if (err.businessCode === COURSE_MEMBER_CONDITION_NOT_MET_CODE) {
        lookupError.value = err.message || '未找到符合条件的启用教师账号'
      } else if (err.kind === 'rate_limited') {
        lookupError.value = err.message || '查询过于频繁，请稍后再试'
      } else if (err.kind === 'service_unavailable') {
        lookupError.value = err.message || '查询限流服务暂不可用，请稍后重试'
      } else {
        lookupError.value = err.message || '匹配接管教师失败'
      }
    } else {
      lookupError.value = '匹配接管教师失败，请重试'
    }
  } finally {
    if (!unmounted) {
      lookupLoading.value = false
    }
  }
}

async function handleSubmitHandover() {
  if (!selectedCourse.value || !lookupResult.value || !isReasonValid.value || submitting.value) {
    return
  }
  const targetCourse = selectedCourse.value
  const targetTeacher = lookupResult.value
  submitting.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    const result = await executeHandoverApi(targetCourse.courseId, {
      targetUserId: targetTeacher.userId,
      reason: trimmedReason.value,
      version: targetCourse.version,
    })
    if (unmounted) return
    selectedCourse.value = null
    lookupResult.value = null
    handoverReason.value = ''
    confirming.value = false
    actionSuccess.value = `课程「${targetCourse.name}（${targetCourse.courseNo}）」已交接给「${result.newOwnerRealName}（${result.newOwnerUsername}）」，课程状态保持「${result.status === 'ARCHIVED' ? '已归档' : result.status === 'ONGOING' ? '进行中' : '筹备中'}」。`
    await loadList()
  } catch (err) {
    if (unmounted) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        forbiddenError.value = err.message || '无权执行异常交接'
        selectedCourse.value = null
        return
      }
      if (err.businessCode === COURSE_HANDOVER_DUPLICATE_OFFERING_CODE) {
        confirming.value = false
        actionError.value =
          err.message || '交接会导致目标教师重复开课冲突，原负责人关系未变更，请重选教师。'
      } else if (
        err.businessCode === COURSE_HANDOVER_CONDITION_CHANGED_CODE ||
        err.businessCode === COURSE_VERSION_CONFLICT_CODE
      ) {
        confirming.value = false
        actionError.value = err.message || '交接条件或课程版本已变化，请刷新待交接清单后重试。'
        await loadList()
      } else {
        actionError.value = err.message || '执行异常交接失败'
      }
    } else {
      actionError.value = '执行异常交接失败，请稍后重试'
    }
  } finally {
    if (!unmounted) {
      submitting.value = false
    }
  }
}

function handleSearch() {
  pageNo.value = 1
  loadList()
}

function goToPage(next: number) {
  if (next < 1 || next > totalPages.value || next === pageNo.value) return
  pageNo.value = next
  loadList()
}

onMounted(() => {
  loadList()
})

onBeforeUnmount(() => {
  unmounted = true
  requestSeq += 1
  abortInFlight()
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="handovers-view">
    <section class="flex flex-col justify-between gap-3 sm:flex-row sm:items-start">
      <div class="flex flex-col gap-1">
        <div class="flex items-center gap-2">
          <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
            课程异常交接
          </h1>
          <Badge variant="secondary">仅限独立管理员</Badge>
        </div>
        <p class="max-w-2xl text-[14px] text-[var(--ink-2)]">
          仅展示原负责人账号已被禁用的待交接课程最少标识信息。执行异常交接不授予管理员教学数据访问权，且保持已归档课程的归档状态不变。
        </p>
      </div>
      <Button size="sm" variant="ghost" :disabled="loading" @click="loadList">
        <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
        <span>刷新</span>
      </Button>
    </section>

    <Alert v-if="forbiddenError" variant="destructive" data-testid="handover-forbidden-alert">
      <ShieldAlert />
      <AlertTitle>无权访问异常交接（403）</AlertTitle>
      <AlertDescription>{{ forbiddenError }}</AlertDescription>
    </Alert>

    <template v-else>
      <Alert v-if="actionSuccess" variant="accent" data-testid="handover-success-alert">
        <ShieldCheck />
        <AlertDescription>{{ actionSuccess }}</AlertDescription>
      </Alert>

      <Alert v-if="listError" variant="destructive" data-testid="handover-list-error">
        <AlertCircle />
        <AlertDescription class="flex items-center justify-between gap-3">
          <span>{{ listError }}</span>
          <Button size="sm" variant="outline" @click="loadList">重试</Button>
        </AlertDescription>
      </Alert>

      <!-- Active handover dialog/card -->
      <Card v-if="selectedCourse" class="border-primary/40" data-testid="handover-editor-card">
        <CardHeader>
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <ArrowLeftRight class="size-4 text-primary" aria-hidden="true" />
              <CardTitle class="text-base">
                交接课程：{{ selectedCourse.name }}（{{ selectedCourse.className }}）
              </CardTitle>
              <CourseStatusBadge :status="selectedCourse.status" />
            </div>
            <Button size="sm" variant="ghost" :disabled="submitting" @click="closeHandover">
              关闭
            </Button>
          </div>
          <CardDescription>
            课程编号 {{ selectedCourse.courseNo }} ·
            {{ formatCourseSemester(selectedCourse.academicYear, selectedCourse.term) }} · 原负责人
            {{ selectedCourse.ownerRealName }}（{{ selectedCourse.ownerUsername }}，已禁用）
          </CardDescription>
        </CardHeader>
        <CardContent class="flex flex-col gap-4">
          <Alert v-if="actionError" variant="destructive" data-testid="handover-action-error">
            <AlertCircle />
            <AlertDescription>{{ actionError }}</AlertDescription>
          </Alert>

          <form class="flex flex-wrap items-center gap-2" @submit.prevent="handleLookup">
            <Input
              v-model="lookupUsername"
              placeholder="输入接管教师完整工号"
              autocomplete="off"
              class="max-w-xs"
              data-testid="handover-lookup-input"
            />
            <Button
              type="submit"
              size="sm"
              :disabled="lookupLoading"
              data-testid="handover-lookup-btn"
            >
              <Loader2 v-if="lookupLoading" class="animate-spin" />
              <Search v-else />
              <span>核对接管教师</span>
            </Button>
          </form>

          <p
            v-if="lookupError"
            class="text-xs text-destructive"
            data-testid="handover-lookup-error"
          >
            {{ lookupError }}
          </p>

          <div
            v-if="lookupResult"
            class="flex flex-col gap-3 rounded-md border border-border bg-muted/20 p-3 text-sm"
            data-testid="handover-lookup-result"
          >
            <div class="flex flex-wrap items-center gap-2">
              <span class="font-medium text-foreground">{{ lookupResult.realName }}</span>
              <span class="font-mono text-xs text-muted-foreground">{{
                lookupResult.username
              }}</span>
              <Badge v-if="lookupResult.alreadyCollaborator" variant="accent" class="text-[11px]">
                本课协作教师（优先推荐）
              </Badge>
              <Badge
                v-if="lookupResult.duplicateOfferingConflict"
                variant="destructive"
                class="text-[11px]"
              >
                存在重复开课冲突
              </Badge>
            </div>
            <p class="text-xs text-muted-foreground">
              学院：{{ lookupResult.college || '—' }} · 职称：{{
                lookupResult.professionalTitle || '—'
              }}
            </p>

            <div class="flex flex-col gap-1.5">
              <label for="handover-reason" class="text-xs font-medium text-foreground">
                交接原因（必填，5–500 字）
              </label>
              <textarea
                id="handover-reason"
                v-model="handoverReason"
                rows="3"
                maxlength="500"
                placeholder="请说明执行负责人异常交接的依据与原因"
                class="w-full rounded-md border border-input bg-background px-3 py-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring"
                data-testid="handover-reason-input"
              />
              <span class="text-[11px] text-muted-foreground">
                {{ trimmedReason.length }} / 500
              </span>
            </div>

            <div v-if="!confirming">
              <Button
                size="sm"
                :disabled="!isReasonValid || lookupResult.duplicateOfferingConflict"
                data-testid="handover-trigger-confirm-btn"
                @click="confirming = true"
              >
                发起异常交接
              </Button>
            </div>
            <div
              v-else
              class="rounded-md border border-primary/30 bg-accent/40 p-3 text-xs"
              data-testid="handover-confirm-box"
            >
              <p class="font-medium text-foreground">
                二次确认：将课程「{{ selectedCourse.name }}」交接给「{{ lookupResult.realName }}（{{
                  lookupResult.username
                }}）」？
              </p>
              <p class="mt-1 text-muted-foreground">
                原负责人将转为禁用的协作教师，后续重新启用账号也不会自动恢复负责人身份；若课程已归档则继续保持归档状态。
              </p>
              <div class="mt-3 flex items-center gap-2">
                <Button
                  size="sm"
                  :disabled="submitting || !isReasonValid"
                  data-testid="handover-confirm-submit-btn"
                  @click="handleSubmitHandover"
                >
                  <Loader2 v-if="submitting" class="animate-spin" />
                  <span>确认交接</span>
                </Button>
                <Button
                  size="sm"
                  variant="outline"
                  :disabled="submitting"
                  @click="confirming = false"
                >
                  取消
                </Button>
              </div>
            </div>
          </div>
        </CardContent>
      </Card>

      <!-- Search -->
      <div class="flex flex-wrap items-center gap-2">
        <Input
          v-model="keyword"
          placeholder="搜索课程编号、名称或原负责人"
          class="h-9 max-w-xs text-sm"
          data-testid="handover-search-input"
          @keyup.enter="handleSearch"
        />
        <Button size="sm" variant="outline" @click="handleSearch">
          <Search />
          <span>筛选</span>
        </Button>
      </div>

      <div
        v-if="loading && items.length === 0"
        class="h-36 animate-pulse rounded-xl border border-border bg-muted/40"
      />

      <Card v-else-if="items.length === 0" data-testid="handover-empty">
        <CardContent class="py-10 text-center text-sm text-muted-foreground">
          当前没有负责人已禁用的待异常交接课程
        </CardContent>
      </Card>

      <div v-else class="overflow-x-auto rounded-xl border border-border bg-card">
        <table class="w-full text-left text-sm" data-testid="handover-table">
          <thead class="bg-muted/30 text-xs text-muted-foreground">
            <tr class="border-b border-border">
              <th class="px-4 py-2.5 font-medium">课程编号</th>
              <th class="px-4 py-2.5 font-medium">课程 / 教学班</th>
              <th class="px-4 py-2.5 font-medium">学年学期</th>
              <th class="px-4 py-2.5 font-medium">课程状态</th>
              <th class="px-4 py-2.5 font-medium">原负责人（已禁用）</th>
              <th class="px-4 py-2.5 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-border">
            <tr
              v-for="row in items"
              :key="row.courseId"
              :data-testid="`handover-row-${row.courseId}`"
            >
              <td class="px-4 py-3 font-mono text-xs text-foreground">{{ row.courseNo }}</td>
              <td class="px-4 py-3">
                <div class="font-medium text-foreground">{{ row.name }}</div>
                <div class="text-xs text-muted-foreground">{{ row.className }}</div>
              </td>
              <td class="px-4 py-3 text-xs text-muted-foreground">
                {{ formatCourseSemester(row.academicYear, row.term) }}
              </td>
              <td class="px-4 py-3">
                <CourseStatusBadge :status="row.status" />
              </td>
              <td class="px-4 py-3 text-xs">
                <div class="font-medium text-foreground">{{ row.ownerRealName }}</div>
                <div class="font-mono text-muted-foreground">{{ row.ownerUsername }}</div>
              </td>
              <td class="px-4 py-3 text-right">
                <Button
                  size="sm"
                  variant="outline"
                  :data-testid="`handover-open-btn-${row.courseId}`"
                  @click="openHandover(row)"
                >
                  异常交接
                </Button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div
        v-if="totalPages > 1"
        class="flex items-center justify-between text-xs text-muted-foreground"
      >
        <span>共 {{ total }} 门待交接课程</span>
        <div class="flex items-center gap-2">
          <Button size="sm" variant="outline" :disabled="pageNo <= 1" @click="goToPage(pageNo - 1)">
            上一页
          </Button>
          <span>{{ pageNo }} / {{ totalPages }}</span>
          <Button
            size="sm"
            variant="outline"
            :disabled="pageNo >= totalPages"
            @click="goToPage(pageNo + 1)"
          >
            下一页
          </Button>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  AlertCircle,
  Loader2,
  LogOut,
  RefreshCw,
  Search,
  ShieldCheck,
  UserMinus,
  UserPlus,
} from 'lucide-vue-next'
import {
  addCollaboratorApi,
  fetchTeacherMembersApi,
  leaveCourseAsTeacherApi,
  lookupTeacherApi,
  removeCollaboratorApi,
} from '@/api/courseTeam'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import {
  COURSE_MEMBER_ALREADY_JOINED_CODE,
  COURSE_MEMBER_CONDITION_NOT_MET_CODE,
  formatTeacherJoinSource,
  formatTeacherMemberStatus,
  type MemberStatus,
  type TeacherLookupResult,
  type TeacherMemberItem,
} from '@/types/courseTeam'
import { COURSE_STATUS_NOT_ALLOWED_CODE } from '@/types/course'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
}>()

const emit = defineEmits<{
  (e: 'changed'): void
  (e: 'left'): void
}>()

const authStore = useAuthStore()
const courseContext = useCourseContextStore()

const course = computed(() => courseContext.currentCourse)
const isOwner = computed(() => course.value?.myCourseRole === 'OWNER')
const isArchived = computed(() => course.value?.status === 'ARCHIVED')
const canManageTeam = computed(() => isOwner.value && !isArchived.value)
const canLeave = computed(() => !isOwner.value && !isArchived.value)

const members = ref<TeacherMemberItem[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 20
const statusFilter = ref<MemberStatus | ''>('ACTIVE')
const keyword = ref('')
const loading = ref(false)
const listError = ref('')
const actionSuccess = ref('')
const actionError = ref('')

// 精确工号查找与添加状态
const lookupUsername = ref('')
const lookupLoading = ref(false)
const lookupError = ref('')
const lookupResult = ref<TeacherLookupResult | null>(null)
const addLoading = ref(false)

// 移除与退出确认状态
const confirmingRemoveUserId = ref<string | null>(null)
const removeLoading = ref(false)
const confirmingLeave = ref(false)
const leaveLoading = ref(false)

let requestSeq = 0
let abortController: AbortController | null = null
let unmounted = false

function abortList() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
}

async function loadMembers() {
  const targetCourseId = props.courseId.trim()
  abortList()
  if (!targetCourseId) {
    members.value = []
    total.value = 0
    return
  }

  const seq = ++requestSeq
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  listError.value = ''

  try {
    const res = await fetchTeacherMembersApi(
      targetCourseId,
      {
        pageNo: pageNo.value,
        pageSize,
        memberStatus: statusFilter.value,
        keyword: keyword.value,
      },
      controller.signal,
    )
    if (unmounted || seq !== requestSeq || props.courseId.trim() !== targetCourseId) return
    members.value = res.list
    total.value = res.total
  } catch (err) {
    if (unmounted || seq !== requestSeq || props.courseId.trim() !== targetCourseId) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    members.value = []
    total.value = 0
    listError.value = isApiError(err)
      ? err.message || '加载教师团队失败'
      : '加载教师团队失败，请重试'
  } finally {
    if (!unmounted && seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function resetTransientState() {
  lookupUsername.value = ''
  lookupResult.value = null
  lookupError.value = ''
  confirmingRemoveUserId.value = null
  confirmingLeave.value = false
  actionError.value = ''
  actionSuccess.value = ''
  pageNo.value = 1
}

watch(
  () => props.courseId,
  () => {
    resetTransientState()
    loadMembers()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  requestSeq += 1
  abortList()
})

watch(lookupUsername, () => {
  lookupResult.value = null
  lookupError.value = ''
})

function handleFilterChange() {
  confirmingRemoveUserId.value = null
  pageNo.value = 1
  loadMembers()
}

async function handleLookup() {
  const targetCourseId = props.courseId.trim()
  const raw = lookupUsername.value.trim()
  lookupError.value = ''
  lookupResult.value = null
  actionSuccess.value = ''
  actionError.value = ''

  if (!raw) {
    lookupError.value = '请输入完整工号'
    return
  }

  lookupLoading.value = true
  try {
    const result = await lookupTeacherApi(targetCourseId, raw)
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    lookupResult.value = result
  } catch (err) {
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      if (err.kind === 'rate_limited') {
        lookupError.value = err.message || '查询过于频繁，请稍后再试'
      } else if (err.kind === 'service_unavailable') {
        lookupError.value = err.message || '查询限流服务暂不可用，请稍后重试'
      } else if (err.businessCode === COURSE_MEMBER_ALREADY_JOINED_CODE) {
        lookupError.value = '该教师已是本课程有效成员，无需重复添加'
      } else if (err.businessCode === COURSE_MEMBER_CONDITION_NOT_MET_CODE) {
        lookupError.value = err.message || '未找到符合条件的启用教师账号'
      } else if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        lookupError.value = '当前课程状态不允许添加协作教师'
      } else {
        lookupError.value = err.message || '匹配教师失败'
      }
    } else {
      lookupError.value = '匹配教师失败，请重试'
    }
  } finally {
    if (!unmounted) {
      lookupLoading.value = false
    }
  }
}

async function handleConfirmAdd() {
  if (!lookupResult.value || addLoading.value) return
  const targetCourseId = props.courseId.trim()
  const target = lookupResult.value
  addLoading.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await addCollaboratorApi(targetCourseId, {
      userId: target.userId,
      username: target.username,
    })
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    lookupResult.value = null
    lookupUsername.value = ''
    actionSuccess.value = `已添加协作教师「${target.realName}（${target.username}）」。`
    emit('changed')
    await loadMembers()
    await courseContext.loadCourse(targetCourseId)
  } catch (err) {
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      if (err.businessCode === COURSE_MEMBER_CONDITION_NOT_MET_CODE) {
        lookupResult.value = null
        actionError.value = err.message || '目标教师信息已变更，请重新核对'
      } else if (err.businessCode === COURSE_MEMBER_ALREADY_JOINED_CODE) {
        lookupResult.value = null
        actionError.value = '该教师已是本课程成员'
      } else {
        actionError.value = err.message || '添加协作教师失败'
      }
    } else {
      actionError.value = '添加协作教师失败，请重试'
    }
  } finally {
    if (!unmounted) {
      addLoading.value = false
    }
  }
}

async function handleRemove(member: TeacherMemberItem) {
  if (removeLoading.value) return
  const targetCourseId = props.courseId.trim()
  removeLoading.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await removeCollaboratorApi(targetCourseId, member.userId)
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    confirmingRemoveUserId.value = null
    actionSuccess.value = `已将协作教师「${member.realName}」移出本课程，对方本课权限已立即收回。`
    emit('changed')
    await loadMembers()
    await courseContext.loadCourse(targetCourseId)
  } catch (err) {
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      actionError.value = err.message || '移除协作教师失败'
    } else {
      actionError.value = '移除协作教师失败，请重试'
    }
  } finally {
    if (!unmounted) {
      removeLoading.value = false
    }
  }
}

async function handleLeave() {
  if (leaveLoading.value) return
  const targetCourseId = props.courseId.trim()
  leaveLoading.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await leaveCourseAsTeacherApi(targetCourseId)
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    confirmingLeave.value = false
    emit('left')
  } catch (err) {
    if (unmounted || props.courseId.trim() !== targetCourseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message)
        return
      }
      actionError.value = err.message || '退出课程失败'
    } else {
      actionError.value = '退出课程失败，请重试'
    }
  } finally {
    if (!unmounted) {
      leaveLoading.value = false
    }
  }
}

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

function goToPage(next: number) {
  if (next < 1 || next > totalPages.value || next === pageNo.value) return
  confirmingRemoveUserId.value = null
  pageNo.value = next
  loadMembers()
}

function isSelf(item: TeacherMemberItem): boolean {
  return Boolean(authStore.user?.id && authStore.user.id === item.userId)
}
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="teacher-team-panel">
    <Alert v-if="actionSuccess" variant="accent" data-testid="team-success-alert">
      <ShieldCheck />
      <AlertDescription>{{ actionSuccess }}</AlertDescription>
    </Alert>

    <Alert v-if="actionError" variant="destructive" data-testid="team-error-alert">
      <AlertCircle />
      <AlertDescription>{{ actionError }}</AlertDescription>
    </Alert>

    <!-- Owner exact-ID lookup & add card -->
    <section
      v-if="canManageTeam"
      class="rounded-lg border border-border bg-muted/20 p-4"
      data-testid="teacher-lookup-section"
    >
      <div class="mb-3 flex flex-col gap-1">
        <h3 class="text-sm font-semibold text-foreground">添加协作教师</h3>
        <p class="text-xs text-muted-foreground">
          仅支持通过<strong>完整工号</strong>精确匹配已启用的教师账号（保留前导零）；不开放全平台用户浏览。允许添加兼任管理员的教师。
        </p>
      </div>

      <form
        class="flex flex-col gap-2 sm:flex-row sm:items-center"
        data-testid="teacher-lookup-form"
        @submit.prevent="handleLookup"
      >
        <Input
          v-model="lookupUsername"
          placeholder="请输入完整工号（例如 00T10002）"
          autocomplete="off"
          class="max-w-xs"
          data-testid="teacher-lookup-input"
        />
        <Button
          type="submit"
          size="sm"
          :disabled="lookupLoading"
          data-testid="teacher-lookup-submit"
        >
          <Loader2 v-if="lookupLoading" class="animate-spin" />
          <Search v-else />
          <span>精确核对</span>
        </Button>
      </form>

      <p
        v-if="lookupError"
        class="mt-2 text-xs text-destructive"
        data-testid="teacher-lookup-error"
      >
        {{ lookupError }}
      </p>

      <div
        v-if="lookupResult"
        class="mt-3 flex flex-col justify-between gap-3 rounded-md border border-primary/30 bg-background p-3 sm:flex-row sm:items-center"
        data-testid="teacher-lookup-result"
      >
        <div class="flex flex-col gap-1 text-sm">
          <div class="flex flex-wrap items-center gap-2">
            <span class="font-medium text-foreground">{{ lookupResult.realName }}</span>
            <span class="font-mono text-xs text-muted-foreground">{{ lookupResult.username }}</span>
            <Badge v-if="lookupResult.currentMemberStatus" variant="outline" class="text-[11px]">
              曾{{ formatTeacherMemberStatus(lookupResult.currentMemberStatus) }}，将重新加入
            </Badge>
          </div>
          <p class="text-xs text-muted-foreground">
            学院：{{ lookupResult.college || '—' }} · 职称：{{
              lookupResult.professionalTitle || '—'
            }}
          </p>
        </div>
        <div class="flex items-center gap-2">
          <Button
            size="sm"
            :disabled="addLoading"
            data-testid="teacher-confirm-add-btn"
            @click="handleConfirmAdd"
          >
            <Loader2 v-if="addLoading" class="animate-spin" />
            <UserPlus v-else />
            <span>确认添加</span>
          </Button>
          <Button size="sm" variant="outline" :disabled="addLoading" @click="lookupResult = null">
            取消
          </Button>
        </div>
      </div>
    </section>

    <!-- Collaborator self-leave bar -->
    <section
      v-if="canLeave"
      class="flex flex-col justify-between gap-3 rounded-lg border border-border bg-muted/20 p-4 sm:flex-row sm:items-center"
      data-testid="teacher-leave-section"
    >
      <div class="flex flex-col gap-1">
        <span class="text-sm font-medium text-foreground">协作教师主动退出</span>
        <span class="text-xs text-muted-foreground">
          退出后立即收回您在本课程的教学访问权，不影响其他课程和当前登录会话。
        </span>
      </div>
      <div v-if="!confirmingLeave">
        <Button
          size="sm"
          variant="outline"
          data-testid="teacher-leave-trigger"
          @click="confirmingLeave = true"
        >
          <LogOut />
          <span>退出教师团队</span>
        </Button>
      </div>
      <div v-else class="flex items-center gap-2" data-testid="teacher-leave-confirm">
        <Button
          size="sm"
          variant="destructive"
          :disabled="leaveLoading"
          data-testid="teacher-leave-confirm-btn"
          @click="handleLeave"
        >
          <Loader2 v-if="leaveLoading" class="animate-spin" />
          <span>确认退出</span>
        </Button>
        <Button
          size="sm"
          variant="outline"
          :disabled="leaveLoading"
          @click="confirmingLeave = false"
        >
          取消
        </Button>
      </div>
    </section>

    <!-- Toolbar -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap items-center gap-2">
        <select
          v-model="statusFilter"
          aria-label="筛选教师状态"
          class="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
          data-testid="teacher-status-filter"
          @change="handleFilterChange"
        >
          <option value="ACTIVE">在任教师</option>
          <option value="">全部记录</option>
          <option value="LEFT">已退出</option>
          <option value="REMOVED">已移除</option>
        </select>
        <Input
          v-model="keyword"
          placeholder="搜索本课教师姓名/工号"
          class="h-8 w-52 text-xs"
          data-testid="teacher-keyword-input"
          @keyup.enter="handleFilterChange"
        />
        <Button size="sm" variant="outline" class="h-8" @click="handleFilterChange">
          <Search />
          <span>筛选</span>
        </Button>
      </div>
      <Button size="sm" variant="ghost" class="h-8" :disabled="loading" @click="loadMembers">
        <RefreshCw :class="loading ? 'animate-spin' : ''" />
        <span>刷新</span>
      </Button>
    </div>

    <Alert v-if="listError" variant="destructive" data-testid="team-list-error">
      <AlertCircle />
      <AlertDescription class="flex items-center justify-between gap-3">
        <span>{{ listError }}</span>
        <Button size="sm" variant="outline" @click="loadMembers">重试</Button>
      </AlertDescription>
    </Alert>

    <div
      v-if="loading && members.length === 0"
      class="h-32 animate-pulse rounded-lg border border-border bg-muted/40"
      data-testid="team-loading"
    />

    <div
      v-else-if="members.length === 0"
      class="rounded-lg border border-border bg-muted/20 px-4 py-8 text-center text-sm text-muted-foreground"
      data-testid="team-empty"
    >
      暂无匹配的教师团队记录
    </div>

    <div v-else class="overflow-x-auto rounded-lg border border-border">
      <table class="w-full text-left text-sm" data-testid="teacher-members-table">
        <thead class="bg-muted/30 text-xs text-muted-foreground">
          <tr class="border-b border-border">
            <th class="px-4 py-2.5 font-medium">教师</th>
            <th class="px-4 py-2.5 font-medium">学院 / 职称</th>
            <th class="px-4 py-2.5 font-medium">团队身份 / 状态</th>
            <th class="px-4 py-2.5 font-medium">加入来源 / 时间</th>
            <th v-if="canManageTeam" class="px-4 py-2.5 text-right font-medium">操作</th>
          </tr>
        </thead>
        <tbody class="divide-y divide-border">
          <tr
            v-for="item in members"
            :key="item.userId"
            :data-testid="`teacher-row-${item.userId}`"
          >
            <td class="px-4 py-3">
              <div class="flex flex-col gap-0.5">
                <div class="flex items-center gap-1.5">
                  <span class="font-medium text-foreground">{{ item.realName }}</span>
                  <Badge v-if="isSelf(item)" variant="outline" class="px-1.5 py-0 text-[10px]">
                    本人
                  </Badge>
                  <Badge
                    v-if="item.userStatus === 'DISABLED'"
                    variant="destructive"
                    class="px-1.5 py-0 text-[10px]"
                  >
                    账号已禁用
                  </Badge>
                </div>
                <span class="font-mono text-xs text-muted-foreground">{{ item.username }}</span>
              </div>
            </td>
            <td class="px-4 py-3 text-xs text-muted-foreground">
              {{ item.college || '—' }} · {{ item.professionalTitle || '—' }}
            </td>
            <td class="px-4 py-3">
              <div class="flex flex-wrap items-center gap-1.5">
                <Badge :variant="item.isOwner ? 'accent' : 'outline'">
                  {{ item.isOwner ? '负责人' : '协作教师' }}
                </Badge>
                <Badge
                  :variant="item.memberStatus === 'ACTIVE' ? 'default' : 'outline'"
                  class="text-[11px]"
                >
                  {{ formatTeacherMemberStatus(item.memberStatus) }}
                </Badge>
              </div>
            </td>
            <td class="px-4 py-3 text-xs text-muted-foreground">
              <div>{{ formatTeacherJoinSource(item.joinSource) }}</div>
              <div class="font-mono text-[11px]">{{ formatDateTime(item.joinedAt) }}</div>
            </td>
            <td v-if="canManageTeam" class="px-4 py-3 text-right">
              <template v-if="!item.isOwner && item.memberStatus === 'ACTIVE'">
                <Button
                  v-if="confirmingRemoveUserId !== item.userId"
                  size="sm"
                  variant="ghost"
                  class="text-destructive hover:text-destructive"
                  :data-testid="`teacher-remove-trigger-${item.userId}`"
                  @click="confirmingRemoveUserId = item.userId"
                >
                  <UserMinus />
                  <span>移除</span>
                </Button>
                <div
                  v-else
                  class="inline-flex items-center gap-1.5"
                  :data-testid="`teacher-remove-confirm-${item.userId}`"
                >
                  <Button
                    size="sm"
                    variant="destructive"
                    :disabled="removeLoading"
                    :data-testid="`teacher-remove-submit-${item.userId}`"
                    @click="handleRemove(item)"
                  >
                    确认移除
                  </Button>
                  <Button
                    size="sm"
                    variant="outline"
                    :disabled="removeLoading"
                    @click="confirmingRemoveUserId = null"
                  >
                    取消
                  </Button>
                </div>
              </template>
              <span v-else class="text-xs text-muted-foreground">—</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div
      v-if="totalPages > 1"
      class="flex items-center justify-between text-xs text-muted-foreground"
    >
      <span>共 {{ total }} 条教师记录</span>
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
  </div>
</template>

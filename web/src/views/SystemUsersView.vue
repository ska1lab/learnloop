<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  AlertCircle,
  ChevronLeft,
  ChevronRight,
  Eye,
  KeyRound,
  Loader2,
  Pencil,
  Power,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  ShieldCheck,
  UserPlus,
  Users,
} from 'lucide-vue-next'
import { fetchSystemUserDetailApi, fetchSystemUsersApi } from '@/api/users'
import ResetPasswordDialog from '@/components/users/ResetPasswordDialog.vue'
import AssignRoleDialog from '@/components/users/AssignRoleDialog.vue'
import ToggleUserStatusDialog from '@/components/users/ToggleUserStatusDialog.vue'
import { useAuthStore } from '@/stores/auth'
import ImportUsersDialog from '@/components/users/ImportUsersDialog.vue'
import CreateUserSheet from '@/components/users/CreateUserSheet.vue'
import EditUserSheet from '@/components/users/EditUserSheet.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import UserAvatar from '@/components/profile/UserAvatar.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { usePermission } from '@/composables/usePermission'
import {
  formatRoleLabel,
  formatUserStatusLabel,
  formatUserTypeLabel,
  type RoleCode,
  type UserDetail,
  type UserStatus,
  type UserSummary,
  type UserType,
  USER_NOT_FOUND_CODE,
} from '@/types/user'
import { isApiError } from '@/utils/request'
import { formatDateTime } from '@/utils/date'

type ViewState = 'idle' | 'loading' | 'ready' | 'empty' | 'error' | 'forbidden'
type DetailState = 'idle' | 'loading' | 'ready' | 'error' | 'forbidden' | 'not_found'

const { hasPermission, isIndependentAdmin, isDualRoleTeacher, managementScopeText } =
  usePermission()

const canListUsers = computed(() => hasPermission('system:user:list'))
const canQueryUserDetail = computed(() => hasPermission('system:user:query'))
const canCreateUser = computed(() => hasPermission('system:user:create'))
const canUpdateUser = computed(() => hasPermission('system:user:update'))
const importOpen = ref(false)
const createOpen = ref(false)
const editOpen = ref(false)
const editUserId = ref('')
const editInitialDetail = ref<UserDetail | null>(null)

const auth = useAuthStore()
const resetTarget = ref<UserSummary | null>(null)
const statusTarget = ref<UserSummary | null>(null)
const roleTarget = ref<UserSummary | null>(null)

// 切换账号或重新登录后，旧会话发起的敏感操作弹窗不能交给新会话。
watch([() => auth.user?.id, () => auth.loginEpoch], () => {
  importOpen.value = false
  resetTarget.value = null
  statusTarget.value = null
  roleTarget.value = null
})

function isWithinActionScope(user: UserSummary): boolean {
  if (!auth.user?.id || auth.user.id === user.id) return false
  return (
    isIndependentAdmin.value ||
    (isDualRoleTeacher.value &&
      (user.userType === 'teacher' || user.userType === 'student') &&
      !user.roles.includes('admin'))
  )
}

function canReset(user: UserSummary) {
  return hasPermission('system:user:reset-password') && isWithinActionScope(user)
}

function canChangeStatus(user: UserSummary) {
  return hasPermission('system:user:change-status') && isWithinActionScope(user)
}

function canAssignRole(user: UserSummary) {
  return (
    isIndependentAdmin.value &&
    hasPermission('system:user:assign-role') &&
    Boolean(auth.user?.id) &&
    auth.user?.id !== user.id &&
    user.userType === 'teacher'
  )
}

function closeReset(completed: boolean) {
  const id = resetTarget.value?.id
  resetTarget.value = null
  if (completed && detailOpen.value && selectedUserId.value === id) void openDetail(id)
}

function closeStatus(completed: boolean) {
  const id = statusTarget.value?.id
  statusTarget.value = null
  if (completed) {
    void loadUsers()
    if (detailOpen.value && selectedUserId.value === id) void openDetail(id)
  }
}

function closeRole(completed: boolean) {
  const id = roleTarget.value?.id
  roleTarget.value = null
  if (completed) {
    void loadUsers()
    if (detailOpen.value && selectedUserId.value === id) void openDetail(id)
  }
}

function handleUserCreated() {
  pageNo.value = 1
  void loadUsers()
}

function openEditFromRow(userId: string) {
  if (!canUpdateUser.value || !canQueryUserDetail.value) return
  editUserId.value = userId
  editInitialDetail.value = null
  editOpen.value = true
}

function openEditFromDetail() {
  if (!canUpdateUser.value || !activeDetail.value) return
  editUserId.value = activeDetail.value.id
  editInitialDetail.value = activeDetail.value
  editOpen.value = true
}

function handleUserUpdated(userId: string) {
  void loadUsers()
  if (detailOpen.value && selectedUserId.value === userId) {
    void openDetail(userId)
  }
}

const userTypeOptions = computed<Array<{ value: UserType; label: string }>>(() => {
  const base: Array<{ value: UserType; label: string }> = [
    { value: 'student', label: '学生' },
    { value: 'teacher', label: '教师' },
  ]
  if (isIndependentAdmin.value) {
    base.push({ value: 'admin', label: '管理人员' })
  }
  return base
})

const roleOptions = computed<Array<{ value: RoleCode; label: string }>>(() => {
  const base: Array<{ value: RoleCode; label: string }> = [
    { value: 'student', label: '学生' },
    { value: 'teacher', label: '教师' },
  ]
  if (isIndependentAdmin.value) {
    base.push({ value: 'admin', label: '管理员' })
  }
  return base
})

const filters = reactive<FilterFormState>({
  keyword: '',
  userType: '',
  status: '',
  roleCode: '',
  college: '',
  major: '',
  grade: '',
  className: '',
  professionalTitle: '',
})

const appliedFilters = reactive<FilterFormState>({
  keyword: '',
  userType: '',
  status: '',
  roleCode: '',
  college: '',
  major: '',
  grade: '',
  className: '',
  professionalTitle: '',
})

type FilterFormState = {
  keyword: string
  userType: UserType | ''
  status: UserStatus | ''
  roleCode: RoleCode | ''
  college: string
  major: string
  grade: string
  className: string
  professionalTitle: string
}

const pageNo = ref(1)
const pageSize = ref(10)
const total = ref(0)
const rows = ref<UserSummary[]>([])
const viewState = ref<ViewState>('idle')
const errorMessage = ref('')
let listRequestSeq = 0

const detailOpen = ref(false)
const detailState = ref<DetailState>('idle')
const detailError = ref('')
const activeDetail = ref<UserDetail | null>(null)
const selectedUserId = ref<string>('')
let detailRequestSeq = 0

const hasActiveFilters = computed(() =>
  Boolean(
    appliedFilters.keyword.trim() ||
    appliedFilters.userType ||
    appliedFilters.status ||
    appliedFilters.roleCode ||
    appliedFilters.college.trim() ||
    appliedFilters.major.trim() ||
    appliedFilters.grade.trim() ||
    appliedFilters.className.trim() ||
    appliedFilters.professionalTitle.trim(),
  ),
)

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))

function formatProfileSummary(user: UserSummary): string {
  const parts: string[] = []
  if (user.college) parts.push(user.college)
  if (user.userType === 'student' && user.studentProfile) {
    const { major, grade, className } = user.studentProfile
    const stu = [major, grade ? `${grade}级` : null, className].filter(Boolean).join(' · ')
    if (stu) parts.push(stu)
  } else if (user.userType === 'teacher' && user.teacherProfile?.professionalTitle) {
    parts.push(user.teacherProfile.professionalTitle)
  }
  return parts.length > 0 ? parts.join(' / ') : '—'
}

function initialChar(user: { realName?: string; username?: string }): string {
  const source = (user.realName || user.username || 'U').trim()
  return source.slice(0, 1).toUpperCase()
}

function onAvatarUpdated(url: string) {
  if (activeDetail.value) activeDetail.value.avatarUrl = url
  void loadUsers()
}

async function loadUsers() {
  if (!canListUsers.value) {
    rows.value = []
    total.value = 0
    viewState.value = 'forbidden'
    errorMessage.value = '当前账号缺少用户列表查询权限（system:user:list），登录会话仍保持有效。'
    return
  }

  const seq = ++listRequestSeq
  viewState.value = 'loading'
  errorMessage.value = ''

  try {
    const res = await fetchSystemUsersApi({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      keyword: appliedFilters.keyword,
      userType: appliedFilters.userType,
      status: appliedFilters.status,
      roleCode: appliedFilters.roleCode,
      college: appliedFilters.college,
      major: appliedFilters.major,
      grade: appliedFilters.grade,
      className: appliedFilters.className,
      professionalTitle: appliedFilters.professionalTitle,
    })
    if (seq !== listRequestSeq) return

    rows.value = res.list
    total.value = res.total
    viewState.value = res.list.length > 0 ? 'ready' : 'empty'
  } catch (err) {
    if (seq !== listRequestSeq) return
    rows.value = []
    total.value = 0

    if (isApiError(err) && err.kind === 'forbidden') {
      viewState.value = 'forbidden'
      errorMessage.value = err.message || '无权访问用户列表，您的当前登录会话仍保持有效。'
      return
    }
    viewState.value = 'error'
    errorMessage.value =
      err instanceof Error && err.message ? err.message : '加载用户列表失败，请稍后重试'
  }
}

function handleSearch() {
  Object.assign(appliedFilters, filters)
  pageNo.value = 1
  void loadUsers()
}

function handleReset() {
  const empty: FilterFormState = {
    keyword: '',
    userType: '',
    status: '',
    roleCode: '',
    college: '',
    major: '',
    grade: '',
    className: '',
    professionalTitle: '',
  }
  Object.assign(filters, empty)
  Object.assign(appliedFilters, empty)
  pageNo.value = 1
  void loadUsers()
}

function handlePageSizeChange(event: Event) {
  const next = Number((event.target as HTMLSelectElement).value)
  if (!Number.isFinite(next) || next <= 0) return
  pageSize.value = next
  pageNo.value = 1
  void loadUsers()
}

function goPrevPage() {
  if (pageNo.value <= 1 || viewState.value === 'loading') return
  pageNo.value -= 1
  void loadUsers()
}

function goNextPage() {
  if (pageNo.value >= totalPages.value || viewState.value === 'loading') return
  pageNo.value += 1
  void loadUsers()
}

async function openDetail(userId: string) {
  if (!canQueryUserDetail.value) return
  selectedUserId.value = userId
  detailOpen.value = true
  activeDetail.value = null
  detailError.value = ''
  detailState.value = 'loading'

  const seq = ++detailRequestSeq
  try {
    const detail = await fetchSystemUserDetailApi(userId)
    if (seq !== detailRequestSeq) return
    activeDetail.value = detail
    detailState.value = 'ready'
  } catch (err) {
    if (seq !== detailRequestSeq) return
    if (isApiError(err) && err.kind === 'forbidden') {
      detailState.value = 'forbidden'
      detailError.value = err.message || '目标账号超出当前管理范围，当前登录会话仍保持有效。'
      return
    }
    if (isApiError(err) && err.businessCode === USER_NOT_FOUND_CODE) {
      detailState.value = 'not_found'
      detailError.value = err.message || '用户不存在或已移除。'
      return
    }
    detailState.value = 'error'
    detailError.value =
      err instanceof Error && err.message ? err.message : '加载用户详情失败，请稍后重试'
  }
}

onMounted(() => {
  void loadUsers()
})
</script>

<template>
  <div class="flex flex-col gap-6">
    <!-- Page Header -->
    <section class="flex flex-col justify-between gap-4 sm:flex-row sm:items-start">
      <div class="flex flex-col gap-1">
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
            用户与角色
          </h1>
          <Badge variant="secondary">管理范围：{{ managementScopeText }}</Badge>
        </div>
        <p class="max-w-2xl text-[14px] text-[var(--ink-2)]">
          按登录名、姓名、身份、状态、角色与教学资料筛选平台账号并查看授权范围内的用户详情。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <Button variant="ghost" size="sm" :disabled="viewState === 'loading'" @click="loadUsers">
          <RefreshCw :class="viewState === 'loading' ? 'animate-spin' : ''" :stroke-width="1.5" />
          <span>刷新列表</span>
        </Button>
        <Button
          v-if="hasPermission('system:user:import')"
          size="sm"
          variant="outline"
          data-testid="open-import"
          @click="importOpen = true"
          >批量导入</Button
        >
        <Button
          v-if="canCreateUser"
          size="sm"
          data-testid="open-create-user-btn"
          @click="createOpen = true"
        >
          <UserPlus />
          <span>创建用户</span>
        </Button>
      </div>
    </section>

    <!-- Forbidden State (preserves session, C09) -->
    <Card v-if="viewState === 'forbidden'" class="max-w-2xl" data-testid="users-forbidden-state">
      <CardHeader>
        <div
          class="flex size-10 items-center justify-center rounded-lg bg-destructive/12 text-destructive"
        >
          <ShieldAlert class="size-5" aria-hidden="true" />
        </div>
        <CardTitle class="mt-2 text-base">无权访问用户管理列表</CardTitle>
        <CardDescription>
          {{ errorMessage || '您没有访问此资源的权限，当前登录会话保持有效。' }}
        </CardDescription>
      </CardHeader>
      <CardContent>
        <Badge variant="destructive" class="font-mono">HTTP 403 · 会话保留</Badge>
      </CardContent>
    </Card>

    <template v-else>
      <!-- Filters Card -->
      <Card>
        <CardHeader class="pb-3">
          <CardTitle class="text-base">筛选条件</CardTitle>
          <CardDescription>
            服务端先执行管理范围隔离再统计总数与分页；兼任管理员的教师不会看到管理员账号。
          </CardDescription>
        </CardHeader>
        <CardContent>
          <form class="flex flex-col gap-4" @submit.prevent="handleSearch">
            <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              <div class="flex flex-col gap-1.5">
                <Label for="filter-keyword">关键词（登录名 / 姓名）</Label>
                <Input
                  id="filter-keyword"
                  v-model="filters.keyword"
                  placeholder="输入登录名或真实姓名"
                />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-user-type">业务身份</Label>
                <select
                  id="filter-user-type"
                  v-model="filters.userType"
                  data-testid="filter-user-type"
                  class="flex h-[38px] w-full rounded-[8px] border border-border bg-card px-3 py-1 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
                >
                  <option value="">全部身份</option>
                  <option v-for="opt in userTypeOptions" :key="opt.value" :value="opt.value">
                    {{ opt.label }}
                  </option>
                </select>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-status">账号状态</Label>
                <select
                  id="filter-status"
                  v-model="filters.status"
                  class="flex h-[38px] w-full rounded-[8px] border border-border bg-card px-3 py-1 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
                >
                  <option value="">全部状态</option>
                  <option value="ENABLED">启用</option>
                  <option value="DISABLED">禁用</option>
                </select>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-role-code">系统角色</Label>
                <select
                  id="filter-role-code"
                  v-model="filters.roleCode"
                  data-testid="filter-role-code"
                  class="flex h-[38px] w-full rounded-[8px] border border-border bg-card px-3 py-1 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
                >
                  <option value="">全部角色</option>
                  <option v-for="opt in roleOptions" :key="opt.value" :value="opt.value">
                    {{ opt.label }}
                  </option>
                </select>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-college">学院</Label>
                <Input id="filter-college" v-model="filters.college" placeholder="如：计算机学院" />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-major">专业（学生）</Label>
                <Input id="filter-major" v-model="filters.major" placeholder="如：软件工程" />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-grade">年级（学生）</Label>
                <Input id="filter-grade" v-model="filters.grade" placeholder="如：2023" />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-class-name">行政班级（学生）</Label>
                <Input id="filter-class-name" v-model="filters.className" placeholder="如：一班" />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="filter-title">职称（教师）</Label>
                <Input
                  id="filter-title"
                  v-model="filters.professionalTitle"
                  placeholder="如：副教授"
                />
              </div>
            </div>

            <div class="flex flex-wrap items-center justify-end gap-2">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                :disabled="viewState === 'loading'"
                @click="handleReset"
              >
                <RotateCcw />
                <span>重置</span>
              </Button>
              <Button type="submit" variant="outline" size="sm" :disabled="viewState === 'loading'">
                <Search />
                <span>查询</span>
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <!-- Error Alert -->
      <Alert v-if="viewState === 'error'" variant="destructive" data-testid="users-error-state">
        <AlertCircle />
        <AlertTitle>加载失败</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
          <span>{{ errorMessage }}</span>
          <Button variant="outline" size="sm" @click="loadUsers">重新加载</Button>
        </AlertDescription>
      </Alert>

      <!-- Result Table Card -->
      <Card v-if="viewState !== 'error'" data-testid="users-table-card">
        <CardHeader class="flex flex-row items-center justify-between gap-2 pb-3">
          <div class="flex items-center gap-2">
            <Users class="size-4 text-primary" aria-hidden="true" />
            <CardTitle class="text-base">用户列表</CardTitle>
          </div>
          <span class="text-xs text-muted-foreground" data-testid="users-total">
            共 {{ total }} 条记录
          </span>
        </CardHeader>

        <CardContent class="p-0">
          <!-- Loading State -->
          <div
            v-if="viewState === 'loading'"
            class="flex flex-col items-center justify-center gap-2 px-6 py-14 text-sm text-muted-foreground"
            data-testid="users-loading-state"
          >
            <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
            <span>正在加载用户数据...</span>
          </div>

          <!-- Empty State -->
          <div
            v-else-if="viewState === 'empty'"
            class="flex flex-col items-center justify-center gap-3 px-6 py-14 text-center"
            data-testid="users-empty-state"
          >
            <div class="flex size-10 items-center justify-center rounded-lg bg-muted">
              <Users class="size-5 text-muted-foreground" aria-hidden="true" />
            </div>
            <div class="flex flex-col gap-1">
              <p class="text-sm font-medium text-foreground">暂无匹配的用户账号</p>
              <p class="text-xs text-muted-foreground">
                {{
                  hasActiveFilters
                    ? '当前筛选条件下未找到符合管理范围的账号，可调整或重置筛选条件。'
                    : '当前管理范围内暂无可展示的用户记录。'
                }}
              </p>
            </div>
            <Button v-if="hasActiveFilters" variant="outline" size="sm" @click="handleReset">
              重置筛选条件
            </Button>
          </div>

          <!-- Data Table -->
          <div v-else-if="viewState === 'ready'" class="overflow-x-auto">
            <table class="w-full border-collapse text-left text-sm">
              <thead>
                <tr class="border-y border-border bg-muted/40 text-xs text-muted-foreground">
                  <th class="px-4 py-2.5 font-medium">用户</th>
                  <th class="px-4 py-2.5 font-medium">业务身份</th>
                  <th class="px-4 py-2.5 font-medium">系统角色</th>
                  <th class="px-4 py-2.5 font-medium">状态</th>
                  <th class="px-4 py-2.5 font-medium">学院与教学资料</th>
                  <th class="px-4 py-2.5 font-medium">最近登录</th>
                  <th class="px-4 py-2.5 text-right font-medium">操作</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-border">
                <tr
                  v-for="user in rows"
                  :key="user.id"
                  class="transition-colors hover:bg-muted/30"
                  :data-testid="`user-row-${user.username}`"
                >
                  <td class="px-4 py-3">
                    <div class="flex items-center gap-2.5">
                      <UserAvatar
                        size="size-8"
                        :url="canQueryUserDetail ? user.avatarUrl : null"
                        :initial="initialChar(user)"
                      />
                      <div class="min-w-0">
                        <div class="truncate font-medium text-foreground">{{ user.realName }}</div>
                        <div class="truncate font-mono text-xs text-muted-foreground">
                          {{ user.username }}
                        </div>
                      </div>
                    </div>
                  </td>
                  <td class="px-4 py-3 whitespace-nowrap text-foreground">
                    {{ formatUserTypeLabel(user.userType) }}
                  </td>
                  <td class="px-4 py-3">
                    <div class="flex flex-wrap gap-1">
                      <Badge
                        v-for="role in user.roles"
                        :key="role"
                        :variant="role === 'admin' ? 'track' : 'secondary'"
                      >
                        {{ formatRoleLabel(role) }}
                      </Badge>
                    </div>
                  </td>
                  <td class="px-4 py-3 whitespace-nowrap">
                    <Badge :variant="user.status === 'ENABLED' ? 'ok' : 'bad'">
                      {{ formatUserStatusLabel(user.status) }}
                    </Badge>
                  </td>
                  <td class="max-w-xs truncate px-4 py-3 text-muted-foreground">
                    {{ formatProfileSummary(user) }}
                  </td>
                  <td class="px-4 py-3 whitespace-nowrap font-mono text-xs text-muted-foreground">
                    {{ formatDateTime(user.lastLoginAt) }}
                  </td>
                  <td class="px-4 py-3 text-right whitespace-nowrap">
                    <div class="inline-flex items-center justify-end gap-1">
                      <Button
                        v-if="canAssignRole(user)"
                        variant="ghost"
                        size="sm"
                        :data-testid="`assign-role-${user.id}`"
                        @click="roleTarget = user"
                      >
                        <ShieldCheck />
                        <span>分配角色</span>
                      </Button>
                      <Button
                        v-if="canChangeStatus(user)"
                        variant="ghost"
                        size="sm"
                        :data-testid="`toggle-status-${user.id}`"
                        @click="statusTarget = user"
                      >
                        <Power />
                        <span>{{ user.status === 'ENABLED' ? '禁用' : '启用' }}</span>
                      </Button>
                      <Button
                        v-if="canReset(user)"
                        variant="ghost"
                        size="sm"
                        :data-testid="`reset-password-${user.id}`"
                        @click="resetTarget = user"
                      >
                        <KeyRound />重置密码
                      </Button>
                      <Button
                        v-if="canUpdateUser && canQueryUserDetail"
                        variant="ghost"
                        size="sm"
                        :data-testid="`edit-user-${user.id}`"
                        @click="openEditFromRow(user.id)"
                      >
                        <Pencil />
                        <span>编辑资料</span>
                      </Button>
                      <Button
                        v-if="canQueryUserDetail"
                        variant="ghost"
                        size="sm"
                        :data-testid="`view-detail-${user.id}`"
                        @click="openDetail(user.id)"
                      >
                        <Eye />
                        <span>查看详情</span>
                      </Button>
                      <span v-if="!canQueryUserDetail" class="text-xs text-muted-foreground">
                        无详情权限
                      </span>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </CardContent>

        <CardFooter
          v-if="total > 0 || viewState === 'ready'"
          class="flex flex-wrap items-center justify-between gap-3 border-t border-border py-3 text-xs text-muted-foreground"
        >
          <div class="flex items-center gap-2">
            <span>每页</span>
            <select
              :value="pageSize"
              aria-label="每页条数"
              class="h-8 rounded-md border border-input bg-transparent px-2 text-xs text-foreground outline-none focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/50"
              @change="handlePageSizeChange"
            >
              <option :value="10">10 条</option>
              <option :value="20">20 条</option>
              <option :value="50">50 条</option>
            </select>
            <span>共 {{ total }} 条</span>
          </div>

          <div class="flex items-center gap-2">
            <span>第 {{ pageNo }} / {{ totalPages }} 页</span>
            <Button
              variant="outline"
              size="icon-sm"
              aria-label="上一页"
              :disabled="pageNo <= 1 || viewState === 'loading'"
              @click="goPrevPage"
            >
              <ChevronLeft />
            </Button>
            <Button
              variant="outline"
              size="icon-sm"
              aria-label="下一页"
              :disabled="pageNo >= totalPages || viewState === 'loading'"
              @click="goNextPage"
            >
              <ChevronRight />
            </Button>
          </div>
        </CardFooter>
      </Card>
    </template>

    <ImportUsersDialog
      v-if="importOpen && hasPermission('system:user:import')"
      @close="importOpen = false"
      @imported="loadUsers"
    />
    <CreateUserSheet
      v-model:open="createOpen"
      :can-create-admin="isIndependentAdmin"
      @created="handleUserCreated"
    />

    <EditUserSheet
      v-model:open="editOpen"
      :user-id="editUserId"
      :initial-detail="editInitialDetail"
      @updated="handleUserUpdated"
    />

    <!-- User Detail Drawer -->
    <Sheet v-model:open="detailOpen">
      <SheetContent
        side="right"
        close-label="关闭详情"
        class="w-full max-w-lg bg-background text-foreground"
      >
        <div class="flex h-full flex-col">
          <div class="border-b border-border px-6 py-4 pr-12">
            <SheetTitle class="text-base font-semibold text-foreground">用户详情</SheetTitle>
            <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
              仅展示当前管理范围内的账号信息，不包含密码哈希与令牌凭据。
            </SheetDescription>
          </div>

          <div class="flex-1 overflow-y-auto px-6 py-5">
            <div
              v-if="detailState === 'loading'"
              class="flex flex-col items-center justify-center gap-2 py-12 text-sm text-muted-foreground"
            >
              <Loader2 class="size-5 animate-spin text-primary" aria-hidden="true" />
              <span>正在加载用户详情...</span>
            </div>

            <Alert
              v-else-if="detailState === 'forbidden'"
              variant="destructive"
              data-testid="detail-forbidden-state"
            >
              <ShieldAlert />
              <AlertTitle>无权查看该用户（403）</AlertTitle>
              <AlertDescription>{{ detailError }}</AlertDescription>
            </Alert>

            <Alert v-else-if="detailState === 'not_found'" variant="destructive">
              <AlertCircle />
              <AlertTitle>用户不存在</AlertTitle>
              <AlertDescription>{{ detailError }}</AlertDescription>
            </Alert>

            <Alert v-else-if="detailState === 'error'" variant="destructive">
              <AlertCircle />
              <AlertTitle>加载详情失败</AlertTitle>
              <AlertDescription class="flex flex-col gap-2">
                <span>{{ detailError }}</span>
                <Button
                  v-if="selectedUserId"
                  variant="outline"
                  size="sm"
                  class="w-fit"
                  @click="openDetail(selectedUserId)"
                >
                  重试
                </Button>
              </AlertDescription>
            </Alert>

            <div v-else-if="detailState === 'ready' && activeDetail" class="flex flex-col gap-5">
              <div class="flex items-center gap-3">
                <UserAvatar
                  :key="activeDetail.id"
                  size="size-11"
                  :url="activeDetail.avatarUrl"
                  :initial="initialChar(activeDetail)"
                  :managed-id="activeDetail.id"
                  :editable="canUpdateUser && isWithinActionScope(activeDetail)"
                  @uploaded="onAvatarUpdated"
                />
                <div class="min-w-0 flex-1">
                  <div class="flex flex-wrap items-center gap-2">
                    <span class="truncate text-base font-semibold text-foreground">
                      {{ activeDetail.realName }}
                    </span>
                    <Badge :variant="activeDetail.status === 'ENABLED' ? 'accent' : 'destructive'">
                      {{ formatUserStatusLabel(activeDetail.status) }}
                    </Badge>
                  </div>
                  <p class="font-mono text-xs text-muted-foreground">
                    {{ activeDetail.username }} · ID {{ activeDetail.id }}
                  </p>
                </div>
              </div>
              <div class="flex flex-wrap gap-2">
                <Button
                  v-if="canAssignRole(activeDetail)"
                  variant="outline"
                  size="sm"
                  data-testid="detail-assign-role"
                  @click="roleTarget = activeDetail"
                >
                  <ShieldCheck />
                  <span>分配角色</span>
                </Button>
                <Button
                  v-if="canChangeStatus(activeDetail)"
                  variant="outline"
                  size="sm"
                  data-testid="detail-toggle-status"
                  @click="statusTarget = activeDetail"
                >
                  <Power />
                  <span>{{ activeDetail.status === 'ENABLED' ? '禁用账号' : '启用账号' }}</span>
                </Button>
                <Button
                  v-if="canReset(activeDetail)"
                  variant="outline"
                  size="sm"
                  data-testid="detail-reset-password"
                  @click="resetTarget = activeDetail"
                >
                  <KeyRound />重置密码
                </Button>
                <Button
                  v-if="canUpdateUser"
                  variant="outline"
                  size="sm"
                  data-testid="detail-edit-user-btn"
                  @click="openEditFromDetail"
                >
                  <Pencil />
                  <span>编辑资料</span>
                </Button>
              </div>

              <Separator />

              <dl class="grid grid-cols-1 gap-3 text-sm sm:grid-cols-2">
                <div>
                  <dt class="text-xs text-muted-foreground">业务身份</dt>
                  <dd class="mt-0.5 font-medium text-foreground">
                    {{ formatUserTypeLabel(activeDetail.userType) }}
                  </dd>
                </div>
                <div>
                  <dt class="text-xs text-muted-foreground">系统角色</dt>
                  <dd class="mt-1 flex flex-wrap gap-1">
                    <Badge
                      v-for="role in activeDetail.roles"
                      :key="role"
                      :variant="role === 'admin' ? 'accent' : 'outline'"
                      class="px-1.5 py-0 text-[11px]"
                    >
                      {{ formatRoleLabel(role) }}
                    </Badge>
                  </dd>
                </div>
                <div>
                  <dt class="text-xs text-muted-foreground">学院</dt>
                  <dd class="mt-0.5 text-foreground">{{ activeDetail.college || '—' }}</dd>
                </div>
                <div>
                  <dt class="text-xs text-muted-foreground">须修改密码</dt>
                  <dd class="mt-0.5 text-foreground">
                    {{ activeDetail.mustChangePassword ? '是（首次/重置后）' : '否' }}
                  </dd>
                </div>
                <div>
                  <dt class="text-xs text-muted-foreground">手机号</dt>
                  <dd class="mt-0.5 font-mono text-xs text-foreground">
                    {{ activeDetail.mobile || '—' }}
                  </dd>
                </div>
                <div>
                  <dt class="text-xs text-muted-foreground">邮箱</dt>
                  <dd class="mt-0.5 break-all text-foreground">{{ activeDetail.email || '—' }}</dd>
                </div>
              </dl>

              <template v-if="activeDetail.userType === 'student'">
                <Separator />
                <div class="flex flex-col gap-2">
                  <h3 class="text-xs font-semibold text-muted-foreground">学生扩展资料</h3>
                  <dl class="grid grid-cols-1 gap-3 text-sm sm:grid-cols-3">
                    <div>
                      <dt class="text-xs text-muted-foreground">专业</dt>
                      <dd class="mt-0.5 text-foreground">
                        {{ activeDetail.studentProfile?.major || '—' }}
                      </dd>
                    </div>
                    <div>
                      <dt class="text-xs text-muted-foreground">年级</dt>
                      <dd class="mt-0.5 text-foreground">
                        {{ activeDetail.studentProfile?.grade || '—' }}
                      </dd>
                    </div>
                    <div>
                      <dt class="text-xs text-muted-foreground">行政班级</dt>
                      <dd class="mt-0.5 text-foreground">
                        {{ activeDetail.studentProfile?.className || '—' }}
                      </dd>
                    </div>
                  </dl>
                </div>
              </template>

              <template v-if="activeDetail.userType === 'teacher'">
                <Separator />
                <div class="flex flex-col gap-2">
                  <h3 class="text-xs font-semibold text-muted-foreground">教师扩展资料</h3>
                  <p class="text-sm text-foreground">
                    职称：{{ activeDetail.teacherProfile?.professionalTitle || '—' }}
                  </p>
                </div>
              </template>

              <Separator />

              <dl class="grid grid-cols-1 gap-3 text-xs sm:grid-cols-2">
                <div>
                  <dt class="text-muted-foreground">创建时间</dt>
                  <dd class="mt-0.5 font-mono text-foreground">
                    {{ formatDateTime(activeDetail.createTime) }}
                  </dd>
                </div>
                <div>
                  <dt class="text-muted-foreground">最近登录</dt>
                  <dd class="mt-0.5 font-mono text-foreground">
                    {{ formatDateTime(activeDetail.lastLoginAt) }}
                  </dd>
                </div>
                <div>
                  <dt class="text-muted-foreground">最近改密</dt>
                  <dd class="mt-0.5 font-mono text-foreground">
                    {{ formatDateTime(activeDetail.passwordChangedAt) }}
                  </dd>
                </div>
                <div>
                  <dt class="text-muted-foreground">最近更新</dt>
                  <dd class="mt-0.5 font-mono text-foreground">
                    {{ formatDateTime(activeDetail.updateTime) }}
                  </dd>
                </div>
              </dl>

              <div class="rounded-lg border border-border bg-muted/40 p-3">
                <p class="text-xs font-medium text-muted-foreground">管理员备注</p>
                <p
                  class="mt-1 whitespace-pre-wrap text-sm text-foreground"
                  data-testid="detail-remark"
                >
                  {{ activeDetail.remark || '暂无备注' }}
                </p>
              </div>
            </div>
          </div>
        </div>
      </SheetContent>
    </Sheet>
    <ResetPasswordDialog
      v-if="resetTarget && canReset(resetTarget)"
      :target="resetTarget"
      @close="closeReset"
    />
    <ToggleUserStatusDialog
      v-if="statusTarget && canChangeStatus(statusTarget)"
      :target="statusTarget"
      @close="closeStatus"
    />
    <AssignRoleDialog
      v-if="roleTarget && canAssignRole(roleTarget)"
      :target="roleTarget"
      @close="closeRole"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import {
  AlertCircle,
  Download,
  KeyRound,
  Loader2,
  RefreshCw,
  RotateCcw,
  Search,
  Upload,
  UserMinus,
  UserPlus,
} from 'lucide-vue-next'
import {
  addOrRestoreCourseStudentApi,
  buildStudentImportFailureWorkbook,
  downloadStudentImportTemplateApi,
  fetchStudentMembersApi,
  importCourseStudentsApi,
  lookupCourseStudentApi,
  removeCourseStudentApi,
} from '@/api/courseStudents'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import CourseInvitationDialog from '@/components/courses/CourseInvitationDialog.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import {
  COURSE_STUDENT_IMPORT_MAX_BYTES,
  MEMBER_STATUS_OPTIONS,
  formatJoinSource,
  formatMemberStatus,
  type CourseMemberItem,
  type CourseMemberLookupResult,
  type CourseMemberStatus,
  type CourseStudentImportResult,
} from '@/types/courseStudents'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'
import { saveWorkbook } from '@/utils/userCredentialsWorkbook'

const props = defineProps<{
  courseId: string
  courseName: string
  className: string
  courseStatus: 'PREPARING' | 'ONGOING' | 'ARCHIVED'
}>()

const emit = defineEmits<{
  changed: []
  forbidden: [message: string]
}>()

const PAGE_SIZE = 10

const keyword = ref('')
const classNameFilter = ref('')
const statusFilter = ref<CourseMemberStatus | ''>('')
const pageNo = ref(1)
const rows = ref<CourseMemberItem[]>([])
const total = ref(0)
const loading = ref(false)
const listError = ref('')
const actionSuccess = ref('')
const actionError = ref('')

// Single add dialog state
const addOpen = ref(false)
const lookupUsername = ref('')
const lookupBusy = ref(false)
const lookupError = ref('')
const lookupCandidate = ref<CourseMemberLookupResult | null>(null)
const restoreConfirmed = ref(false)
const addBusy = ref(false)

// Remove dialog state
const removingTarget = ref<CourseMemberItem | null>(null)
const removeBusy = ref(false)

// Explicit row restore dialog state
const restoringTarget = ref<CourseMemberItem | null>(null)
const restoreBusy = ref(false)

// Batch import dialog state
const importOpen = ref(false)
const importPicker = ref<HTMLInputElement>()
const importFile = ref<File | null>(null)
const importBusy = ref(false)
const importError = ref('')
const importResult = ref<CourseStudentImportResult | null>(null)
const downloadBusy = ref(false)

// Invitation code dialog state
const invitationOpen = ref(false)

let listSeq = 0
let listAbort: AbortController | null = null
let activeCourseToken = 0

const isReadOnly = computed(() => props.courseStatus === 'ARCHIVED')
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))

function resetAllForCourseSwitch() {
  activeCourseToken += 1
  listSeq += 1
  if (listAbort) {
    listAbort.abort()
    listAbort = null
  }
  keyword.value = ''
  classNameFilter.value = ''
  statusFilter.value = ''
  pageNo.value = 1
  rows.value = []
  total.value = 0
  loading.value = false
  listError.value = ''
  actionSuccess.value = ''
  actionError.value = ''
  addOpen.value = false
  lookupUsername.value = ''
  lookupError.value = ''
  lookupCandidate.value = null
  restoreConfirmed.value = false
  lookupBusy.value = false
  addBusy.value = false
  removingTarget.value = null
  removeBusy.value = false
  restoringTarget.value = null
  restoreBusy.value = false
  importOpen.value = false
  importFile.value = null
  importError.value = ''
  importResult.value = null
  importBusy.value = false
  downloadBusy.value = false
  invitationOpen.value = false
  if (importPicker.value) {
    importPicker.value.value = ''
  }
}

async function loadStudents() {
  const courseId = props.courseId.trim()
  if (!courseId) return
  if (listAbort) {
    listAbort.abort()
  }
  const controller = new AbortController()
  listAbort = controller
  const seq = ++listSeq
  const courseToken = activeCourseToken
  loading.value = true
  listError.value = ''

  try {
    const res = await fetchStudentMembersApi(
      courseId,
      {
        pageNo: pageNo.value,
        pageSize: PAGE_SIZE,
        memberStatus: statusFilter.value,
        className: classNameFilter.value,
        keyword: keyword.value,
      },
      controller.signal,
    )
    if (seq !== listSeq || courseToken !== activeCourseToken) return
    rows.value = res.list
    total.value = res.total
  } catch (err) {
    if (seq !== listSeq || courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'canceled') return
    rows.value = []
    total.value = 0
    if (isApiError(err) && err.kind === 'forbidden') {
      emit('forbidden', err.message || '无权访问该课程学生名单')
      return
    }
    listError.value =
      err instanceof Error && err.message ? err.message : '加载学生名单失败，请稍后重试'
  } finally {
    if (seq === listSeq && courseToken === activeCourseToken) {
      loading.value = false
      if (listAbort === controller) {
        listAbort = null
      }
    }
  }
}

function handleSearch() {
  pageNo.value = 1
  void loadStudents()
}

function handleResetFilters() {
  keyword.value = ''
  classNameFilter.value = ''
  statusFilter.value = ''
  pageNo.value = 1
  void loadStudents()
}

function changePage(next: number) {
  if (next < 1 || next > totalPages.value || next === pageNo.value) return
  pageNo.value = next
  void loadStudents()
}

function statusBadgeVariant(status: CourseMemberStatus) {
  if (status === 'ACTIVE') return 'accent' as const
  if (status === 'REMOVED') return 'destructive' as const
  return 'outline' as const
}

// ---------- Single add / lookup ----------
function openAddDialog() {
  if (isReadOnly.value) return
  lookupUsername.value = ''
  lookupError.value = ''
  lookupCandidate.value = null
  restoreConfirmed.value = false
  addOpen.value = true
}

function closeAddDialog() {
  if (lookupBusy.value || addBusy.value) return
  addOpen.value = false
  lookupCandidate.value = null
  lookupError.value = ''
  restoreConfirmed.value = false
}

async function handleLookup() {
  const username = lookupUsername.value.trim()
  if (!username) {
    lookupError.value = '请输入完整学号（保留前导零）'
    return
  }
  const courseToken = activeCourseToken
  const courseId = props.courseId
  lookupBusy.value = true
  lookupError.value = ''
  lookupCandidate.value = null
  restoreConfirmed.value = false

  try {
    const res = await lookupCourseStudentApi(courseId, username)
    if (courseToken !== activeCourseToken) return
    lookupCandidate.value = res
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      addOpen.value = false
      emit('forbidden', err.message || '无权查询学生账号')
      return
    }
    lookupError.value =
      err instanceof Error && err.message ? err.message : '匹配学生失败，请稍后重试'
  } finally {
    if (courseToken === activeCourseToken) {
      lookupBusy.value = false
    }
  }
}

async function handleConfirmAdd() {
  const candidate = lookupCandidate.value
  if (!candidate || addBusy.value) return
  if (candidate.requiresRestoreConfirm && !restoreConfirmed.value) {
    lookupError.value = '该学生此前由教师移除，请先勾选确认恢复选项'
    return
  }
  const courseToken = activeCourseToken
  const courseId = props.courseId
  addBusy.value = true
  lookupError.value = ''
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await addOrRestoreCourseStudentApi(courseId, {
      userId: candidate.userId,
      username: candidate.username,
      confirmRestore: Boolean(candidate.requiresRestoreConfirm),
    })
    if (courseToken !== activeCourseToken) return
    addOpen.value = false
    lookupCandidate.value = null
    actionSuccess.value = candidate.requiresRestoreConfirm
      ? `已恢复学生「${candidate.realName}（${candidate.username}）」的课程资格。`
      : `已将学生「${candidate.realName}（${candidate.username}）」加入课程。`
    emit('changed')
    void loadStudents()
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      addOpen.value = false
      emit('forbidden', err.message || '无权添加学生')
      return
    }
    lookupError.value = err instanceof Error && err.message ? err.message : '添加失败，请重试'
  } finally {
    if (courseToken === activeCourseToken) {
      addBusy.value = false
    }
  }
}

// ---------- Remove ----------
function requestRemove(item: CourseMemberItem) {
  if (isReadOnly.value) return
  actionError.value = ''
  actionSuccess.value = ''
  removingTarget.value = item
}

async function confirmRemove() {
  const target = removingTarget.value
  if (!target || removeBusy.value) return
  const courseToken = activeCourseToken
  const courseId = props.courseId
  removeBusy.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await removeCourseStudentApi(courseId, target.userId)
    if (courseToken !== activeCourseToken) return
    removingTarget.value = null
    actionSuccess.value = `已移除学生「${target.realName}（${target.username}）」，仅收回本课程访问权限。`
    emit('changed')
    void loadStudents()
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      removingTarget.value = null
      emit('forbidden', err.message || '无权移除学生')
      return
    }
    actionError.value = err instanceof Error && err.message ? err.message : '移除失败，请稍后重试'
    removingTarget.value = null
  } finally {
    if (courseToken === activeCourseToken) {
      removeBusy.value = false
    }
  }
}

// ---------- Explicit restore ----------
function requestRestore(item: CourseMemberItem) {
  if (isReadOnly.value) return
  actionError.value = ''
  actionSuccess.value = ''
  restoringTarget.value = item
}

async function confirmRestoreRow() {
  const target = restoringTarget.value
  if (!target || restoreBusy.value) return
  const courseToken = activeCourseToken
  const courseId = props.courseId
  restoreBusy.value = true
  actionError.value = ''
  actionSuccess.value = ''

  try {
    await addOrRestoreCourseStudentApi(courseId, {
      userId: target.userId,
      username: target.username,
      confirmRestore: true,
    })
    if (courseToken !== activeCourseToken) return
    restoringTarget.value = null
    actionSuccess.value = `已明确恢复学生「${target.realName}（${target.username}）」的课程资格。`
    emit('changed')
    void loadStudents()
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      restoringTarget.value = null
      emit('forbidden', err.message || '无权恢复学生')
      return
    }
    actionError.value = err instanceof Error && err.message ? err.message : '恢复失败，请稍后重试'
    restoringTarget.value = null
  } finally {
    if (courseToken === activeCourseToken) {
      restoreBusy.value = false
    }
  }
}

// ---------- Batch import ----------
function openImportDialog() {
  if (isReadOnly.value) return
  importFile.value = null
  importError.value = ''
  importResult.value = null
  if (importPicker.value) importPicker.value.value = ''
  importOpen.value = true
}

function closeImportDialog() {
  if (importBusy.value || downloadBusy.value) return
  importOpen.value = false
  importFile.value = null
  importError.value = ''
  if (importPicker.value) importPicker.value.value = ''
}

function onSelectImportFile(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  importFile.value = null
  importError.value = ''
  importResult.value = null
  if (!selected) return
  if (
    !selected.name.toLowerCase().endsWith('.xlsx') ||
    selected.size === 0 ||
    selected.size > COURSE_STUDENT_IMPORT_MAX_BYTES
  ) {
    importError.value = '请选择非空且不超过 5 MiB 的 .xlsx 文件'
    input.value = ''
    return
  }
  importFile.value = selected
}

async function handleDownloadTemplate() {
  if (downloadBusy.value) return
  const courseToken = activeCourseToken
  downloadBusy.value = true
  importError.value = ''
  try {
    const blob = await downloadStudentImportTemplateApi(props.courseId)
    if (courseToken !== activeCourseToken) return
    saveWorkbook(blob, 'learnloop-course-student-import-template.xlsx')
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      importOpen.value = false
      emit('forbidden', err.message || '无权下载导入模板')
      return
    }
    importError.value = err instanceof Error && err.message ? err.message : '模板下载失败，请重试'
  } finally {
    if (courseToken === activeCourseToken) {
      downloadBusy.value = false
    }
  }
}

async function handleSubmitImport() {
  const selected = importFile.value
  if (!selected || importBusy.value) return
  const courseToken = activeCourseToken
  const courseId = props.courseId
  importBusy.value = true
  importError.value = ''

  try {
    const res = await importCourseStudentsApi(courseId, selected)
    if (courseToken !== activeCourseToken) return
    importResult.value = res
    importFile.value = null
    if (importPicker.value) importPicker.value.value = ''
    if (res.successCount > 0) {
      emit('changed')
      void loadStudents()
    }
  } catch (err) {
    if (courseToken !== activeCourseToken) return
    if (isApiError(err) && err.kind === 'forbidden') {
      importOpen.value = false
      emit('forbidden', err.message || '无权批量导入学生')
      return
    }
    importError.value =
      err instanceof Error && err.message
        ? err.message
        : '导入未完成，请先刷新名单核实后再决定是否重试'
  } finally {
    if (courseToken === activeCourseToken) {
      importBusy.value = false
    }
  }
}

async function handleDownloadFailureDetails() {
  const result = importResult.value
  if (!result || !result.rows.length || downloadBusy.value) return
  downloadBusy.value = true
  importError.value = ''
  try {
    const blob = await buildStudentImportFailureWorkbook(result.rows)
    const stamp = new Date()
      .toISOString()
      .replace(/[^0-9]/g, '')
      .slice(0, 14)
    saveWorkbook(blob, `learnloop-student-import-details-${stamp}.xlsx`)
  } catch {
    importError.value = '生成失败明细文件失败，请重试'
  } finally {
    downloadBusy.value = false
  }
}

watch(
  () => props.courseId,
  () => {
    resetAllForCourseSwitch()
    void loadStudents()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  listSeq += 1
  activeCourseToken += 1
  if (listAbort) {
    listAbort.abort()
    listAbort = null
  }
})
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="student-members-panel">
    <Alert v-if="isReadOnly" variant="default" data-testid="student-panel-readonly-alert">
      <AlertCircle />
      <AlertDescription
        >课程已归档，学生名单处于只读状态，不允许新增、导入或移除。</AlertDescription
      >
    </Alert>

    <Alert v-if="actionSuccess" variant="accent" data-testid="student-action-success">
      <AlertDescription>{{ actionSuccess }}</AlertDescription>
    </Alert>

    <Alert v-if="actionError" variant="destructive" data-testid="student-action-error">
      <AlertCircle />
      <AlertDescription>{{ actionError }}</AlertDescription>
    </Alert>

    <!-- Toolbar -->
    <div class="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
      <form class="flex flex-wrap items-center gap-2" @submit.prevent="handleSearch">
        <div class="relative">
          <Search
            class="pointer-events-none absolute left-2.5 top-1/2 size-3.5 -translate-y-1/2 text-muted-foreground"
            aria-hidden="true"
          />
          <Input
            v-model="keyword"
            placeholder="搜索姓名或学号"
            class="h-9 w-48 pl-8 text-sm"
            data-testid="student-keyword-input"
          />
        </div>
        <Input
          v-model="classNameFilter"
          placeholder="行政班级"
          class="h-9 w-36 text-sm"
          data-testid="student-class-input"
        />
        <select
          v-model="statusFilter"
          aria-label="筛选成员状态"
          class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
          data-testid="student-status-select"
          @change="handleSearch"
        >
          <option value="">全部状态</option>
          <option v-for="opt in MEMBER_STATUS_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <Button type="submit" size="sm" variant="secondary" data-testid="student-search-btn">
          筛选
        </Button>
        <Button
          type="button"
          size="sm"
          variant="ghost"
          data-testid="student-reset-btn"
          @click="handleResetFilters"
        >
          重置
        </Button>
      </form>

      <div class="flex flex-wrap items-center gap-2">
        <Button
          variant="outline"
          size="sm"
          :disabled="loading"
          data-testid="student-refresh-btn"
          @click="loadStudents"
        >
          <RefreshCw :class="loading ? 'animate-spin' : ''" />
          <span>刷新</span>
        </Button>
        <Button
          variant="outline"
          size="sm"
          :disabled="courseStatus === 'PREPARING'"
          :title="courseStatus === 'PREPARING' ? '课程开启后可启用邀请码' : undefined"
          data-testid="student-open-invitation-btn"
          @click="invitationOpen = true"
        >
          <KeyRound />
          <span>邀请码</span>
        </Button>
        <Button
          v-if="!isReadOnly"
          variant="outline"
          size="sm"
          data-testid="student-open-import-btn"
          @click="openImportDialog"
        >
          <Upload />
          <span>批量导入</span>
        </Button>
        <Button
          v-if="!isReadOnly"
          size="sm"
          data-testid="student-open-add-btn"
          @click="openAddDialog"
        >
          <UserPlus />
          <span>添加学生</span>
        </Button>
      </div>
    </div>

    <!-- Error / Loading / Empty / Table -->
    <Alert v-if="listError" variant="destructive" data-testid="student-list-error">
      <AlertCircle />
      <AlertTitle>加载学生名单失败</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>{{ listError }}</span>
        <Button variant="outline" size="sm" @click="loadStudents">重试</Button>
      </AlertDescription>
    </Alert>

    <div
      v-else-if="loading && rows.length === 0"
      class="flex flex-col gap-2 py-6"
      data-testid="student-list-loading"
    >
      <div v-for="n in 4" :key="n" class="h-10 animate-pulse rounded-md bg-muted/50" />
    </div>

    <div
      v-else-if="rows.length === 0"
      class="rounded-lg border border-dashed border-border py-10 text-center text-sm text-muted-foreground"
      data-testid="student-list-empty"
    >
      暂无符合条件的学生成员记录
    </div>

    <div v-else class="overflow-x-auto rounded-lg border border-border">
      <table class="w-full text-left text-sm" data-testid="student-members-table">
        <thead class="bg-muted/40 text-xs text-muted-foreground">
          <tr>
            <th class="px-3 py-2.5 font-medium">学号</th>
            <th class="px-3 py-2.5 font-medium">姓名</th>
            <th class="px-3 py-2.5 font-medium">学院 / 专业 / 行政班级</th>
            <th class="px-3 py-2.5 font-medium">账号状态</th>
            <th class="px-3 py-2.5 font-medium">成员状态</th>
            <th class="px-3 py-2.5 font-medium">加入来源 / 时间</th>
            <th v-if="!isReadOnly" class="px-3 py-2.5 text-right font-medium">操作</th>
          </tr>
        </thead>
        <tbody class="divide-y divide-border">
          <tr v-for="item in rows" :key="item.userId" :data-testid="`student-row-${item.username}`">
            <td class="whitespace-nowrap px-3 py-2.5 font-mono text-xs text-foreground">
              {{ item.username }}
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 font-medium text-foreground">
              {{ item.realName }}
            </td>
            <td class="px-3 py-2.5 text-xs text-muted-foreground">
              {{ [item.college, item.major, item.className].filter(Boolean).join(' · ') || '—' }}
            </td>
            <td class="whitespace-nowrap px-3 py-2.5">
              <Badge
                :variant="item.userStatus === 'ENABLED' ? 'outline' : 'destructive'"
                class="text-[11px]"
              >
                {{ item.userStatus === 'ENABLED' ? '启用' : '已禁用' }}
              </Badge>
            </td>
            <td class="whitespace-nowrap px-3 py-2.5">
              <Badge :variant="statusBadgeVariant(item.memberStatus)" class="text-[11px]">
                {{ formatMemberStatus(item.memberStatus) }}
              </Badge>
            </td>
            <td class="whitespace-nowrap px-3 py-2.5 text-xs text-muted-foreground">
              <div>{{ formatJoinSource(item.joinSource) }}</div>
              <div>{{ formatDateTime(item.joinedAt) }}</div>
            </td>
            <td v-if="!isReadOnly" class="whitespace-nowrap px-3 py-2.5 text-right">
              <Button
                v-if="item.memberStatus === 'ACTIVE'"
                variant="ghost"
                size="sm"
                class="text-destructive hover:bg-destructive/10 hover:text-destructive"
                :data-testid="`student-remove-btn-${item.username}`"
                @click="requestRemove(item)"
              >
                <UserMinus />
                <span>移除</span>
              </Button>
              <Button
                v-else-if="item.memberStatus === 'REMOVED'"
                variant="outline"
                size="sm"
                :disabled="item.userStatus === 'DISABLED'"
                :title="
                  item.userStatus === 'DISABLED'
                    ? '该学生账号已禁用，启用后方可明确恢复'
                    : undefined
                "
                :data-testid="`student-restore-btn-${item.username}`"
                @click="requestRestore(item)"
              >
                <RotateCcw />
                <span>明确恢复</span>
              </Button>
              <span v-else class="text-xs text-muted-foreground">—</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Pagination -->
    <div
      v-if="total > 0"
      class="flex items-center justify-between text-xs text-muted-foreground"
      data-testid="student-pagination"
    >
      <span>共 {{ total }} 名学生记录</span>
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

    <!-- Single Add / Lookup Dialog -->
    <DialogRoot :open="addOpen" @update:open="!$event && closeAddDialog()">
      <DialogPortal>
        <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
        <DialogContent
          class="fixed left-1/2 top-1/2 z-50 flex w-[min(30rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-xl border bg-background p-6 text-foreground shadow-lg"
          data-testid="student-add-dialog"
        >
          <div>
            <DialogTitle class="text-base font-semibold">精确添加学生</DialogTitle>
            <DialogDescription class="mt-1 text-xs text-muted-foreground">
              目标课程：{{ courseName }}（{{
                className
              }}）。仅支持按完整学号精确匹配启用学生，禁止模糊浏览。
            </DialogDescription>
          </div>

          <form class="flex items-end gap-2" @submit.prevent="handleLookup">
            <div class="flex flex-1 flex-col gap-1.5">
              <Label for="student-lookup-username">完整学号（保留前导零）</Label>
              <Input
                id="student-lookup-username"
                v-model="lookupUsername"
                placeholder="例如：001024"
                :disabled="lookupBusy || addBusy"
                data-testid="student-lookup-input"
              />
            </div>
            <Button
              type="submit"
              variant="secondary"
              :disabled="lookupBusy || addBusy"
              data-testid="student-lookup-submit"
            >
              <Loader2 v-if="lookupBusy" class="animate-spin" />
              <span>查询核对</span>
            </Button>
          </form>

          <Alert v-if="lookupError" variant="destructive" data-testid="student-lookup-error">
            <AlertCircle />
            <AlertDescription>{{ lookupError }}</AlertDescription>
          </Alert>

          <div
            v-if="lookupCandidate"
            class="flex flex-col gap-2 rounded-lg border border-border bg-muted/30 p-3.5 text-sm"
            data-testid="student-lookup-result"
          >
            <div class="flex items-center justify-between gap-2">
              <span class="font-semibold text-foreground">{{ lookupCandidate.realName }}</span>
              <span class="font-mono text-xs text-muted-foreground">{{
                lookupCandidate.username
              }}</span>
            </div>
            <dl class="grid grid-cols-2 gap-x-4 gap-y-1 text-xs">
              <div>
                <dt class="text-muted-foreground">学院</dt>
                <dd class="text-foreground">{{ lookupCandidate.college || '—' }}</dd>
              </div>
              <div>
                <dt class="text-muted-foreground">专业</dt>
                <dd class="text-foreground">{{ lookupCandidate.major || '—' }}</dd>
              </div>
              <div>
                <dt class="text-muted-foreground">行政班级</dt>
                <dd class="text-foreground">{{ lookupCandidate.className || '—' }}</dd>
              </div>
              <div>
                <dt class="text-muted-foreground">当前状态</dt>
                <dd class="text-foreground">
                  {{
                    lookupCandidate.currentMemberStatus
                      ? formatMemberStatus(lookupCandidate.currentMemberStatus)
                      : '未加入'
                  }}
                </dd>
              </div>
            </dl>

            <label
              v-if="lookupCandidate.requiresRestoreConfirm"
              class="mt-2 flex items-start gap-2 rounded-md border border-amber-500/40 bg-amber-500/10 p-2.5 text-xs text-foreground"
            >
              <input
                v-model="restoreConfirmed"
                type="checkbox"
                class="mt-0.5"
                data-testid="student-restore-confirm-checkbox"
              />
              <span
                >该学生此前由教师移除。我确认明确恢复其在本课程的学习资格（保留历史记录）。</span
              >
            </label>
          </div>

          <div class="flex justify-end gap-2">
            <Button variant="outline" :disabled="lookupBusy || addBusy" @click="closeAddDialog">
              取消
            </Button>
            <Button
              :disabled="
                !lookupCandidate ||
                addBusy ||
                (lookupCandidate.requiresRestoreConfirm && !restoreConfirmed)
              "
              data-testid="student-add-confirm-btn"
              @click="handleConfirmAdd"
            >
              <Loader2 v-if="addBusy" class="animate-spin" />
              <span>{{
                lookupCandidate?.requiresRestoreConfirm ? '确认恢复并添加' : '确认添加'
              }}</span>
            </Button>
          </div>
        </DialogContent>
      </DialogPortal>
    </DialogRoot>

    <!-- Remove Confirm Dialog -->
    <DialogRoot
      :open="Boolean(removingTarget)"
      @update:open="!$event && !removeBusy && (removingTarget = null)"
    >
      <DialogPortal>
        <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
        <DialogContent
          class="fixed left-1/2 top-1/2 z-50 flex w-[min(26rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-xl border bg-background p-6 text-foreground shadow-lg"
          data-testid="student-remove-dialog"
        >
          <DialogTitle class="text-base font-semibold">确认移除学生</DialogTitle>
          <DialogDescription
            v-if="removingTarget"
            class="text-xs leading-relaxed text-muted-foreground"
          >
            确认从「{{ courseName }}（{{ className }}）」移除学生
            <strong class="text-foreground"
              >{{ removingTarget.realName }}（{{ removingTarget.username }}）</strong
            >？
            移除后将立即收回该学生在本课程的访问权，但不影响其他课程及登录会话；学习历史将被保留，且不可通过邀请码或批量导入自动恢复。
          </DialogDescription>
          <div class="flex justify-end gap-2">
            <Button variant="outline" :disabled="removeBusy" @click="removingTarget = null"
              >取消</Button
            >
            <Button
              variant="destructive"
              :disabled="removeBusy"
              data-testid="student-remove-confirm-btn"
              @click="confirmRemove"
            >
              <Loader2 v-if="removeBusy" class="animate-spin" />
              <span>确认移除</span>
            </Button>
          </div>
        </DialogContent>
      </DialogPortal>
    </DialogRoot>

    <!-- Explicit Row Restore Dialog -->
    <DialogRoot
      :open="Boolean(restoringTarget)"
      @update:open="!$event && !restoreBusy && (restoringTarget = null)"
    >
      <DialogPortal>
        <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
        <DialogContent
          class="fixed left-1/2 top-1/2 z-50 flex w-[min(26rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-xl border bg-background p-6 text-foreground shadow-lg"
          data-testid="student-restore-dialog"
        >
          <DialogTitle class="text-base font-semibold">确认恢复学生资格</DialogTitle>
          <DialogDescription
            v-if="restoringTarget"
            class="text-xs leading-relaxed text-muted-foreground"
          >
            将明确恢复此前被移除的学生
            <strong class="text-foreground"
              >{{ restoringTarget.realName }}（{{ restoringTarget.username }}）</strong
            >
            在本课程「{{ courseName }}（{{ className }}）」的学习资格，并保留其原有成员历史记录。
          </DialogDescription>
          <div class="flex justify-end gap-2">
            <Button variant="outline" :disabled="restoreBusy" @click="restoringTarget = null"
              >取消</Button
            >
            <Button
              :disabled="restoreBusy"
              data-testid="student-restore-confirm-btn"
              @click="confirmRestoreRow"
            >
              <Loader2 v-if="restoreBusy" class="animate-spin" />
              <span>确认恢复</span>
            </Button>
          </div>
        </DialogContent>
      </DialogPortal>
    </DialogRoot>

    <!-- Batch Import Dialog -->
    <DialogRoot :open="importOpen" @update:open="!$event && closeImportDialog()">
      <DialogPortal>
        <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
        <DialogContent
          class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(38rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
          data-testid="student-import-dialog"
        >
          <div>
            <DialogTitle class="text-base font-semibold">批量导入已有学生</DialogTitle>
            <DialogDescription class="mt-1 text-xs text-muted-foreground">
              目标课程：{{ courseName }}（{{ className }}）。仅关联平台已有启用学生，支持 .xlsx（≤ 5
              MiB、≤ 1000 行）。合法行部分成功；被移除学生自动跳过。
            </DialogDescription>
          </div>

          <div class="flex flex-wrap items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              :disabled="importBusy || downloadBusy"
              data-testid="student-import-template-btn"
              @click="handleDownloadTemplate"
            >
              <Download />
              <span>下载模板</span>
            </Button>
            <span class="text-xs text-muted-foreground"
              >学号必填（文本保留前导零），姓名选填用于核对。</span
            >
          </div>

          <label class="grid gap-1.5 text-sm">
            <span>选择填写好的 .xlsx 名单</span>
            <input
              ref="importPicker"
              type="file"
              accept=".xlsx"
              :disabled="importBusy"
              class="min-w-0 rounded-md border p-2 text-xs file:mr-3 file:font-medium"
              data-testid="student-import-file-input"
              @change="onSelectImportFile"
            />
          </label>

          <Alert v-if="importError" variant="destructive" data-testid="student-import-error">
            <AlertCircle />
            <AlertDescription>{{ importError }}</AlertDescription>
          </Alert>

          <div v-if="importResult" class="flex flex-col gap-3" data-testid="student-import-result">
            <div class="grid grid-cols-4 gap-2 text-center text-xs">
              <div class="rounded-md border bg-muted/30 p-2">
                <div class="text-muted-foreground">总计</div>
                <div class="mt-0.5 text-base font-semibold">{{ importResult.total }}</div>
              </div>
              <div class="rounded-md border border-emerald-500/30 bg-emerald-500/10 p-2">
                <div class="text-emerald-700 dark:text-emerald-300">成功</div>
                <div class="mt-0.5 text-base font-semibold text-emerald-700 dark:text-emerald-300">
                  {{ importResult.successCount }}
                </div>
              </div>
              <div class="rounded-md border border-amber-500/30 bg-amber-500/10 p-2">
                <div class="text-amber-700 dark:text-amber-300">跳过</div>
                <div class="mt-0.5 text-base font-semibold text-amber-700 dark:text-amber-300">
                  {{ importResult.skippedCount }}
                </div>
              </div>
              <div class="rounded-md border border-destructive/30 bg-destructive/10 p-2">
                <div class="text-destructive">失败</div>
                <div class="mt-0.5 text-base font-semibold text-destructive">
                  {{ importResult.failedCount }}
                </div>
              </div>
            </div>

            <div v-if="importResult.rows.length > 0" class="flex flex-col gap-2">
              <div class="flex items-center justify-between">
                <span class="text-xs font-medium text-foreground">
                  非成功明细（{{ importResult.rows.length }} 条）
                </span>
                <Button
                  variant="outline"
                  size="sm"
                  :disabled="downloadBusy"
                  data-testid="student-import-download-details-btn"
                  @click="handleDownloadFailureDetails"
                >
                  <Download />
                  <span>下载明细</span>
                </Button>
              </div>
              <div class="max-h-52 overflow-auto rounded-md border">
                <table class="w-full text-left text-xs">
                  <thead class="sticky top-0 bg-muted">
                    <tr>
                      <th class="px-2.5 py-2">行号</th>
                      <th class="px-2.5 py-2">学号</th>
                      <th class="px-2.5 py-2">结果</th>
                      <th class="px-2.5 py-2">原因码</th>
                      <th class="px-2.5 py-2">说明</th>
                    </tr>
                  </thead>
                  <tbody class="divide-y divide-border">
                    <tr v-for="(row, idx) in importResult.rows" :key="`${row.rowNumber}-${idx}`">
                      <td class="whitespace-nowrap px-2.5 py-2">{{ row.rowNumber }}</td>
                      <td class="whitespace-nowrap px-2.5 py-2 font-mono">
                        {{ row.username || '—' }}
                      </td>
                      <td class="whitespace-nowrap px-2.5 py-2">
                        <Badge
                          :variant="row.status === 'SKIPPED' ? 'outline' : 'destructive'"
                          class="text-[10px]"
                        >
                          {{ row.status === 'SKIPPED' ? '跳过' : '失败' }}
                        </Badge>
                      </td>
                      <td class="whitespace-nowrap px-2.5 py-2 font-mono text-muted-foreground">
                        {{ row.reasonCode }}
                      </td>
                      <td class="px-2.5 py-2 text-muted-foreground">{{ row.message }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>

          <div class="flex justify-end gap-2">
            <Button variant="outline" :disabled="importBusy" @click="closeImportDialog"
              >关闭</Button
            >
            <Button
              :disabled="!importFile || importBusy"
              data-testid="student-import-submit-btn"
              @click="handleSubmitImport"
            >
              <Loader2 v-if="importBusy" class="animate-spin" />
              <span>{{ importBusy ? '导入中…' : '确认导入' }}</span>
            </Button>
          </div>
        </DialogContent>
      </DialogPortal>
    </DialogRoot>

    <CourseInvitationDialog
      v-model:open="invitationOpen"
      :course-id="courseId"
      :course-name="courseName"
      :class-name="className"
      :course-status="courseStatus"
      @forbidden="emit('forbidden', $event)"
    />
  </div>
</template>

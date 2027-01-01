<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import {
  AlertCircle,
  ArrowLeft,
  History,
  Loader2,
  RefreshCw,
  Save,
  Send,
  Trash2,
} from 'lucide-vue-next'
import { fetchKnowledgeTreeApi } from '@/api/courseKnowledge'
import {
  createCourseTaskDraftApi,
  deleteCourseTaskDraftApi,
  fetchCourseTaskDetailApi,
  updateCourseTaskDraftApi,
} from '@/api/courseTasks'
import TaskGradingSheet from '@/components/courses/TaskGradingSheet.vue'
import TaskHistoryDrawer from '@/components/courses/TaskHistoryDrawer.vue'
import TaskKnowledgePointPicker from '@/components/courses/TaskKnowledgePointPicker.vue'
import TaskPublishPreviewDialog from '@/components/courses/TaskPublishPreviewDialog.vue'
import TaskStatusBadge from '@/components/courses/TaskStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { usePermission } from '@/composables/usePermission'
import { ROUTE_NAMES } from '@/config/pages'
import { useCourseContextStore } from '@/stores/courseContext'
import {
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  formatCourseSemester,
} from '@/types/course'
import { flattenKnowledgeTree, type KnowledgeTreeNode } from '@/types/courseKnowledge'
import {
  COURSE_TASK_COMPLETION_MODE_OPTIONS,
  COURSE_TASK_PRIORITY_OPTIONS,
  COURSE_TASK_REQUIREMENT_OPTIONS,
  COURSE_TASK_TYPE_OPTIONS,
  COURSE_TASK_UPDATE_NOT_ALLOWED_CODE,
  type CourseTaskCompletionMode,
  type CourseTaskDetail,
  type CourseTaskPriority,
  type CourseTaskRequirement,
  type CourseTaskSubmissionStatus,
  type CourseTaskType,
} from '@/types/courseTask'
import { beijingMinuteToUtcIso, formatUtcToBeijingMinute, utcIsoToBeijingInput } from '@/utils/date'
import { isApiError } from '@/utils/request'

const route = useRoute()
const router = useRouter()
const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()

const courseId = computed(() => String(route.params.courseId ?? ''))
const taskId = computed(() => (route.params.taskId ? String(route.params.taskId) : ''))
const isEditMode = computed(() => Boolean(taskId.value))
const course = computed(() => courseContext.currentCourse)

const form = reactive({
  title: '',
  taskType: '' as CourseTaskType | '',
  instructions: '',
  learningObjective: '',
  estimatedMinutes: '' as string | number,
  priority: 'NORMAL' as CourseTaskPriority,
  requirement: 'REQUIRED' as CourseTaskRequirement,
  completionMode: 'SELF_MARK' as CourseTaskCompletionMode,
  dueAtBeijing: '',
  pointIds: [] as string[],
})

const detail = ref<CourseTaskDetail | null>(null)
const allNodesFlat = ref<KnowledgeTreeNode[]>([])
const loading = ref(false)
const saving = ref(false)
const deleting = ref(false)
const confirmDelete = ref(false)
const previewOpen = ref(false)
const historyOpen = ref(false)
const gradingOpen = ref(false)
const gradingInitialStatus = ref<'' | CourseTaskSubmissionStatus>('')
const loadError = ref('')
const saveError = ref('')
const saveMessage = ref('')
const versionConflict = ref(false)
const savedSnapshot = ref('')

let idempotencyKey = generateKey()
let loadSeq = 0
let allowLeaveOnce = false

function generateKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `task-${crypto.randomUUID()}`
  }
  return `task-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

function snapshotForm(): string {
  return JSON.stringify({
    title: form.title,
    taskType: form.taskType,
    instructions: form.instructions,
    learningObjective: form.learningObjective,
    estimatedMinutes: String(form.estimatedMinutes ?? ''),
    priority: form.priority,
    requirement: form.requirement,
    completionMode: form.completionMode,
    dueAtBeijing: form.dueAtBeijing,
    pointIds: [...form.pointIds].sort(),
  })
}

const isDirty = computed(() => snapshotForm() !== savedSnapshot.value)

const isPublished = computed(() => detail.value?.status === 'PUBLISHED')
const isWithdrawn = computed(() => detail.value?.status === 'WITHDRAWN')
const originalDueInput = computed(() => utcIsoToBeijingInput(detail.value?.dueAt))

const canEdit = computed(() => {
  if (course.value?.status === 'ARCHIVED') return false
  if (!isEditMode.value) return hasPermission('course:task:create')
  if (isWithdrawn.value) return false
  return Boolean(detail.value?.allowedActions.edit) && hasPermission('course:task:update')
})

const editorTitle = computed(() => {
  if (isPublished.value) return detail.value?.title || '查看与纠错教学任务'
  if (isWithdrawn.value) return detail.value?.title || '查看已撤回任务'
  if (isEditMode.value) return detail.value?.title || '编辑教学任务草稿'
  return '新建教学任务草稿'
})

// 已发布任务仅允许在原有非空截止时间基础上延后；原截止为空时禁止新增
const canEditDueAt = computed(
  () => canEdit.value && (!isPublished.value || Boolean(detail.value?.dueAt)),
)

const canDelete = computed(
  () =>
    isEditMode.value &&
    Boolean(detail.value?.allowedActions.delete) &&
    hasPermission('course:task:delete'),
)

const canGrade = computed(
  () =>
    isEditMode.value &&
    detail.value?.completionMode === 'SUBMISSION' &&
    (isPublished.value || isWithdrawn.value) &&
    hasPermission('course:task:grade'),
)

const canPublish = computed(
  () =>
    course.value?.status !== 'ARCHIVED' &&
    hasPermission('course:task:publish') &&
    (!isEditMode.value || Boolean(detail.value?.allowedActions.publish)),
)

function applyDetail(data: CourseTaskDetail) {
  detail.value = data
  form.title = data.title ?? ''
  form.taskType = data.taskType ?? ''
  form.instructions = data.instructions ?? ''
  form.learningObjective = data.learningObjective ?? ''
  form.estimatedMinutes = data.estimatedMinutes ?? ''
  form.priority = data.priority ?? 'NORMAL'
  form.requirement = data.requirement ?? 'REQUIRED'
  form.completionMode = data.completionMode ?? 'SELF_MARK'
  form.dueAtBeijing = utcIsoToBeijingInput(data.dueAt)
  form.pointIds = data.knowledgePoints.map((kp) => kp.id)
  savedSnapshot.value = snapshotForm()
}

function resetForCreate() {
  detail.value = null
  form.title = ''
  form.taskType = ''
  form.instructions = ''
  form.learningObjective = ''
  form.estimatedMinutes = ''
  form.priority = 'NORMAL'
  form.requirement = 'REQUIRED'
  form.completionMode = 'SELF_MARK'
  form.dueAtBeijing = ''
  form.pointIds = []
  idempotencyKey = generateKey()
  savedSnapshot.value = snapshotForm()
  versionConflict.value = false
  saveError.value = ''
  saveMessage.value = ''
  confirmDelete.value = false
}

function openAllGrading() {
  gradingInitialStatus.value = ''
  gradingOpen.value = true
}

watch(gradingOpen, (open) => {
  if (!open) gradingInitialStatus.value = ''
})

async function maybeAutoOpenGrading() {
  if (route.query.grading !== '1' || !canGrade.value) return
  gradingInitialStatus.value = 'SUBMITTED'
  gradingOpen.value = true
  const { grading: _grading, ...restQuery } = route.query
  await router.replace({
    name: ROUTE_NAMES.courseTaskEdit,
    params: { courseId: courseId.value, taskId: detail.value?.id ?? taskId.value },
    query: restQuery,
  })
}

async function loadData() {
  const cid = courseId.value
  const tid = taskId.value
  if (!cid) return
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  saveError.value = ''
  saveMessage.value = ''
  versionConflict.value = false
  historyOpen.value = false
  gradingOpen.value = false
  gradingInitialStatus.value = ''

  try {
    const treePromise = fetchKnowledgeTreeApi(cid, { includeArchived: true })
    if (tid) {
      const [tree, taskDetail] = await Promise.all([
        treePromise,
        fetchCourseTaskDetailApi(cid, tid),
      ])
      if (seq !== loadSeq || courseId.value !== cid || taskId.value !== tid) return
      allNodesFlat.value = flattenKnowledgeTree(tree.nodes)
      applyDetail(taskDetail)
      await maybeAutoOpenGrading()
    } else {
      const tree = await treePromise
      if (seq !== loadSeq || courseId.value !== cid) return
      allNodesFlat.value = flattenKnowledgeTree(tree.nodes)
      resetForCreate()
    }
  } catch (err) {
    if (seq !== loadSeq || courseId.value !== cid) return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    loadError.value = err instanceof Error && err.message ? err.message : '加载任务编辑信息失败'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function parseMinutes(): { ok: boolean; value: number | null; error?: string } {
  const raw = String(form.estimatedMinutes ?? '').trim()
  if (!raw) return { ok: true, value: null }
  const num = Number(raw)
  if (!Number.isInteger(num) || num < 1 || num > 10080) {
    return { ok: false, value: null, error: '预计完成时长须为 1 到 10080 之间的整数分钟。' }
  }
  return { ok: true, value: num }
}

async function saveDraft(): Promise<CourseTaskDetail | null> {
  if (!canEdit.value || saving.value) return null
  saveError.value = ''
  saveMessage.value = ''

  const minutesCheck = parseMinutes()
  if (!minutesCheck.ok) {
    saveError.value = minutesCheck.error ?? '预计时长格式不正确'
    return null
  }

  const published = isPublished.value
  const originalDueAt = detail.value?.dueAt ?? null
  let dueAtUtc: string | null = null
  if (form.dueAtBeijing.trim()) {
    dueAtUtc = beijingMinuteToUtcIso(form.dueAtBeijing)
    if (!dueAtUtc) {
      saveError.value = '截止时间格式不正确，请按北京时间选择到分钟。'
      return null
    }
  }

  if (published) {
    if (!form.title.trim()) {
      saveError.value = '已发布任务标题不能为空。'
      return null
    }
    if (!form.instructions.trim()) {
      saveError.value = '已发布任务说明不能为空。'
      return null
    }
    if (originalDueAt) {
      if (!dueAtUtc) {
        saveError.value = '已发布任务不能清空截止时间，仅可延后；如需调整请复制为新草稿后重新发布。'
        return null
      }
      if (Date.parse(dueAtUtc) < Date.parse(originalDueAt)) {
        saveError.value = '已发布任务只能延后截止时间，不能缩短；如需调整请复制为新草稿后重新发布。'
        return null
      }
    } else if (dueAtUtc) {
      saveError.value =
        '原任务未设置截止时间，发布后不能新增截止时间；如需设定请复制为新草稿后重新发布。'
      return null
    }
  }

  const cid = courseId.value
  saving.value = true
  try {
    if (!isEditMode.value) {
      const created = await createCourseTaskDraftApi(
        cid,
        {
          title: form.title.trim() || null,
          taskType: form.taskType || null,
          instructions: form.instructions.trim() || null,
          learningObjective: form.learningObjective.trim() || null,
          estimatedMinutes: minutesCheck.value,
          priority: form.priority,
          requirement: form.requirement,
          completionMode: form.completionMode,
          dueAt: dueAtUtc,
          pointIds: form.pointIds,
        },
        idempotencyKey,
      )
      if (courseId.value !== cid) return null
      applyDetail(created)
      versionConflict.value = false
      saveMessage.value = '草稿已创建并保存。'
      allowLeaveOnce = true
      await router.replace({
        name: ROUTE_NAMES.courseTaskEdit,
        params: { courseId: cid, taskId: created.id },
      })
      return created
    }

    if (!detail.value) return null
    const payload = published
      ? {
          // 已发布任务仅提交白名单可修改字段，任务类型/要求/知识点已冻结不得出现在请求中
          version: detail.value.version,
          title: form.title.trim(),
          instructions: form.instructions.trim(),
          learningObjective: form.learningObjective.trim() || null,
          estimatedMinutes: minutesCheck.value,
          priority: form.priority,
          dueAt: dueAtUtc,
        }
      : {
          version: detail.value.version,
          title: form.title.trim() || null,
          taskType: form.taskType || null,
          instructions: form.instructions.trim() || null,
          learningObjective: form.learningObjective.trim() || null,
          estimatedMinutes: minutesCheck.value,
          priority: form.priority,
          requirement: form.requirement,
          completionMode: form.completionMode,
          dueAt: dueAtUtc,
          pointIds: form.pointIds,
        }
    const updated = await updateCourseTaskDraftApi(cid, detail.value.id, payload)
    if (courseId.value !== cid) return null
    applyDetail(updated)
    versionConflict.value = false
    if (published) {
      const dueChanged = updated.dueAt !== originalDueAt
      saveMessage.value = dueChanged
        ? `已保存已发布任务修改并登记延期（当前版本 v${updated.version}）；不会扩大原分配范围，学生历史完成记录保持不变。`
        : `已保存已发布任务修改（当前版本 v${updated.version}）；任务类型、完成要求、完成方式与知识点保持不变。`
    } else {
      saveMessage.value = `草稿已保存（当前版本 v${updated.version}）。`
    }
    return updated
  } catch (err) {
    if (courseId.value !== cid) return null
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message || '无权访问该课程或任务（403）')
    } else if (isApiError(err) && err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      // Preserve local unsaved input on conflict so teacher never loses edits
      versionConflict.value = true
      saveError.value =
        '其他教师已修改该任务，已保留您当前的输入内容；请先复制关键修改或重新加载最新版本后核对保存。'
    } else if (isApiError(err) && err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      saveError.value = err.message || '课程已归档，当前处于只读状态。'
      courseContext.loadCourse(cid)
    } else if (isApiError(err) && err.businessCode === COURSE_TASK_UPDATE_NOT_ALLOWED_CODE) {
      const message = err.message || '当前任务不满足修改条件，请刷新核对。'
      await loadData()
      saveError.value = message
    } else if (isApiError(err) && err.kind === 'business') {
      saveError.value = err.message || '当前任务不满足修改条件，请刷新核对。'
    } else {
      saveError.value = err instanceof Error && err.message ? err.message : '保存任务失败'
    }
    return null
  } finally {
    saving.value = false
  }
}

async function executeDelete() {
  if (!detail.value || deleting.value) return
  const cid = courseId.value
  deleting.value = true
  saveError.value = ''
  try {
    await deleteCourseTaskDraftApi(cid, detail.value.id, detail.value.version)
    if (courseId.value !== cid) return
    allowLeaveOnce = true
    router.replace({ name: ROUTE_NAMES.courseTasks, params: { courseId: cid } })
  } catch (err) {
    if (courseId.value !== cid) return
    saveError.value = err instanceof Error && err.message ? err.message : '删除草稿失败'
    confirmDelete.value = false
  } finally {
    deleting.value = false
  }
}

function goBackList() {
  router.push({ name: ROUTE_NAMES.courseTasks, params: { courseId: courseId.value } })
}

async function openPublishPreview() {
  if (!canPublish.value) return
  if (!isEditMode.value || isDirty.value) {
    const saved = await saveDraft()
    if (!saved) return
  }
  previewOpen.value = true
}

function handlePublished(published: CourseTaskDetail) {
  applyDetail(published)
  saveError.value = ''
  saveMessage.value = `任务已发布（v${published.version}，已为 ${published.assignedCount} 名在课启用学生生成分配）。`
}

onBeforeRouteLeave(() => {
  if (allowLeaveOnce) {
    allowLeaveOnce = false
    return true
  }
  if (!isDirty.value || !canEdit.value) return true
  if (typeof window === 'undefined') return true
  return window.confirm('当前任务表单有未保存的修改，确定离开并丢弃吗？')
})

onBeforeRouteUpdate((to, from) => {
  if (allowLeaveOnce) {
    allowLeaveOnce = false
    return true
  }
  // Allow create -> edit redirect for the newly created task
  if (
    String(to.params.courseId ?? '') === String(from.params.courseId ?? '') &&
    to.params.taskId &&
    !from.params.taskId &&
    detail.value?.id === String(to.params.taskId)
  ) {
    return true
  }
  if (!isDirty.value || !canEdit.value) return true
  if (typeof window === 'undefined') return true
  return window.confirm('当前任务表单有未保存的修改，确定切换任务并丢弃吗？')
})

function handleBeforeUnload(e: BeforeUnloadEvent) {
  if (isDirty.value && canEdit.value) {
    e.preventDefault()
    e.returnValue = ''
  }
}

watch(
  [courseId, taskId],
  ([nextCid, nextTid], [prevCid, prevTid]) => {
    if (nextCid === prevCid && nextTid && !prevTid && detail.value?.id === nextTid) {
      return
    }
    loadData()
  },
  { immediate: true },
)

if (typeof window !== 'undefined') {
  window.addEventListener('beforeunload', handleBeforeUnload)
}

onBeforeUnmount(() => {
  loadSeq += 1
  if (typeof window !== 'undefined') {
    window.removeEventListener('beforeunload', handleBeforeUnload)
  }
})
</script>

<template>
  <Card data-testid="course-task-editor">
    <CardHeader class="flex flex-col gap-3">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <Button type="button" variant="ghost" size="sm" class="-ml-2" @click="goBackList">
          <ArrowLeft />
          <span>返回任务列表</span>
        </Button>
        <div class="flex flex-wrap items-center gap-2">
          <Button
            v-if="canGrade"
            type="button"
            variant="outline"
            size="sm"
            data-testid="editor-grading-btn"
            @click="openAllGrading"
          >
            <Send />
            <span>批改作业</span>
          </Button>
          <Button
            v-if="detail && (detail.status === 'PUBLISHED' || detail.status === 'WITHDRAWN')"
            type="button"
            variant="outline"
            size="sm"
            data-testid="editor-task-history-btn"
            @click="historyOpen = true"
          >
            <History />
            <span>变更记录</span>
          </Button>
          <Button
            v-if="isEditMode && versionConflict"
            type="button"
            variant="outline"
            size="sm"
            data-testid="reload-latest-task-btn"
            @click="loadData"
          >
            <RefreshCw />
            <span>重新加载最新版本</span>
          </Button>
          <Button
            v-if="canDelete"
            type="button"
            variant="destructive"
            size="sm"
            data-testid="editor-delete-draft-btn"
            @click="confirmDelete = true"
          >
            <Trash2 />
            <span>删除草稿</span>
          </Button>
          <Button
            v-if="canEdit"
            type="button"
            variant="outline"
            size="sm"
            :disabled="saving || loading"
            data-testid="save-draft-btn"
            @click="saveDraft"
          >
            <Loader2 v-if="saving" class="animate-spin" />
            <Save v-else />
            <span>{{ saving ? '保存中...' : isPublished ? '保存已发布修改' : '保存草稿' }}</span>
          </Button>
          <Button
            v-if="canPublish"
            type="button"
            size="sm"
            :disabled="saving || loading"
            data-testid="preview-publish-btn"
            @click="openPublishPreview"
          >
            <Send />
            <span>预览并发布</span>
          </Button>
        </div>
      </div>

      <div class="flex flex-wrap items-center gap-2">
        <CardTitle class="text-lg">
          {{ editorTitle }}
        </CardTitle>
        <TaskStatusBadge v-if="detail" :status="detail.status" />
        <span v-if="detail" class="text-xs text-muted-foreground">v{{ detail.version }}</span>
      </div>
      <CardDescription v-if="course">
        所属课程：{{ course.name }} · {{ course.className }} ·
        {{ formatCourseSemester(course.academicYear, course.term) }}（创建后不可更换所属课程）
      </CardDescription>
    </CardHeader>

    <CardContent class="flex flex-col gap-5">
      <div v-if="loading" class="space-y-3 py-6">
        <div class="h-10 animate-pulse rounded-md bg-muted/50" />
        <div class="h-32 animate-pulse rounded-md bg-muted/40" />
      </div>

      <Alert v-else-if="loadError" variant="destructive">
        <AlertCircle />
        <AlertTitle>加载失败</AlertTitle>
        <AlertDescription>{{ loadError }}</AlertDescription>
      </Alert>

      <template v-else>
        <Alert v-if="saveError" variant="destructive" data-testid="task-save-error">
          <AlertCircle />
          <AlertTitle>{{ versionConflict ? '检测到版本冲突' : '保存失败' }}</AlertTitle>
          <AlertDescription>{{ saveError }}</AlertDescription>
        </Alert>

        <Alert v-if="saveMessage" data-testid="task-save-success">
          <AlertDescription>{{ saveMessage }}</AlertDescription>
        </Alert>

        <Alert v-if="isPublished" data-testid="published-edit-rules-alert">
          <AlertTitle>已发布任务受限修改</AlertTitle>
          <AlertDescription class="flex flex-col gap-1 text-xs">
            <span>
              仅允许纠错、补充说明、调整预计时长或优先级，以及延后截止时间；任务类型、必做/选做要求、完成方式与关联知识点已冻结，如需调整请复制为新草稿后重新发布。
            </span>
            <span>
              延期不会扩大原分配范围，也不会改写学生历史完成/撤销记录；保存后学生端刷新将看到“任务已更新”与最新截止时间。
            </span>
          </AlertDescription>
        </Alert>

        <Alert v-if="isWithdrawn" variant="destructive" data-testid="withdrawn-readonly-alert">
          <AlertCircle />
          <AlertTitle>该任务已撤回</AlertTitle>
          <AlertDescription>
            已撤回任务仅支持只读查看与进度追溯，不能编辑或直接重新发布；如需继续请返回任务列表复制为新草稿后重新发布。
          </AlertDescription>
        </Alert>

        <Alert v-if="course?.status === 'ARCHIVED'" data-testid="archived-task-readonly-alert">
          <AlertTitle>课程已归档</AlertTitle>
          <AlertDescription>
            当前任务仅支持只读查看，不能编辑、发布、撤回或复制。
          </AlertDescription>
        </Alert>

        <div
          v-if="confirmDelete && detail"
          class="rounded-lg border border-destructive/40 bg-destructive/5 p-4 text-sm"
        >
          <p class="font-medium text-foreground">确认删除当前草稿？</p>
          <p class="mt-1 text-xs text-muted-foreground">
            仅仍有授课资格的创建者或课程负责人可删除草稿。
          </p>
          <div class="mt-3 flex gap-2">
            <Button
              type="button"
              variant="destructive"
              size="sm"
              :disabled="deleting"
              @click="executeDelete"
            >
              {{ deleting ? '删除中...' : '确认删除' }}
            </Button>
            <Button type="button" variant="outline" size="sm" @click="confirmDelete = false">
              取消
            </Button>
          </div>
        </div>

        <form class="flex flex-col gap-4" @submit.prevent="saveDraft">
          <div class="grid gap-4 md:grid-cols-2">
            <div class="flex flex-col gap-1.5 md:col-span-2">
              <Label for="task-title">任务标题（发布必填）</Label>
              <Input
                id="task-title"
                v-model="form.title"
                :disabled="!canEdit"
                maxlength="200"
                placeholder="例如：预习第二章 SQL 索引基础"
                data-testid="task-title-input"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="task-type">
                活动类型（发布必填，完成方式见下方选择）{{
                  isPublished ? '· 已发布后冻结不可修改' : ''
                }}
              </Label>
              <select
                id="task-type"
                v-model="form.taskType"
                :disabled="!canEdit || isPublished"
                class="h-9 rounded-md border border-input bg-background px-3 text-sm text-foreground disabled:opacity-60"
                data-testid="task-type-select"
              >
                <option value="">暂未选择</option>
                <option v-for="opt in COURSE_TASK_TYPE_OPTIONS" :key="opt.value" :value="opt.value">
                  {{ opt.label }}
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="task-requirement">
                完成要求（默认必做）{{ isPublished ? '· 已发布后冻结不可修改' : '' }}
              </Label>
              <select
                id="task-requirement"
                v-model="form.requirement"
                :disabled="!canEdit || isPublished"
                class="h-9 rounded-md border border-input bg-background px-3 text-sm text-foreground disabled:opacity-60"
                data-testid="task-requirement-select"
              >
                <option
                  v-for="opt in COURSE_TASK_REQUIREMENT_OPTIONS"
                  :key="opt.value"
                  :value="opt.value"
                >
                  {{ opt.label }}
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="task-completion-mode">
                完成方式（默认自主完成）{{ isPublished ? '· 已发布后冻结不可修改' : '' }}
              </Label>
              <select
                id="task-completion-mode"
                v-model="form.completionMode"
                :disabled="!canEdit || isPublished"
                class="h-9 rounded-md border border-input bg-background px-3 text-sm text-foreground disabled:opacity-60"
                data-testid="task-completion-mode-select"
              >
                <option
                  v-for="opt in COURSE_TASK_COMPLETION_MODE_OPTIONS"
                  :key="opt.value"
                  :value="opt.value"
                >
                  {{ opt.label }}
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="task-priority">优先级</Label>
              <select
                id="task-priority"
                v-model="form.priority"
                :disabled="!canEdit"
                class="h-9 rounded-md border border-input bg-background px-3 text-sm text-foreground disabled:opacity-60"
                data-testid="task-priority-select"
              >
                <option
                  v-for="opt in COURSE_TASK_PRIORITY_OPTIONS"
                  :key="opt.value"
                  :value="opt.value"
                >
                  {{ opt.label }}
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="task-minutes">预计完成时长（分钟，选填）</Label>
              <Input
                id="task-minutes"
                v-model="form.estimatedMinutes"
                type="number"
                min="1"
                max="10080"
                :disabled="!canEdit"
                placeholder="例如：30"
                data-testid="task-minutes-input"
              />
            </div>

            <div class="flex flex-col gap-1.5 md:col-span-2">
              <Label for="task-due">
                截止时间（选填，北京时间精确到分钟，含所选分钟全部时间）{{
                  isPublished ? '· 已发布后仅可延后' : ''
                }}
              </Label>
              <div class="flex flex-wrap items-center gap-2">
                <Input
                  id="task-due"
                  v-model="form.dueAtBeijing"
                  type="datetime-local"
                  :min="isPublished && originalDueInput ? originalDueInput : undefined"
                  :disabled="!canEditDueAt"
                  class="max-w-xs"
                  data-testid="task-due-input"
                />
                <Button
                  v-if="!isPublished && canEdit && form.dueAtBeijing"
                  type="button"
                  variant="ghost"
                  size="sm"
                  data-testid="clear-task-due-btn"
                  @click="form.dueAtBeijing = ''"
                >
                  清除截止时间
                </Button>
                <span v-if="detail?.dueAt" class="text-xs text-muted-foreground">
                  当前已存：{{ formatUtcToBeijingMinute(detail.dueAt) }}
                </span>
              </div>
              <p class="text-[11px] text-muted-foreground">
                <template v-if="isPublished && detail?.dueAt">
                  已发布任务的截止时间只能保持不变或延后（不得缩短或清空），延期后按新截止时间重算展示状态且不改写历史完成记录。
                </template>
                <template v-else-if="isPublished">
                  原任务未设置截止时间，发布后不能新增截止时间；如需设置请复制为新草稿后重新发布。
                </template>
                <template v-else>
                  例：选择 2026-12-28 23:59，学生在北京时间 2026-12-28 23:59:59 内完成均算按时，次日
                  00:00:00 起判逾期。
                </template>
              </p>
            </div>

            <div class="flex flex-col gap-1.5 md:col-span-2">
              <Label for="task-instructions">任务说明（发布必填，多行纯文本）</Label>
              <textarea
                id="task-instructions"
                v-model="form.instructions"
                :disabled="!canEdit"
                rows="5"
                maxlength="5000"
                placeholder="说明学生需要完成的具体阅读、整理或练习步骤..."
                class="w-full rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
                data-testid="task-instructions-input"
              />
            </div>

            <div class="flex flex-col gap-1.5 md:col-span-2">
              <Label for="task-objective">学习目标（选填）</Label>
              <textarea
                id="task-objective"
                v-model="form.learningObjective"
                :disabled="!canEdit"
                rows="2"
                maxlength="2000"
                placeholder="完成任务后希望学生掌握或理解的要点..."
                class="w-full rounded-md border border-input bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
                data-testid="task-objective-input"
              />
            </div>
          </div>

          <Separator />

          <div class="flex flex-col gap-2">
            <Label>
              关联知识点（发布前至少 1 个本课有效知识点，不能关联章节）{{
                isPublished ? '· 已发布后冻结不可修改' : ''
              }}
            </Label>
            <TaskKnowledgePointPicker
              v-model="form.pointIds"
              :all-nodes-flat="allNodesFlat"
              :existing-refs="detail?.knowledgePoints ?? []"
              :disabled="!canEdit || isPublished"
            />
            <p v-if="isPublished" class="text-[11px] text-muted-foreground">
              已发布任务的关联知识点已冻结，不能新增或移除；如需调整知识点请复制为新草稿后重新发布。
            </p>
          </div>
        </form>

        <template v-if="detail">
          <Separator />
          <div class="grid gap-3 text-xs text-muted-foreground sm:grid-cols-3">
            <div>
              <span class="font-medium text-foreground">创建教师：</span>
              {{ detail.createdBy?.realName || '—' }}（{{ detail.createdBy?.username || '—' }}）
            </div>
            <div>
              <span class="font-medium text-foreground">最后修改：</span>
              {{ detail.updatedBy?.realName || '—' }} ·
              {{ formatUtcToBeijingMinute(detail.updateTime) }}
            </div>
            <div>
              <span class="font-medium text-foreground">实际发布：</span>
              <template v-if="detail.publishedBy">
                {{ detail.publishedBy.realName }} ·
                {{ formatUtcToBeijingMinute(detail.publishedAt) }}
              </template>
              <template v-else>尚未发布</template>
            </div>
          </div>
          <p
            v-if="detail.withdrawnAt"
            class="mt-2 text-xs text-destructive"
            data-testid="editor-withdrawn-at"
          >
            撤回时间：{{ formatUtcToBeijingMinute(detail.withdrawnAt) }}
          </p>
        </template>
      </template>
    </CardContent>

    <TaskPublishPreviewDialog
      v-if="detail"
      v-model:open="previewOpen"
      :course-id="courseId"
      :task-id="detail.id"
      @published="handlePublished"
      @conflict="
        (msg) => {
          versionConflict = true
          saveError = msg
        }
      "
    />

    <TaskGradingSheet
      v-if="detail"
      v-model:open="gradingOpen"
      :course-id="courseId"
      :task-id="detail.id"
      :initial-status="gradingInitialStatus"
    />

    <TaskHistoryDrawer
      v-if="detail"
      v-model:open="historyOpen"
      :course-id="courseId"
      :task-id="detail.id"
    />
  </Card>
</template>

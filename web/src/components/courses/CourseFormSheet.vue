<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { AlertCircle, Check, Loader2, RefreshCw, ShieldAlert } from 'lucide-vue-next'
import { createCourseApi, fetchCourseDetailApi, updateCourseApi } from '@/api/courses'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  buildAcademicYearOptions,
  COURSE_COVER_PRESETS,
  COURSE_DUPLICATE_ARCHIVED_CODE,
  COURSE_DUPLICATE_OFFERING_CODE,
  COURSE_IDEMPOTENCY_CONFLICT_CODE,
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_TERM_OPTIONS,
  COURSE_VERSION_CONFLICT_CODE,
  generateIdempotencyKey,
  inferCurrentSemester,
  type CourseCoverKey,
  type CourseDetail,
  type CourseTerm,
  type CreateCoursePayload,
  type UpdateCoursePayload,
} from '@/types/course'
import { isApiError } from '@/utils/request'

interface CourseFormSnapshot {
  name: string
  className: string
  academicYear: number
  term: CourseTerm
  description: string
  objective: string
  coverKey: CourseCoverKey
  startDate: string
  endDate: string
}

const props = withDefaults(
  defineProps<{
    open: boolean
    mode: 'create' | 'edit'
    course?: CourseDetail | null
  }>(),
  {
    course: null,
  },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
  saved: [course: CourseDetail]
  refreshed: [course: CourseDetail]
}>()

const form = reactive<CourseFormSnapshot>({
  name: '',
  className: '',
  academicYear: inferCurrentSemester().academicYear,
  term: inferCurrentSemester().term,
  description: '',
  objective: '',
  coverKey: 'preset-emerald',
  startDate: '',
  endDate: '',
})

const initialSnapshot = ref<CourseFormSnapshot | null>(null)
const baseVersion = ref<number | null>(null)
const submitting = ref(false)
const refreshingLatest = ref(false)
const formError = ref('')
const errorTitle = ref('无法保存课程')
const errorKind = ref<
  'generic' | 'duplicate_archived' | 'version_conflict' | 'status_not_allowed' | 'forbidden'
>('generic')
const noticeMessage = ref('')
const showDiscardConfirm = ref(false)
const latestFetchedCourse = ref<CourseDetail | null>(null)

// 幂等键：同一份创建载荷重试时复用，表单字段变化、关闭抽屉或创建成功后重置
const idempotencyKey = ref<string | null>(null)
let lastSubmitPayloadSignature = ''
let submitSeq = 0
let refreshSeq = 0
let unmounted = false

const academicYearOptions = computed(() => {
  const baseYears = buildAcademicYearOptions()
  if (!baseYears.includes(form.academicYear)) {
    return [form.academicYear, ...baseYears].sort((a, b) => b - a)
  }
  return baseYears
})

function cloneSnapshot(src: CourseFormSnapshot): CourseFormSnapshot {
  return {
    name: src.name,
    className: src.className,
    academicYear: src.academicYear,
    term: src.term,
    description: src.description,
    objective: src.objective,
    coverKey: src.coverKey,
    startDate: src.startDate,
    endDate: src.endDate,
  }
}

function normalizeSnapshot(src: CourseFormSnapshot): CourseFormSnapshot {
  return {
    name: src.name.trim(),
    className: src.className.trim(),
    academicYear: Number(src.academicYear),
    term: src.term,
    description: src.description.trim(),
    objective: src.objective.trim(),
    coverKey: src.coverKey,
    startDate: src.startDate.trim(),
    endDate: src.endDate.trim(),
  }
}

function normalizeCoverKey(key?: string | null): CourseCoverKey {
  const match = COURSE_COVER_PRESETS.find((preset) => preset.key === key)
  return match ? match.key : 'preset-emerald'
}

const isDirty = computed(() => {
  if (!initialSnapshot.value) return false
  const current = normalizeSnapshot(form)
  const initial = normalizeSnapshot(initialSnapshot.value)
  return (
    current.name !== initial.name ||
    current.className !== initial.className ||
    current.academicYear !== initial.academicYear ||
    current.term !== initial.term ||
    current.description !== initial.description ||
    current.objective !== initial.objective ||
    current.coverKey !== initial.coverKey ||
    current.startDate !== initial.startDate ||
    current.endDate !== initial.endDate
  )
})

function resetErrors() {
  formError.value = ''
  errorTitle.value = '无法保存课程'
  errorKind.value = 'generic'
  noticeMessage.value = ''
}

function resetIdempotencyKey() {
  idempotencyKey.value = null
  lastSubmitPayloadSignature = ''
}

function hydrateFromDefaults() {
  const semester = inferCurrentSemester()
  const defaults: CourseFormSnapshot = {
    name: '',
    className: '',
    academicYear: semester.academicYear,
    term: semester.term,
    description: '',
    objective: '',
    coverKey: 'preset-emerald',
    startDate: '',
    endDate: '',
  }
  Object.assign(form, defaults)
  initialSnapshot.value = cloneSnapshot(defaults)
  baseVersion.value = null
  latestFetchedCourse.value = null
  showDiscardConfirm.value = false
  resetErrors()
  resetIdempotencyKey()
}

function hydrateFromCourse(course: CourseDetail) {
  const snapshot: CourseFormSnapshot = {
    name: course.name,
    className: course.className,
    academicYear: course.academicYear,
    term: course.term,
    description: course.description ?? '',
    objective: course.objective ?? '',
    coverKey: normalizeCoverKey(course.coverKey),
    startDate: course.startDate ?? '',
    endDate: course.endDate ?? '',
  }
  Object.assign(form, snapshot)
  initialSnapshot.value = cloneSnapshot(snapshot)
  baseVersion.value = course.version
  latestFetchedCourse.value = null
  showDiscardConfirm.value = false
  resetErrors()
  resetIdempotencyKey()
}

function validateForm(norm: CourseFormSnapshot): string | null {
  if (!norm.name) return '请填写课程名称'
  if (norm.name.length > 128) return '课程名称不能超过 128 个字符'
  if (!norm.className) return '请填写教学班名称'
  if (norm.className.length > 128) return '教学班名称不能超过 128 个字符'
  if (
    !Number.isInteger(norm.academicYear) ||
    norm.academicYear < 2000 ||
    norm.academicYear > 2100
  ) {
    return '请选择有效的学年（2000–2100）'
  }
  if (norm.description.length > 2000) return '课程简介不能超过 2000 个字符'
  if (norm.objective.length > 2000) return '课程目标不能超过 2000 个字符'
  if (norm.startDate && norm.endDate && norm.startDate > norm.endDate) {
    return '开课日期不能晚于结课日期'
  }
  return null
}

function buildCreatePayload(norm: CourseFormSnapshot): CreateCoursePayload {
  const payload: CreateCoursePayload = {
    name: norm.name,
    className: norm.className,
    academicYear: norm.academicYear,
    term: norm.term,
    coverKey: norm.coverKey,
  }
  if (norm.description) payload.description = norm.description
  if (norm.objective) payload.objective = norm.objective
  if (norm.startDate) payload.startDate = norm.startDate
  if (norm.endDate) payload.endDate = norm.endDate
  return payload
}

function buildPatchPayload(
  norm: CourseFormSnapshot,
  initial: CourseFormSnapshot,
  version: number,
): { payload: UpdateCoursePayload; hasChanges: boolean } {
  const payload: UpdateCoursePayload = { version }
  let hasChanges = false

  if (norm.name !== initial.name) {
    payload.name = norm.name
    hasChanges = true
  }
  if (norm.className !== initial.className) {
    payload.className = norm.className
    hasChanges = true
  }
  if (norm.academicYear !== initial.academicYear) {
    payload.academicYear = norm.academicYear
    hasChanges = true
  }
  if (norm.term !== initial.term) {
    payload.term = norm.term
    hasChanges = true
  }
  if (norm.coverKey !== initial.coverKey) {
    payload.coverKey = norm.coverKey
    hasChanges = true
  }
  if (norm.description !== initial.description) {
    payload.description = norm.description ? norm.description : null
    hasChanges = true
  }
  if (norm.objective !== initial.objective) {
    payload.objective = norm.objective ? norm.objective : null
    hasChanges = true
  }
  if (norm.startDate !== initial.startDate) {
    payload.startDate = norm.startDate ? norm.startDate : null
    hasChanges = true
  }
  if (norm.endDate !== initial.endDate) {
    payload.endDate = norm.endDate ? norm.endDate : null
    hasChanges = true
  }

  return { payload, hasChanges }
}

// 创建模式下任意表单字段变化均重置幂等键，保证不同载荷不会误用旧键
watch(
  () => ({
    name: form.name,
    className: form.className,
    academicYear: form.academicYear,
    term: form.term,
    description: form.description,
    objective: form.objective,
    coverKey: form.coverKey,
    startDate: form.startDate,
    endDate: form.endDate,
  }),
  () => {
    if (props.mode === 'create' && lastSubmitPayloadSignature) {
      const currentSig = JSON.stringify(buildCreatePayload(normalizeSnapshot(form)))
      if (currentSig !== lastSubmitPayloadSignature) {
        resetIdempotencyKey()
      }
    }
    if (showDiscardConfirm.value && !isDirty.value) {
      showDiscardConfirm.value = false
    }
  },
)

watch(
  [() => props.open, () => props.mode, () => props.course?.id],
  ([isOpen, nextMode, nextCourseId], prev) => {
    const prevOpen = prev?.[0] ?? false
    const prevCourseId = prev?.[2]
    if (!isOpen) {
      submitSeq += 1
      refreshSeq += 1
      showDiscardConfirm.value = false
      resetErrors()
      resetIdempotencyKey()
      latestFetchedCourse.value = null
      return
    }
    // 面板已打开且存在未保存修改时，父层切换课程 ID 不得静默覆盖本地编辑
    if (
      prevOpen &&
      nextMode === 'edit' &&
      prevCourseId &&
      nextCourseId &&
      prevCourseId !== nextCourseId &&
      isDirty.value
    ) {
      showDiscardConfirm.value = true
      return
    }
    if (nextMode === 'edit' && props.course) {
      hydrateFromCourse(props.course)
    } else {
      hydrateFromDefaults()
    }
  },
  { immediate: true },
)

async function handleSubmit() {
  if (submitting.value) return
  resetErrors()

  const norm = normalizeSnapshot(form)
  const validationError = validateForm(norm)
  if (validationError) {
    formError.value = validationError
    return
  }

  if (props.mode === 'create') {
    const payload = buildCreatePayload(norm)
    const signature = JSON.stringify(payload)
    if (!idempotencyKey.value || signature !== lastSubmitPayloadSignature) {
      idempotencyKey.value = generateIdempotencyKey()
      lastSubmitPayloadSignature = signature
    }
    const keyToUse = idempotencyKey.value
    submitting.value = true
    const seq = ++submitSeq

    try {
      const created = await createCourseApi(payload, keyToUse)
      if (unmounted || !props.open || seq !== submitSeq) return
      resetIdempotencyKey()
      initialSnapshot.value = cloneSnapshot(norm)
      emit('saved', created)
      emit('update:open', false)
    } catch (err) {
      if (unmounted || !props.open || seq !== submitSeq) return
      if (isApiError(err)) {
        if (err.kind === 'forbidden') {
          errorKind.value = 'forbidden'
          errorTitle.value = '无权创建课程（403）'
          formError.value = err.message || '当前账号无创建课程权限，登录会话已保留。'
        } else if (err.businessCode === COURSE_DUPLICATE_ARCHIVED_CODE) {
          errorKind.value = 'duplicate_archived'
          errorTitle.value = '存在同名的已归档课程'
          formError.value =
            err.message ||
            '同一学年学期下已存在同名同教学班的归档课程，可在课程列表筛选“已归档”后恢复原课程。'
        } else if (err.businessCode === COURSE_DUPLICATE_OFFERING_CODE) {
          errorTitle.value = '重复开课冲突'
          formError.value =
            err.message || '同一学年学期下已存在同名同教学班的筹备或进行中课程，请核对后重试。'
        } else if (err.businessCode === COURSE_IDEMPOTENCY_CONFLICT_CODE) {
          resetIdempotencyKey()
          errorTitle.value = '重复提交参数不一致'
          formError.value =
            err.message || '检测到与先前请求冲突的幂等标识，已重置提交凭证，请核对内容后重新提交。'
        } else {
          formError.value = err.message || '创建课程失败，请稍后重试'
        }
      } else {
        formError.value = err instanceof Error && err.message ? err.message : '创建课程失败，请重试'
      }
    } finally {
      if (seq === submitSeq) {
        submitting.value = false
      }
    }
    return
  }

  // Edit mode: minimal PATCH diff + optimistic locking
  if (!props.course || !initialSnapshot.value || baseVersion.value === null) {
    formError.value = '缺少课程上下文信息，请关闭后重试'
    return
  }

  const initialNorm = normalizeSnapshot(initialSnapshot.value)
  const { payload, hasChanges } = buildPatchPayload(norm, initialNorm, baseVersion.value)
  if (!hasChanges) {
    noticeMessage.value = '未检测到任何修改'
    return
  }

  submitting.value = true
  const seq = ++submitSeq
  try {
    const updated = await updateCourseApi(props.course.id, payload)
    if (unmounted || !props.open || seq !== submitSeq) return
    hydrateFromCourse(updated)
    emit('saved', updated)
    emit('update:open', false)
  } catch (err) {
    if (unmounted || !props.open || seq !== submitSeq) return
    if (isApiError(err)) {
      if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        // 版本冲突：保留本地输入，禁止静默覆盖，提供刷新按钮
        errorKind.value = 'version_conflict'
        errorTitle.value = '课程已被他人更新（版本冲突）'
        formError.value =
          err.message ||
          '该课程信息在您编辑期间已被其他操作修改。您的本地输入已保留，请刷新最新数据后核对再提交。'
      } else if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        errorKind.value = 'status_not_allowed'
        errorTitle.value = '课程状态已变更，当前不可编辑'
        formError.value =
          err.message || '该课程可能已被归档，当前处于只读状态。请刷新最新状态后再查看。'
      } else if (err.kind === 'forbidden') {
        errorKind.value = 'forbidden'
        errorTitle.value = '无权编辑课程（403）'
        formError.value = err.message || '当前账号无权编辑此课程，登录会话已保留。'
      } else if (err.businessCode === COURSE_DUPLICATE_ARCHIVED_CODE) {
        errorKind.value = 'duplicate_archived'
        errorTitle.value = '与已归档课程冲突'
        formError.value =
          err.message ||
          '同一学年学期下已存在同名同教学班的归档课程，可在“已归档”列表中恢复原课程。'
      } else if (err.businessCode === COURSE_DUPLICATE_OFFERING_CODE) {
        errorTitle.value = '重复开课冲突'
        formError.value =
          err.message || '同一学年学期下已存在同名同教学班的筹备或进行中课程，请核对后重试。'
      } else {
        formError.value = err.message || '保存课程修改失败，请稍后重试'
      }
    } else {
      formError.value =
        err instanceof Error && err.message ? err.message : '保存课程修改失败，请稍后重试'
    }
  } finally {
    if (seq === submitSeq) {
      submitting.value = false
    }
  }
}

async function handleRefreshLatest() {
  if (!props.course || refreshingLatest.value) return
  const requestedCourseId = props.course.id
  const seq = ++refreshSeq
  refreshingLatest.value = true
  try {
    const latest = await fetchCourseDetailApi(requestedCourseId)
    if (unmounted || !props.open || seq !== refreshSeq || props.course?.id !== requestedCourseId) {
      return
    }
    latestFetchedCourse.value = latest
    emit('refreshed', latest)
    noticeMessage.value = `已获取最新课程数据（版本 v${latest.version}）。您的本地输入仍已保留，可核对后决定是否加载最新内容。`
  } catch (err) {
    if (unmounted || !props.open || seq !== refreshSeq || props.course?.id !== requestedCourseId) {
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      errorKind.value = 'forbidden'
      errorTitle.value = '无权访问课程（403）'
      formError.value = err.message || '您已无权访问该课程'
    } else {
      formError.value =
        err instanceof Error && err.message ? err.message : '刷新最新数据失败，请稍后重试'
    }
  } finally {
    if (seq === refreshSeq) {
      refreshingLatest.value = false
    }
  }
}

function applyLatestCourseToForm() {
  if (!latestFetchedCourse.value) return
  hydrateFromCourse(latestFetchedCourse.value)
}

function requestClose() {
  if (submitting.value) return
  if (isDirty.value) {
    showDiscardConfirm.value = true
    return
  }
  emit('update:open', false)
}

function confirmDiscardAndClose() {
  showDiscardConfirm.value = false
  resetIdempotencyKey()
  emit('update:open', false)
}

function handleOpenChange(value: boolean) {
  if (!value) {
    requestClose()
    return
  }
  emit('update:open', true)
}

function handleBeforeUnload(event: BeforeUnloadEvent) {
  if (props.open && isDirty.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

onBeforeRouteLeave(() => {
  if (props.open && isDirty.value) {
    showDiscardConfirm.value = true
    return false
  }
  return true
})

onMounted(() => {
  if (typeof window !== 'undefined') {
    window.addEventListener('beforeunload', handleBeforeUnload)
  }
})

onBeforeUnmount(() => {
  unmounted = true
  submitSeq += 1
  refreshSeq += 1
  if (typeof window !== 'undefined') {
    window.removeEventListener('beforeunload', handleBeforeUnload)
  }
  resetIdempotencyKey()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      :close-label="mode === 'create' ? '关闭创建课程面板' : '关闭编辑课程面板'"
      class="w-full max-w-lg bg-background text-foreground"
    >
      <div class="flex h-full flex-col">
        <div class="border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="text-base font-semibold text-foreground">
            {{ mode === 'create' ? '创建课程' : '编辑课程信息' }}
          </SheetTitle>
          <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
            {{
              mode === 'create'
                ? '新建课程默认处于“筹备中”状态，创建者自动成为课程负责人。'
                : '仅提交已修改的字段；清空选填项将显式清除原内容。'
            }}
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <!-- Dirty close confirmation bar -->
          <Alert
            v-if="showDiscardConfirm"
            variant="destructive"
            class="mb-4"
            data-testid="course-form-discard-alert"
          >
            <AlertCircle />
            <AlertTitle>存在未保存的修改</AlertTitle>
            <AlertDescription class="flex flex-col gap-2">
              <span>关闭面板后当前未保存的内容将丢失，确定放弃修改吗？</span>
              <div class="flex items-center gap-2 pt-1">
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  data-testid="course-form-keep-editing-btn"
                  @click="showDiscardConfirm = false"
                >
                  继续编辑
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="destructive"
                  data-testid="course-form-confirm-discard-btn"
                  @click="confirmDiscardAndClose"
                >
                  放弃修改并关闭
                </Button>
              </div>
            </AlertDescription>
          </Alert>

          <form
            class="flex flex-col gap-4"
            novalidate
            data-testid="course-form"
            @submit.prevent="handleSubmit"
          >
            <!-- Error / conflict alerts -->
            <Alert
              v-if="formError"
              :variant="errorKind === 'duplicate_archived' ? 'accent' : 'destructive'"
              data-testid="course-form-error"
            >
              <ShieldAlert v-if="errorKind === 'forbidden'" />
              <AlertCircle v-else />
              <AlertTitle>{{ errorTitle }}</AlertTitle>
              <AlertDescription class="flex flex-col gap-2">
                <span>{{ formError }}</span>
                <span v-if="errorKind === 'duplicate_archived'" class="text-xs">
                  提示：可前往课程列表将状态筛选为“已归档”，找到原课程后执行恢复操作。
                </span>
                <div
                  v-if="errorKind === 'version_conflict' || errorKind === 'status_not_allowed'"
                  class="flex flex-wrap gap-2 pt-1"
                >
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    data-testid="course-form-refresh-btn"
                    :disabled="refreshingLatest"
                    @click="handleRefreshLatest"
                  >
                    <RefreshCw :class="refreshingLatest ? 'animate-spin' : ''" />
                    <span>{{ refreshingLatest ? '正在刷新...' : '刷新最新数据' }}</span>
                  </Button>
                  <Button
                    v-if="latestFetchedCourse"
                    type="button"
                    size="sm"
                    variant="secondary"
                    data-testid="course-form-apply-latest-btn"
                    @click="applyLatestCourseToForm"
                  >
                    应用最新数据（重置表单）
                  </Button>
                </div>
              </AlertDescription>
            </Alert>

            <Alert v-if="noticeMessage" variant="accent" data-testid="course-form-notice">
              <AlertCircle />
              <AlertDescription>{{ noticeMessage }}</AlertDescription>
            </Alert>

            <div class="flex flex-col gap-1.5">
              <Label for="course-name">课程名称 *</Label>
              <Input
                id="course-name"
                v-model="form.name"
                maxlength="128"
                data-testid="course-name-input"
                placeholder="如：数据结构与算法"
                :disabled="submitting"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="course-class-name">教学班名称 *</Label>
              <Input
                id="course-class-name"
                v-model="form.className"
                maxlength="128"
                data-testid="course-class-name-input"
                placeholder="如：计科 2024 级 1-2 合班"
                :disabled="submitting"
              />
            </div>

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="course-academic-year">学年 *</Label>
                <select
                  id="course-academic-year"
                  v-model.number="form.academicYear"
                  data-testid="course-academic-year-select"
                  :disabled="submitting"
                  class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none transition-colors focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:opacity-50"
                >
                  <option v-for="year in academicYearOptions" :key="year" :value="year">
                    {{ year }}–{{ year + 1 }} 学年
                  </option>
                </select>
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="course-term">学期 *</Label>
                <select
                  id="course-term"
                  v-model="form.term"
                  data-testid="course-term-select"
                  :disabled="submitting"
                  class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none transition-colors focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:opacity-50"
                >
                  <option v-for="opt in COURSE_TERM_OPTIONS" :key="opt.value" :value="opt.value">
                    {{ opt.label }}
                  </option>
                </select>
              </div>
            </div>

            <Separator />

            <div class="flex flex-col gap-2">
              <Label>课程封面预设</Label>
              <div class="grid grid-cols-3 gap-2 sm:grid-cols-6">
                <button
                  v-for="preset in COURSE_COVER_PRESETS"
                  :key="preset.key"
                  type="button"
                  :aria-label="`选择${preset.label}封面`"
                  :aria-pressed="form.coverKey === preset.key"
                  :data-testid="`cover-preset-${preset.key}`"
                  :disabled="submitting"
                  :class="[
                    'group relative flex h-11 flex-col items-center justify-center rounded-md border text-xs font-medium text-white transition-all outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2',
                    preset.swatchClass,
                    form.coverKey === preset.key
                      ? 'border-primary ring-2 ring-primary/50 ring-offset-1'
                      : 'border-transparent opacity-85 hover:opacity-100',
                  ]"
                  @click="form.coverKey = preset.key"
                >
                  <Check v-if="form.coverKey === preset.key" class="size-4 drop-shadow-xs" />
                  <span v-else class="text-[11px] drop-shadow-xs">{{ preset.label }}</span>
                </button>
              </div>
            </div>

            <div class="grid gap-4 sm:grid-cols-2">
              <div class="flex flex-col gap-1.5">
                <Label for="course-start-date">开课日期（选填）</Label>
                <Input
                  id="course-start-date"
                  v-model="form.startDate"
                  type="date"
                  data-testid="course-start-date-input"
                  :disabled="submitting"
                />
              </div>

              <div class="flex flex-col gap-1.5">
                <Label for="course-end-date">结课日期（选填）</Label>
                <Input
                  id="course-end-date"
                  v-model="form.endDate"
                  type="date"
                  data-testid="course-end-date-input"
                  :disabled="submitting"
                />
              </div>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="course-description">课程简介（选填）</Label>
              <textarea
                id="course-description"
                v-model="form.description"
                rows="3"
                maxlength="2000"
                data-testid="course-description-input"
                placeholder="简要说明课程定位、内容主线与适用对象"
                :disabled="submitting"
                class="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm text-foreground shadow-xs outline-none transition-colors placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:opacity-50"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="course-objective">课程目标（选填）</Label>
              <textarea
                id="course-objective"
                v-model="form.objective"
                rows="3"
                maxlength="2000"
                data-testid="course-objective-input"
                placeholder="供后续教学任务草拟与学习计划制定参考"
                :disabled="submitting"
                class="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm text-foreground shadow-xs outline-none transition-colors placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:opacity-50"
              />
            </div>

            <div class="flex items-center justify-end gap-2 border-t border-border pt-4">
              <Button
                type="button"
                variant="outline"
                size="sm"
                :disabled="submitting"
                @click="requestClose"
              >
                取消
              </Button>
              <Button
                type="submit"
                size="sm"
                data-testid="course-form-submit-btn"
                :disabled="submitting"
              >
                <Loader2 v-if="submitting" class="animate-spin" />
                <span>
                  {{
                    submitting
                      ? mode === 'create'
                        ? '正在创建...'
                        : '正在保存...'
                      : mode === 'create'
                        ? '创建课程'
                        : '保存修改'
                  }}
                </span>
              </Button>
            </div>
          </form>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

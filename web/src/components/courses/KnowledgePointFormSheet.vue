<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { AlertCircle, Loader2, RefreshCw, ShieldAlert } from 'lucide-vue-next'
import {
  createKnowledgePointApi,
  fetchKnowledgePointDetailApi,
  updateKnowledgePointApi,
} from '@/api/courseKnowledge'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import {
  COURSE_IDEMPOTENCY_CONFLICT_CODE,
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  generateIdempotencyKey,
} from '@/types/course'
import {
  KNOWLEDGE_DIFFICULTY_OPTIONS,
  KNOWLEDGE_POINT_DUPLICATE_NAME_CODE,
  KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
  type CreateKnowledgePointPayload,
  type KnowledgeDifficulty,
  type KnowledgeNodeType,
  type KnowledgePointDetail,
  type KnowledgeTreeNode,
  type UpdateKnowledgePointPayload,
} from '@/types/courseKnowledge'
import { isApiError } from '@/utils/request'

interface NodeFormSnapshot {
  nodeType: KnowledgeNodeType
  parentId: string
  name: string
  description: string
  learningObjective: string
  difficulty: KnowledgeDifficulty | ''
  estimatedMinutes: string
  isKeyPoint: boolean
}

const props = withDefaults(
  defineProps<{
    open: boolean
    mode: 'create' | 'edit'
    courseId: string
    defaultNodeType?: KnowledgeNodeType
    defaultParent?: KnowledgeTreeNode | null
    node?: KnowledgePointDetail | null
    availableParentChapters?: KnowledgeTreeNode[]
  }>(),
  {
    defaultNodeType: 'POINT',
    defaultParent: null,
    node: null,
    availableParentChapters: () => [],
  },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
  saved: [detail: KnowledgePointDetail]
  refreshed: [detail: KnowledgePointDetail]
  forbidden: [message: string]
  statusChanged: []
  dirtyChange: [dirty: boolean]
}>()

const form = reactive<NodeFormSnapshot>({
  nodeType: 'POINT',
  parentId: '',
  name: '',
  description: '',
  learningObjective: '',
  difficulty: '',
  estimatedMinutes: '',
  isKeyPoint: false,
})

const initialSnapshot = ref<NodeFormSnapshot | null>(null)
const baseVersion = ref<number | null>(null)
const submitting = ref(false)
const refreshingLatest = ref(false)
const formError = ref('')
const errorTitle = ref('保存失败')
const errorKind = ref<'generic' | 'version_conflict' | 'status_not_allowed' | 'forbidden'>(
  'generic',
)
const noticeMessage = ref('')
const showDiscardConfirm = ref(false)
const latestFetched = ref<KnowledgePointDetail | null>(null)

const idempotencyKey = ref<string | null>(null)
let lastCreateSig = ''
let submitSeq = 0
let refreshSeq = 0
let unmounted = false

const isPoint = computed(() => form.nodeType === 'POINT')

const parentChapterOptions = computed(() => {
  const maxDepth = form.nodeType === 'CHAPTER' ? 1 : 2
  return props.availableParentChapters.filter((ch) => ch.depth <= maxDepth)
})

const selectedParentDepth = computed(() => {
  if (!form.parentId) return 0
  const found = props.availableParentChapters.find((ch) => ch.id === form.parentId)
  return found ? found.depth : 0
})

const isDirty = computed(() => {
  if (!initialSnapshot.value) return false
  const a = normalizeSnapshot(form)
  const b = normalizeSnapshot(initialSnapshot.value)
  return (
    a.nodeType !== b.nodeType ||
    a.parentId !== b.parentId ||
    a.name !== b.name ||
    a.description !== b.description ||
    a.learningObjective !== b.learningObjective ||
    a.difficulty !== b.difficulty ||
    a.estimatedMinutes !== b.estimatedMinutes ||
    a.isKeyPoint !== b.isKeyPoint
  )
})

function cloneSnapshot(s: NodeFormSnapshot): NodeFormSnapshot {
  return { ...s }
}

function normalizeSnapshot(s: NodeFormSnapshot): NodeFormSnapshot {
  return {
    nodeType: s.nodeType,
    parentId: s.parentId.trim(),
    name: s.name.trim(),
    description: s.description.trim(),
    learningObjective: s.learningObjective.trim(),
    difficulty: s.difficulty,
    estimatedMinutes: s.estimatedMinutes.trim(),
    isKeyPoint: s.isKeyPoint,
  }
}

function resetErrors() {
  formError.value = ''
  errorTitle.value = '保存失败'
  errorKind.value = 'generic'
  noticeMessage.value = ''
}

function resetIdempotencyKey() {
  idempotencyKey.value = null
  lastCreateSig = ''
}

function hydrateCreate() {
  const parentDepth = props.defaultParent?.depth ?? 0
  const nodeType: KnowledgeNodeType = parentDepth >= 2 ? 'POINT' : props.defaultNodeType
  const defaults: NodeFormSnapshot = {
    nodeType,
    parentId: props.defaultParent?.id ?? '',
    name: '',
    description: '',
    learningObjective: '',
    difficulty: '',
    estimatedMinutes: '',
    isKeyPoint: false,
  }
  Object.assign(form, defaults)
  initialSnapshot.value = cloneSnapshot(defaults)
  baseVersion.value = null
  latestFetched.value = null
  showDiscardConfirm.value = false
  resetErrors()
  resetIdempotencyKey()
}

function hydrateEdit(detail: KnowledgePointDetail) {
  const snap: NodeFormSnapshot = {
    nodeType: detail.nodeType,
    parentId: detail.parentId ?? '',
    name: detail.name,
    description: detail.description ?? '',
    learningObjective: detail.learningObjective ?? '',
    difficulty: detail.difficulty ?? '',
    estimatedMinutes: detail.estimatedMinutes != null ? String(detail.estimatedMinutes) : '',
    isKeyPoint: detail.isKeyPoint,
  }
  Object.assign(form, snap)
  initialSnapshot.value = cloneSnapshot(snap)
  baseVersion.value = detail.version
  latestFetched.value = null
  showDiscardConfirm.value = false
  resetErrors()
  resetIdempotencyKey()
}

watch(
  () => form.nodeType,
  (nextType) => {
    if (props.mode === 'create' && nextType === 'CHAPTER' && selectedParentDepth.value >= 2) {
      form.parentId = ''
    }
  },
)

watch(
  [() => props.open, isDirty],
  ([isOpen, dirty]) => {
    emit('dirtyChange', isOpen && dirty)
  },
  { immediate: true },
)

watch(
  [
    () => props.open,
    () => props.mode,
    () => props.courseId,
    () => props.node?.id,
    () => props.defaultParent?.id,
    () => props.defaultNodeType,
  ],
  ([isOpen, nextMode, nextCourseId, nextNodeId], prev) => {
    const prevOpen = prev?.[0] ?? false
    const prevCourseId = prev?.[2]
    const prevNodeId = prev?.[3]
    if (!isOpen) {
      submitSeq += 1
      refreshSeq += 1
      showDiscardConfirm.value = false
      resetErrors()
      resetIdempotencyKey()
      latestFetched.value = null
      return
    }
    if (
      prevOpen &&
      isDirty.value &&
      ((prevCourseId && nextCourseId && prevCourseId !== nextCourseId) ||
        (prevNodeId && nextNodeId && prevNodeId !== nextNodeId))
    ) {
      showDiscardConfirm.value = true
      return
    }
    if (nextMode === 'edit' && props.node) {
      hydrateEdit(props.node)
    } else {
      hydrateCreate()
    }
  },
  { immediate: true },
)

function validate(norm: NodeFormSnapshot): string | null {
  if (!norm.name) return '请填写名称'
  if (norm.name.length > 128) return '名称不能超过 128 个字符'
  if (norm.description.length > 2000) return '说明不能超过 2000 个字符'
  if (norm.nodeType === 'POINT') {
    if (norm.learningObjective.length > 2000) return '学习目标不能超过 2000 个字符'
    if (norm.estimatedMinutes) {
      const parsed = Number(norm.estimatedMinutes)
      if (!Number.isInteger(parsed) || parsed < 1 || parsed > 10080) {
        return '预计学习时长须为 1–10080 之间的整数（分钟）'
      }
    }
  }
  return null
}

function buildCreatePayload(norm: NodeFormSnapshot): CreateKnowledgePointPayload {
  const payload: CreateKnowledgePointPayload = {
    nodeType: norm.nodeType,
    parentId: norm.parentId ? norm.parentId : null,
    name: norm.name,
  }
  if (norm.description) payload.description = norm.description
  if (norm.nodeType === 'POINT') {
    if (norm.learningObjective) payload.learningObjective = norm.learningObjective
    if (norm.difficulty) payload.difficulty = norm.difficulty
    if (norm.estimatedMinutes) payload.estimatedMinutes = Number(norm.estimatedMinutes)
    payload.isKeyPoint = norm.isKeyPoint
  }
  return payload
}

function buildPatchPayload(
  norm: NodeFormSnapshot,
  initial: NodeFormSnapshot,
  version: number,
): { payload: UpdateKnowledgePointPayload; hasChanges: boolean } {
  const payload: UpdateKnowledgePointPayload = { version }
  let hasChanges = false
  if (norm.name !== initial.name) {
    payload.name = norm.name
    hasChanges = true
  }
  if (norm.description !== initial.description) {
    payload.description = norm.description ? norm.description : null
    hasChanges = true
  }
  if (norm.nodeType === 'POINT') {
    if (norm.learningObjective !== initial.learningObjective) {
      payload.learningObjective = norm.learningObjective ? norm.learningObjective : null
      hasChanges = true
    }
    if (norm.difficulty !== initial.difficulty) {
      payload.difficulty = norm.difficulty ? norm.difficulty : null
      hasChanges = true
    }
    if (norm.estimatedMinutes !== initial.estimatedMinutes) {
      payload.estimatedMinutes = norm.estimatedMinutes ? Number(norm.estimatedMinutes) : null
      hasChanges = true
    }
    if (norm.isKeyPoint !== initial.isKeyPoint) {
      payload.isKeyPoint = norm.isKeyPoint
      hasChanges = true
    }
  }
  return { payload, hasChanges }
}

async function handleSubmit() {
  if (submitting.value) return
  resetErrors()
  const norm = normalizeSnapshot(form)
  const validationErr = validate(norm)
  if (validationErr) {
    formError.value = validationErr
    return
  }

  if (props.mode === 'create') {
    const payload = buildCreatePayload(norm)
    const sig = JSON.stringify(payload)
    if (!idempotencyKey.value || sig !== lastCreateSig) {
      idempotencyKey.value = generateIdempotencyKey()
      lastCreateSig = sig
    }
    const keyToUse = idempotencyKey.value
    submitting.value = true
    const seq = ++submitSeq
    try {
      const created = await createKnowledgePointApi(props.courseId, payload, keyToUse)
      if (unmounted || !props.open || seq !== submitSeq) return
      resetIdempotencyKey()
      initialSnapshot.value = cloneSnapshot(norm)
      emit('saved', created)
      emit('update:open', false)
    } catch (err) {
      if (unmounted || !props.open || seq !== submitSeq) return
      handleApiError(err, '创建失败')
    } finally {
      if (seq === submitSeq) submitting.value = false
    }
    return
  }

  if (!props.node || !initialSnapshot.value || baseVersion.value === null) {
    formError.value = '缺少节点上下文，请关闭重试'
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
    const updated = await updateKnowledgePointApi(props.courseId, props.node.id, payload)
    if (unmounted || !props.open || seq !== submitSeq) return
    hydrateEdit(updated)
    emit('saved', updated)
    emit('update:open', false)
  } catch (err) {
    if (unmounted || !props.open || seq !== submitSeq) return
    handleApiError(err, '保存修改失败')
  } finally {
    if (seq === submitSeq) submitting.value = false
  }
}

function handleApiError(err: unknown, fallback: string) {
  if (isApiError(err)) {
    if (err.kind === 'forbidden') {
      errorKind.value = 'forbidden'
      errorTitle.value = '无权执行该操作（403）'
      formError.value = err.message || '您无权维护该课程目录，当前会话仍保持有效。'
      emit('forbidden', formError.value)
      return
    }
    if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      errorKind.value = 'version_conflict'
      errorTitle.value = '节点已被他人更新（版本冲突）'
      formError.value = err.message || '您的本地输入已保留，请先刷新最新数据核对后再提交。'
      return
    }
    if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      errorKind.value = 'status_not_allowed'
      errorTitle.value = '课程状态已变更，当前只读'
      formError.value = err.message || '课程可能已归档，禁止继续维护目录。'
      emit('statusChanged')
      return
    }
    if (err.businessCode === KNOWLEDGE_POINT_DUPLICATE_NAME_CODE) {
      errorTitle.value = '同级名称重复'
      formError.value = err.message || '同一层级下已存在同名节点，请修改名称。'
      return
    }
    if (err.businessCode === KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE) {
      errorTitle.value = '目录层级或结构冲突'
      formError.value = err.message || '当前层级结构不符合最多三级目录规范。'
      return
    }
    if (err.businessCode === COURSE_IDEMPOTENCY_CONFLICT_CODE) {
      resetIdempotencyKey()
      errorTitle.value = '重复提交参数不一致'
      formError.value = err.message || '已重置提交凭证，请核对内容后重新提交。'
      return
    }
    formError.value = err.message || fallback
    return
  }
  formError.value = err instanceof Error && err.message ? err.message : fallback
}

async function handleRefreshLatest() {
  if (!props.node || refreshingLatest.value) return
  const targetId = props.node.id
  const seq = ++refreshSeq
  refreshingLatest.value = true
  try {
    const latest = await fetchKnowledgePointDetailApi(props.courseId, targetId)
    if (unmounted || !props.open || seq !== refreshSeq || props.node?.id !== targetId) return
    latestFetched.value = latest
    emit('refreshed', latest)
    noticeMessage.value = `已获取最新节点数据（v${latest.version}）。您的本地输入已保留，可核对后决定是否加载最新内容。`
  } catch (err) {
    if (unmounted || !props.open || seq !== refreshSeq) return
    handleApiError(err, '刷新最新数据失败')
  } finally {
    if (seq === refreshSeq) refreshingLatest.value = false
  }
}

function applyLatestToForm() {
  if (!latestFetched.value) return
  hydrateEdit(latestFetched.value)
}

function rebaseVersionKeepLocalEdits() {
  if (!latestFetched.value) return
  baseVersion.value = latestFetched.value.version
  resetErrors()
  noticeMessage.value = `已将提交基线更新为最新版本 v${latestFetched.value.version}，您的本地输入已保留，点击“保存修改”即可提交。`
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
  emit('dirtyChange', false)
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

onBeforeRouteUpdate(() => {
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
  emit('dirtyChange', false)
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      :close-label="mode === 'create' ? '关闭新建目录节点面板' : '关闭编辑目录节点面板'"
      class="w-full max-w-lg bg-background text-foreground"
    >
      <div class="flex h-full flex-col">
        <div class="border-b border-border px-6 py-4 pr-12">
          <SheetTitle class="text-base font-semibold text-foreground">
            {{
              mode === 'create'
                ? form.nodeType === 'CHAPTER'
                  ? '新建章节'
                  : '新建知识点'
                : form.nodeType === 'CHAPTER'
                  ? '编辑章节'
                  : '编辑知识点'
            }}
          </SheetTitle>
          <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
            {{
              mode === 'create'
                ? '根层可直接放置知识点；目录最多三级，同级名称不能重复。'
                : '编辑仅更新属性，不改变节点稳定标识与既有引用；清空选填项将显式置空。'
            }}
          </SheetDescription>
        </div>

        <div class="flex-1 overflow-y-auto px-6 py-5">
          <Alert
            v-if="showDiscardConfirm"
            variant="destructive"
            class="mb-4"
            data-testid="kp-form-discard-alert"
          >
            <AlertCircle />
            <AlertTitle>存在未保存的修改</AlertTitle>
            <AlertDescription class="flex flex-col gap-2">
              <span>关闭面板后未保存的内容将丢失，确定放弃修改吗？</span>
              <div class="flex items-center gap-2 pt-1">
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  @click="showDiscardConfirm = false"
                >
                  继续编辑
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="destructive"
                  data-testid="kp-form-confirm-discard"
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
            data-testid="kp-form"
            @submit.prevent="handleSubmit"
          >
            <Alert v-if="formError" variant="destructive" data-testid="kp-form-error">
              <ShieldAlert v-if="errorKind === 'forbidden'" />
              <AlertCircle v-else />
              <AlertTitle>{{ errorTitle }}</AlertTitle>
              <AlertDescription class="flex flex-col gap-2">
                <span>{{ formError }}</span>
                <div v-if="errorKind === 'version_conflict'" class="flex flex-wrap gap-2 pt-1">
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    data-testid="kp-form-refresh-btn"
                    :disabled="refreshingLatest"
                    @click="handleRefreshLatest"
                  >
                    <RefreshCw :class="refreshingLatest ? 'animate-spin' : ''" />
                    <span>{{ refreshingLatest ? '正在刷新...' : '刷新最新数据' }}</span>
                  </Button>
                  <Button
                    v-if="latestFetched"
                    type="button"
                    size="sm"
                    variant="default"
                    data-testid="kp-form-rebase-version-btn"
                    @click="rebaseVersionKeepLocalEdits"
                  >
                    基于最新 v{{ latestFetched.version }} 保留本地修改
                  </Button>
                  <Button
                    v-if="latestFetched"
                    type="button"
                    size="sm"
                    variant="secondary"
                    data-testid="kp-form-apply-latest-btn"
                    @click="applyLatestToForm"
                  >
                    加载最新内容（重置表单）
                  </Button>
                </div>
                <p
                  v-if="latestFetched"
                  class="rounded border border-border/60 bg-background/80 px-2.5 py-1.5 text-xs text-muted-foreground"
                  data-testid="kp-form-latest-preview"
                >
                  服务端最新（v{{ latestFetched.version }}）：名称「{{ latestFetched.name }}」
                  <template v-if="latestFetched.description">
                    · 说明「{{ latestFetched.description.slice(0, 60) }}」
                  </template>
                </p>
              </AlertDescription>
            </Alert>

            <Alert v-if="noticeMessage" variant="accent" data-testid="kp-form-notice">
              <AlertCircle />
              <AlertDescription>{{ noticeMessage }}</AlertDescription>
            </Alert>

            <!-- Node type selector (create only) -->
            <div v-if="mode === 'create'" class="flex flex-col gap-1.5">
              <Label>节点类型 *</Label>
              <div class="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  data-testid="kp-type-point"
                  :disabled="submitting"
                  :class="[
                    'rounded-md border px-3 py-2 text-left text-sm transition-colors',
                    form.nodeType === 'POINT'
                      ? 'border-primary bg-primary/10 font-medium text-foreground'
                      : 'border-border bg-background text-muted-foreground hover:bg-muted/50',
                  ]"
                  @click="form.nodeType = 'POINT'"
                >
                  知识点（叶子）
                </button>
                <button
                  type="button"
                  data-testid="kp-type-chapter"
                  :disabled="submitting || selectedParentDepth >= 2"
                  :class="[
                    'rounded-md border px-3 py-2 text-left text-sm transition-colors disabled:opacity-50',
                    form.nodeType === 'CHAPTER'
                      ? 'border-primary bg-primary/10 font-medium text-foreground'
                      : 'border-border bg-background text-muted-foreground hover:bg-muted/50',
                  ]"
                  @click="form.nodeType = 'CHAPTER'"
                >
                  章节（组织目录）
                </button>
              </div>
              <p v-if="selectedParentDepth >= 2" class="text-xs text-muted-foreground">
                当前父节点为二级章节，第三级仅允许创建知识点。
              </p>
            </div>

            <!-- Parent chapter selector (create only) -->
            <div v-if="mode === 'create'" class="flex flex-col gap-1.5">
              <Label for="kp-parent-select">所属章节（留空放课程根目录）</Label>
              <select
                id="kp-parent-select"
                v-model="form.parentId"
                data-testid="kp-parent-select"
                :disabled="submitting"
                class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              >
                <option value="">课程根目录（第一级）</option>
                <option v-for="ch in parentChapterOptions" :key="ch.id" :value="ch.id">
                  {{ ch.fullPath }}（第{{ ch.depth }}级）
                </option>
              </select>
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="kp-name">{{ isPoint ? '知识点名称' : '章节名称' }} *</Label>
              <Input
                id="kp-name"
                v-model="form.name"
                maxlength="128"
                data-testid="kp-name-input"
                :placeholder="isPoint ? '如：多表连接查询' : '如：第一章 关系数据库基础'"
                :disabled="submitting"
              />
            </div>

            <div class="flex flex-col gap-1.5">
              <Label for="kp-description">说明（选填）</Label>
              <textarea
                id="kp-description"
                v-model="form.description"
                rows="3"
                maxlength="2000"
                data-testid="kp-description-input"
                placeholder="介绍学习内容范围或核心概念"
                :disabled="submitting"
                class="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm text-foreground shadow-xs outline-none placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
              />
            </div>

            <!-- POINT-only teaching attributes -->
            <template v-if="isPoint">
              <div class="flex flex-col gap-1.5">
                <Label for="kp-objective">学习目标（选填）</Label>
                <textarea
                  id="kp-objective"
                  v-model="form.learningObjective"
                  rows="3"
                  maxlength="2000"
                  data-testid="kp-objective-input"
                  placeholder="说明学生学完本知识点后应达到的能力目标"
                  :disabled="submitting"
                  class="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm text-foreground shadow-xs outline-none placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
                />
              </div>

              <div class="grid gap-4 sm:grid-cols-2">
                <div class="flex flex-col gap-1.5">
                  <Label for="kp-difficulty">难度等级（选填）</Label>
                  <select
                    id="kp-difficulty"
                    v-model="form.difficulty"
                    data-testid="kp-difficulty-select"
                    :disabled="submitting"
                    class="h-9 w-full rounded-md border border-input bg-background px-3 text-sm text-foreground shadow-xs outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40"
                  >
                    <option value="">未填写（未知）</option>
                    <option
                      v-for="opt in KNOWLEDGE_DIFFICULTY_OPTIONS"
                      :key="opt.value"
                      :value="opt.value"
                    >
                      {{ opt.label }}
                    </option>
                  </select>
                </div>

                <div class="flex flex-col gap-1.5">
                  <Label for="kp-minutes">预计学习时长（分钟，选填）</Label>
                  <Input
                    id="kp-minutes"
                    v-model="form.estimatedMinutes"
                    type="number"
                    min="1"
                    max="10080"
                    data-testid="kp-minutes-input"
                    placeholder="留空表示未填写"
                    :disabled="submitting"
                  />
                </div>
              </div>

              <label
                class="flex cursor-pointer items-center gap-2 rounded-lg border border-border px-3 py-2.5 text-sm"
              >
                <input
                  v-model="form.isKeyPoint"
                  type="checkbox"
                  data-testid="kp-keypoint-checkbox"
                  :disabled="submitting"
                  class="size-4 rounded border-input accent-primary"
                />
                <span>标记为教学重点</span>
              </label>
            </template>

            <div class="flex items-center justify-end gap-2 border-t border-border pt-4">
              <Button type="button" variant="outline" :disabled="submitting" @click="requestClose">
                取消
              </Button>
              <Button type="submit" :disabled="submitting" data-testid="kp-form-submit">
                <Loader2 v-if="submitting" class="animate-spin" />
                <span>{{
                  submitting ? '正在保存...' : mode === 'create' ? '确认创建' : '保存修改'
                }}</span>
              </Button>
            </div>
          </form>
        </div>
      </div>
    </SheetContent>
  </Sheet>
</template>

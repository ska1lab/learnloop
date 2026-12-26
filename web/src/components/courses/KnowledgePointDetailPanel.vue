<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  AlertCircle,
  Archive,
  ArrowLeft,
  Clock,
  Folder,
  GitBranch,
  Loader2,
  Move,
  Pencil,
  RotateCcw,
  Sparkles,
  Star,
  Trash2,
} from 'lucide-vue-next'
import { deleteKnowledgePointApi, updateKnowledgePointStatusApi } from '@/api/courseKnowledge'
import KnowledgePrerequisiteEditor from '@/components/courses/KnowledgePrerequisiteEditor.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Separator } from '@/components/ui/separator'
import { usePermission } from '@/composables/usePermission'
import { COURSE_STATUS_NOT_ALLOWED_CODE, COURSE_VERSION_CONFLICT_CODE } from '@/types/course'
import {
  formatKnowledgeDifficulty,
  formatKnowledgeNodeType,
  formatKnowledgeStatus,
  KNOWLEDGE_POINT_REFERENCED_CODE,
  type KnowledgePointDetail,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  courseId: string
  detail: KnowledgePointDetail
  allNodesFlat: KnowledgeTreeNode[]
  showBackButton?: boolean
}>()

const emit = defineEmits<{
  back: []
  edit: [detail: KnowledgePointDetail]
  openMove: [nodeId: string]
  selectNode: [nodeId: string]
  updated: [detail: KnowledgePointDetail]
  deleted: [nodeId: string]
  forbidden: [message: string]
  statusChanged: []
  prereqDirtyChange: [dirty: boolean]
}>()

const { hasPermission } = usePermission()

const editingPrereqs = ref(false)
const confirmAction = ref<'delete' | 'archive' | 'restore' | null>(null)
const actionBusy = ref(false)
const actionError = ref('')
let actionSeq = 0
let unmounted = false

onBeforeUnmount(() => {
  unmounted = true
  actionSeq += 1
  emit('prereqDirtyChange', false)
})

const isPoint = computed(() => props.detail.nodeType === 'POINT')
const canEdit = computed(
  () => props.detail.allowedActions.edit && hasPermission('course:knowledge:update'),
)
const canMove = computed(
  () => props.detail.allowedActions.move && hasPermission('course:knowledge:move'),
)
const canEditPrereqs = computed(
  () =>
    props.detail.allowedActions.editPrerequisites && hasPermission('course:knowledge:prerequisite'),
)
const canArchive = computed(
  () => props.detail.allowedActions.archive && hasPermission('course:knowledge:status'),
)
const canRestore = computed(
  () => props.detail.allowedActions.restore && hasPermission('course:knowledge:status'),
)
const canDelete = computed(
  () => props.detail.allowedActions.delete && hasPermission('course:knowledge:delete'),
)

watch(
  () => [props.courseId, props.detail.id],
  () => {
    editingPrereqs.value = false
    emit('prereqDirtyChange', false)
    confirmAction.value = null
    actionError.value = ''
    actionSeq += 1
  },
)

async function executeStatusChange(nextStatus: 'ACTIVE' | 'ARCHIVED') {
  if (actionBusy.value) return
  const cid = props.courseId
  const targetId = props.detail.id
  const seq = ++actionSeq
  actionBusy.value = true
  actionError.value = ''
  try {
    const updated = await updateKnowledgePointStatusApi(cid, targetId, {
      version: props.detail.version,
      status: nextStatus,
    })
    if (unmounted || seq !== actionSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    confirmAction.value = null
    emit('updated', updated)
  } catch (err) {
    if (unmounted || seq !== actionSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    handleActionError(err, nextStatus === 'ARCHIVED' ? '停用知识点失败' : '恢复知识点失败')
  } finally {
    if (seq === actionSeq) {
      actionBusy.value = false
    }
  }
}

async function executeDelete() {
  if (actionBusy.value) return
  const cid = props.courseId
  const targetId = props.detail.id
  const seq = ++actionSeq
  actionBusy.value = true
  actionError.value = ''
  try {
    await deleteKnowledgePointApi(cid, targetId, props.detail.version)
    if (unmounted || seq !== actionSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    confirmAction.value = null
    emit('deleted', targetId)
  } catch (err) {
    if (unmounted || seq !== actionSeq || props.courseId !== cid || props.detail.id !== targetId) {
      return
    }
    handleActionError(err, '删除节点失败')
  } finally {
    if (seq === actionSeq) {
      actionBusy.value = false
    }
  }
}

function handleActionError(err: unknown, fallback: string) {
  if (isApiError(err)) {
    if (err.kind === 'forbidden') {
      emit('forbidden', err.message || '无权执行该操作（403）')
      return
    }
    if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
      emit('statusChanged')
      actionError.value = err.message || '课程已归档，当前处于只读状态。'
    } else if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
      actionError.value = err.message || '该节点已被其他操作修改，请刷新后重试。'
    } else if (err.businessCode === KNOWLEDGE_POINT_REFERENCED_CODE) {
      actionError.value = err.message || '该节点存在子节点或关联引用，不能删除；可改为停用。'
    } else {
      actionError.value = err.message || fallback
    }
  } else {
    actionError.value = err instanceof Error && err.message ? err.message : fallback
  }
}
</script>

<template>
  <Card data-testid="kp-detail-panel">
    <CardHeader class="flex flex-col gap-3">
      <div v-if="showBackButton" class="lg:hidden">
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="-ml-2"
          data-testid="kp-detail-back-btn"
          @click="emit('back')"
        >
          <ArrowLeft />
          <span>返回目录</span>
        </Button>
      </div>

      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex min-w-0 flex-col gap-1.5">
          <div class="flex flex-wrap items-center gap-2">
            <component
              :is="isPoint ? Sparkles : Folder"
              class="size-4 shrink-0 text-primary"
              aria-hidden="true"
            />
            <CardTitle class="text-lg">{{ detail.name }}</CardTitle>
            <Badge variant="outline" class="text-[11px]">
              {{ formatKnowledgeNodeType(detail.nodeType) }} · 第{{ detail.depth }}级
            </Badge>
            <Badge
              :variant="detail.status === 'ARCHIVED' ? 'secondary' : 'default'"
              class="text-[11px]"
              data-testid="kp-detail-status-badge"
            >
              {{ formatKnowledgeStatus(detail.status) }}
            </Badge>
            <Badge
              v-if="detail.isKeyPoint"
              variant="outline"
              class="border-amber-500/40 bg-amber-500/10 text-[11px] text-amber-800 dark:text-amber-300"
            >
              <Star class="mr-0.5 size-3 fill-current" />
              教学重点
            </Badge>
          </div>
          <CardDescription class="text-xs" data-testid="kp-detail-fullpath">
            完整路径：{{ detail.fullPath }} · 版本 v{{ detail.version }}
          </CardDescription>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <Button
            v-if="canEdit"
            type="button"
            variant="outline"
            size="sm"
            data-testid="kp-detail-edit-btn"
            @click="emit('edit', detail)"
          >
            <Pencil />
            <span>编辑</span>
          </Button>
          <Button
            v-if="canMove"
            type="button"
            variant="outline"
            size="sm"
            data-testid="kp-detail-move-btn"
            @click="emit('openMove', detail.id)"
          >
            <Move />
            <span>移动</span>
          </Button>
          <Button
            v-if="canArchive"
            type="button"
            variant="outline"
            size="sm"
            data-testid="kp-detail-archive-btn"
            @click="confirmAction = 'archive'"
          >
            <Archive />
            <span>停用</span>
          </Button>
          <Button
            v-if="canRestore"
            type="button"
            variant="outline"
            size="sm"
            data-testid="kp-detail-restore-btn"
            @click="confirmAction = 'restore'"
          >
            <RotateCcw />
            <span>恢复使用</span>
          </Button>
          <Button
            v-if="canDelete"
            type="button"
            variant="destructive"
            size="sm"
            data-testid="kp-detail-delete-btn"
            @click="confirmAction = 'delete'"
          >
            <Trash2 />
            <span>删除</span>
          </Button>
        </div>
      </div>
    </CardHeader>

    <CardContent class="flex flex-col gap-5 text-sm">
      <Alert v-if="actionError" variant="destructive" data-testid="kp-detail-error">
        <AlertCircle />
        <AlertTitle>操作未完成</AlertTitle>
        <AlertDescription>{{ actionError }}</AlertDescription>
      </Alert>

      <!-- Two-step inline confirmation -->
      <div
        v-if="confirmAction"
        class="rounded-lg border border-destructive/40 bg-destructive/5 p-4"
        data-testid="kp-detail-confirm-box"
      >
        <p class="font-medium text-foreground">
          {{
            confirmAction === 'delete'
              ? `确认逻辑删除「${detail.name}」？`
              : confirmAction === 'archive'
                ? `确认停用知识点「${detail.name}」？`
                : `确认恢复使用知识点「${detail.name}」？`
          }}
        </p>
        <p class="mt-1 text-xs text-muted-foreground">
          {{
            confirmAction === 'delete'
              ? '仅无引用节点或空章节可逻辑删除，删除后将从课程目录中移除。'
              : confirmAction === 'archive'
                ? '停用将保留已有的前置关系、任务与学习记录关联，但禁止新增关联；随时可恢复使用。'
                : '恢复后该知识点可重新用于前置关系与后续教学任务关联。'
          }}
        </p>
        <div class="mt-3 flex items-center gap-2">
          <Button
            type="button"
            size="sm"
            :variant="confirmAction === 'delete' ? 'destructive' : 'default'"
            :disabled="actionBusy"
            :data-testid="`kp-confirm-submit-${confirmAction}`"
            @click="
              confirmAction === 'delete'
                ? executeDelete()
                : executeStatusChange(confirmAction === 'archive' ? 'ARCHIVED' : 'ACTIVE')
            "
          >
            <Loader2 v-if="actionBusy" class="animate-spin" />
            <span>
              {{
                actionBusy
                  ? '处理中...'
                  : confirmAction === 'delete'
                    ? '确认删除'
                    : confirmAction === 'archive'
                      ? '确认停用'
                      : '确认恢复'
              }}
            </span>
          </Button>
          <Button
            type="button"
            size="sm"
            variant="outline"
            :disabled="actionBusy"
            @click="confirmAction = null"
          >
            取消
          </Button>
        </div>
      </div>

      <!-- Safe delete protection notice -->
      <div
        v-if="detail.deleteBlockedReason"
        class="rounded-lg border border-border bg-muted/40 px-3.5 py-2.5 text-xs text-muted-foreground"
        data-testid="kp-delete-blocked-reason"
      >
        删除保护：{{ detail.deleteBlockedReason }}
      </div>

      <!-- Teaching attributes -->
      <div v-if="isPoint" class="grid gap-3 sm:grid-cols-3">
        <div class="rounded-lg border border-border bg-muted/20 px-3.5 py-2.5">
          <p class="text-xs text-muted-foreground">难度等级</p>
          <p class="mt-1 font-medium text-foreground">
            {{ formatKnowledgeDifficulty(detail.difficulty) }}
          </p>
        </div>
        <div class="rounded-lg border border-border bg-muted/20 px-3.5 py-2.5">
          <p class="inline-flex items-center gap-1 text-xs text-muted-foreground">
            <Clock class="size-3" />
            预计学习时长
          </p>
          <p class="mt-1 font-medium text-foreground">
            {{ detail.estimatedMinutes != null ? `${detail.estimatedMinutes} 分钟` : '未填写' }}
          </p>
        </div>
        <div class="rounded-lg border border-border bg-muted/20 px-3.5 py-2.5">
          <p class="text-xs text-muted-foreground">最近更新</p>
          <p class="mt-1 text-xs font-medium text-foreground">
            {{ formatDateTime(detail.updateTime) }}
          </p>
        </div>
      </div>

      <div class="flex flex-col gap-1.5">
        <h3 class="text-xs font-semibold text-muted-foreground">说明</h3>
        <p v-if="detail.description" class="whitespace-pre-wrap leading-relaxed text-foreground">
          {{ detail.description }}
        </p>
        <p v-else class="text-muted-foreground">暂未填写说明。</p>
      </div>

      <div v-if="isPoint" class="flex flex-col gap-1.5">
        <h3 class="text-xs font-semibold text-muted-foreground">学习目标</h3>
        <p
          v-if="detail.learningObjective"
          class="whitespace-pre-wrap leading-relaxed text-foreground"
        >
          {{ detail.learningObjective }}
        </p>
        <p v-else class="text-muted-foreground">暂未填写学习目标。</p>
      </div>

      <!-- Prerequisites section (POINT only) -->
      <template v-if="isPoint">
        <Separator />
        <div class="flex flex-col gap-3">
          <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-1.5">
              <GitBranch class="size-4 text-primary" aria-hidden="true" />
              <h3 class="text-sm font-semibold text-foreground">
                前置知识点（{{ detail.prerequisites.length }}）
              </h3>
            </div>
            <Button
              v-if="canEditPrereqs && !editingPrereqs"
              type="button"
              variant="outline"
              size="sm"
              data-testid="kp-edit-prereqs-btn"
              @click="editingPrereqs = true"
            >
              配置前置
            </Button>
          </div>

          <KnowledgePrerequisiteEditor
            v-if="editingPrereqs"
            :course-id="courseId"
            :detail="detail"
            :all-nodes-flat="allNodesFlat"
            @saved="
              (updated) => {
                editingPrereqs = false
                emit('prereqDirtyChange', false)
                emit('updated', updated)
              }
            "
            @cancel="
              () => {
                editingPrereqs = false
                emit('prereqDirtyChange', false)
              }
            "
            @dirty-change="emit('prereqDirtyChange', $event)"
            @forbidden="emit('forbidden', $event)"
            @status-changed="emit('statusChanged')"
          />

          <div v-else-if="detail.prerequisites.length > 0" class="flex flex-wrap gap-2">
            <button
              v-for="pre in detail.prerequisites"
              :key="pre.id"
              type="button"
              :data-testid="`kp-prereq-chip-${pre.id}`"
              class="inline-flex items-center gap-1.5 rounded-md border border-border bg-background px-2.5 py-1 text-xs text-foreground transition-colors hover:border-primary/50 hover:bg-muted/50"
              @click="emit('selectNode', pre.id)"
            >
              <span>{{ pre.fullPath }}</span>
              <Badge
                v-if="pre.status === 'ARCHIVED'"
                variant="secondary"
                class="h-4 px-1 text-[10px]"
              >
                已停用
              </Badge>
            </button>
          </div>
          <p v-else class="text-xs text-muted-foreground">
            暂未设置前置知识点（前置关系仅作学习建议，不限制学习顺序）。
          </p>

          <div v-if="detail.dependents.length > 0" class="flex flex-col gap-1.5 pt-1">
            <h4 class="text-xs font-medium text-muted-foreground">
              被以下知识点作为前置依赖（{{ detail.dependents.length }}）
            </h4>
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="dep in detail.dependents"
                :key="dep.id"
                type="button"
                class="inline-flex items-center gap-1 rounded-md border border-border bg-muted/30 px-2 py-0.5 text-xs text-muted-foreground hover:text-foreground"
                @click="emit('selectNode', dep.id)"
              >
                <span>{{ dep.fullPath }}</span>
              </button>
            </div>
          </div>
        </div>

        <Separator />
        <div class="flex flex-col gap-2">
          <h3 class="text-sm font-semibold text-foreground">
            关联教学任务（{{ detail.linkedTasks.length }}）
          </h3>
          <div
            v-if="detail.linkedTasks.length > 0"
            class="flex flex-col gap-1.5"
            data-testid="kp-linked-tasks-list"
          >
            <RouterLink
              v-for="task in detail.linkedTasks"
              :key="task.id"
              :to="{
                name: 'course-task-edit',
                params: { courseId, taskId: task.id },
              }"
              class="flex items-center justify-between gap-2 rounded-md border border-border bg-background px-3 py-2 text-xs transition-colors hover:border-primary/50 hover:bg-muted/40"
            >
              <span class="truncate font-medium text-foreground">{{ task.title }}</span>
              <span class="flex shrink-0 items-center gap-1.5">
                <Badge variant="outline" class="h-4 px-1.5 text-[10px]">
                  {{ task.requirement === 'OPTIONAL' ? '选做' : '必做' }}
                </Badge>
                <Badge
                  :variant="task.status === 'PUBLISHED' ? 'default' : 'secondary'"
                  class="h-4 px-1.5 text-[10px]"
                >
                  {{
                    task.status === 'PUBLISHED'
                      ? '已发布'
                      : task.status === 'WITHDRAWN'
                        ? '已撤回'
                        : '草稿'
                  }}
                </Badge>
              </span>
            </RouterLink>
          </div>
          <p v-else class="text-xs text-muted-foreground" data-testid="kp-linked-tasks-empty">
            暂无关联教学任务。
          </p>
        </div>
      </template>
    </CardContent>
  </Card>
</template>

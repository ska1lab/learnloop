<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  Archive,
  History,
  Loader2,
  Lock,
  Pencil,
  PlayCircle,
  RefreshCw,
  RotateCcw,
  Trash2,
} from 'lucide-vue-next'
import { fetchCourseAgentSettingApi, updateCourseAgentSettingApi } from '@/api/agent'
import { archiveCourseApi, deleteCourseApi, openCourseApi, restoreCourseApi } from '@/api/courses'
import CourseFormSheet from '@/components/courses/CourseFormSheet.vue'
import CourseOwnerTransferCard from '@/components/courses/CourseOwnerTransferCard.vue'
import CourseStatusBadge from '@/components/courses/CourseStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { ROUTE_NAMES } from '@/config/pages'
import { usePermission } from '@/composables/usePermission'
import { useCourseContextStore } from '@/stores/courseContext'
import { COURSE_AGENT_SETTING_PERMISSION, type CourseAgentSetting } from '@/types/agent'
import {
  COURSE_NON_EMPTY_CODE,
  COURSE_STATUS_NOT_ALLOWED_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  formatCourseSemester,
  formatCourseStatus,
  formatLifecycleAction,
  type CourseDetail,
} from '@/types/course'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

type LifecycleAction = 'open' | 'archive' | 'restore' | 'delete'

const router = useRouter()
const courseContext = useCourseContextStore()
const { hasPermission } = usePermission()
const course = computed(() => courseContext.currentCourse)
const canManageAiSetting = computed(() => hasPermission(COURSE_AGENT_SETTING_PERMISSION))

const aiSetting = ref<CourseAgentSetting | null>(null)
const aiLoading = ref(false)
const aiSaving = ref(false)
const aiError = ref('')
const aiSuccess = ref('')
let aiEpoch = 0

const editSheetOpen = ref(false)
const confirmingAction = ref<LifecycleAction | null>(null)
const pendingAction = ref<LifecycleAction | null>(null)
const actionError = ref('')
const actionErrorTitle = ref('操作失败')
const versionConflict = ref(false)
const actionSuccess = ref('')
let unmounted = false

onBeforeUnmount(() => {
  unmounted = true
  aiEpoch += 1
})

async function loadAiSetting() {
  const current = course.value
  if (!current || !canManageAiSetting.value) {
    aiSetting.value = null
    aiLoading.value = false
    return
  }
  const targetId = current.id
  const token = ++aiEpoch
  aiLoading.value = true
  aiError.value = ''
  try {
    const setting = await fetchCourseAgentSettingApi(targetId)
    if (unmounted || token !== aiEpoch || course.value?.id !== targetId) return
    aiSetting.value = setting
  } catch (err) {
    if (unmounted || token !== aiEpoch) return
    aiSetting.value = null
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message || '无权查看课程 AI 设置')
      return
    }
    aiError.value =
      err instanceof Error && err.message ? err.message : '加载课程 AI 开关失败，请稍后重试'
  } finally {
    if (token === aiEpoch) aiLoading.value = false
  }
}

async function toggleAiSetting(nextEnabled: boolean) {
  const current = course.value
  const setting = aiSetting.value
  if (!current || !setting || aiSaving.value || !setting.canManage) return
  const targetId = current.id
  aiSaving.value = true
  aiError.value = ''
  aiSuccess.value = ''
  try {
    const updated = await updateCourseAgentSettingApi(targetId, {
      enabled: nextEnabled,
      version: setting.version,
    })
    if (unmounted || course.value?.id !== targetId) return
    aiSetting.value = updated
    aiSuccess.value = updated.enabled
      ? '课程 AI 助手已启用。'
      : '课程 AI 助手已停用；手动教学、当前计划共享与 M3 课程问答不受影响。'
  } catch (err) {
    if (unmounted || course.value?.id !== targetId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        courseContext.markForbidden(err.message || '仅课程负责人可调整课程 AI 开关')
        return
      }
      if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        aiError.value = '课程 AI 开关已被其他操作更新，请刷新后重试。'
      } else {
        aiError.value = err.message || '更新课程 AI 开关失败，请稍后重试'
      }
    } else {
      aiError.value =
        err instanceof Error && err.message ? err.message : '更新课程 AI 开关失败，请稍后重试'
    }
  } finally {
    if (!unmounted && course.value?.id === targetId) {
      aiSaving.value = false
    }
  }
}

watch(
  () => [course.value?.id, canManageAiSetting.value] as const,
  () => {
    aiEpoch += 1
    aiSuccess.value = ''
    aiError.value = ''
    void loadAiSetting()
  },
  { immediate: true },
)

const isOwner = computed(() => course.value?.myCourseRole === 'OWNER')

const lifecycleMeta = computed(() => {
  if (!course.value) return []
  return [
    {
      key: 'open' as const,
      visible: course.value.allowedActions.open,
      label: '开启课程',
      confirmLabel: '确认开启',
      impact: `课程「${course.value.name}」将从“筹备中”转为“进行中”，此后无法退回筹备中状态。`,
      description: '手动开启后课程进入进行中状态，允许发布教学任务与开放学生访问。',
      icon: PlayCircle,
      variant: 'default' as const,
    },
    {
      key: 'archive' as const,
      visible: course.value.allowedActions.archive,
      label: '归档课程',
      confirmLabel: '确认归档',
      impact: `课程「${course.value.name}」归档后将立即关闭邀请码并切换为只读，所有成员与历史数据将被保留。`,
      description: '归档后课程只读，师生仅可查阅原有内容；后续可手动恢复为进行中。',
      icon: Archive,
      variant: 'outline' as const,
    },
    {
      key: 'restore' as const,
      visible: course.value.allowedActions.restore,
      label: '恢复课程',
      confirmLabel: '确认恢复',
      impact: `课程「${course.value.name}」将恢复为“进行中”状态，原数据保留，旧邀请码不会自动重新启用。`,
      description: '将已归档课程恢复为进行中，旧邀请码保持关闭以保障安全。',
      icon: RotateCcw,
      variant: 'default' as const,
    },
    {
      key: 'delete' as const,
      visible: course.value.allowedActions.delete,
      label: '删除空白筹备课程',
      confirmLabel: '确认逻辑删除',
      impact: `将逻辑删除空白筹备课程「${course.value.name}」。仅无其他成员及业务数据的筹备课程允许删除。`,
      description: '误建的空白筹备课程可逻辑删除，释放同一学年学期的开课名称占用。',
      icon: Trash2,
      variant: 'destructive' as const,
    },
  ].filter((item) => item.visible)
})

const orderedHistory = computed(() => {
  if (!course.value?.lifecycleHistory) return []
  return [...course.value.lifecycleHistory].reverse()
})

function startConfirm(action: LifecycleAction) {
  actionError.value = ''
  actionSuccess.value = ''
  versionConflict.value = false
  confirmingAction.value = action
}

function cancelConfirm() {
  if (pendingAction.value) return
  confirmingAction.value = null
}

async function executeLifecycleAction(action: LifecycleAction) {
  if (!course.value || pendingAction.value) return
  pendingAction.value = action
  actionError.value = ''
  actionSuccess.value = ''
  versionConflict.value = false

  const targetId = course.value.id
  const targetVersion = course.value.version

  try {
    if (action === 'open') {
      const updated = await openCourseApi(targetId, targetVersion)
      if (unmounted || courseContext.activeCourseId !== targetId) return
      courseContext.setCourse(updated)
      actionSuccess.value = '课程已开启，当前状态为“进行中”。'
    } else if (action === 'archive') {
      const updated = await archiveCourseApi(targetId, targetVersion)
      if (unmounted || courseContext.activeCourseId !== targetId) return
      courseContext.setCourse(updated)
      actionSuccess.value = '课程已归档，当前为只读状态。'
    } else if (action === 'restore') {
      const updated = await restoreCourseApi(targetId, targetVersion)
      if (unmounted || courseContext.activeCourseId !== targetId) return
      courseContext.setCourse(updated)
      actionSuccess.value = '课程已恢复为“进行中”状态（旧邀请码保持关闭）。'
    } else {
      await deleteCourseApi(targetId, targetVersion)
      if (unmounted || courseContext.activeCourseId !== targetId) return
      confirmingAction.value = null
      courseContext.reset()
      router.replace({ name: ROUTE_NAMES.courses })
      return
    }
    confirmingAction.value = null
  } catch (err) {
    if (unmounted || courseContext.activeCourseId !== targetId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        confirmingAction.value = null
        courseContext.markForbidden(err.message)
        return
      }
      if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        versionConflict.value = true
        actionErrorTitle.value = '课程版本冲突'
        actionError.value =
          err.message || '该课程已被其他操作更新，请先刷新最新状态后再执行生命周期操作。'
      } else if (err.businessCode === COURSE_NON_EMPTY_CODE) {
        actionErrorTitle.value = '无法删除非空课程'
        actionError.value = err.message || '该课程已有其他成员或业务数据，请先清理后再尝试删除。'
      } else if (err.businessCode === COURSE_STATUS_NOT_ALLOWED_CODE) {
        actionErrorTitle.value = '当前状态不允许此操作'
        actionError.value = err.message || '课程状态已变更，请刷新最新数据后重试。'
      } else {
        actionErrorTitle.value = '操作失败'
        actionError.value = err.message || '执行课程操作失败，请稍后重试'
      }
    } else {
      actionErrorTitle.value = '操作失败'
      actionError.value = err instanceof Error && err.message ? err.message : '操作失败，请重试'
    }
  } finally {
    if (!unmounted && courseContext.activeCourseId === targetId) {
      pendingAction.value = null
    }
  }
}

function handleCourseSaved(updated: CourseDetail) {
  courseContext.setCourse(updated)
  actionSuccess.value = '课程基本信息已更新。'
  actionError.value = ''
  versionConflict.value = false
}

function handleCourseRefreshed(latest: CourseDetail) {
  courseContext.setCourse(latest)
}

function handleOwnerTransferred(message: string) {
  actionSuccess.value = message
  actionError.value = ''
  versionConflict.value = false
}

async function handleManualRefresh() {
  if (!course.value) return
  actionError.value = ''
  versionConflict.value = false
  await courseContext.loadCourse(course.value.id)
}
</script>

<template>
  <div v-if="course" class="flex flex-col gap-5" data-testid="course-settings-view">
    <Alert v-if="actionSuccess" variant="accent" data-testid="settings-success-alert">
      <AlertCircle />
      <AlertDescription>{{ actionSuccess }}</AlertDescription>
    </Alert>

    <Alert v-if="actionError" variant="destructive" data-testid="settings-error-alert">
      <AlertCircle />
      <AlertTitle>{{ actionErrorTitle }}</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-3">
        <span>{{ actionError }}</span>
        <Button
          v-if="versionConflict"
          variant="outline"
          size="sm"
          data-testid="settings-refresh-btn"
          @click="handleManualRefresh"
        >
          <RefreshCw />
          <span>刷新最新数据</span>
        </Button>
      </AlertDescription>
    </Alert>

    <!-- Collaborator read-only notice -->
    <Alert v-if="!isOwner" variant="default" data-testid="collaborator-readonly-notice">
      <Lock />
      <AlertTitle>只读视图（协作教师）</AlertTitle>
      <AlertDescription>
        您当前是本课程的协作教师，仅可查看课程基本信息与生命周期历史。编辑课程信息、开启、归档、恢复与删除仅限课程负责人执行。
      </AlertDescription>
    </Alert>

    <!-- Basic info card -->
    <Card>
      <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <CardTitle class="text-base">基本信息</CardTitle>
          <CardDescription>
            {{
              course.allowedActions.edit
                ? '可修改课程名称、教学班、学年学期、简介、目标、封面与参考日期。'
                : course.status === 'ARCHIVED'
                  ? '课程已归档，处于只读状态；如需编辑请先恢复课程。'
                  : '仅课程负责人可编辑基本信息。'
            }}
          </CardDescription>
        </div>
        <Button
          v-if="course.allowedActions.edit"
          size="sm"
          data-testid="settings-edit-course-btn"
          @click="editSheetOpen = true"
        >
          <Pencil />
          <span>编辑基本信息</span>
        </Button>
      </CardHeader>
      <CardContent>
        <dl class="grid gap-3 text-sm sm:grid-cols-2">
          <div>
            <dt class="text-xs text-muted-foreground">课程名称</dt>
            <dd class="mt-0.5 font-medium text-foreground">{{ course.name }}</dd>
          </div>
          <div>
            <dt class="text-xs text-muted-foreground">教学班名称</dt>
            <dd class="mt-0.5 font-medium text-foreground">{{ course.className }}</dd>
          </div>
          <div>
            <dt class="text-xs text-muted-foreground">学年学期</dt>
            <dd class="mt-0.5 text-foreground">
              {{ formatCourseSemester(course.academicYear, course.term) }}
            </dd>
          </div>
          <div>
            <dt class="text-xs text-muted-foreground">课程编号 / 状态</dt>
            <dd class="mt-0.5 flex items-center gap-2">
              <span class="font-mono text-xs text-foreground">{{ course.courseNo }}</span>
              <CourseStatusBadge :status="course.status" />
            </dd>
          </div>
        </dl>
      </CardContent>
    </Card>

    <!-- Course AI switch card -->
    <Card v-if="canManageAiSetting" data-testid="settings-ai-card">
      <CardHeader>
        <CardTitle class="text-base">课程 AI 总开关</CardTitle>
        <CardDescription>
          平台允许时默认开启；停用后阻止本课七项 AI
          助手生成、迟到交付和待采纳草案确认，不影响手动教学、当前计划共享选择及 M3 课程问答。
        </CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <Alert v-if="aiError" variant="destructive" data-testid="settings-ai-error">
          <AlertCircle />
          <AlertTitle>AI 开关操作失败</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ aiError }}</span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              class="h-7 text-xs"
              data-testid="settings-ai-refresh-btn"
              @click="loadAiSetting"
            >
              <RefreshCw />
              <span>刷新开关</span>
            </Button>
          </AlertDescription>
        </Alert>
        <Alert v-if="aiSuccess" variant="accent" data-testid="settings-ai-success">
          <AlertDescription>{{ aiSuccess }}</AlertDescription>
        </Alert>
        <div
          v-if="aiLoading"
          class="rounded-lg border border-border bg-muted/30 px-4 py-3 text-sm text-muted-foreground"
          data-testid="settings-ai-loading"
        >
          正在加载课程 AI 开关…
        </div>
        <template v-else-if="aiSetting">
          <Alert
            v-if="!aiSetting.platformAllowed"
            variant="default"
            data-testid="settings-ai-platform-disabled"
          >
            <AlertTitle>平台已停用 AI 助手</AlertTitle>
            <AlertDescription>
              当前平台总开关关闭，本课开关暂不生效；手动教学、计划共享与 M3 课程问答仍可用。
            </AlertDescription>
          </Alert>
          <Alert v-if="!aiSetting.canManage" data-testid="settings-ai-readonly">
            <Lock />
            <AlertTitle>只读（协作教师）</AlertTitle>
            <AlertDescription
              >仅课程负责人可调整课程 AI 总开关，协作教师可查看当前状态。</AlertDescription
            >
          </Alert>
          <div
            class="flex flex-col justify-between gap-3 rounded-lg border border-border p-4 sm:flex-row sm:items-center"
          >
            <div class="flex flex-col gap-1">
              <span class="text-sm font-medium text-foreground" data-testid="settings-ai-status">
                本课 AI 助手：{{ aiSetting.enabled ? '已启用' : '已停用' }}
              </span>
              <span class="text-xs text-muted-foreground">
                统一约束任务生成、作业反馈、学习记录整理/分析、计划生成/调整、班级学情摘要七项 AI
                操作。
              </span>
              <span class="text-[11px] text-muted-foreground">
                配置版本 v{{ aiSetting.version }}
                <template v-if="aiSetting.updatedAt"> · 更新于 {{ aiSetting.updatedAt }}</template>
              </span>
            </div>
            <Button
              type="button"
              size="sm"
              :variant="aiSetting.enabled ? 'outline' : 'default'"
              :disabled="!aiSetting.canManage || !aiSetting.platformAllowed || aiSaving"
              data-testid="settings-ai-toggle"
              @click="toggleAiSetting(!aiSetting.enabled)"
            >
              <Loader2 v-if="aiSaving" class="animate-spin" />
              <span>{{
                aiSaving ? '保存中...' : aiSetting.enabled ? '停用 AI 助手' : '启用 AI 助手'
              }}</span>
            </Button>
          </div>
        </template>
      </CardContent>
    </Card>

    <!-- Lifecycle actions card -->
    <Card v-if="isOwner" data-testid="settings-lifecycle-card">
      <CardHeader>
        <CardTitle class="text-base">课程生命周期操作</CardTitle>
        <CardDescription>
          执行前将展示影响范围并要求二次确认。正式开启过的课程不可删除，仅支持归档。
        </CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <div
          v-if="lifecycleMeta.length === 0"
          class="rounded-lg border border-border bg-muted/30 px-4 py-3 text-sm text-muted-foreground"
        >
          当前状态下无可用的生命周期变更操作。
        </div>

        <div
          v-for="item in lifecycleMeta"
          :key="item.key"
          class="flex flex-col gap-3 rounded-lg border border-border p-4"
          :data-testid="`lifecycle-item-${item.key}`"
        >
          <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
            <div class="flex flex-col gap-1">
              <span class="text-sm font-medium text-foreground">{{ item.label }}</span>
              <span class="text-xs text-muted-foreground">{{ item.description }}</span>
            </div>
            <Button
              v-if="confirmingAction !== item.key"
              size="sm"
              :variant="item.variant"
              :disabled="Boolean(pendingAction)"
              :data-testid="`lifecycle-trigger-${item.key}`"
              @click="startConfirm(item.key)"
            >
              <component :is="item.icon" />
              <span>{{ item.label }}</span>
            </Button>
          </div>

          <!-- Two-step confirmation box -->
          <div
            v-if="confirmingAction === item.key"
            :class="[
              'rounded-md border p-3 text-sm',
              item.key === 'delete'
                ? 'border-destructive/40 bg-destructive/8'
                : 'border-primary/30 bg-accent/40',
            ]"
            :data-testid="`lifecycle-confirm-${item.key}`"
          >
            <p class="font-medium text-foreground">请再次确认：{{ item.label }}</p>
            <p class="mt-1 text-xs leading-relaxed text-muted-foreground">{{ item.impact }}</p>
            <div class="mt-3 flex items-center gap-2">
              <Button
                size="sm"
                :variant="item.variant === 'destructive' ? 'destructive' : 'default'"
                :disabled="Boolean(pendingAction)"
                :data-testid="`lifecycle-confirm-submit-${item.key}`"
                @click="executeLifecycleAction(item.key)"
              >
                <Loader2 v-if="pendingAction === item.key" class="animate-spin" />
                <span>{{ pendingAction === item.key ? '正在执行...' : item.confirmLabel }}</span>
              </Button>
              <Button
                size="sm"
                variant="outline"
                :disabled="Boolean(pendingAction)"
                @click="cancelConfirm"
              >
                取消
              </Button>
            </div>
          </div>
        </div>
      </CardContent>
    </Card>

    <!-- Owner transfer card (PREPARING / ONGOING) -->
    <CourseOwnerTransferCard
      v-if="isOwner && (course.status === 'PREPARING' || course.status === 'ONGOING')"
      :course="course"
      @transferred="handleOwnerTransferred"
    />

    <!-- Lifecycle history card -->
    <Card data-testid="settings-history-card">
      <CardHeader>
        <div class="flex items-center gap-2">
          <History class="size-4 text-primary" aria-hidden="true" />
          <CardTitle class="text-base">生命周期记录</CardTitle>
        </div>
        <CardDescription>记录课程创建、开启、归档、恢复等关键状态变更。</CardDescription>
      </CardHeader>
      <CardContent>
        <div
          v-if="orderedHistory.length === 0"
          class="rounded-lg border border-border bg-muted/30 px-4 py-6 text-center text-sm text-muted-foreground"
        >
          暂无生命周期记录
        </div>
        <div v-else class="overflow-x-auto">
          <table class="w-full text-left text-sm">
            <thead>
              <tr class="border-b border-border text-xs text-muted-foreground">
                <th class="py-2 pr-4 font-medium">操作</th>
                <th class="py-2 pr-4 font-medium">状态流转</th>
                <th class="py-2 pr-4 font-medium">操作者 ID</th>
                <th class="py-2 pr-4 font-medium">操作标识</th>
                <th class="py-2 font-medium">时间</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-border">
              <tr v-for="(record, idx) in orderedHistory" :key="`${record.operationId}-${idx}`">
                <td class="py-2.5 pr-4">
                  <Badge variant="outline">{{ formatLifecycleAction(record.action) }}</Badge>
                </td>
                <td class="py-2.5 pr-4 text-xs text-muted-foreground">
                  <span>{{ formatCourseStatus(record.fromStatus) }}</span>
                  <span class="mx-1">→</span>
                  <span class="font-medium text-foreground">
                    {{ formatCourseStatus(record.toStatus) }}
                  </span>
                </td>
                <td class="py-2.5 pr-4 font-mono text-xs text-muted-foreground">
                  {{ record.actorUserId }}
                </td>
                <td class="py-2.5 pr-4 font-mono text-xs text-muted-foreground">
                  {{ record.operationId }}
                </td>
                <td class="py-2.5 text-xs text-foreground">
                  {{ formatDateTime(record.occurredAt) }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </CardContent>
    </Card>

    <CourseFormSheet
      v-model:open="editSheetOpen"
      mode="edit"
      :course="course"
      @saved="handleCourseSaved"
      @refreshed="handleCourseRefreshed"
    />
  </div>
</template>

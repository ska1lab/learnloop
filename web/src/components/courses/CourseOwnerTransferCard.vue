<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, ArrowLeftRight, Loader2, RefreshCw } from 'lucide-vue-next'
import { fetchTeacherMembersApi, transferCourseOwnerApi } from '@/api/courseTeam'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { useCourseContextStore } from '@/stores/courseContext'
import {
  COURSE_DUPLICATE_ARCHIVED_CODE,
  COURSE_DUPLICATE_OFFERING_CODE,
  COURSE_VERSION_CONFLICT_CODE,
  type CourseDetail,
} from '@/types/course'
import { COURSE_TRANSFER_CONFLICT_CODE, type TeacherMemberItem } from '@/types/courseTeam'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  course: CourseDetail
}>()

const emit = defineEmits<{
  (e: 'transferred', message: string): void
}>()

const courseContext = useCourseContextStore()

const collaborators = ref<TeacherMemberItem[]>([])
const loading = ref(false)
const loadError = ref('')
const selectedUserId = ref('')
const confirming = ref(false)
const submitting = ref(false)
const errorTitle = ref('转让失败')
const errorMessage = ref('')
const versionConflict = ref(false)
let unmounted = false
let loadSeq = 0
let loadAbortController: AbortController | null = null

const canTransfer = computed(
  () =>
    props.course.myCourseRole === 'OWNER' &&
    (props.course.status === 'PREPARING' || props.course.status === 'ONGOING'),
)

const selectedCollaborator = computed(
  () => collaborators.value.find((item) => item.userId === selectedUserId.value) ?? null,
)

async function loadCollaborators() {
  if (loadAbortController) {
    loadAbortController.abort()
    loadAbortController = null
  }
  if (!canTransfer.value) {
    collaborators.value = []
    return
  }
  const targetCourseId = props.course.id
  const seq = ++loadSeq
  const controller = new AbortController()
  loadAbortController = controller
  loading.value = true
  loadError.value = ''
  try {
    const res = await fetchTeacherMembersApi(
      targetCourseId,
      {
        pageNo: 1,
        pageSize: 100,
        memberStatus: 'ACTIVE',
      },
      controller.signal,
    )
    if (unmounted || seq !== loadSeq || props.course.id !== targetCourseId) return
    collaborators.value = res.list.filter((item) => !item.isOwner && item.userStatus === 'ENABLED')
    if (
      selectedUserId.value &&
      !collaborators.value.some((item) => item.userId === selectedUserId.value)
    ) {
      selectedUserId.value = ''
      confirming.value = false
    }
  } catch (err) {
    if (unmounted || seq !== loadSeq || props.course.id !== targetCourseId) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      courseContext.markForbidden(err.message)
      return
    }
    loadError.value = isApiError(err)
      ? err.message || '加载可转让协作教师失败'
      : '加载可转让协作教师失败'
  } finally {
    if (!unmounted && seq === loadSeq) {
      loading.value = false
      if (loadAbortController === controller) {
        loadAbortController = null
      }
    }
  }
}

watch(
  () => [props.course.id, props.course.status, props.course.myCourseRole],
  () => {
    confirming.value = false
    errorMessage.value = ''
    versionConflict.value = false
    loadCollaborators()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  loadSeq += 1
  if (loadAbortController) {
    loadAbortController.abort()
    loadAbortController = null
  }
})

async function handleTransfer() {
  if (!selectedCollaborator.value || submitting.value) return
  const targetCourseId = props.course.id
  const target = selectedCollaborator.value
  submitting.value = true
  errorMessage.value = ''
  versionConflict.value = false

  try {
    await transferCourseOwnerApi(targetCourseId, {
      targetUserId: target.userId,
      version: props.course.version,
    })
    if (unmounted || props.course.id !== targetCourseId) return
    confirming.value = false
    selectedUserId.value = ''
    const message = `课程负责人已转让给「${target.realName}（${target.username}）」，您已转为协作教师。`
    emit('transferred', message)
    await courseContext.loadCourse(targetCourseId)
  } catch (err) {
    if (unmounted || props.course.id !== targetCourseId) return
    if (isApiError(err)) {
      if (err.kind === 'forbidden') {
        confirming.value = false
        courseContext.markForbidden(err.message)
        return
      }
      if (err.businessCode === COURSE_VERSION_CONFLICT_CODE) {
        versionConflict.value = true
        errorTitle.value = '课程版本冲突'
        errorMessage.value = err.message || '课程状态已被其他操作修改，请刷新后重试。'
      } else if (
        err.businessCode === COURSE_DUPLICATE_OFFERING_CODE ||
        err.businessCode === COURSE_DUPLICATE_ARCHIVED_CODE
      ) {
        errorTitle.value = '重复开课冲突'
        errorMessage.value =
          err.message || '目标教师已有同学期同名同班课程，已拒绝转让且未更改双方身份。'
      } else if (err.businessCode === COURSE_TRANSFER_CONFLICT_CODE) {
        errorTitle.value = '转让条件不满足'
        errorMessage.value = err.message || '目标教师不符合转让条件，请重新选择。'
      } else {
        errorTitle.value = '转让失败'
        errorMessage.value = err.message || '转让失败，请稍后重试。'
      }
    } else {
      errorTitle.value = '转让失败'
      errorMessage.value = '转让失败，请稍后重试。'
    }
  } finally {
    if (!unmounted) {
      submitting.value = false
    }
  }
}

async function handleRefreshCourse() {
  errorMessage.value = ''
  versionConflict.value = false
  await courseContext.loadCourse(props.course.id)
  await loadCollaborators()
}
</script>

<template>
  <Card v-if="canTransfer" data-testid="owner-transfer-card">
    <CardHeader>
      <div class="flex items-center gap-2">
        <ArrowLeftRight class="size-4 text-primary" aria-hidden="true" />
        <CardTitle class="text-base">转让课程负责人</CardTitle>
      </div>
      <CardDescription>
        仅筹备中或进行中的课程可将负责人转让给本课程已启用的协作教师；转让成功后您自动转为协作教师。
      </CardDescription>
    </CardHeader>
    <CardContent class="flex flex-col gap-3">
      <Alert v-if="errorMessage" variant="destructive" data-testid="transfer-error-alert">
        <AlertCircle />
        <AlertTitle>{{ errorTitle }}</AlertTitle>
        <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
          <span>{{ errorMessage }}</span>
          <Button
            v-if="versionConflict"
            size="sm"
            variant="outline"
            data-testid="transfer-refresh-btn"
            @click="handleRefreshCourse"
          >
            <RefreshCw />
            <span>刷新最新状态</span>
          </Button>
        </AlertDescription>
      </Alert>

      <div
        v-if="loadError"
        class="flex items-center justify-between gap-3 rounded-md border border-destructive/30 bg-destructive/5 px-3 py-2 text-xs text-destructive"
      >
        <span>{{ loadError }}</span>
        <Button size="sm" variant="outline" @click="loadCollaborators">重试</Button>
      </div>

      <div v-else-if="loading" class="h-10 animate-pulse rounded-md bg-muted/40" />

      <p
        v-else-if="collaborators.length === 0"
        class="rounded-md border border-border bg-muted/20 px-3 py-2.5 text-xs text-muted-foreground"
        data-testid="transfer-empty-collaborators"
      >
        当前课程暂无可接任的启用协作教师，请先在“成员管理 → 教师团队”中添加协作教师。
      </p>

      <div v-else class="flex flex-col gap-3">
        <div class="flex flex-wrap items-center gap-2">
          <select
            v-model="selectedUserId"
            aria-label="选择接任协作教师"
            class="h-9 min-w-60 rounded-md border border-input bg-background px-3 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
            data-testid="transfer-target-select"
          >
            <option value="">请选择已启用的协作教师</option>
            <option v-for="item in collaborators" :key="item.userId" :value="item.userId">
              {{ item.realName }}（{{ item.username }}）
            </option>
          </select>
          <Button
            v-if="!confirming"
            size="sm"
            variant="outline"
            :disabled="!selectedUserId"
            data-testid="transfer-trigger-btn"
            @click="confirming = true"
          >
            发起转让
          </Button>
        </div>

        <div
          v-if="confirming && selectedCollaborator"
          class="rounded-md border border-primary/30 bg-accent/40 p-3 text-sm"
          data-testid="transfer-confirm-box"
        >
          <p class="font-medium text-foreground">
            确认将课程「{{ course.name }}（{{ course.className }}）」负责人转让给「{{
              selectedCollaborator.realName
            }}（{{ selectedCollaborator.username }}）」？
          </p>
          <p class="mt-1 text-xs text-muted-foreground">
            转让后您将转为协作教师，不再拥有编辑课程信息、开启/归档/恢复、管理教师团队及再次转让等权限。
          </p>
          <div class="mt-3 flex items-center gap-2">
            <Button
              size="sm"
              :disabled="submitting"
              data-testid="transfer-confirm-submit-btn"
              @click="handleTransfer"
            >
              <Loader2 v-if="submitting" class="animate-spin" />
              <span>确认转让</span>
            </Button>
            <Button size="sm" variant="outline" :disabled="submitting" @click="confirming = false">
              取消
            </Button>
          </div>
        </div>
      </div>
    </CardContent>
  </Card>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, Loader2, Save } from 'lucide-vue-next'
import { fetchMaterialDetailApi, updateMaterialApi } from '@/api/materials'
import TaskKnowledgePointPicker from '@/components/courses/TaskKnowledgePointPicker.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import type { CourseTaskKnowledgeRef } from '@/types/courseTask'
import type { KnowledgeTreeNode } from '@/types/courseKnowledge'
import {
  MATERIAL_CATEGORY_OPTIONS,
  MATERIAL_ERROR_CODES,
  MATERIAL_VISIBILITY_LABELS,
  type MaterialCategory,
  type MaterialDetail,
  type MaterialUpdatePayload,
  type MaterialVisibility,
} from '@/types/material'
import { describeMaterialError } from '@/utils/materialFiles'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  open: boolean
  courseId: string
  materialId: string | null
  canUpdate: boolean
  readOnlyCourse: boolean
  allNodesFlat: KnowledgeTreeNode[]
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  updated: [detail: MaterialDetail]
  refresh: []
  forbidden: [message?: string]
}>()

const detail = ref<MaterialDetail | null>(null)
const loading = ref(false)
const loadError = ref('')
const submitting = ref(false)
const formError = ref('')

const name = ref('')
const description = ref('')
const category = ref<MaterialCategory>('COURSEWARE')
const visibility = ref<MaterialVisibility>('TEACHER_ONLY')
const knowledgePointIds = ref<string[]>([])

let loadSeq = 0
let abortController: AbortController | null = null
let unmounted = false

const readOnly = computed(() => props.readOnlyCourse || !props.canUpdate)

const existingRefs = computed<CourseTaskKnowledgeRef[]>(() => {
  if (!detail.value) return []
  const nodeById = new Map(props.allNodesFlat.map((node) => [node.id, node]))
  return detail.value.knowledgePoints.map((kp) => {
    const node = nodeById.get(kp.id)
    return {
      id: kp.id,
      name: kp.name,
      fullPath: node?.fullPath ?? kp.name,
      status: kp.status === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE',
    }
  })
})

function resetForm() {
  detail.value = null
  name.value = ''
  description.value = ''
  category.value = 'COURSEWARE'
  visibility.value = 'TEACHER_ONLY'
  knowledgePointIds.value = []
  formError.value = ''
  loadError.value = ''
}

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  loadSeq += 1
}

function populateForm(data: MaterialDetail) {
  detail.value = data
  name.value = data.name
  description.value = data.description ?? ''
  category.value = data.category
  visibility.value = data.visibility
  knowledgePointIds.value = data.knowledgePoints.map((kp) => kp.id)
}

async function loadDetail() {
  abortInFlight()
  resetForm()
  if (!props.open || !props.materialId) {
    loading.value = false
    return
  }
  const seq = loadSeq
  const controller = new AbortController()
  abortController = controller
  loading.value = true
  try {
    const data = await fetchMaterialDetailApi(props.courseId, props.materialId, controller.signal)
    if (seq !== loadSeq) return
    populateForm(data)
  } catch (err) {
    if (seq !== loadSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    if (isApiError(err) && err.kind === 'forbidden') {
      loadError.value = err.message || '无权编辑该课程资料（403）'
      emit('forbidden', loadError.value)
      emit('update:open', false)
      return
    }
    loadError.value = describeMaterialError(err, '加载资料详情失败')
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      if (abortController === controller) abortController = null
    }
  }
}

function buildPayload(data: MaterialDetail): { payload?: MaterialUpdatePayload; error?: string } {
  const payload: MaterialUpdatePayload = { expectedVersion: data.version }
  let changed = false
  const trimmedName = name.value.trim()
  if (!trimmedName) return { error: '资料名称不能为空' }
  if (trimmedName.length > 200) return { error: '资料名称不能超过 200 个字符' }
  if (trimmedName !== data.name) {
    payload.name = trimmedName
    changed = true
  }
  const trimmedDescription = description.value.trim()
  if (trimmedDescription.length > 2000) return { error: '资料简介不能超过 2000 个字符' }
  if (trimmedDescription !== (data.description ?? '')) {
    payload.description = trimmedDescription
    changed = true
  }
  if (category.value !== data.category) {
    payload.category = category.value
    changed = true
  }
  if (visibility.value !== data.visibility) {
    payload.visibility = visibility.value
    changed = true
  }
  const initialKpIds = data.knowledgePoints.map((kp) => kp.id).sort()
  const nextKpIds = [...new Set(knowledgePointIds.value)].sort()
  if (
    initialKpIds.length !== nextKpIds.length ||
    initialKpIds.some((id, index) => id !== nextKpIds[index])
  ) {
    payload.knowledgePointIds = nextKpIds
    changed = true
  }
  if (!changed) {
    return { error: '未检测到任何修改' }
  }
  return { payload }
}

async function submit() {
  if (submitting.value || readOnly.value || !detail.value) return
  formError.value = ''
  const built = buildPayload(detail.value)
  if (!built.payload) {
    formError.value = built.error || '请检查表单内容'
    return
  }
  const targetCourseId = props.courseId
  const targetMaterialId = detail.value.id
  submitting.value = true
  try {
    const updated = await updateMaterialApi(targetCourseId, targetMaterialId, built.payload)
    if (unmounted || props.courseId !== targetCourseId || props.materialId !== targetMaterialId) {
      return
    }
    detail.value = updated
    emit('updated', updated)
    emit('update:open', false)
  } catch (err) {
    if (unmounted || props.courseId !== targetCourseId || props.materialId !== targetMaterialId) {
      return
    }
    if (isApiError(err) && err.kind === 'forbidden') {
      formError.value = err.message || '无权编辑该课程资料（403）'
      emit('forbidden', formError.value)
      emit('update:open', false)
      return
    }
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.HIDDEN_CONTENT_UNCONFIRMED) {
      formError.value =
        '当前版本含隐藏页或演讲者备注，需先在资料详情中确认隐藏内容，才能对全课开放（300008）'
      emit('refresh')
      return
    }
    if (isApiError(err) && err.businessCode === MATERIAL_ERROR_CODES.HIDDEN_CONTENT_INDETERMINATE) {
      formError.value =
        '当前版本隐藏内容检测不可靠，不能对学生开放；请替换为可检测的新版本后再开放（300009）'
      return
    }
    if (isApiError(err) && isConflictCode(err.businessCode)) {
      const message = describeMaterialError(err, '保存失败')
      emit('refresh')
      await loadDetail()
      if (
        !unmounted &&
        props.open &&
        props.courseId === targetCourseId &&
        props.materialId === targetMaterialId &&
        !loadError.value
      ) {
        formError.value = message
      }
      return
    }
    formError.value = describeMaterialError(err, '保存资料修改失败')
  } finally {
    if (!unmounted) submitting.value = false
  }
}

function isConflictCode(code: number | undefined): boolean {
  return (
    code === MATERIAL_ERROR_CODES.VERSION_CONFLICT ||
    code === MATERIAL_ERROR_CODES.NOT_FOUND ||
    code === MATERIAL_ERROR_CODES.NOT_AVAILABLE ||
    code === MATERIAL_ERROR_CODES.PURGED
  )
}

function handleOpenChange(open: boolean) {
  if (!open) {
    abortInFlight()
  }
  emit('update:open', open)
}

watch(
  () => [props.open, props.materialId, props.courseId],
  () => {
    void loadDetail()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortInFlight()
})
</script>

<template>
  <Sheet :open="open" @update:open="handleOpenChange">
    <SheetContent
      side="right"
      close-label="关闭编辑资料"
      class="w-full max-w-xl border-sidebar-border bg-background text-foreground sm:max-w-xl"
      data-testid="material-edit-sheet"
    >
      <div class="flex h-full flex-col gap-4 overflow-y-auto p-5">
        <div class="pr-8">
          <SheetTitle class="text-base">编辑资料信息</SheetTitle>
          <SheetDescription class="text-xs">
            仅提交发生变化的字段，并携带 expectedVersion 防止并发覆盖。
          </SheetDescription>
        </div>

        <Alert v-if="readOnly" data-testid="material-edit-readonly-hint">
          <AlertCircle />
          <AlertTitle>当前状态不可编辑</AlertTitle>
          <AlertDescription>
            <template v-if="readOnlyCourse">课程已归档，资料仅可查看，不能修改。</template>
            <template v-else>当前账号没有编辑资料的权限。</template>
          </AlertDescription>
        </Alert>

        <div
          v-if="loading"
          class="flex items-center gap-2 text-sm text-muted-foreground"
          data-testid="material-edit-loading"
        >
          <Loader2 class="size-4 animate-spin" />
          <span>正在加载资料...</span>
        </div>

        <Alert v-else-if="loadError" variant="destructive" data-testid="material-edit-load-error">
          <AlertCircle />
          <AlertTitle>加载资料失败</AlertTitle>
          <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ loadError }}</span>
            <Button type="button" variant="outline" size="sm" @click="loadDetail">重试</Button>
          </AlertDescription>
        </Alert>

        <template v-else-if="detail">
          <Alert v-if="formError" variant="destructive" data-testid="material-edit-error">
            <AlertCircle />
            <AlertTitle>无法保存修改</AlertTitle>
            <AlertDescription>{{ formError }}</AlertDescription>
          </Alert>

          <div class="flex flex-col gap-1.5">
            <Label for="material-edit-name">资料名称</Label>
            <Input
              id="material-edit-name"
              v-model="name"
              maxlength="200"
              :disabled="submitting || readOnly"
              data-testid="material-edit-name-input"
            />
          </div>
          <div class="flex flex-col gap-1.5">
            <Label for="material-edit-description">资料简介（可选）</Label>
            <textarea
              id="material-edit-description"
              v-model="description"
              rows="3"
              maxlength="2000"
              class="w-full rounded-md border border-input bg-background px-2.5 py-1.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:cursor-not-allowed disabled:opacity-50"
              :disabled="submitting || readOnly"
              data-testid="material-edit-description-input"
            />
            <p class="text-[11px] text-muted-foreground">留空并保存将清空资料简介。</p>
          </div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div class="flex flex-col gap-1.5">
              <Label for="material-edit-category">资料分类</Label>
              <select
                id="material-edit-category"
                v-model="category"
                class="h-9 w-full rounded-md border border-input bg-background px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:cursor-not-allowed disabled:opacity-50"
                :disabled="submitting || readOnly"
                data-testid="material-edit-category-select"
              >
                <option
                  v-for="option in MATERIAL_CATEGORY_OPTIONS"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.label }}
                </option>
              </select>
            </div>
            <div class="flex flex-col gap-1.5">
              <Label for="material-edit-visibility">学生可见性</Label>
              <select
                id="material-edit-visibility"
                v-model="visibility"
                class="h-9 w-full rounded-md border border-input bg-background px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/40 disabled:cursor-not-allowed disabled:opacity-50"
                :disabled="submitting || readOnly"
                data-testid="material-edit-visibility-select"
              >
                <option value="TEACHER_ONLY">
                  {{ MATERIAL_VISIBILITY_LABELS.TEACHER_ONLY }}
                </option>
                <option value="ALL_COURSE">{{ MATERIAL_VISIBILITY_LABELS.ALL_COURSE }}</option>
              </select>
              <p class="text-[11px] text-muted-foreground">
                切换为「对全课开放」前会校验当前版本隐藏内容检测状态。
              </p>
            </div>
          </div>
          <div class="flex flex-col gap-1.5">
            <Label>关联知识点</Label>
            <TaskKnowledgePointPicker
              v-model="knowledgePointIds"
              :all-nodes-flat="allNodesFlat"
              :existing-refs="existingRefs"
              :disabled="submitting || readOnly"
            />
          </div>

          <div
            class="mt-auto flex flex-wrap items-center justify-end gap-2 border-t border-border pt-4"
          >
            <Button
              type="button"
              variant="outline"
              size="sm"
              :disabled="submitting"
              data-testid="material-edit-cancel"
              @click="handleOpenChange(false)"
            >
              取消
            </Button>
            <Button
              type="button"
              size="sm"
              :disabled="submitting || readOnly"
              data-testid="material-edit-submit"
              @click="submit"
            >
              <Loader2 v-if="submitting" class="animate-spin" />
              <Save v-else />
              <span>{{ submitting ? '保存中...' : '保存修改' }}</span>
            </Button>
          </div>
        </template>
      </div>
    </SheetContent>
  </Sheet>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  Cpu,
  FlaskConical,
  History,
  Loader2,
  Pencil,
  Plus,
  Power,
  PowerOff,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  ZapOff,
} from 'lucide-vue-next'
import {
  activateAiModelVersionApi,
  createAiModelConfigApi,
  createAiModelVersionApi,
  deleteAiModelConfigApi,
  disableAiModelConfigApi,
  emergencyDisableAiModelApi,
  emergencyRestoreAiModelApi,
  listAiModelConfigsApi,
  listAiModelVersionsApi,
  testAiModelVersionApi,
  updateAiModelConfigMetaApi,
} from '@/api/aiModels'
import AiModelFormFields from '@/components/ai/AiModelFormFields.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet'
import { usePermission } from '@/composables/usePermission'
import {
  AI_MODEL_ERROR_CODES,
  MODEL_TYPE_LABELS,
  TEST_STATUS_LABELS,
  VERSION_STATUS_LABELS,
  formatFailureCategory,
  type AiModelConfigList,
  type AiModelConfigSummary,
  type AiModelTestResult,
  type AiModelType,
  type AiModelVersion,
  type CreateAiModelConfigPayload,
} from '@/types/aiModel'
import {
  buildAiVersionPayload,
  createDefaultAiModelForm,
  populateFormFromVersion,
  type AiModelFormState,
} from '@/utils/aiModelForm'
import { formatDateTime } from '@/utils/date'
import { isApiError } from '@/utils/request'

type SheetMode = 'create' | 'editMeta' | 'version' | 'history'

interface ConfirmSpec {
  title: string
  message: string
  confirmLabel: string
  danger: boolean
  run: () => Promise<void>
}

const { hasPermission } = usePermission()
const canCreate = computed(() => hasPermission('system:ai-model:create'))
const canUpdate = computed(() => hasPermission('system:ai-model:update'))
const canQuery = computed(() => hasPermission('system:ai-model:query'))
const canDelete = computed(() => hasPermission('system:ai-model:delete'))
const canTest = computed(() => hasPermission('system:ai-model:test'))
const canActivate = computed(() => hasPermission('system:ai-model:activate'))
const canDisable = computed(() => hasPermission('system:ai-model:disable'))
const canEmergencyDisable = computed(() => hasPermission('system:ai-model:emergency-disable'))
const canEmergencyRestore = computed(() => hasPermission('system:ai-model:emergency-restore'))

const configs = ref<AiModelConfigSummary[]>([])
const globalDisabled = ref(false)
const globalVersion = ref(1)
const disabledAt = ref<string | null>(null)
const disabledBy = ref<string | null>(null)
const typeFilter = ref<'ALL' | AiModelType>('ALL')
const loading = ref(false)
const listError = ref('')
const forbiddenError = ref('')
const notice = ref('')
const actionError = ref('')
const testResults = ref<Record<string, AiModelTestResult>>({})
const testingKeys = reactive<Record<string, boolean>>({})

const sheetMode = ref<SheetMode | null>(null)
const sheetConfig = ref<AiModelConfigSummary | null>(null)
const sheetBusy = ref(false)
const formError = ref('')
const form = ref<AiModelFormState>(createDefaultAiModelForm())
const metaForm = reactive({ name: '', remark: '' })
const historyVersions = ref<AiModelVersion[]>([])
const historyLoading = ref(false)
const historyError = ref('')

const confirmState = ref<ConfirmSpec | null>(null)
const confirmBusy = ref(false)
const confirmError = ref('')

let requestSeq = 0
let abortController: AbortController | null = null
let historySeq = 0
let unmounted = false
const pendingTestKeys = new Map<string, string>()

const filteredConfigs = computed(() =>
  typeFilter.value === 'ALL'
    ? configs.value
    : configs.value.filter((item) => item.modelType === typeFilter.value),
)

const sheetOpen = computed(() => sheetMode.value !== null)
const sheetTitle = computed(() => {
  switch (sheetMode.value) {
    case 'create':
      return '新增模型配置'
    case 'editMeta':
      return '编辑模型信息'
    case 'version':
      return '新建草稿版本'
    case 'history':
      return '版本历史'
    default:
      return ''
  }
})
const activeVersionBase = computed<AiModelVersion | null>(() => {
  const config = sheetConfig.value
  if (!config) return null
  return config.draftVersion ?? config.activeVersion
})

function abortInFlight() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
}

function applyList(res: AiModelConfigList) {
  configs.value = res.items ?? []
  globalDisabled.value = res.globalDisabled === true
  globalVersion.value = res.globalVersion ?? 1
  disabledAt.value = res.disabledAt ?? null
  disabledBy.value = res.disabledBy ?? null
}

function copyListFields(res: {
  globalDisabled?: boolean
  globalVersion?: number
  disabledAt?: string | null
  disabledBy?: string | null
}) {
  globalDisabled.value = res.globalDisabled === true
  globalVersion.value = res.globalVersion ?? globalVersion.value
  disabledAt.value = res.disabledAt ?? null
  disabledBy.value = res.disabledBy ?? null
}

async function loadList(silent = false) {
  abortInFlight()
  const seq = ++requestSeq
  const controller = new AbortController()
  abortController = controller
  if (!silent) {
    loading.value = true
  }
  listError.value = ''
  forbiddenError.value = ''

  try {
    const res = await listAiModelConfigsApi(undefined, controller.signal)
    if (unmounted || seq !== requestSeq) return
    applyList(res)
  } catch (err) {
    if (unmounted || seq !== requestSeq) return
    if (isApiError(err) && err.kind === 'canceled') return
    configs.value = []
    if (isApiError(err) && err.kind === 'forbidden') {
      forbiddenError.value = err.message || '仅独立管理员可访问模型配置，当前账号无权访问。'
    } else {
      listError.value = isApiError(err)
        ? err.message || '加载模型配置列表失败'
        : '加载模型配置列表失败，请重试'
    }
  } finally {
    if (!unmounted && seq === requestSeq) {
      loading.value = false
      if (abortController === controller) {
        abortController = null
      }
    }
  }
}

function consumeForbidden(err: unknown): boolean {
  if (isApiError(err) && err.kind === 'forbidden') {
    forbiddenError.value = err.message || '无权执行模型配置操作'
    configs.value = []
    sheetMode.value = null
    sheetConfig.value = null
    form.value.apiKey = ''
    confirmState.value = null
    return true
  }
  return false
}

function describeActionError(
  err: unknown,
  fallback: string,
): { message: string; refresh: boolean } {
  if (!isApiError(err)) {
    return { message: `${fallback}，请稍后重试`, refresh: false }
  }
  const code = err.businessCode
  if (code === AI_MODEL_ERROR_CODES.SPACE_SWITCH_UNSUPPORTED) {
    return {
      message:
        '当前尚未具备向量空间切换所需的重建能力，不能启用跨向量空间的 Embedding 版本（300201）',
      refresh: false,
    }
  }
  if (code === AI_MODEL_ERROR_CODES.SPACE_INFO_UNAVAILABLE) {
    return {
      message: 'Embedding 向量空间信息不可用，已刷新列表，请核对配置（300203）',
      refresh: true,
    }
  }
  if (code === AI_MODEL_ERROR_CODES.VERSION_CONFLICT) {
    return { message: '配置已被其他操作修改，已刷新列表，请核对后重试（300901）', refresh: true }
  }
  if (code === AI_MODEL_ERROR_CODES.STATE_NOT_ALLOWED) {
    return {
      message: `${err.message || '当前状态不允许该操作'}，已刷新列表（300904）`,
      refresh: true,
    }
  }
  if (code === AI_MODEL_ERROR_CODES.VERSION_TEST_REQUIRED) {
    return { message: '草稿版本尚未通过连通性测试，请先测试通过后再启用（300308）', refresh: true }
  }
  if (code === AI_MODEL_ERROR_CODES.IDEMPOTENCY_IN_PROGRESS) {
    return { message: '相同测试请求正在执行中，请稍后重试（300903）', refresh: false }
  }
  if (code === AI_MODEL_ERROR_CODES.IDEMPOTENCY_PARAM_CONFLICT) {
    return { message: '幂等参数冲突，请重新发起测试（300902）', refresh: false }
  }
  if (code === AI_MODEL_ERROR_CODES.CREDENTIAL_REAUTHORIZATION_REQUIRED) {
    return {
      message: '目标地址已变化，须重新授权凭据或经批准清空凭据后重试（300304）',
      refresh: false,
    }
  }
  return { message: err.message || `${fallback}，请稍后重试`, refresh: false }
}

function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `ai-test-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`
}

function draftKey(configId: string, versionNo: number): string {
  return `${configId}:${versionNo}`
}

function latestTestResult(config: AiModelConfigSummary): AiModelTestResult | null {
  if (!config.draftVersion) return null
  return testResults.value[draftKey(config.id, config.draftVersion.versionNo)] ?? null
}

function formatParams(config: AiModelConfigSummary, version: AiModelVersion): string {
  if (config.modelType === 'CHAT') {
    return [
      `temperature ${version.temperature ?? '—'}`,
      `maxOutputTokens ${version.maxOutputTokens ?? '—'}`,
      `contextWindow ${version.contextWindow ?? '—'}`,
      version.streamEnabled ? '流式输出' : '非流式',
      `reasoningCompat ${version.reasoningCompat ?? 'NONE'}`,
    ].join(' · ')
  }
  return [
    `dimensions ${version.dimensions ?? '—'}`,
    `maxInputLength ${version.maxInputLength ?? '—'}`,
    `maxBatchSize ${version.maxBatchSize ?? '—'}`,
    `outputDimensionsEnabled ${version.outputDimensionsEnabled ? '是' : '否'}`,
    `inputProcessingVersion ${version.inputProcessingVersion ?? '—'}`,
  ].join(' · ')
}

function formatMask(version: AiModelVersion): string {
  if (!version.credentialPresent) return '未设置凭据（无凭据本地目标）'
  return version.credentialMask || '已配置（掩码不可用）'
}

function openCreate() {
  if (!canCreate.value) return
  actionError.value = ''
  formError.value = ''
  notice.value = ''
  form.value = createDefaultAiModelForm('CHAT')
  sheetConfig.value = null
  sheetMode.value = 'create'
}

function switchCreateType(next: AiModelType) {
  if (sheetMode.value !== 'create' || form.value.modelType === next) return
  const name = form.value.name
  const remark = form.value.remark
  form.value = { ...createDefaultAiModelForm(next), name, remark }
  formError.value = ''
}

function openEditMeta(config: AiModelConfigSummary) {
  if (!canUpdate.value) return
  actionError.value = ''
  formError.value = ''
  notice.value = ''
  sheetConfig.value = config
  metaForm.name = config.name
  metaForm.remark = config.remark ?? ''
  sheetMode.value = 'editMeta'
}

function openNewVersion(config: AiModelConfigSummary) {
  if (!canUpdate.value) return
  actionError.value = ''
  formError.value = ''
  notice.value = ''
  sheetConfig.value = config
  const base = config.draftVersion ?? config.activeVersion
  const nextForm = createDefaultAiModelForm(config.modelType)
  populateFormFromVersion(nextForm, base, config.modelType)
  form.value = nextForm
  sheetMode.value = 'version'
}

async function openHistory(config: AiModelConfigSummary) {
  if (!canQuery.value) return
  actionError.value = ''
  notice.value = ''
  sheetConfig.value = config
  sheetMode.value = 'history'
  historyVersions.value = []
  historyError.value = ''
  historyLoading.value = true
  const seq = ++historySeq
  try {
    const versions = await listAiModelVersionsApi(config.id)
    if (unmounted || seq !== historySeq || sheetMode.value !== 'history') return
    historyVersions.value = versions
  } catch (err) {
    if (unmounted || seq !== historySeq || sheetMode.value !== 'history') return
    if (consumeForbidden(err)) return
    historyError.value = isApiError(err)
      ? err.message || '加载版本历史失败'
      : '加载版本历史失败，请重试'
  } finally {
    if (!unmounted && seq === historySeq) {
      historyLoading.value = false
    }
  }
}

function dismissSheet() {
  historySeq += 1
  sheetMode.value = null
  sheetConfig.value = null
  formError.value = ''
  form.value.apiKey = ''
  historyVersions.value = []
  historyError.value = ''
  historyLoading.value = false
}

function handleSheetOpenChange(open: boolean) {
  if (!open && !sheetBusy.value) {
    dismissSheet()
  }
}

function validateName(raw: string): string {
  const name = raw.trim()
  if (!name) return '请输入配置名称'
  if (name.length > 50) return '配置名称不能超过 50 个字符'
  return ''
}

async function handleSheetSubmit() {
  if (sheetBusy.value) return
  formError.value = ''
  actionError.value = ''
  notice.value = ''
  if (sheetMode.value === 'create') {
    const name = form.value.name.trim()
    const nameError = validateName(name)
    if (nameError) {
      formError.value = nameError
      return
    }
    const remark = form.value.remark.trim()
    if (remark.length > 500) {
      formError.value = '备注不能超过 500 个字符'
      return
    }
    const built = buildAiVersionPayload(form.value, { mode: 'create' })
    if (built.error || !built.payload) {
      formError.value = built.error ?? '版本参数不合法'
      return
    }
    const payload: CreateAiModelConfigPayload = {
      modelType: form.value.modelType,
      name,
      ...(remark ? { remark } : {}),
      ...built.payload,
    }
    await executeSheetSubmit(async () => {
      const created = await createAiModelConfigApi(payload)
      return `已新增模型配置「${created.name}」，请先对草稿版本完成连通性测试后再启用。`
    })
    return
  }
  if (sheetMode.value === 'version') {
    const config = sheetConfig.value
    if (!config) return
    const base = config.draftVersion ?? config.activeVersion
    const built = buildAiVersionPayload(form.value, {
      mode: 'version',
      originalBaseUrl: base?.baseUrl ?? null,
    })
    if (built.error || !built.payload) {
      formError.value = built.error ?? '版本参数不合法'
      return
    }
    const payload = {
      expectedConfigVersion: config.version,
      ...built.payload,
    }
    await executeSheetSubmit(async () => {
      const updated = await createAiModelVersionApi(config.id, payload)
      const versionNo = updated.draftVersion?.versionNo
      return `已为「${config.name}」创建草稿版本${versionNo ? ` v${versionNo}` : ''}，请先完成连通性测试后再启用。`
    })
    return
  }
  if (sheetMode.value === 'editMeta') {
    const config = sheetConfig.value
    if (!config) return
    const name = metaForm.name.trim()
    const nameError = validateName(name)
    if (nameError) {
      formError.value = nameError
      return
    }
    const remark = metaForm.remark.trim()
    if (remark.length > 500) {
      formError.value = '备注不能超过 500 个字符'
      return
    }
    await executeSheetSubmit(async () => {
      const updated = await updateAiModelConfigMetaApi(config.id, {
        expectedConfigVersion: config.version,
        name,
        remark,
      })
      return `已更新模型配置「${updated.name}」的名称与备注。`
    })
  }
}

async function executeSheetSubmit(action: () => Promise<string>) {
  if (unmounted) return
  sheetBusy.value = true
  try {
    const message = await action()
    if (unmounted) return
    dismissSheet()
    notice.value = message
    await loadList(true)
  } catch (err) {
    if (unmounted) return
    if (consumeForbidden(err)) return
    const { message, refresh } = describeActionError(err, '保存失败')
    if (refresh) {
      dismissSheet()
      actionError.value = message
      await loadList(true)
    } else {
      formError.value = message
    }
  } finally {
    if (!unmounted) sheetBusy.value = false
  }
}

function isUncertainTestError(err: unknown): boolean {
  if (!isApiError(err)) return true
  if (
    err.kind === 'timeout' ||
    err.kind === 'network' ||
    err.kind === 'service_unavailable' ||
    err.kind === 'canceled'
  ) {
    return true
  }
  if (err.kind === 'http' && (err.httpStatus ?? 0) >= 500) return true
  return (
    err.kind === 'business' && err.businessCode === AI_MODEL_ERROR_CODES.IDEMPOTENCY_IN_PROGRESS
  )
}

async function handleTest(config: AiModelConfigSummary) {
  const draft = config.draftVersion
  if (!draft || !canTest.value || globalDisabled.value) return
  const key = draftKey(config.id, draft.versionNo)
  if (testingKeys[key]) return
  testingKeys[key] = true
  const requestKey = pendingTestKeys.get(key) ?? newIdempotencyKey()
  pendingTestKeys.set(key, requestKey)
  actionError.value = ''
  notice.value = ''
  try {
    const result = await testAiModelVersionApi(config.id, draft.versionNo, requestKey)
    pendingTestKeys.delete(key)
    if (unmounted) return
    testResults.value = { ...testResults.value, [key]: result }
    if (result.testStatus === 'PASSED') {
      notice.value = `「${config.name}」v${draft.versionNo} 连通性测试通过${
        result.observedModel ? `（观测模型 ${result.observedModel}）` : ''
      }。`
    } else {
      notice.value = `「${config.name}」v${draft.versionNo} 连通性测试失败：${formatFailureCategory(
        result.failureCategory,
      )}。`
    }
    await loadList(true)
  } catch (err) {
    if (!isUncertainTestError(err)) {
      pendingTestKeys.delete(key)
    }
    if (unmounted) return
    if (consumeForbidden(err)) return
    const { message, refresh } = describeActionError(err, '连通性测试失败')
    actionError.value = message
    if (refresh) {
      await loadList(true)
    }
  } finally {
    delete testingKeys[key]
  }
}

function openConfirm(spec: ConfirmSpec) {
  confirmError.value = ''
  confirmBusy.value = false
  confirmState.value = spec
}

function dismissConfirm() {
  confirmState.value = null
  confirmError.value = ''
}

async function runConfirm() {
  if (!confirmState.value || confirmBusy.value) return
  confirmBusy.value = true
  confirmError.value = ''
  try {
    await confirmState.value.run()
  } finally {
    confirmBusy.value = false
  }
}

async function executeConfigAction(action: () => Promise<string>, fallback: string): Promise<void> {
  actionError.value = ''
  notice.value = ''
  try {
    const message = await action()
    if (unmounted) return
    dismissConfirm()
    notice.value = message
    await loadList(true)
  } catch (err) {
    if (unmounted) return
    if (consumeForbidden(err)) return
    const { message, refresh } = describeActionError(err, fallback)
    confirmError.value = message
    if (refresh) {
      dismissConfirm()
      actionError.value = message
      await loadList(true)
    }
  }
}

function askActivate(config: AiModelConfigSummary) {
  const draft = config.draftVersion
  if (!draft || !canActivate.value) return
  if (draft.testStatus !== 'PASSED') {
    actionError.value = '启用前须先对草稿版本完成连通性测试并通过。'
    return
  }
  openConfirm({
    title: '确认启用模型版本',
    message: `将「${config.name}」的草稿版本 v${draft.versionNo} 设为生效版本。启用后同类型原有生效版本将被替换，模型调用立即切换到新版本。`,
    confirmLabel: '确认启用',
    danger: false,
    run: async () => {
      try {
        await activateAiModelVersionApi(config.id, draft.versionNo, {
          expectedConfigVersion: config.version,
          confirmed: true,
        })
        if (unmounted) return
        dismissConfirm()
        notice.value = `已启用「${config.name}」v${draft.versionNo}。`
        await loadList(true)
      } catch (err) {
        if (unmounted) return
        if (consumeForbidden(err)) return
        if (
          isApiError(err) &&
          err.businessCode === AI_MODEL_ERROR_CODES.SPACE_SWITCH_CONFIRM_REQUIRED
        ) {
          confirmError.value = ''
          confirmState.value = {
            title: '确认切换 Embedding 向量空间',
            message:
              '启用该向量化版本会切换 Embedding 向量空间，已入库的向量与检索结果可能失效，需要后续重新索引才能恢复语义一致。确认继续切换并启用？',
            confirmLabel: '确认切换并启用',
            danger: true,
            run: () =>
              executeConfigAction(async () => {
                await activateAiModelVersionApi(config.id, draft.versionNo, {
                  expectedConfigVersion: config.version,
                  confirmed: true,
                  confirmSpaceChange: true,
                })
                return `已切换向量空间并启用「${config.name}」v${draft.versionNo}。`
              }, '启用模型版本失败'),
          }
          return
        }
        const { message, refresh } = describeActionError(err, '启用模型版本失败')
        confirmError.value = message
        if (refresh) {
          dismissConfirm()
          actionError.value = message
          await loadList(true)
        }
      }
    },
  })
}

function askDisable(config: AiModelConfigSummary) {
  if (!config.activeVersion || !canDisable.value) return
  const active = config.activeVersion
  openConfirm({
    title: '确认停用模型配置',
    message: `将停用「${config.name}」当前生效版本 v${active.versionNo}，并取消该配置的在途调用。停用后该配置不再生效，可重新启用新草稿或删除配置。`,
    confirmLabel: '确认停用',
    danger: true,
    run: () =>
      executeConfigAction(async () => {
        await disableAiModelConfigApi(config.id, config.version)
        return `已停用「${config.name}」的生效版本 v${active.versionNo}。`
      }, '停用模型配置失败'),
  })
}

function askDelete(config: AiModelConfigSummary) {
  if (!canDelete.value || config.activeVersionId) return
  openConfirm({
    title: '确认删除模型配置',
    message: `将删除未生效的模型配置「${config.name}」（含草稿版本）。此操作不可恢复。`,
    confirmLabel: '确认删除',
    danger: true,
    run: () =>
      executeConfigAction(async () => {
        await deleteAiModelConfigApi(config.id, config.version)
        return `已删除模型配置「${config.name}」。`
      }, '删除模型配置失败'),
  })
}

function askEmergencyDisable() {
  if (!canEmergencyDisable.value || globalDisabled.value) return
  openConfirm({
    title: '确认全局紧急停用模型能力',
    message:
      '将立即全局停用全部模型能力，取消所有在途模型调用，并在恢复前阻止所有模型调用与连通性测试。此操作影响全平台。',
    confirmLabel: '确认全局紧急停用',
    danger: true,
    run: () =>
      executeConfigAction(async () => {
        const res = await emergencyDisableAiModelApi()
        copyListFields(res)
        return '已全局紧急停用全部模型能力，所有在途调用已取消。'
      }, '全局紧急停用失败'),
  })
}

function askEmergencyRestore() {
  if (!canEmergencyRestore.value || !globalDisabled.value) return
  const expectedVersion = globalVersion.value
  openConfirm({
    title: '确认恢复全局模型能力',
    message:
      '将恢复被全局紧急停用的模型能力。恢复后已生效的模型配置会重新可供调用，请确认故障原因已排除。',
    confirmLabel: '确认恢复',
    danger: false,
    run: () =>
      executeConfigAction(async () => {
        const res = await emergencyRestoreAiModelApi(expectedVersion)
        copyListFields(res)
        return '已恢复全局模型能力。'
      }, '恢复全局模型能力失败'),
  })
}

function handleConfirmSubmit() {
  void runConfirm()
}

onMounted(() => {
  void loadList()
})

onBeforeUnmount(() => {
  unmounted = true
  requestSeq += 1
  historySeq += 1
  abortInFlight()
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="ai-models-view">
    <section class="flex flex-col justify-between gap-3 sm:flex-row sm:items-start">
      <div class="flex flex-col gap-1">
        <div class="flex items-center gap-2">
          <h1 class="text-[18px] leading-[22px] font-semibold tracking-[-0.02em] text-foreground">
            模型配置
          </h1>
          <Badge variant="secondary">仅限独立管理员</Badge>
        </div>
        <p class="max-w-2xl text-[14px] text-[var(--ink-2)]">
          管理对话模型与向量化模型的调用参数版本，凭据仅显示后端返回的掩码。草稿版本须先通过连通性测试后才能启用；所有变更均经二次确认并记录审计。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <Button size="sm" variant="ghost" :disabled="loading" @click="loadList()">
          <RefreshCw :class="loading ? 'animate-spin' : ''" :stroke-width="1.5" />
          <span>刷新</span>
        </Button>
        <Button
          v-if="canCreate && !forbiddenError"
          size="sm"
          data-testid="ai-create-btn"
          @click="openCreate"
        >
          <Plus />
          <span>新增模型配置</span>
        </Button>
      </div>
    </section>

    <Alert v-if="forbiddenError" variant="destructive" data-testid="ai-forbidden-alert">
      <ShieldAlert />
      <AlertTitle>无权访问模型配置（403）</AlertTitle>
      <AlertDescription>{{ forbiddenError }}</AlertDescription>
    </Alert>

    <template v-else>
      <Alert v-if="globalDisabled" variant="destructive" data-testid="ai-global-disabled-alert">
        <ZapOff />
        <AlertTitle>全局模型能力已紧急停用</AlertTitle>
        <AlertDescription class="flex flex-col gap-2">
          <span>
            停用时间：{{ formatDateTime(disabledAt) }} · 操作者：{{
              disabledBy || '—'
            }}。停用期间所有模型调用与连通性测试均被阻止。
          </span>
          <div v-if="canEmergencyRestore">
            <Button
              size="sm"
              variant="outline"
              data-testid="ai-emergency-restore-btn"
              @click="askEmergencyRestore"
            >
              <RotateCcw />
              <span>恢复全局模型能力</span>
            </Button>
          </div>
        </AlertDescription>
      </Alert>

      <Alert v-if="notice" variant="accent" data-testid="ai-notice-alert">
        <ShieldCheck />
        <AlertDescription>{{ notice }}</AlertDescription>
      </Alert>

      <Alert v-if="actionError" variant="destructive" data-testid="ai-action-error">
        <AlertCircle />
        <AlertDescription class="flex items-center justify-between gap-3">
          <span>{{ actionError }}</span>
          <Button size="sm" variant="outline" @click="loadList()">刷新列表</Button>
        </AlertDescription>
      </Alert>

      <Alert v-if="listError" variant="destructive" data-testid="ai-list-error">
        <AlertCircle />
        <AlertDescription class="flex items-center justify-between gap-3">
          <span>{{ listError }}</span>
          <Button size="sm" variant="outline" @click="loadList()">重试</Button>
        </AlertDescription>
      </Alert>

      <div class="flex flex-wrap items-center gap-2">
        <Label for="ai-type-filter" class="text-xs text-muted-foreground">模型类型</Label>
        <select
          id="ai-type-filter"
          v-model="typeFilter"
          class="h-[38px] rounded-[8px] border border-border bg-card px-3 text-sm text-foreground outline-none transition-colors hover:bg-surface-column focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/25"
          data-testid="ai-type-filter"
        >
          <option value="ALL">全部（{{ configs.length }}）</option>
          <option value="CHAT">
            对话模型（{{ configs.filter((c) => c.modelType === 'CHAT').length }}）
          </option>
          <option value="EMBEDDING">
            向量化模型（{{ configs.filter((c) => c.modelType === 'EMBEDDING').length }}）
          </option>
        </select>
        <div class="ml-auto">
          <Button
            v-if="canEmergencyDisable && !globalDisabled"
            size="sm"
            variant="destructive"
            data-testid="ai-emergency-disable-btn"
            @click="askEmergencyDisable"
          >
            <PowerOff />
            <span>全局紧急停用</span>
          </Button>
        </div>
      </div>

      <div
        v-if="loading && configs.length === 0"
        class="h-36 animate-pulse rounded-xl border border-border bg-muted/40"
      />

      <Card v-else-if="filteredConfigs.length === 0" data-testid="ai-empty">
        <CardContent class="py-10 text-center text-sm text-muted-foreground">
          {{
            configs.length === 0
              ? '尚未配置任何模型，新增配置并完成测试后才能启用。'
              : '当前筛选条件下没有模型配置。'
          }}
        </CardContent>
      </Card>

      <div v-else class="grid gap-4" data-testid="ai-config-list">
        <Card
          v-for="config in filteredConfigs"
          :key="config.id"
          :data-testid="`ai-config-card-${config.id}`"
        >
          <CardHeader>
            <div class="flex flex-wrap items-start justify-between gap-2">
              <div class="flex flex-col gap-1">
                <div class="flex flex-wrap items-center gap-2">
                  <Cpu class="size-4 text-primary" aria-hidden="true" />
                  <CardTitle class="text-base">{{ config.name }}</CardTitle>
                  <Badge variant="outline">{{ MODEL_TYPE_LABELS[config.modelType] }}</Badge>
                  <Badge v-if="config.activeVersion" variant="accent">
                    生效中 v{{ config.activeVersion.versionNo }}
                  </Badge>
                  <Badge v-else variant="secondary">未生效</Badge>
                  <Badge v-if="config.draftVersion" variant="outline">
                    草稿 v{{ config.draftVersion.versionNo }}
                  </Badge>
                </div>
                <CardDescription>
                  {{ config.remark || '无备注' }} · 配置版本号 {{ config.version }} · 更新时间
                  {{ formatDateTime(config.updateTime) }}
                </CardDescription>
              </div>
              <div class="flex flex-wrap items-center justify-end gap-1.5">
                <Button
                  v-if="canUpdate"
                  size="sm"
                  variant="outline"
                  :data-testid="`ai-new-version-btn-${config.id}`"
                  @click="openNewVersion(config)"
                >
                  <Plus />
                  <span>新建版本</span>
                </Button>
                <Button
                  v-if="canUpdate"
                  size="sm"
                  variant="outline"
                  :data-testid="`ai-edit-meta-btn-${config.id}`"
                  @click="openEditMeta(config)"
                >
                  <Pencil />
                  <span>编辑信息</span>
                </Button>
                <Button
                  v-if="canQuery"
                  size="sm"
                  variant="outline"
                  :data-testid="`ai-history-btn-${config.id}`"
                  @click="openHistory(config)"
                >
                  <History />
                  <span>版本历史</span>
                </Button>
                <Button
                  v-if="canDisable && config.activeVersion"
                  size="sm"
                  variant="destructive"
                  :data-testid="`ai-disable-btn-${config.id}`"
                  @click="askDisable(config)"
                >
                  <Power />
                  <span>停用</span>
                </Button>
                <Button
                  v-if="canDelete && !config.activeVersionId"
                  size="sm"
                  variant="destructive"
                  :data-testid="`ai-delete-btn-${config.id}`"
                  @click="askDelete(config)"
                >
                  <Trash2 />
                  <span>删除</span>
                </Button>
              </div>
            </div>
          </CardHeader>
          <CardContent class="flex flex-col gap-4">
            <div
              class="rounded-md border border-border bg-muted/20 p-3 text-xs"
              data-testid="ai-active-version-info"
            >
              <template v-if="config.activeVersion">
                <div class="font-medium text-foreground">
                  生效版本 v{{ config.activeVersion.versionNo }}（{{
                    VERSION_STATUS_LABELS[config.activeVersion.status]
                  }}）
                </div>
                <div class="mt-1 break-all text-muted-foreground">
                  模型：{{ config.activeVersion.modelName }} · 地址：{{
                    config.activeVersion.baseUrl
                  }}
                </div>
                <div class="mt-1 text-muted-foreground">
                  凭据：{{ formatMask(config.activeVersion) }} · 超时
                  {{ config.activeVersion.timeoutMs ?? '—' }}ms · 重试
                  {{ config.activeVersion.maxRetries ?? '—' }} 次
                </div>
                <div class="mt-1 text-muted-foreground">
                  {{ formatParams(config, config.activeVersion) }}
                </div>
                <div class="mt-1 text-muted-foreground">
                  上次测试：{{ TEST_STATUS_LABELS[config.activeVersion.testStatus] }} ·
                  {{ formatDateTime(config.activeVersion.testedAt) }}
                </div>
              </template>
              <span v-else class="text-muted-foreground">当前没有生效版本。</span>
            </div>

            <div
              v-if="config.draftVersion"
              class="rounded-md border border-primary/30 bg-accent/30 p-3 text-xs"
              data-testid="ai-draft-version-info"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <div class="flex flex-wrap items-center gap-2">
                  <span class="font-medium text-foreground">
                    草稿版本 v{{ config.draftVersion.versionNo }}（{{
                      VERSION_STATUS_LABELS[config.draftVersion.status]
                    }}）
                  </span>
                  <Badge
                    :variant="
                      config.draftVersion.testStatus === 'PASSED'
                        ? 'accent'
                        : config.draftVersion.testStatus === 'FAILED'
                          ? 'destructive'
                          : 'secondary'
                    "
                    :data-testid="`ai-draft-test-status-${config.id}`"
                  >
                    {{ TEST_STATUS_LABELS[config.draftVersion.testStatus] }}
                  </Badge>
                </div>
                <div class="flex flex-wrap items-center gap-1.5">
                  <Button
                    v-if="canTest"
                    size="sm"
                    variant="outline"
                    :disabled="
                      Boolean(testingKeys[draftKey(config.id, config.draftVersion.versionNo)]) ||
                      globalDisabled
                    "
                    :data-testid="`ai-test-btn-${config.id}`"
                    @click="handleTest(config)"
                  >
                    <Loader2
                      v-if="testingKeys[draftKey(config.id, config.draftVersion.versionNo)]"
                      class="animate-spin"
                    />
                    <FlaskConical v-else />
                    <span>{{
                      testingKeys[draftKey(config.id, config.draftVersion.versionNo)]
                        ? '测试中…'
                        : '测试连通性'
                    }}</span>
                  </Button>
                  <Button
                    v-if="canActivate"
                    size="sm"
                    :disabled="config.draftVersion.testStatus !== 'PASSED'"
                    :title="
                      config.draftVersion.testStatus !== 'PASSED'
                        ? '草稿版本须先通过连通性测试'
                        : undefined
                    "
                    :data-testid="`ai-activate-btn-${config.id}`"
                    @click="askActivate(config)"
                  >
                    <CheckCircle2 />
                    <span>启用草稿</span>
                  </Button>
                </div>
              </div>
              <div class="mt-1 break-all text-muted-foreground">
                模型：{{ config.draftVersion.modelName }} · 地址：{{ config.draftVersion.baseUrl }}
              </div>
              <div class="mt-1 text-muted-foreground">
                凭据：{{ formatMask(config.draftVersion) }} · 超时
                {{ config.draftVersion.timeoutMs ?? '—' }}ms · 重试
                {{ config.draftVersion.maxRetries ?? '—' }} 次
              </div>
              <div class="mt-1 text-muted-foreground">
                {{ formatParams(config, config.draftVersion) }}
              </div>
              <div
                v-if="config.draftVersion.testStatus === 'FAILED'"
                class="mt-1 text-destructive"
                :data-testid="`ai-draft-failure-${config.id}`"
              >
                失败原因：{{ formatFailureCategory(config.draftVersion.testFailureCategory) }}
              </div>
              <div
                v-if="config.draftVersion.testedAt"
                class="mt-1 text-muted-foreground"
                :data-testid="`ai-draft-tested-at-${config.id}`"
              >
                最近测试：{{ formatDateTime(config.draftVersion.testedAt) }} · 耗时
                {{ config.draftVersion.testDurationMs ?? '—' }}ms
                <template v-if="config.draftVersion.observedModel">
                  · 观测模型 {{ config.draftVersion.observedModel }}
                </template>
                <template v-if="config.draftVersion.observedDimensions != null">
                  · 观测维度 {{ config.draftVersion.observedDimensions }}
                </template>
              </div>
              <div
                v-if="latestTestResult(config)"
                class="mt-2 rounded border border-border bg-background/60 p-2 font-mono text-[11px] text-muted-foreground"
                :data-testid="`ai-test-result-${config.id}`"
              >
                <span
                  >本次测试结果：{{
                    TEST_STATUS_LABELS[latestTestResult(config)?.testStatus ?? 'NOT_TESTED']
                  }}</span
                >
                <span> · 耗时 {{ latestTestResult(config)?.durationMs ?? '—' }}ms</span>
                <span>
                  · 失败分类
                  {{ formatFailureCategory(latestTestResult(config)?.failureCategory) }}</span
                >
                <span> · 重试 {{ latestTestResult(config)?.retryCount ?? '—' }}</span>
                <span> · HTTP {{ latestTestResult(config)?.httpStatus ?? '—' }}</span>
                <template v-if="latestTestResult(config)?.observedModel">
                  <span> · 观测模型 {{ latestTestResult(config)?.observedModel }}</span>
                </template>
                <template v-if="latestTestResult(config)?.observedDimensions != null">
                  <span> · 观测维度 {{ latestTestResult(config)?.observedDimensions }}</span>
                </template>
                <template v-if="latestTestResult(config)?.traceId">
                  <span> · traceId {{ latestTestResult(config)?.traceId }}</span>
                </template>
              </div>
            </div>
          </CardContent>
        </Card>
      </div>
    </template>

    <Sheet :open="sheetOpen" @update:open="handleSheetOpenChange">
      <SheetContent
        side="right"
        class="w-[min(640px,94vw)] max-w-[94vw] overflow-y-auto"
        close-label="关闭模型配置面板"
      >
        <div class="flex h-full flex-col gap-4 px-5 pt-5 pb-6">
          <div class="pr-8">
            <SheetTitle class="text-base font-semibold text-foreground">
              {{ sheetTitle }}
            </SheetTitle>
            <SheetDescription class="mt-0.5 text-xs text-muted-foreground">
              <template v-if="sheetMode === 'create'">
                新增配置会创建首个草稿版本；须通过连通性测试后才能启用。
              </template>
              <template v-else-if="sheetMode === 'editMeta'">
                仅可修改配置名称与备注，不影响调用参数与凭据。
              </template>
              <template v-else-if="sheetMode === 'version'">
                <template v-if="sheetConfig">
                  {{ sheetConfig.name }} ·
                  <template v-if="sheetConfig.draftVersion">
                    新建草稿将废弃现有草稿 v{{ sheetConfig.draftVersion.versionNo }}。
                  </template>
                  <template v-else> 当前无草稿版本。 </template>
                </template>
              </template>
              <template v-else-if="sheetMode === 'history'">
                <template v-if="sheetConfig"> {{ sheetConfig.name }} 的只读版本历史 </template>
              </template>
            </SheetDescription>
          </div>

          <div v-if="sheetMode === 'create'" class="flex flex-col gap-1.5">
            <Label>模型类型</Label>
            <div class="flex flex-wrap gap-2">
              <Button
                size="sm"
                :variant="form.modelType === 'CHAT' ? 'default' : 'outline'"
                data-testid="ai-create-type-CHAT"
                @click="switchCreateType('CHAT')"
              >
                对话模型（Chat）
              </Button>
              <Button
                size="sm"
                :variant="form.modelType === 'EMBEDDING' ? 'default' : 'outline'"
                data-testid="ai-create-type-EMBEDDING"
                @click="switchCreateType('EMBEDDING')"
              >
                向量化模型（Embedding）
              </Button>
            </div>
          </div>

          <Alert v-if="formError" variant="destructive" data-testid="ai-form-error">
            <AlertCircle />
            <AlertDescription>{{ formError }}</AlertDescription>
          </Alert>

          <form
            v-if="sheetMode === 'create' || sheetMode === 'version'"
            class="flex flex-col gap-4"
            data-testid="ai-version-form"
            @submit.prevent="handleSheetSubmit"
          >
            <template v-if="sheetMode === 'create'">
              <div class="flex flex-col gap-1.5">
                <Label for="ai-config-name">配置名称（必填，≤50 字）</Label>
                <Input
                  id="ai-config-name"
                  v-model="form.name"
                  placeholder="例如 课程问答主模型"
                  autocomplete="off"
                  data-testid="ai-config-name-input"
                />
              </div>
              <div class="flex flex-col gap-1.5">
                <Label for="ai-config-remark">备注（可选，≤500 字）</Label>
                <Input
                  id="ai-config-remark"
                  v-model="form.remark"
                  placeholder="用途说明"
                  autocomplete="off"
                  data-testid="ai-config-remark-input"
                />
              </div>
            </template>

            <AiModelFormFields
              v-model="form"
              :mode="sheetMode"
              :original-version="sheetMode === 'version' ? activeVersionBase : null"
              :credential-mask="activeVersionBase?.credentialMask ?? null"
              :credential-present="activeVersionBase?.credentialPresent ?? false"
            />

            <div class="flex items-center gap-2 pt-1">
              <Button
                type="submit"
                size="sm"
                :disabled="sheetBusy"
                data-testid="ai-sheet-submit-btn"
              >
                <Loader2 v-if="sheetBusy" class="animate-spin" />
                <span>{{ sheetMode === 'create' ? '创建配置' : '保存草稿版本' }}</span>
              </Button>
              <Button
                type="button"
                size="sm"
                variant="outline"
                :disabled="sheetBusy"
                data-testid="ai-sheet-cancel-btn"
                @click="dismissSheet"
              >
                取消
              </Button>
            </div>
          </form>

          <form
            v-else-if="sheetMode === 'editMeta'"
            class="flex flex-col gap-4"
            data-testid="ai-meta-form"
            @submit.prevent="handleSheetSubmit"
          >
            <div class="flex flex-col gap-1.5">
              <Label for="ai-edit-name">配置名称（必填，≤50 字）</Label>
              <Input
                id="ai-edit-name"
                v-model="metaForm.name"
                autocomplete="off"
                data-testid="ai-edit-name-input"
              />
            </div>
            <div class="flex flex-col gap-1.5">
              <Label for="ai-edit-remark">备注（可选，≤500 字）</Label>
              <Input
                id="ai-edit-remark"
                v-model="metaForm.remark"
                autocomplete="off"
                data-testid="ai-edit-remark-input"
              />
            </div>
            <div class="flex items-center gap-2 pt-1">
              <Button
                type="submit"
                size="sm"
                :disabled="sheetBusy"
                data-testid="ai-sheet-submit-btn"
              >
                <Loader2 v-if="sheetBusy" class="animate-spin" />
                <span>保存信息</span>
              </Button>
              <Button
                type="button"
                size="sm"
                variant="outline"
                :disabled="sheetBusy"
                data-testid="ai-sheet-cancel-btn"
                @click="dismissSheet"
              >
                取消
              </Button>
            </div>
          </form>

          <div v-else-if="sheetMode === 'history'" class="flex flex-col gap-3">
            <Alert v-if="historyError" variant="destructive" data-testid="ai-history-error">
              <AlertCircle />
              <AlertDescription>{{ historyError }}</AlertDescription>
            </Alert>
            <div
              v-if="historyLoading"
              class="h-24 animate-pulse rounded-xl border border-border bg-muted/40"
            />
            <Card v-else-if="historyVersions.length === 0" data-testid="ai-history-empty">
              <CardContent class="py-8 text-center text-sm text-muted-foreground">
                暂无版本记录
              </CardContent>
            </Card>
            <div v-else class="flex flex-col gap-3" data-testid="ai-history-list">
              <div
                v-for="ver in historyVersions"
                :key="ver.id"
                class="rounded-md border border-border bg-muted/20 p-3 text-xs"
                :data-testid="`ai-history-item-${ver.versionNo}`"
              >
                <div class="flex flex-wrap items-center gap-2">
                  <span class="font-medium text-foreground">v{{ ver.versionNo }}</span>
                  <Badge variant="outline">{{ VERSION_STATUS_LABELS[ver.status] }}</Badge>
                  <Badge
                    :variant="
                      ver.testStatus === 'PASSED'
                        ? 'accent'
                        : ver.testStatus === 'FAILED'
                          ? 'destructive'
                          : 'secondary'
                    "
                  >
                    {{ TEST_STATUS_LABELS[ver.testStatus] }}
                  </Badge>
                </div>
                <div class="mt-1 break-all text-muted-foreground">
                  模型：{{ ver.modelName }} · 地址：{{ ver.baseUrl }}
                </div>
                <div class="mt-1 text-muted-foreground">
                  凭据：{{ formatMask(ver) }} · 超时 {{ ver.timeoutMs ?? '—' }}ms · 重试
                  {{ ver.maxRetries ?? '—' }} 次
                </div>
                <div v-if="sheetConfig" class="mt-1 text-muted-foreground">
                  {{ formatParams(sheetConfig, ver) }}
                </div>
                <div v-if="ver.embeddingSpaceId" class="mt-1 text-muted-foreground">
                  向量空间 ID：{{ ver.embeddingSpaceId }}
                </div>
                <div class="mt-1 text-muted-foreground">
                  测试：{{ TEST_STATUS_LABELS[ver.testStatus] }} ·
                  {{ formatDateTime(ver.testedAt) }} · 耗时 {{ ver.testDurationMs ?? '—' }}ms
                  <template v-if="ver.testFailureCategory">
                    · 失败分类 {{ formatFailureCategory(ver.testFailureCategory) }}
                  </template>
                  <template v-if="ver.observedModel"> · 观测模型 {{ ver.observedModel }}</template>
                  <template v-if="ver.observedDimensions != null">
                    · 观测维度 {{ ver.observedDimensions }}
                  </template>
                </div>
                <div class="mt-1 text-muted-foreground">
                  创建：{{ ver.creator || '—' }} · {{ formatDateTime(ver.createTime) }} · 更新：{{
                    ver.updater || '—'
                  }}
                  · {{ formatDateTime(ver.updateTime) }}
                </div>
              </div>
            </div>
            <div>
              <Button size="sm" variant="outline" @click="dismissSheet">关闭</Button>
            </div>
          </div>
        </div>
      </SheetContent>
    </Sheet>

    <div
      v-if="confirmState"
      class="fixed inset-0 z-[60] flex items-center justify-center bg-black/45 p-4"
      data-testid="ai-confirm-dialog"
      role="dialog"
      aria-modal="true"
    >
      <div class="w-full max-w-md rounded-xl border border-border bg-card p-5 shadow-lg">
        <h2 class="text-base font-semibold text-foreground">{{ confirmState.title }}</h2>
        <p class="mt-2 text-sm text-muted-foreground">{{ confirmState.message }}</p>
        <p
          v-if="confirmError"
          class="mt-3 rounded-md border border-destructive/30 bg-destructive/8 p-2 text-xs text-destructive"
          data-testid="ai-confirm-error"
        >
          {{ confirmError }}
        </p>
        <div class="mt-4 flex items-center justify-end gap-2">
          <Button
            size="sm"
            variant="outline"
            :disabled="confirmBusy"
            data-testid="ai-confirm-cancel-btn"
            @click="dismissConfirm"
          >
            取消
          </Button>
          <Button
            size="sm"
            :variant="confirmState.danger ? 'destructive' : 'default'"
            :disabled="confirmBusy"
            data-testid="ai-confirm-submit-btn"
            @click="handleConfirmSubmit"
          >
            <Loader2 v-if="confirmBusy" class="animate-spin" />
            <span>{{ confirmState.confirmLabel }}</span>
          </Button>
        </div>
      </div>
    </div>
  </div>
</template>

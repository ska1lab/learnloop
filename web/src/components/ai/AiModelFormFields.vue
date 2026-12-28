<script setup lang="ts">
import { computed } from 'vue'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import {
  CREDENTIAL_ACTION_LABELS,
  MODEL_TYPE_LABELS,
  type AiCredentialAction,
  type AiModelVersion,
} from '@/types/aiModel'
import type { AiModelFormState, AiModelFormMode } from '@/utils/aiModelForm'

const form = defineModel<AiModelFormState>({ required: true })

const props = defineProps<{
  mode: AiModelFormMode
  originalVersion?: AiModelVersion | null
  credentialMask?: string | null
  credentialPresent?: boolean
}>()

const isChat = computed(() => form.value.modelType === 'CHAT')
const baseUrlChanged = computed(() => {
  if (props.mode !== 'version' || !props.originalVersion) return false
  return form.value.baseUrl.trim() !== (props.originalVersion.baseUrl ?? '').trim()
})
const keepDisabled = computed(() => props.mode === 'create' || baseUrlChanged.value)
const actionOptions = computed<AiCredentialAction[]>(() => {
  if (props.mode === 'create') return ['REPLACE', 'CLEAR']
  return ['KEEP', 'REPLACE', 'CLEAR']
})

function handleBaseUrlInput(value: string | number) {
  form.value.baseUrl = String(value)
  if (baseUrlChanged.value && form.value.credentialAction === 'KEEP') {
    form.value.credentialAction = 'REPLACE'
    form.value.apiKey = ''
  }
}

function setCredentialAction(action: AiCredentialAction) {
  if (action === 'KEEP' && keepDisabled.value) return
  form.value.credentialAction = action
  if (action !== 'REPLACE') {
    form.value.apiKey = ''
  }
}

const timeoutHint = computed(() =>
  isChat.value ? '5000–180000 毫秒（默认 60000）' : '5000–120000 毫秒（默认 30000）',
)
const retriesHint = computed(() => (isChat.value ? '0–3（默认 1）' : '0–3（默认 2）'))
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="ai-version-fields">
    <div class="rounded-md border border-border bg-muted/20 p-3 text-xs text-muted-foreground">
      模型类型：<span class="font-medium text-foreground">{{
        MODEL_TYPE_LABELS[form.modelType]
      }}</span>
      。服务提供方固定为 OpenAI 兼容协议（OPENAI_COMPATIBLE）。
    </div>

    <div class="grid gap-3 sm:grid-cols-2">
      <div class="flex flex-col gap-1.5 sm:col-span-2">
        <Label for="ai-base-url">目标地址 baseUrl</Label>
        <Input
          id="ai-base-url"
          :model-value="form.baseUrl"
          placeholder="https://api.example.com/v1"
          autocomplete="off"
          data-testid="ai-base-url-input"
          @update:model-value="handleBaseUrlInput"
        />
        <span class="text-[11px] text-muted-foreground">
          目标地址受出站策略约束；变更地址时必须重新授权凭据（REPLACE）或经批准的本地目标清空凭据（CLEAR）。
        </span>
      </div>

      <div class="flex flex-col gap-1.5 sm:col-span-2">
        <Label for="ai-model-name">模型名称 modelName</Label>
        <Input
          id="ai-model-name"
          v-model="form.modelName"
          placeholder="例如 gpt-4o-mini / text-embedding-3-small"
          autocomplete="off"
          data-testid="ai-model-name-input"
        />
      </div>

      <div class="flex flex-col gap-1.5 sm:col-span-2">
        <Label>凭据处理 credentialAction</Label>
        <div class="flex flex-wrap gap-2" role="radiogroup" aria-label="凭据处理方式">
          <label
            v-for="action in actionOptions"
            :key="action"
            class="flex cursor-pointer items-center gap-2 rounded-md border border-input px-3 py-1.5 text-xs"
            :class="
              form.credentialAction === action
                ? 'border-primary bg-accent/60 text-foreground'
                : 'text-muted-foreground'
            "
          >
            <input
              type="radio"
              name="ai-credential-action"
              :value="action"
              :checked="form.credentialAction === action"
              :disabled="action === 'KEEP' && keepDisabled"
              :data-testid="`ai-credential-action-${action}`"
              @change="setCredentialAction(action)"
            />
            <span>{{ CREDENTIAL_ACTION_LABELS[action] }}</span>
          </label>
        </div>
        <span class="text-[11px] text-muted-foreground">
          <template v-if="mode === 'create'">新建配置必须选择替换或清空凭据。</template>
          <template v-else>
            当前版本凭据：{{
              credentialPresent && credentialMask ? credentialMask : '未设置凭据'
            }}。页面只显示后端返回的掩码，绝不回显明文。
          </template>
        </span>
      </div>

      <div v-if="form.credentialAction === 'REPLACE'" class="flex flex-col gap-1.5 sm:col-span-2">
        <Label for="ai-api-key">新凭据 apiKey</Label>
        <Input
          id="ai-api-key"
          v-model="form.apiKey"
          type="password"
          autocomplete="new-password"
          placeholder="输入新凭据，提交后不会再次显示"
          data-testid="ai-api-key-input"
        />
        <span class="text-[11px] text-muted-foreground">
          凭据仅随本次请求提交给后端加密保存，不写入本地存储与页面快照。
        </span>
      </div>

      <div class="flex flex-col gap-1.5">
        <Label for="ai-timeout">超时时间 timeoutMs</Label>
        <Input
          id="ai-timeout"
          v-model="form.timeoutMs"
          inputmode="numeric"
          :placeholder="isChat ? '60000' : '30000'"
          data-testid="ai-timeout-input"
        />
        <span class="text-[11px] text-muted-foreground">{{ timeoutHint }}</span>
      </div>

      <div class="flex flex-col gap-1.5">
        <Label for="ai-retries">最大重试次数 maxRetries</Label>
        <Input
          id="ai-retries"
          v-model="form.maxRetries"
          inputmode="numeric"
          :placeholder="isChat ? '1' : '2'"
          data-testid="ai-max-retries-input"
        />
        <span class="text-[11px] text-muted-foreground">{{ retriesHint }}</span>
      </div>
    </div>

    <template v-if="isChat">
      <div class="grid gap-3 sm:grid-cols-2" data-testid="ai-chat-fields">
        <div class="flex flex-col gap-1.5">
          <Label for="ai-temperature">采样温度 temperature</Label>
          <Input
            id="ai-temperature"
            v-model="form.temperature"
            inputmode="decimal"
            placeholder="0.2"
            data-testid="ai-temperature-input"
          />
          <span class="text-[11px] text-muted-foreground">0–2（默认 0.2）</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-max-output">最大输出 maxOutputTokens</Label>
          <Input
            id="ai-max-output"
            v-model="form.maxOutputTokens"
            inputmode="numeric"
            placeholder="2048"
            data-testid="ai-max-output-tokens-input"
          />
          <span class="text-[11px] text-muted-foreground">1–32768（默认 2048）</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-context-window">上下文窗口 contextWindow（必填）</Label>
          <Input
            id="ai-context-window"
            v-model="form.contextWindow"
            inputmode="numeric"
            placeholder="例如 128000"
            data-testid="ai-context-window-input"
          />
          <span class="text-[11px] text-muted-foreground">128–10000000</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-reasoning-compat">推理兼容 reasoningCompat</Label>
          <select
            id="ai-reasoning-compat"
            v-model="form.reasoningCompat"
            class="h-9 rounded-md border border-input bg-background px-2.5 text-sm text-foreground"
            data-testid="ai-reasoning-compat-select"
          >
            <option value="NONE">NONE</option>
            <option value="REASONING_CONTENT">REASONING_CONTENT</option>
          </select>
        </div>
        <label class="flex items-center gap-2 text-sm text-foreground sm:col-span-2">
          <input
            v-model="form.streamEnabled"
            type="checkbox"
            data-testid="ai-stream-enabled-checkbox"
          />
          <span>启用流式输出 streamEnabled</span>
        </label>
      </div>
    </template>

    <template v-else>
      <div class="grid gap-3 sm:grid-cols-2" data-testid="ai-embedding-fields">
        <div class="flex flex-col gap-1.5">
          <Label for="ai-dimensions">向量维度 dimensions（必填）</Label>
          <Input
            id="ai-dimensions"
            v-model="form.dimensions"
            inputmode="numeric"
            placeholder="例如 1536"
            data-testid="ai-dimensions-input"
          />
          <span class="text-[11px] text-muted-foreground">128–4096</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-max-input-length">最大输入长度 maxInputLength（必填）</Label>
          <Input
            id="ai-max-input-length"
            v-model="form.maxInputLength"
            inputmode="numeric"
            placeholder="例如 8192"
            data-testid="ai-max-input-length-input"
          />
          <span class="text-[11px] text-muted-foreground">200–1000000</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-max-batch-size">最大批量 maxBatchSize</Label>
          <Input
            id="ai-max-batch-size"
            v-model="form.maxBatchSize"
            inputmode="numeric"
            placeholder="16"
            data-testid="ai-max-batch-size-input"
          />
          <span class="text-[11px] text-muted-foreground">1–2048（默认 16）</span>
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="ai-input-processing-version">输入处理版本 inputProcessingVersion</Label>
          <Input
            id="ai-input-processing-version"
            v-model="form.inputProcessingVersion"
            placeholder="v1"
            data-testid="ai-input-processing-version-input"
          />
          <span class="text-[11px] text-muted-foreground"
            >1–32 位字母、数字、点、下划线或连字符</span
          >
        </div>
        <label class="flex items-center gap-2 text-sm text-foreground sm:col-span-2">
          <input
            v-model="form.outputDimensionsEnabled"
            type="checkbox"
            data-testid="ai-output-dimensions-checkbox"
          />
          <span>请求输出维度参数 outputDimensionsEnabled</span>
        </label>
      </div>
    </template>
  </div>
</template>

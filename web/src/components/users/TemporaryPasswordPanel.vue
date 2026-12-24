<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { Check, Copy } from 'lucide-vue-next'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

const props = defineProps<{ password: string; inputId: string }>()
const panel = ref<HTMLElement | null>(null)
let disposed = false
const copied = ref(false)
const copyError = ref('')
let copyResetTimer: ReturnType<typeof setTimeout> | null = null

function clearCopyTimer() {
  if (copyResetTimer !== null) {
    clearTimeout(copyResetTimer)
    copyResetTimer = null
  }
}

async function copyTemporaryPassword() {
  const pwd = props.password
  if (!pwd) return
  copyError.value = ''
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(pwd)
    } else {
      throw new Error('clipboard unavailable')
    }
    if (disposed) return
    copied.value = true
    clearCopyTimer()
    copyResetTimer = setTimeout(() => {
      copied.value = false
    }, 2000)
  } catch {
    copied.value = false
    copyError.value = '自动复制失败，请手动选中并复制临时密码。'
  }
}

onBeforeUnmount(() => {
  disposed = true
  const input = panel.value?.querySelector('input')
  if (input) {
    input.value = ''
    input.removeAttribute('value')
  }
  clearCopyTimer()
})
</script>

<template>
  <div ref="panel" class="flex flex-col gap-2">
    <Label :for="inputId">一次性临时密码（20 位）</Label>
    <div class="flex items-center gap-2">
      <Input
        :id="inputId"
        autocomplete="off"
        :model-value="password"
        readonly
        :data-testid="inputId"
        class="font-mono text-sm tracking-wide"
      />
      <Button
        type="button"
        variant="outline"
        size="sm"
        data-testid="copy-temp-password-btn"
        @click="copyTemporaryPassword"
      >
        <Check v-if="copied" class="text-primary" />
        <Copy v-else />
        <span>{{ copied ? '已复制' : '复制' }}</span>
      </Button>
    </div>
    <p v-if="copyError" class="text-xs text-destructive">{{ copyError }}</p>
  </div>
</template>

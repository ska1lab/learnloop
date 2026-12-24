<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import { resetSystemUserPasswordApi } from '@/api/users'
import { Button } from '@/components/ui/button'
import { USER_NOT_FOUND_CODE, type TemporaryPasswordResult, type UserSummary } from '@/types/user'
import { isApiError } from '@/utils/request'
import TemporaryPasswordPanel from './TemporaryPasswordPanel.vue'

const props = defineProps<{ target: UserSummary }>()
const emit = defineEmits<{ close: [completed: boolean] }>()
const submitting = ref(false)
const result = ref<TemporaryPasswordResult | null>(null)
const error = ref('')
let disposed = false

function close() {
  if (submitting.value) return
  const completed = result.value !== null
  result.value = null
  emit('close', completed)
}

onBeforeUnmount(() => {
  disposed = true
  result.value = null
})

async function confirmReset() {
  if (submitting.value || result.value || error.value) return
  submitting.value = true
  try {
    const response = await resetSystemUserPasswordApi(props.target.id)
    if (!disposed) result.value = response
  } catch (e) {
    if (isApiError(e) && e.kind === 'forbidden') {
      error.value = '无权重置此账号的密码，请核对管理范围。'
    } else if (isApiError(e) && e.businessCode === USER_NOT_FOUND_CODE) {
      error.value = '用户不存在，请刷新列表。'
    } else {
      error.value = '未取得临时密码。请核实账号状态，如需再次重置，请关闭后再次确认。'
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && close()">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(28rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
      >
        <DialogTitle class="text-lg font-semibold">{{
          result ? '密码已重置' : '确认重置密码？'
        }}</DialogTitle>
        <DialogDescription class="break-all text-sm">
          {{ target.realName }} · {{ result?.username ?? target.username }} · ID {{ target.id }}
        </DialogDescription>
        <template v-if="result">
          <p class="text-sm text-muted-foreground">
            请将临时密码安全交给本人。关闭后无法再次查看，用户下次登录须先修改密码。
          </p>
          <TemporaryPasswordPanel
            input-id="reset-temp-password"
            :password="result.temporaryPassword"
          />
          <Button class="self-end" data-testid="reset-close" @click="close"
            >已记录，关闭并清除</Button
          >
        </template>
        <template v-else>
          <p v-if="error" role="alert" class="text-sm text-destructive">{{ error }}</p>
          <template v-else>
            <p class="text-sm text-muted-foreground">
              请先核实用户身份。重置后，原密码和旧改密凭据立即失效，所有设备将退出登录。新临时密码仅显示一次。
            </p>
            <p v-if="target.status === 'DISABLED'" class="text-sm text-destructive">
              该账号已禁用，重置后仍保持禁用。
            </p>
          </template>
          <div class="flex justify-end gap-2">
            <Button
              variant="outline"
              data-testid="reset-cancel"
              :disabled="submitting"
              @click="close"
              >{{ error ? '关闭' : '取消' }}</Button
            >
            <Button
              v-if="!error"
              variant="destructive"
              data-testid="reset-confirm"
              :disabled="submitting"
              @click="confirmReset"
              >{{ submitting ? '正在重置…' : '确认重置' }}</Button
            >
          </div>
        </template>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

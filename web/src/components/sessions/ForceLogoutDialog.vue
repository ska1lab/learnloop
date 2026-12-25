<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import { revokeSystemSessionApi, revokeSystemUserSessionsApi } from '@/api/sessions'
import { Button } from '@/components/ui/button'
import type { SystemSessionItem } from '@/types/session'
import { USER_NOT_FOUND_CODE } from '@/types/user'
import { isApiError } from '@/utils/request'

const props = defineProps<{
  mode: 'single' | 'all-user'
  target: SystemSessionItem
}>()

const emit = defineEmits<{ close: [completed: boolean] }>()

const isAllUser = computed(() => props.mode === 'all-user')
const submitting = ref(false)
const error = ref('')
let disposed = false

onBeforeUnmount(() => {
  disposed = true
})

function close(completed = false) {
  if (submitting.value) return
  emit('close', completed)
}

async function confirmForceLogout() {
  if (submitting.value || error.value) return
  submitting.value = true
  try {
    if (isAllUser.value) {
      await revokeSystemUserSessionsApi(props.target.userId)
    } else {
      await revokeSystemSessionApi(props.target.id)
    }
    if (!disposed) {
      emit('close', true)
    }
  } catch (err) {
    if (disposed) return
    if (isApiError(err) && err.kind === 'forbidden') {
      error.value = '目标账号超出当前管理范围，无法执行强制下线。'
    } else if (isApiError(err) && err.businessCode === 404) {
      error.value = '目标会话已不存在，请刷新列表。'
    } else if (isApiError(err) && err.businessCode === USER_NOT_FOUND_CODE) {
      error.value = '用户不存在，请刷新列表。'
    } else if (isApiError(err) && err.message) {
      error.value = err.message
    } else {
      error.value = isAllUser.value
        ? '强制下线该用户全部会话失败，请稍后重试。'
        : '强制下线该会话失败，请稍后重试。'
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && close(false)">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(28rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
        data-testid="force-logout-dialog"
      >
        <DialogTitle class="text-lg font-semibold">
          {{ isAllUser ? '确认强制下线该用户全部会话？' : '确认强制下线该会话？' }}
        </DialogTitle>
        <DialogDescription v-if="isAllUser" class="break-all text-sm text-muted-foreground">
          {{ target.realName }} · {{ target.username }} · 用户 ID {{ target.userId }}
        </DialogDescription>
        <DialogDescription v-else class="break-all text-sm text-muted-foreground">
          {{ target.realName }} · {{ target.username }} · 会话 ID {{ target.id }} ·
          {{ target.clientType }} · {{ target.deviceInfo }} · {{ target.maskedIp || '—' }}
        </DialogDescription>

        <p
          v-if="error"
          role="alert"
          data-testid="force-logout-error"
          class="text-sm text-destructive"
        >
          {{ error }}
        </p>
        <p v-else-if="isAllUser" class="text-sm text-muted-foreground">
          强制下线后，该用户在所有设备上的有效会话与刷新凭据将立即失效；其他用户的会话不受影响。
        </p>
        <p v-else class="text-sm text-muted-foreground">
          强制下线后，仅该会话的访问令牌与刷新令牌立即失效；该用户的其他有效设备及其他用户不受影响。
        </p>

        <div class="flex justify-end gap-2">
          <Button
            variant="outline"
            data-testid="force-logout-cancel"
            :disabled="submitting"
            @click="close(false)"
          >
            {{ error ? '关闭' : '取消' }}
          </Button>
          <Button
            v-if="!error"
            variant="destructive"
            data-testid="force-logout-confirm"
            :disabled="submitting"
            @click="confirmForceLogout"
          >
            {{ submitting ? '正在下线…' : isAllUser ? '确认下线全部' : '确认下线会话' }}
          </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

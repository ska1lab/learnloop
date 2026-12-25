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
import { updateSystemUserStatusApi } from '@/api/users'
import { Button } from '@/components/ui/button'
import { USER_NOT_FOUND_CODE, type UserStatus, type UserSummary } from '@/types/user'
import { isApiError } from '@/utils/request'

const props = defineProps<{ target: UserSummary }>()
const emit = defineEmits<{ close: [completed: boolean] }>()

const nextStatus = computed<UserStatus>(() =>
  props.target.status === 'ENABLED' ? 'DISABLED' : 'ENABLED',
)
const isDisabling = computed(() => nextStatus.value === 'DISABLED')

const submitting = ref(false)
const error = ref('')
let disposed = false

function close(completed = false) {
  if (submitting.value) return
  emit('close', completed)
}

onBeforeUnmount(() => {
  disposed = true
})

async function confirmChange() {
  if (submitting.value || error.value) return
  submitting.value = true
  try {
    await updateSystemUserStatusApi(props.target.id, { status: nextStatus.value })
    if (!disposed) emit('close', true)
  } catch (e) {
    if (disposed) return
    if (isApiError(e) && e.kind === 'forbidden') {
      error.value = '无权修改此账号的状态，请核对管理范围。'
    } else if (isApiError(e) && e.businessCode === USER_NOT_FOUND_CODE) {
      error.value = '用户不存在，请刷新列表。'
    } else if (isApiError(e) && e.message) {
      error.value = e.message
    } else {
      error.value = isDisabling.value
        ? '禁用账号失败，请稍后重试并核实账号状态。'
        : '启用账号失败，请稍后重试并核实账号状态。'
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
        data-testid="toggle-status-dialog"
      >
        <DialogTitle class="text-lg font-semibold">
          {{ isDisabling ? '确认禁用账号？' : '确认启用账号？' }}
        </DialogTitle>
        <DialogDescription class="break-all text-sm">
          {{ target.realName }} · {{ target.username }} · ID {{ target.id }}
        </DialogDescription>

        <p
          v-if="error"
          role="alert"
          data-testid="toggle-status-error"
          class="text-sm text-destructive"
        >
          {{ error }}
        </p>
        <p v-else-if="isDisabling" class="text-sm text-muted-foreground">
          禁用后，该账号的全部登录会话与未完成的改密凭据将立即失效且无法登录；资料、登录名与历史记录会保留。
        </p>
        <p v-else class="text-sm text-muted-foreground">
          重新启用后，原有已失效会话不会恢复，用户必须重新登录。
        </p>

        <div class="flex justify-end gap-2">
          <Button
            variant="outline"
            data-testid="toggle-status-cancel"
            :disabled="submitting"
            @click="close(false)"
          >
            {{ error ? '关闭' : '取消' }}
          </Button>
          <Button
            v-if="!error"
            :variant="isDisabling ? 'destructive' : 'default'"
            data-testid="toggle-status-confirm"
            :disabled="submitting"
            @click="confirmChange"
          >
            {{
              submitting
                ? isDisabling
                  ? '正在禁用…'
                  : '正在启用…'
                : isDisabling
                  ? '确认禁用'
                  : '确认启用'
            }}
          </Button>
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

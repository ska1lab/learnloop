<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import { Loader2 } from 'lucide-vue-next'
import { fetchSystemRolesApi, updateSystemUserRolesApi } from '@/api/users'
import { Button } from '@/components/ui/button'
import {
  USER_NOT_FOUND_CODE,
  type RoleCode,
  type SystemRoleItem,
  type UserSummary,
} from '@/types/user'
import { isApiError } from '@/utils/request'

const props = defineProps<{ target: UserSummary }>()
const emit = defineEmits<{ close: [completed: boolean] }>()

const loading = ref(true)
const loadError = ref('')
const availableRoles = ref<SystemRoleItem[]>([])

const initialHasAdmin = computed(() => props.target.roles.includes('admin'))
const grantAdmin = ref(initialHasAdmin.value)

const submitting = ref(false)
const submitError = ref('')
let disposed = false

const teacherRoleMeta = computed(() =>
  availableRoles.value.find((role) => role.roleCode === 'teacher'),
)
const adminRoleMeta = computed(() => availableRoles.value.find((role) => role.roleCode === 'admin'))

const hasChanged = computed(() => grantAdmin.value !== initialHasAdmin.value)
const desiredRoles = computed<RoleCode[]>(() =>
  grantAdmin.value ? ['teacher', 'admin'] : ['teacher'],
)

async function loadRoles() {
  loading.value = true
  loadError.value = ''
  try {
    const list = await fetchSystemRolesApi()
    if (!disposed) availableRoles.value = list
  } catch (e) {
    if (disposed) return
    if (isApiError(e) && e.kind === 'forbidden') {
      loadError.value = '无权查询可分配角色，仅独立管理员可调整教师管理员角色。'
    } else if (isApiError(e) && e.message) {
      loadError.value = e.message
    } else {
      loadError.value = '加载角色列表失败，请稍后重试。'
    }
  } finally {
    if (!disposed) loading.value = false
  }
}

function close(completed = false) {
  if (submitting.value) return
  emit('close', completed)
}

async function confirmSave() {
  if (
    submitting.value ||
    loading.value ||
    loadError.value ||
    !hasChanged.value ||
    submitError.value
  )
    return
  submitting.value = true
  try {
    await updateSystemUserRolesApi(props.target.id, { roles: desiredRoles.value })
    if (!disposed) emit('close', true)
  } catch (e) {
    if (disposed) return
    if (isApiError(e) && e.kind === 'forbidden') {
      submitError.value = '无权修改该账号的系统角色，请核对独立管理员身份。'
    } else if (isApiError(e) && e.businessCode === USER_NOT_FOUND_CODE) {
      submitError.value = '用户不存在，请刷新列表。'
    } else if (isApiError(e) && e.message) {
      submitError.value = e.message
    } else {
      submitError.value = '更新系统角色失败，请稍后重试并核实账号权限。'
    }
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void loadRoles()
})

onBeforeUnmount(() => {
  disposed = true
})
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && close(false)">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(30rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
        data-testid="assign-role-dialog"
      >
        <DialogTitle class="text-lg font-semibold">分配系统角色</DialogTitle>
        <DialogDescription class="break-all text-sm">
          {{ target.realName }} · {{ target.username }} · ID {{ target.id }}
        </DialogDescription>

        <div
          v-if="loading"
          class="flex items-center justify-center gap-2 py-6 text-sm text-muted-foreground"
          data-testid="assign-role-loading"
        >
          <Loader2 class="size-4 animate-spin text-primary" aria-hidden="true" />
          <span>正在加载可分配角色…</span>
        </div>

        <div v-else-if="loadError" class="flex flex-col gap-3">
          <p role="alert" data-testid="assign-role-load-error" class="text-sm text-destructive">
            {{ loadError }}
          </p>
          <div class="flex justify-end gap-2">
            <Button variant="outline" data-testid="assign-role-cancel" @click="close(false)">
              关闭
            </Button>
            <Button variant="outline" data-testid="assign-role-retry" @click="loadRoles">
              重试
            </Button>
          </div>
        </div>

        <template v-else>
          <p
            v-if="submitError"
            role="alert"
            data-testid="assign-role-error"
            class="text-sm text-destructive"
          >
            {{ submitError }}
          </p>

          <div class="flex flex-col gap-3">
            <label
              class="flex cursor-not-allowed items-start gap-3 rounded-lg border border-border bg-muted/40 p-3"
            >
              <input
                type="checkbox"
                checked
                disabled
                data-testid="role-checkbox-teacher"
                class="mt-0.5 size-4 accent-primary"
              />
              <div class="min-w-0 flex-1">
                <div class="flex items-center gap-2 text-sm font-medium text-foreground">
                  <span>{{ teacherRoleMeta?.roleName ?? '教师' }}</span>
                  <span class="font-mono text-xs text-muted-foreground">teacher</span>
                  <span class="text-xs text-muted-foreground">（基础角色，不可撤销）</span>
                </div>
                <p class="mt-0.5 text-xs text-muted-foreground">
                  {{ teacherRoleMeta?.description ?? '教师基础角色' }}
                </p>
              </div>
            </label>

            <label
              class="flex cursor-pointer items-start gap-3 rounded-lg border border-border p-3 transition-colors hover:bg-muted/30"
            >
              <input
                v-model="grantAdmin"
                type="checkbox"
                :disabled="submitting || !!submitError"
                data-testid="role-checkbox-admin"
                class="mt-0.5 size-4 accent-primary"
              />
              <div class="min-w-0 flex-1">
                <div class="flex items-center gap-2 text-sm font-medium text-foreground">
                  <span>{{ adminRoleMeta?.roleName ?? '管理员' }}</span>
                  <span class="font-mono text-xs text-muted-foreground">admin</span>
                </div>
                <p class="mt-0.5 text-xs text-muted-foreground">
                  {{
                    adminRoleMeta?.description ??
                    '平台管理角色（仅显式系统管理权限，无教学与通配权限）'
                  }}
                </p>
              </div>
            </label>
          </div>

          <p class="text-xs leading-relaxed text-muted-foreground" data-testid="assign-role-notice">
            保存后将立即撤销该教师的全部旧会话。用户重新登录后，工作台菜单、按钮与真实接口权限将同步更新；兼任管理员的教师仍无权管理其他管理员或调整角色。
          </p>

          <div class="flex justify-end gap-2">
            <Button
              variant="outline"
              data-testid="assign-role-cancel"
              :disabled="submitting"
              @click="close(false)"
            >
              {{ submitError ? '关闭' : '取消' }}
            </Button>
            <Button
              v-if="!submitError"
              data-testid="assign-role-confirm"
              :disabled="submitting || !hasChanged"
              @click="confirmSave"
            >
              {{ submitting ? '正在保存…' : '保存角色' }}
            </Button>
          </div>
        </template>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

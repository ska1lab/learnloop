import { computed } from 'vue'
import { useAuthStore } from '@/stores/auth'

/**
 * 统一权限与管理范围判断 composable（仅供前端显隐与交互提示，后端独立执行权威校验）。
 * 严格使用后端返回的业务身份 `userType`（不回退折叠后的 `role`），防止兼任管理员教师被误判为独立管理员。
 */
export function usePermission() {
  const authStore = useAuthStore()

  const permissions = computed(() => authStore.user?.permissions ?? [])
  const roles = computed(() => authStore.user?.roles ?? [])
  const userType = computed(() => authStore.user?.userType)

  const isIndependentAdmin = computed(
    () => userType.value === 'admin' && roles.value.includes('admin'),
  )
  const isDualRoleTeacher = computed(
    () => userType.value === 'teacher' && roles.value.includes('admin'),
  )

  const managementScopeText = computed(() => {
    if (isIndependentAdmin.value) return '全平台账号'
    if (isDualRoleTeacher.value) return '普通师生账号（不含管理员）'
    return '无管理权限'
  })

  function hasPermission(code: string): boolean {
    if (!code) return false
    return permissions.value.includes(code)
  }

  return {
    permissions,
    roles,
    userType,
    isIndependentAdmin,
    isDualRoleTeacher,
    managementScopeText,
    hasPermission,
  }
}

import { computed } from 'vue'
import { useAuthStore } from '@/stores/auth'
import type { RoleCode, UserType } from '@/types/user'

export interface TargetUserScopeLike {
  userType: UserType | string
  roles: Array<RoleCode | string>
}

/**
 * 统一权限与管理范围判断 composable（仅供前端显隐与交互提示，后端独立执行权威校验）。
 */
export function usePermission() {
  const authStore = useAuthStore()

  const permissions = computed(() => authStore.user?.permissions ?? [])
  const roles = computed(() => authStore.user?.roles ?? [])
  const userType = computed(() => authStore.user?.userType ?? authStore.user?.role)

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

  function hasAnyPermission(codes: string[]): boolean {
    if (!codes.length) return false
    return codes.some((code) => permissions.value.includes(code))
  }

  function canManageTargetUser(target: TargetUserScopeLike | null | undefined): boolean {
    if (!target) return false
    if (isIndependentAdmin.value) return true
    if (isDualRoleTeacher.value) {
      const isStudentOrTeacher = target.userType === 'student' || target.userType === 'teacher'
      return isStudentOrTeacher && !target.roles.includes('admin')
    }
    return false
  }

  return {
    permissions,
    roles,
    userType,
    isIndependentAdmin,
    isDualRoleTeacher,
    managementScopeText,
    hasPermission,
    hasAnyPermission,
    canManageTargetUser,
  }
}

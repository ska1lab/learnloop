import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'
import { usePermission } from '@/composables/usePermission'
import { useAuthStore } from '@/stores/auth'

describe('usePermission composable', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('recognizes independent admin full scope and permissions', () => {
    const auth = useAuthStore()
    auth.setSession(
      'admin-tok',
      {
        id: '1',
        username: 'demo_admin',
        displayName: '平台管理员',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list', 'system:user:query'],
      },
      'standard',
    )

    const perm = usePermission()
    expect(perm.isIndependentAdmin.value).toBe(true)
    expect(perm.isDualRoleTeacher.value).toBe(false)
    expect(perm.managementScopeText.value).toBe('全平台账号')
    expect(perm.hasPermission('system:user:list')).toBe(true)
    expect(perm.hasPermission('system:user:delete')).toBe(false)
    expect(perm.hasAnyPermission(['system:user:delete', 'system:user:query'])).toBe(true)
    expect(perm.canManageTargetUser({ userType: 'admin', roles: ['admin'] })).toBe(true)
    expect(perm.canManageTargetUser({ userType: 'teacher', roles: ['teacher', 'admin'] })).toBe(
      true,
    )
  })

  it('restricts dual-role teacher to non-admin students and teachers', () => {
    const auth = useAuthStore()
    auth.setSession(
      'dual-tok',
      {
        id: '2',
        username: 'T10002',
        displayName: '兼管教师',
        role: 'admin',
        userType: 'teacher',
        roles: ['teacher', 'admin'],
        permissions: ['system:user:list'],
      },
      'standard',
    )

    const perm = usePermission()
    expect(perm.isIndependentAdmin.value).toBe(false)
    expect(perm.isDualRoleTeacher.value).toBe(true)
    expect(perm.managementScopeText.value).toBe('普通师生账号（不含管理员）')
    expect(perm.canManageTargetUser({ userType: 'student', roles: ['student'] })).toBe(true)
    expect(perm.canManageTargetUser({ userType: 'teacher', roles: ['teacher'] })).toBe(true)
    expect(perm.canManageTargetUser({ userType: 'teacher', roles: ['teacher', 'admin'] })).toBe(
      false,
    )
    expect(perm.canManageTargetUser({ userType: 'admin', roles: ['admin'] })).toBe(false)
  })

  it('fails closed for normal teacher', () => {
    const auth = useAuthStore()
    auth.setSession(
      't-tok',
      {
        id: '3',
        username: 'T10001',
        displayName: '普通教师',
        role: 'teacher',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: [],
      },
      'standard',
    )

    const perm = usePermission()
    expect(perm.isIndependentAdmin.value).toBe(false)
    expect(perm.isDualRoleTeacher.value).toBe(false)
    expect(perm.hasPermission('system:user:list')).toBe(false)
    expect(perm.canManageTargetUser({ userType: 'student', roles: ['student'] })).toBe(false)
  })
})

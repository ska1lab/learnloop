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
  })

  it('restricts dual-role teacher scope strictly by userType', () => {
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
  })

  it('fails closed when userType is missing or user is normal teacher', () => {
    const auth = useAuthStore()
    auth.setSession(
      't-tok',
      {
        id: '3',
        username: 'T10001',
        displayName: '身份缺失用户',
        role: 'admin',
        roles: ['admin'],
        permissions: [],
      },
      'standard',
    )

    const perm = usePermission()
    expect(perm.isIndependentAdmin.value).toBe(false)
    expect(perm.isDualRoleTeacher.value).toBe(false)
    expect(perm.managementScopeText.value).toBe('无管理权限')
    expect(perm.hasPermission('system:user:list')).toBe(false)
  })
})

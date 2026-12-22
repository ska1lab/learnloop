import { describe, expect, it } from 'vitest'
import {
  formatIdentityLabel,
  getVisibleNavGroups,
  getVisibleWorkbenchShortcuts,
} from '@/config/navigation'
import { ROUTE_NAMES } from '@/config/pages'
import type { UserInfo } from '@/utils/session'

function routeNames(groups: ReturnType<typeof getVisibleNavGroups>) {
  return groups.flatMap((g) => g.items.map((i) => i.routeName))
}

describe('multi-role workbench navigation and identity', () => {
  it('shows teaching entries only for normal teacher without admin permissions', () => {
    const teacher: UserInfo = {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [],
    }

    const routes = routeNames(getVisibleNavGroups(teacher))
    expect(routes).toContain(ROUTE_NAMES.dashboard)
    expect(routes).toContain(ROUTE_NAMES.courses)
    expect(routes).toContain(ROUTE_NAMES.ragSandbox)
    expect(routes).toContain(ROUTE_NAMES.agentApprovals)
    expect(routes).not.toContain(ROUTE_NAMES.systemUsers)
    expect(routes).not.toContain(ROUTE_NAMES.systemAudit)
    expect(formatIdentityLabel(teacher)).toBe('教师')

    const shortcutRoutes = getVisibleWorkbenchShortcuts(teacher).map((s) => s.routeName)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.courses)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.systemAudit)
  })

  it('retains teacher identity and shows union entries for dual-role teacher', () => {
    const dualTeacher: UserInfo = {
      id: '3',
      username: 'T10002',
      realName: '李老师',
      displayName: '李老师',
      role: 'admin',
      userType: 'teacher',
      roles: ['admin', 'teacher'],
      permissions: ['system:user:list', 'system:audit:list'],
    }

    const routes = routeNames(getVisibleNavGroups(dualTeacher))
    expect(routes).toContain(ROUTE_NAMES.courses)
    expect(routes).toContain(ROUTE_NAMES.systemUsers)
    expect(routes).toContain(ROUTE_NAMES.systemAudit)
    expect(formatIdentityLabel(dualTeacher)).toBe('教师 · 兼任管理员')
  })

  it('shows only management entries for independent admin without teaching permissions', () => {
    const admin: UserInfo = {
      id: '1',
      username: 'demo_admin',
      realName: '平台管理员',
      displayName: '平台管理员',
      role: 'admin',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:user:list', 'system:audit:list'],
    }

    const routes = routeNames(getVisibleNavGroups(admin))
    expect(routes).toContain(ROUTE_NAMES.dashboard)
    expect(routes).toContain(ROUTE_NAMES.systemUsers)
    expect(routes).toContain(ROUTE_NAMES.systemAudit)
    expect(routes).not.toContain(ROUTE_NAMES.courses)
    expect(routes).not.toContain(ROUTE_NAMES.agentTeacher)
    expect(formatIdentityLabel(admin)).toBe('独立管理员')
  })
})

import { describe, expect, it } from 'vitest'
import {
  formatIdentityLabel,
  getVisibleNavGroups,
  getVisibleWorkbenchShortcuts,
  NAV_GROUPS,
  WORKBENCH_SHORTCUTS,
} from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES } from '@/config/pages'
import type { UserInfo } from '@/utils/session'

function routeNames(groups: ReturnType<typeof getVisibleNavGroups>) {
  return groups.flatMap((g) => g.items.map((i) => i.routeName))
}

describe('multi-role workbench navigation and identity', () => {
  it('derives access rules from APP_PAGES single source of truth', () => {
    for (const item of NAV_GROUPS.flatMap((g) => g.items)) {
      const page = APP_PAGES[item.routeName]
      expect(item.allowedUserTypes).toEqual(
        'allowedUserTypes' in page ? page.allowedUserTypes : undefined,
      )
      expect(item.requiredPermission).toEqual(
        'requiredPermission' in page ? page.requiredPermission : undefined,
      )
    }

    for (const shortcut of WORKBENCH_SHORTCUTS) {
      const page = APP_PAGES[shortcut.routeName]
      expect(shortcut.allowedUserTypes).toEqual(
        'allowedUserTypes' in page ? page.allowedUserTypes : undefined,
      )
      expect(shortcut.requiredPermission).toEqual(
        'requiredPermission' in page ? page.requiredPermission : undefined,
      )
    }
  })

  it('shows teaching entries only for normal teacher without admin permissions', () => {
    const teacher: UserInfo = {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: [
        'course:course:list',
        'course:course:query',
        'course:task:list',
        'course:qa:list',
      ],
    }

    const routes = routeNames(getVisibleNavGroups(teacher))
    expect(routes).toContain(ROUTE_NAMES.dashboard)
    expect(routes).toContain(ROUTE_NAMES.courses)
    expect(routes).toContain(ROUTE_NAMES.qa)
    expect(routes).toContain(ROUTE_NAMES.agentTeacher)
    expect(routes).not.toContain(ROUTE_NAMES.agentApprovals)
    expect(routes).not.toContain(ROUTE_NAMES.systemUsers)
    expect(routes).not.toContain(ROUTE_NAMES.systemSessions)
    expect(routes).not.toContain(ROUTE_NAMES.systemAudit)
    expect(routes).not.toContain(ROUTE_NAMES.systemAiMonitoring)
    expect(formatIdentityLabel(teacher)).toBe('教师')

    const shortcutRoutes = getVisibleWorkbenchShortcuts(teacher).map((s) => s.routeName)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.courses)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.agentTeacher)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.agentApprovals)
    expect(
      WORKBENCH_SHORTCUTS.find((s) => s.routeName === ROUTE_NAMES.agentTeacher)?.implemented,
    ).toBe(true)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.systemUsers)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.systemSessions)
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
      permissions: [
        'course:course:list',
        'course:course:query',
        'system:user:list',
        'system:session:list',
        'system:audit:list',
        'system:course-handover:list',
      ],
    }

    const routes = routeNames(getVisibleNavGroups(dualTeacher))
    expect(routes).toContain(ROUTE_NAMES.courses)
    expect(routes).toContain(ROUTE_NAMES.systemUsers)
    expect(routes).toContain(ROUTE_NAMES.systemSessions)
    expect(routes).toContain(ROUTE_NAMES.systemAudit)
    expect(routes).not.toContain(ROUTE_NAMES.systemCourseHandovers)
    expect(formatIdentityLabel(dualTeacher)).toBe('教师 · 兼任管理员')

    const shortcuts = getVisibleWorkbenchShortcuts(dualTeacher)
    expect(shortcuts.find((s) => s.routeName === ROUTE_NAMES.courses)?.implemented).toBe(true)
    expect(shortcuts.find((s) => s.routeName === ROUTE_NAMES.systemUsers)?.implemented).toBe(true)
    expect(shortcuts.find((s) => s.routeName === ROUTE_NAMES.systemSessions)?.implemented).toBe(
      true,
    )
    expect(shortcuts.find((s) => s.routeName === ROUTE_NAMES.systemAudit)?.implemented).toBe(true)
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
      permissions: [
        'system:user:list',
        'system:session:list',
        'system:audit:list',
        'system:course-handover:list',
      ],
    }

    const routes = routeNames(getVisibleNavGroups(admin))
    expect(routes).toContain(ROUTE_NAMES.dashboard)
    expect(routes).toContain(ROUTE_NAMES.systemUsers)
    expect(routes).toContain(ROUTE_NAMES.systemSessions)
    expect(routes).toContain(ROUTE_NAMES.systemAudit)
    expect(routes).toContain(ROUTE_NAMES.systemCourseHandovers)
    expect(routes).not.toContain(ROUTE_NAMES.courses)
    expect(routes).not.toContain(ROUTE_NAMES.agentTeacher)
    expect(routes).not.toContain(ROUTE_NAMES.agentApprovals)
    expect(formatIdentityLabel(admin)).toBe('独立管理员')

    const shortcutRoutes = getVisibleWorkbenchShortcuts(admin).map((s) => s.routeName)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.systemUsers)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.systemSessions)
    expect(shortcutRoutes).toContain(ROUTE_NAMES.systemAudit)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.courses)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.agentTeacher)
    expect(shortcutRoutes).not.toContain(ROUTE_NAMES.agentApprovals)
  })

  it('synchronizes menus, shortcuts, and identity label across teacher admin role grant and revoke', () => {
    const baseTeacher: UserInfo = {
      id: '20',
      username: 'T10020',
      realName: '周老师',
      displayName: '周老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list', 'course:course:query'],
    }
    expect(routeNames(getVisibleNavGroups(baseTeacher))).not.toContain(ROUTE_NAMES.systemUsers)
    expect(getVisibleWorkbenchShortcuts(baseTeacher).map((s) => s.routeName)).not.toContain(
      ROUTE_NAMES.systemUsers,
    )
    expect(formatIdentityLabel(baseTeacher)).toBe('教师')

    const promotedTeacher: UserInfo = {
      ...baseTeacher,
      role: 'admin',
      roles: ['admin', 'teacher'],
      permissions: [
        'course:course:list',
        'course:course:query',
        'system:user:list',
        'system:user:assign-role',
      ],
    }
    expect(routeNames(getVisibleNavGroups(promotedTeacher))).toContain(ROUTE_NAMES.systemUsers)
    expect(routeNames(getVisibleNavGroups(promotedTeacher))).toContain(ROUTE_NAMES.courses)
    expect(getVisibleWorkbenchShortcuts(promotedTeacher).map((s) => s.routeName)).toContain(
      ROUTE_NAMES.systemUsers,
    )
    expect(formatIdentityLabel(promotedTeacher)).toBe('教师 · 兼任管理员')

    const demotedTeacher: UserInfo = {
      ...baseTeacher,
      role: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list', 'course:course:query'],
    }
    expect(routeNames(getVisibleNavGroups(demotedTeacher))).not.toContain(ROUTE_NAMES.systemUsers)
    expect(getVisibleWorkbenchShortcuts(demotedTeacher).map((s) => s.routeName)).not.toContain(
      ROUTE_NAMES.systemUsers,
    )
    expect(formatIdentityLabel(demotedTeacher)).toBe('教师')
  })

  it('shows model config only to independent admin and materials only with material permission', () => {
    const admin: UserInfo = {
      id: '1',
      username: 'demo_admin',
      realName: '平台管理员',
      displayName: '平台管理员',
      role: 'admin',
      userType: 'admin',
      roles: ['admin'],
      permissions: ['system:ai-model:list', 'system:ai-monitoring:query'],
    }
    const adminRoutes = routeNames(getVisibleNavGroups(admin))
    expect(adminRoutes).toContain(ROUTE_NAMES.systemAiModels)
    expect(adminRoutes).toContain(ROUTE_NAMES.systemAiMonitoring)
    expect(adminRoutes).not.toContain(ROUTE_NAMES.materials)

    const dualTeacher: UserInfo = {
      id: '3',
      username: 'T10002',
      realName: '李老师',
      displayName: '李老师',
      role: 'admin',
      userType: 'teacher',
      roles: ['admin', 'teacher'],
      permissions: [
        'course:course:list',
        'course:course:query',
        'system:ai-model:list',
        'system:ai-monitoring:query',
      ],
    }
    const dualRoutes = routeNames(getVisibleNavGroups(dualTeacher))
    expect(dualRoutes).toContain(ROUTE_NAMES.courses)
    expect(dualRoutes).not.toContain(ROUTE_NAMES.systemAiModels)
    expect(dualRoutes).not.toContain(ROUTE_NAMES.systemAiMonitoring)
    expect(dualRoutes).not.toContain(ROUTE_NAMES.materials)

    const teacherWithMaterials: UserInfo = {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list', 'course:course:query', 'course:material:list'],
    }
    expect(routeNames(getVisibleNavGroups(teacherWithMaterials))).toContain(ROUTE_NAMES.materials)
    const materialsGroup = getVisibleNavGroups(teacherWithMaterials).find((group) =>
      group.items.some((item) => item.routeName === ROUTE_NAMES.materials),
    )
    expect(materialsGroup?.label).toBe('课程资源与答疑')
  })

  it('hides teacher assistant entry when teacher lacks all course business or agent permissions', () => {
    const bareTeacher: UserInfo = {
      id: '22',
      username: 'T10022',
      realName: '吴老师',
      displayName: '吴老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:list', 'course:course:query'],
    }
    const routes = routeNames(getVisibleNavGroups(bareTeacher))
    expect(routes).not.toContain(ROUTE_NAMES.agentTeacher)
    expect(routes).not.toContain(ROUTE_NAMES.agentApprovals)
    expect(getVisibleWorkbenchShortcuts(bareTeacher).map((s) => s.routeName)).not.toContain(
      ROUTE_NAMES.agentTeacher,
    )
  })
})

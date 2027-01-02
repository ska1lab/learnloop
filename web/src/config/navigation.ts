import type { Component } from 'vue'
import {
  Activity,
  ArrowLeftRight,
  BookOpen,
  Bot,
  Cpu,
  FileSearch,
  FileText,
  LayoutDashboard,
  ListChecks,
  MessageCircleQuestion,
  MonitorSmartphone,
  ShieldCheck,
  Users,
} from 'lucide-vue-next'

import { APP_PAGES, ROUTE_NAMES, type AppPageDefinition, type AppRouteName } from '@/config/pages'
import type { UserInfo } from '@/utils/session'

export interface AccessRule {
  /** 允许的业务身份（未设置则所有 Web 登录用户可见） */
  allowedUserTypes?: Array<'teacher' | 'admin'>
  /** 所需操作权限（未设置则不额外要求系统管理权限） */
  requiredPermission?: string
  allPermissions?: readonly string[]
  anyPermission?: readonly string[]
}

export type NavTileTone = 'dark' | 'blue' | 'orange' | 'green'

export interface NavItem extends AccessRule {
  /** 目标命名路由标识 */
  routeName: AppRouteName
  /** 侧边栏显示文案，默认取 APP_PAGES[routeName].title */
  label: string
  icon: Component
  badge?: string
  /** 侧边栏核心分区 22px 彩色图标块（按身份严格 <= 4 个） */
  tile?: NavTileTone
  /** 仅独立管理员视角使用的彩色图标块，避免兼任管理员的教师超过 4 个 */
  adminTile?: NavTileTone
}

export interface NavGroup {
  label: string
  items: NavItem[]
}

export interface WorkbenchShortcut extends AccessRule {
  /** 目标命名路由标识 */
  routeName: AppRouteName
  /** 工作台卡片标题（可与侧栏菜单名有意区分） */
  title: string
  /** 工作台快捷入口说明（语义不同于路由 meta.summary） */
  description: string
  icon: Component
  /** 是否已完成业务开发上线 */
  implemented?: boolean
}

export function getPageAccessRule(routeName: AppRouteName): AccessRule {
  const page: AppPageDefinition = APP_PAGES[routeName]
  return {
    ...(page.allowedUserTypes ? { allowedUserTypes: [...page.allowedUserTypes] } : {}),
    ...(page.requiredPermission ? { requiredPermission: page.requiredPermission } : {}),
    ...(page.allPermissions ? { allPermissions: page.allPermissions } : {}),
    ...(page.anyPermission ? { anyPermission: page.anyPermission } : {}),
  }
}

function createNavItem(
  routeName: AppRouteName,
  icon: Component,
  overrides?: Partial<Pick<NavItem, 'label' | 'badge' | 'tile' | 'adminTile'>>,
): NavItem {
  const pageAccess = getPageAccessRule(routeName)
  return {
    routeName,
    label: overrides?.label ?? APP_PAGES[routeName].title,
    icon,
    ...(overrides?.badge ? { badge: overrides.badge } : {}),
    ...(overrides?.tile ? { tile: overrides.tile } : {}),
    ...(overrides?.adminTile ? { adminTile: overrides.adminTile } : {}),
    ...pageAccess,
  }
}

function createShortcut(
  routeName: AppRouteName,
  title: string,
  description: string,
  icon: Component,
  implemented = false,
): WorkbenchShortcut {
  return {
    routeName,
    title,
    description,
    icon,
    implemented,
    ...getPageAccessRule(routeName),
  }
}

export const NAV_GROUPS: NavGroup[] = [
  {
    label: '工作台',
    items: [createNavItem(ROUTE_NAMES.dashboard, LayoutDashboard)],
  },
  {
    label: '课程管理',
    items: [
      createNavItem(ROUTE_NAMES.courses, BookOpen, { tile: 'blue' }),
      createNavItem(ROUTE_NAMES.tasks, ListChecks, { tile: 'orange' }),
      createNavItem(ROUTE_NAMES.analytics, Activity, { tile: 'green' }),
    ],
  },
  {
    label: '课程资源与答疑',
    items: [
      createNavItem(ROUTE_NAMES.materials, FileText),
      createNavItem(ROUTE_NAMES.qa, MessageCircleQuestion),
    ],
  },
  {
    label: '智能体工作流',
    items: [createNavItem(ROUTE_NAMES.agentTeacher, Bot, { tile: 'dark' })],
  },
  {
    label: '系统管理',
    items: [
      createNavItem(ROUTE_NAMES.systemUsers, Users, { adminTile: 'blue' }),
      createNavItem(ROUTE_NAMES.systemSessions, MonitorSmartphone),
      createNavItem(ROUTE_NAMES.systemAudit, ShieldCheck),
      createNavItem(ROUTE_NAMES.systemCourseHandovers, ArrowLeftRight, { adminTile: 'orange' }),
      createNavItem(ROUTE_NAMES.systemAiModels, Cpu, { adminTile: 'dark' }),
      createNavItem(ROUTE_NAMES.systemAiMonitoring, Activity, { adminTile: 'green' }),
    ],
  },
]

export const WORKBENCH_SHORTCUTS: WorkbenchShortcut[] = [
  createShortcut(
    ROUTE_NAMES.courses,
    '课程管理',
    '课程、成员关系与学习任务管理（双重权限校验）。',
    BookOpen,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.qa,
    '课程问答与 RAG',
    '按课程完成试问、追问、引用原文定位与教师检索诊断。',
    FileSearch,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.agentTeacher,
    '教师助手',
    '按授权课程进入任务起草、作业批改与班级学情摘要（均在课程内人工确认）。',
    Bot,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemUsers,
    '用户与角色',
    '按管理范围筛选查询师生与管理员账号及详情。',
    Users,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemSessions,
    '在线会话',
    '按管理范围定位异常登录并执行单会话或整用户强制下线。',
    MonitorSmartphone,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemAudit,
    '系统与审计',
    '按管理范围只读追溯安全事件与脱敏详情，不含编辑、删除和导出。',
    ShieldCheck,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemCourseHandovers,
    '课程异常交接',
    '仅限独立管理员处理原负责人已禁用课程的受限交接。',
    ArrowLeftRight,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemAiModels,
    '模型配置',
    '管理对话与向量化模型版本、连通性测试与全局紧急停用，凭据仅显示掩码。',
    Cpu,
    true,
  ),
  createShortcut(
    ROUTE_NAMES.systemAiMonitoring,
    'AI 运行概览',
    '仅限独立管理员查看模型调用指标、索引队列、待重建课程与脱敏异常。',
    Activity,
    true,
  ),
]

export function canAccessEntry(user: UserInfo | null, rule: AccessRule): boolean {
  if (!user) {
    return false
  }
  const effectiveUserType = user.userType ?? user.role
  if (rule.allowedUserTypes && rule.allowedUserTypes.length > 0) {
    if (!rule.allowedUserTypes.includes(effectiveUserType as 'teacher' | 'admin')) {
      return false
    }
  }
  const permissions = user.permissions ?? []
  if (rule.requiredPermission && !permissions.includes(rule.requiredPermission)) {
    return false
  }
  if (rule.allPermissions?.some((permission) => !permissions.includes(permission))) return false
  return (
    !rule.anyPermission || rule.anyPermission.some((permission) => permissions.includes(permission))
  )
}

export function getVisibleNavGroups(user: UserInfo | null): NavGroup[] {
  return NAV_GROUPS.map((group) => ({
    label: group.label,
    items: group.items.filter((item) => canAccessEntry(user, item)),
  })).filter((group) => group.items.length > 0)
}

export function getVisibleWorkbenchShortcuts(user: UserInfo | null): WorkbenchShortcut[] {
  return WORKBENCH_SHORTCUTS.filter((item) => canAccessEntry(user, item))
}

export function formatIdentityLabel(user: UserInfo | null): string {
  if (!user) {
    return '未登录'
  }
  const userType = user.userType ?? user.role
  const roles = user.roles ?? [user.role]
  if (userType === 'admin') {
    return '独立管理员'
  }
  if (userType === 'teacher' && roles.includes('admin')) {
    return '教师 · 兼任管理员'
  }
  return '教师'
}

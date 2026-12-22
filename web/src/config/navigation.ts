import type { Component } from 'vue'
import {
  Activity,
  BookOpen,
  Bot,
  ClipboardCheck,
  FileSearch,
  FileText,
  LayoutDashboard,
  ListChecks,
  Quote,
  ShieldCheck,
  Users,
} from 'lucide-vue-next'

import { APP_PAGES, ROUTE_NAMES, type AppRouteName } from '@/config/pages'
import type { UserInfo } from '@/utils/session'

export interface AccessRule {
  /** 允许的业务身份（未设置则所有 Web 登录用户可见） */
  allowedUserTypes?: Array<'teacher' | 'admin'>
  /** 所需操作权限（未设置则不额外要求系统管理权限） */
  requiredPermission?: string
}

export interface NavItem extends AccessRule {
  /** 目标命名路由标识 */
  routeName: AppRouteName
  /** 侧边栏显示文案，默认取 APP_PAGES[routeName].title */
  label: string
  icon: Component
  badge?: string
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
}

function createNavItem(
  routeName: AppRouteName,
  icon: Component,
  overrides?: Partial<Pick<NavItem, 'label' | 'badge' | 'allowedUserTypes' | 'requiredPermission'>>,
): NavItem {
  return {
    routeName,
    label: overrides?.label ?? APP_PAGES[routeName].title,
    icon,
    ...(overrides?.badge ? { badge: overrides.badge } : {}),
    ...(overrides?.allowedUserTypes ? { allowedUserTypes: overrides.allowedUserTypes } : {}),
    ...(overrides?.requiredPermission ? { requiredPermission: overrides.requiredPermission } : {}),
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
      createNavItem(ROUTE_NAMES.courses, BookOpen, { allowedUserTypes: ['teacher'] }),
      createNavItem(ROUTE_NAMES.tasks, ListChecks, { allowedUserTypes: ['teacher'] }),
      createNavItem(ROUTE_NAMES.analytics, Activity, { allowedUserTypes: ['teacher'] }),
    ],
  },
  {
    label: '知识库与 RAG',
    items: [
      createNavItem(ROUTE_NAMES.materials, FileText, { allowedUserTypes: ['teacher'] }),
      createNavItem(ROUTE_NAMES.ragSandbox, FileSearch, { allowedUserTypes: ['teacher'] }),
      createNavItem(ROUTE_NAMES.citations, Quote, { allowedUserTypes: ['teacher'] }),
    ],
  },
  {
    label: '智能体工作流',
    items: [
      createNavItem(ROUTE_NAMES.agentTeacher, Bot, { allowedUserTypes: ['teacher'] }),
      createNavItem(ROUTE_NAMES.agentApprovals, ClipboardCheck, { allowedUserTypes: ['teacher'] }),
    ],
  },
  {
    label: '系统管理',
    items: [
      createNavItem(ROUTE_NAMES.systemUsers, Users, { requiredPermission: 'system:user:list' }),
      createNavItem(ROUTE_NAMES.systemAudit, ShieldCheck, {
        requiredPermission: 'system:audit:list',
      }),
    ],
  },
]

export const WORKBENCH_SHORTCUTS: WorkbenchShortcut[] = [
  {
    routeName: ROUTE_NAMES.courses,
    title: '课程管理',
    description: '课程、成员关系与学习任务管理（双重权限校验）。',
    icon: BookOpen,
    allowedUserTypes: ['teacher'],
  },
  {
    routeName: ROUTE_NAMES.ragSandbox,
    title: '知识库与 RAG',
    description: '课程级 pgvector 向量检索、原文引用与拒答验证。',
    icon: FileSearch,
    allowedUserTypes: ['teacher'],
  },
  {
    routeName: ROUTE_NAMES.agentApprovals,
    title: '智能体工作流',
    description: '教师助手草稿与人工确认状态流转队列。',
    icon: Bot,
    allowedUserTypes: ['teacher'],
  },
  {
    routeName: ROUTE_NAMES.systemAudit,
    title: '系统与审计',
    description: '用户角色配置、权限拒绝记录与关键操作留痕。',
    icon: ShieldCheck,
    requiredPermission: 'system:audit:list',
  },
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
  if (rule.requiredPermission) {
    const perms = user.permissions ?? []
    if (!perms.includes(rule.requiredPermission)) {
      return false
    }
  }
  return true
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

export function formatIdentityLabel(user: UserInfo | null, isPreview = false): string {
  if (!user) {
    return '未登录'
  }
  const userType = user.userType ?? user.role
  const roles = user.roles ?? [user.role]
  let label = '教师'
  if (userType === 'admin') {
    label = '独立管理员'
  } else if (userType === 'teacher' && roles.includes('admin')) {
    label = '教师 · 兼任管理员'
  }
  return isPreview ? `${label} · 预览` : label
}

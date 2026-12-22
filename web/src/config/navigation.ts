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

export interface NavItem {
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

export interface WorkbenchShortcut {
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
  overrides?: Partial<Pick<NavItem, 'label' | 'badge'>>,
): NavItem {
  return {
    routeName,
    label: overrides?.label ?? APP_PAGES[routeName].title,
    icon,
    ...(overrides?.badge ? { badge: overrides.badge } : {}),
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
      createNavItem(ROUTE_NAMES.courses, BookOpen),
      createNavItem(ROUTE_NAMES.tasks, ListChecks),
      createNavItem(ROUTE_NAMES.analytics, Activity),
    ],
  },
  {
    label: '知识库与 RAG',
    items: [
      createNavItem(ROUTE_NAMES.materials, FileText),
      createNavItem(ROUTE_NAMES.ragSandbox, FileSearch),
      createNavItem(ROUTE_NAMES.citations, Quote),
    ],
  },
  {
    label: '智能体工作流',
    items: [
      createNavItem(ROUTE_NAMES.agentTeacher, Bot),
      createNavItem(ROUTE_NAMES.agentApprovals, ClipboardCheck),
    ],
  },
  {
    label: '系统管理',
    items: [
      createNavItem(ROUTE_NAMES.systemUsers, Users),
      createNavItem(ROUTE_NAMES.systemAudit, ShieldCheck),
    ],
  },
]

export const WORKBENCH_SHORTCUTS: WorkbenchShortcut[] = [
  {
    routeName: ROUTE_NAMES.courses,
    title: '课程管理',
    description: '课程、成员关系与学习任务管理（双重权限校验）。',
    icon: BookOpen,
  },
  {
    routeName: ROUTE_NAMES.ragSandbox,
    title: '知识库与 RAG',
    description: '课程级 pgvector 向量检索、原文引用与拒答验证。',
    icon: FileSearch,
  },
  {
    routeName: ROUTE_NAMES.agentApprovals,
    title: '智能体工作流',
    description: '教师助手草稿与人工确认状态流转队列。',
    icon: Bot,
  },
  {
    routeName: ROUTE_NAMES.systemAudit,
    title: '系统与审计',
    description: '用户角色配置、权限拒绝记录与关键操作留痕。',
    icon: ShieldCheck,
  },
]

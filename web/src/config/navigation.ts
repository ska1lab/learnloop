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

export interface NavItem {
  label: string
  to: string
  icon: Component
  badge?: string
}

export interface NavGroup {
  label: string
  items: NavItem[]
}

export const NAV_GROUPS: NavGroup[] = [
  {
    label: '工作台',
    items: [
      { label: '工作台', to: '/dashboard', icon: LayoutDashboard },
    ],
  },
  {
    label: '课程管理',
    items: [
      { label: '课程列表', to: '/courses', icon: BookOpen },
      { label: '任务与作业', to: '/tasks', icon: ListChecks },
      { label: '学情追踪', to: '/analytics', icon: Activity },
    ],
  },
  {
    label: '知识库与 RAG',
    items: [
      { label: '课程资料', to: '/materials', icon: FileText },
      { label: '检索测试', to: '/rag-sandbox', icon: FileSearch },
      { label: '引用审计', to: '/citations', icon: Quote },
    ],
  },
  {
    label: '智能体工作流',
    items: [
      { label: '教师助手', to: '/agent/teacher', icon: Bot },
      { label: '人工确认队列', to: '/agent/approvals', icon: ClipboardCheck },
    ],
  },
  {
    label: '系统管理',
    items: [
      { label: '用户与角色', to: '/system/users', icon: Users },
      { label: '审计日志', to: '/system/audit', icon: ShieldCheck },
    ],
  },
]

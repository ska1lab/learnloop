import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import AdminLayout from '@/layouts/AdminLayout.vue'
import { useAuthStore } from '@/stores/auth'

export interface RouteMetaInfo {
  title?: string
  group?: string
  public?: boolean
  apiPrefix?: string
  constraint?: string
  summary?: string
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: {
      title: '登录',
      public: true,
    } satisfies RouteMetaInfo,
  },
  {
    path: '/',
    component: AdminLayout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: {
          title: '工作台',
          group: '概览',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'courses',
        name: 'courses',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '课程列表',
          group: '课程管理',
          apiPrefix: '/api/web/courses',
          constraint: '双重权限：RBAC + 课程成员关系校验（fail-closed）',
          summary: '维护课程基本信息、学期、教师团队与选课成员，作为 RAG 隔离边界。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'tasks',
        name: 'tasks',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '任务与作业',
          group: '课程管理',
          apiPrefix: '/api/web/tasks',
          constraint: '教师发布 AI 拟定任务前须经人工确认状态流转',
          summary: '管理“任务发布 — 学习执行 — 评价反馈 — 计划调整”教学闭环中的课程任务。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'analytics',
        name: 'analytics',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '学情追踪',
          group: '课程管理',
          apiPrefix: '/api/web/analytics',
          constraint: '按课程范围聚合，避免跨课程数据泄漏',
          summary: '面向授课教师展示知识点掌握进度、薄弱环节与待关注学生清单。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'materials',
        name: 'materials',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '课程资料',
          group: '知识库与 RAG',
          apiPrefix: '/api/web/materials',
          constraint: '入库切块须写入 course_id 与资料可见权限元数据',
          summary: '上传课程讲义、教材章节与参考文档，驱动向量化切块与索引管理。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'rag-sandbox',
        name: 'rag-sandbox',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '检索测试',
          group: '知识库与 RAG',
          apiPrefix: '/api/web/rag/query',
          constraint: '检索前校验课程成员关系，依据不足时明确拒答',
          summary: '验证课程级 pgvector 相似度召回结果、引用片段位置与拒答阈值表现。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'citations',
        name: 'citations',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '引用审计',
          group: '知识库与 RAG',
          apiPrefix: '/api/web/rag/citations',
          constraint: '每条回答须附资料名、片段摘要与页码/位置出处',
          summary: '抽检课程问答引用溯源完整性，定位低置信度或未命中片段的提问。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'agent/teacher',
        name: 'agent-teacher',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '教师助手',
          group: '智能体工作流',
          apiPrefix: '/api/web/agent/teacher',
          constraint: '与 StudentAgent 工具集物理隔离，写入操作不可直接落库',
          summary: '基于课程资料协助起草教学任务、反馈建议与阶段学情摘要草稿。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'agent/approvals',
        name: 'agent-approvals',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '人工确认队列',
          group: '智能体工作流',
          apiPrefix: '/api/web/agent/approvals',
          constraint: '教师任务/反馈/摘要须经教师确认或修改后方才生效',
          summary: '集中审阅智能体生成的草稿建议，支持编辑、通过或驳回操作。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'system/users',
        name: 'system-users',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '用户与角色',
          group: '系统管理',
          apiPrefix: '/api/web/system/users',
          constraint: '接口级 @PreAuthorize 权限校验，最小必要字段返回',
          summary: '管理教师、学生与管理员账号、角色分配及权限标识。',
        } satisfies RouteMetaInfo,
      },
      {
        path: 'system/audit',
        name: 'system-audit',
        component: () => import('@/views/PlaceholderView.vue'),
        meta: {
          title: '审计日志',
          group: '系统管理',
          apiPrefix: '/api/web/system/audit',
          constraint: '敏感字段不入日志，权限拒绝行为须留痕',
          summary: '追踪关键管理操作、权限拒绝事件与智能体确认记录。',
        } satisfies RouteMetaInfo,
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard',
  },
]

export const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  const isPublic = Boolean(to.meta.public)

  if (!isPublic && !auth.isAuthenticated) {
    return {
      name: 'login',
      query: { redirect: to.fullPath },
    }
  }

  if (to.name === 'login' && auth.isAuthenticated) {
    return { path: '/' }
  }

  return true
})

import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { canAccessEntry } from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES, toRouteMeta } from '@/config/pages'
import AdminLayout from '@/layouts/AdminLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { sanitizeRedirectPath } from '@/utils/session'

const DEFAULT_DOCUMENT_TITLE = 'LearnLoop · 课程智能教学辅助平台'

const routes: RouteRecordRaw[] = [
  {
    path: APP_PAGES[ROUTE_NAMES.login].path,
    name: ROUTE_NAMES.login,
    component: () => import('@/views/LoginView.vue'),
    meta: toRouteMeta(ROUTE_NAMES.login),
  },
  {
    path: '/',
    component: AdminLayout,
    redirect: { name: ROUTE_NAMES.dashboard },
    children: [
      {
        path: APP_PAGES[ROUTE_NAMES.dashboard].path,
        name: ROUTE_NAMES.dashboard,
        component: () => import('@/views/DashboardView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.dashboard),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.courses].path,
        name: ROUTE_NAMES.courses,
        component: () => import('@/views/CoursesView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.courses),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.courseWorkspace].path,
        name: ROUTE_NAMES.courseWorkspace,
        component: () => import('@/views/courses/CourseWorkspaceLayout.vue'),
        meta: toRouteMeta(ROUTE_NAMES.courseWorkspace),
        redirect: (to) => ({
          name: ROUTE_NAMES.courseOverview,
          params: { courseId: to.params.courseId },
        }),
        children: [
          {
            path: APP_PAGES[ROUTE_NAMES.courseOverview].path,
            name: ROUTE_NAMES.courseOverview,
            component: () => import('@/views/courses/CourseOverviewView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseOverview),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseMembers].path,
            name: ROUTE_NAMES.courseMembers,
            component: () => import('@/views/courses/CourseMembersView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseMembers),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseKnowledge].path,
            name: ROUTE_NAMES.courseKnowledge,
            component: () => import('@/views/courses/CourseKnowledgeView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseKnowledge),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseMaterials].path,
            name: ROUTE_NAMES.courseMaterials,
            component: () => import('@/views/courses/CourseMaterialsView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseMaterials),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseQa].path,
            name: ROUTE_NAMES.courseQa,
            component: () => import('@/views/courses/CourseQaView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseQa),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseTasks].path,
            name: ROUTE_NAMES.courseTasks,
            component: () => import('@/views/courses/CourseTasksView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseTasks),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseTaskNew].path,
            name: ROUTE_NAMES.courseTaskNew,
            component: () => import('@/views/courses/CourseTaskEditorView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseTaskNew),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseTaskEdit].path,
            name: ROUTE_NAMES.courseTaskEdit,
            component: () => import('@/views/courses/CourseTaskEditorView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseTaskEdit),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseTaskProgress].path,
            name: ROUTE_NAMES.courseTaskProgress,
            component: () => import('@/views/courses/CourseTaskProgressView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseTaskProgress),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseAnalytics].path,
            name: ROUTE_NAMES.courseAnalytics,
            component: () => import('@/views/courses/CourseAnalyticsView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseAnalytics),
          },
          {
            path: APP_PAGES[ROUTE_NAMES.courseSettings].path,
            name: ROUTE_NAMES.courseSettings,
            component: () => import('@/views/courses/CourseSettingsView.vue'),
            meta: toRouteMeta(ROUTE_NAMES.courseSettings),
          },
        ],
      },
      {
        path: APP_PAGES[ROUTE_NAMES.tasks].path,
        name: ROUTE_NAMES.tasks,
        component: () => import('@/views/GlobalTasksView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.tasks),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.analytics].path,
        name: ROUTE_NAMES.analytics,
        component: () => import('@/views/GlobalAnalyticsView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.analytics),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.materials].path,
        name: ROUTE_NAMES.materials,
        component: () => import('@/views/GlobalMaterialsView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.materials),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.qa].path,
        name: ROUTE_NAMES.qa,
        component: () => import('@/views/GlobalQaView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.qa),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.agentTeacher].path,
        name: ROUTE_NAMES.agentTeacher,
        component: () => import('@/views/TeacherAssistantView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.agentTeacher),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.agentApprovals].path,
        name: ROUTE_NAMES.agentApprovals,
        redirect: { name: ROUTE_NAMES.agentTeacher, query: { from: 'approvals' } },
        meta: toRouteMeta(ROUTE_NAMES.agentApprovals),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemUsers].path,
        name: ROUTE_NAMES.systemUsers,
        component: () => import('@/views/SystemUsersView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemUsers),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemSessions].path,
        name: ROUTE_NAMES.systemSessions,
        component: () => import('@/views/SystemSessionsView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemSessions),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemAudit].path,
        name: ROUTE_NAMES.systemAudit,
        component: () => import('@/views/SystemAuditView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemAudit),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemCourseHandovers].path,
        name: ROUTE_NAMES.systemCourseHandovers,
        component: () => import('@/views/SystemCourseHandoversView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemCourseHandovers),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemAiModels].path,
        name: ROUTE_NAMES.systemAiModels,
        component: () => import('@/views/SystemAiModelsView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemAiModels),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.systemAiMonitoring].path,
        name: ROUTE_NAMES.systemAiMonitoring,
        component: () => import('@/views/SystemAiMonitoringView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.systemAiMonitoring),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.profile].path,
        name: ROUTE_NAMES.profile,
        component: () => import('@/views/ProfileView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.profile),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.forbidden].path,
        name: ROUTE_NAMES.forbidden,
        component: () => import('@/views/ForbiddenView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.forbidden),
      },
      {
        path: APP_PAGES[ROUTE_NAMES.notFound].path,
        name: ROUTE_NAMES.notFound,
        component: () => import('@/views/NotFoundView.vue'),
        meta: toRouteMeta(ROUTE_NAMES.notFound),
      },
    ],
  },
]

export const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  const isPublic = to.meta.public === true

  if (!isPublic && !auth.isAuthenticated) {
    return {
      name: ROUTE_NAMES.login,
      query: { redirect: sanitizeRedirectPath(to.fullPath) },
    }
  }

  if (to.name === ROUTE_NAMES.login && auth.isAuthenticated) {
    return { name: ROUTE_NAMES.dashboard }
  }

  const conversationId = to.query.conversationId
  const hasConversationLink =
    to.name === ROUTE_NAMES.courseQa &&
    typeof conversationId === 'string' &&
    /^[1-9]\d*$/.test(conversationId)
  const accessRule = hasConversationLink
    ? { ...to.meta, anyPermission: [...(to.meta.anyPermission ?? []), 'course:qa:query'] }
    : to.meta
  if (
    !isPublic &&
    to.name !== ROUTE_NAMES.forbidden &&
    to.name !== ROUTE_NAMES.notFound &&
    !canAccessEntry(auth.user, accessRule)
  ) {
    return {
      name: ROUTE_NAMES.forbidden,
      query: { from: sanitizeRedirectPath(to.fullPath) },
    }
  }

  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} · LearnLoop` : DEFAULT_DOCUMENT_TITLE
})

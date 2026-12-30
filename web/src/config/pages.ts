export const ROUTE_NAMES = {
  login: 'login',
  dashboard: 'dashboard',
  courses: 'courses',
  courseWorkspace: 'course-workspace',
  courseOverview: 'course-overview',
  courseMembers: 'course-members',
  courseKnowledge: 'course-knowledge',
  courseMaterials: 'course-materials',
  courseQa: 'course-qa',
  courseTasks: 'course-tasks',
  courseTaskNew: 'course-task-new',
  courseTaskEdit: 'course-task-edit',
  courseTaskProgress: 'course-task-progress',
  courseAnalytics: 'course-analytics',
  courseSettings: 'course-settings',
  tasks: 'tasks',
  analytics: 'analytics',
  materials: 'materials',
  qa: 'qa',
  agentTeacher: 'agent-teacher',
  agentApprovals: 'agent-approvals',
  systemUsers: 'system-users',
  systemSessions: 'system-sessions',
  systemAudit: 'system-audit',
  systemCourseHandovers: 'system-course-handovers',
  systemAiModels: 'system-ai-models',
  systemAiMonitoring: 'system-ai-monitoring',
  profile: 'profile',
  forbidden: 'forbidden',
  notFound: 'not-found',
} as const

export type AppRouteName = (typeof ROUTE_NAMES)[keyof typeof ROUTE_NAMES]

const QA_ENTRY_PERMISSIONS = [
  'course:qa:list',
  'course:qa:ask',
  'course:rag:test',
  'course:qa:quality',
] as const

const TEACHER_ASSISTANT_PERMISSIONS = [
  'course:task:list',
  'course:task:create',
  'course:task:grade',
  'course:analytics:query',
  'course:agent:task:generate',
  'course:agent:feedback:generate',
  'course:agent:summary:generate',
] as const

export interface AppPageDefinition {
  /** 相对于父路由（或根路径）的路由 path */
  path: string
  /** 页面标题（与路由 meta.title 及默认菜单文案共用） */
  title: string
  /** 业务分组名（用于面包屑与占位页） */
  group?: string
  /** 是否允许未登录访问；未显式设置为 true 时默认需要认证 */
  public?: boolean
  /** 允许访问的业务身份（未设置则所有 Web 登录用户可访问） */
  allowedUserTypes?: Array<'teacher' | 'admin'>
  /** 访问该路由所需的后端权限标识 */
  requiredPermission?: string
  /** 除必需权限外，至少持有其中一项操作权限 */
  anyPermission?: readonly string[]
  allPermissions?: readonly string[]
  /** 规划中的后端接口前缀（占位页展示） */
  apiPrefix?: string
  /** 设计硬约束说明（占位页展示） */
  constraint?: string
  /** 模块功能简介（占位页展示） */
  summary?: string
}

/**
 * 页面标识与共同元数据的单一来源（纯静态数据，不引用 Vue/Router/图标，避免循环依赖）。
 * 侧边栏分组展示名、图标与工作台快捷入口说明分别在各自消费端维护。
 */
export const APP_PAGES = {
  [ROUTE_NAMES.login]: {
    path: '/login',
    title: '登录',
    public: true,
  },
  [ROUTE_NAMES.dashboard]: {
    path: 'dashboard',
    title: '工作台',
    group: '概览',
  },
  [ROUTE_NAMES.courses]: {
    path: 'courses',
    title: '课程列表',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:list',
    apiPrefix: '/api/web/courses',
    constraint: '双重权限：RBAC + 课程成员关系校验（fail-closed）',
    summary: '维护课程基本信息、学期、教师团队与选课成员，作为 RAG 隔离边界。',
  },
  [ROUTE_NAMES.courseWorkspace]: {
    path: 'courses/:courseId',
    title: '课程工作空间',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    apiPrefix: '/api/web/courses/:courseId',
    constraint: '双重权限：RBAC + 课程成员关系校验（fail-closed）',
    summary: '围绕单次具体开课组织的课程概览、成员、知识点、任务、学情与设置空间。',
  },
  [ROUTE_NAMES.courseOverview]: {
    path: 'overview',
    title: '课程概览',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    apiPrefix: '/api/web/courses/:courseId',
    constraint: '双重权限：RBAC + 课程成员关系校验（fail-closed）',
    summary: '展示课程基本信息、教学目标、开课日期与筹备引导。',
  },
  [ROUTE_NAMES.courseMembers]: {
    path: 'members',
    title: '成员管理',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    apiPrefix: '/api/web/courses/:courseId/members',
    constraint: '双重权限：RBAC + 课程成员关系校验（fail-closed）',
    summary: '管理课程学生成员、教师团队与成员变更记录（待 M2.1 T02/T03 接入）。',
  },
  [ROUTE_NAMES.courseKnowledge]: {
    path: 'knowledge',
    title: '知识点',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    apiPrefix: '/api/web/courses/:courseId/knowledge-points',
    constraint: '按 course_id 严格隔离知识点目录与前置关系',
    summary: '维护课程章节与知识点目录树、前置关系及引用保护。',
  },
  [ROUTE_NAMES.courseMaterials]: {
    path: 'materials',
    title: '教学资料',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:material:list',
    apiPrefix: '/api/web/courses/:courseId/materials',
    constraint: '双重权限：RBAC + 课程成员关系校验；原件私有存储，预览与下载按次鉴权',
    summary: '管理当前课程的资料元数据、版本记录、知识点关联与原件查阅。',
  },
  [ROUTE_NAMES.courseQa]: {
    path: 'qa',
    title: '课程问答',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    anyPermission: QA_ENTRY_PERMISSIONS,
    apiPrefix: '/api/web/courses/:courseId/conversations',
    constraint: '检索前校验课程成员与资料可见性；回答仅展示服务端引用并按当前权限实时保护',
    summary: '课程问答历史、提问范围、追问、引用原文定位与教师检索诊断。',
  },
  [ROUTE_NAMES.courseTasks]: {
    path: 'tasks',
    title: '教学任务',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:task:list',
    apiPrefix: '/api/web/courses/:courseId/tasks',
    constraint: '教师发布任务前须经人工预览与确认',
    summary: '起草、预览发布与管理当前课程的教学任务。',
  },
  [ROUTE_NAMES.courseTaskNew]: {
    path: 'tasks/new',
    title: '新建教学任务',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:task:create',
    apiPrefix: '/api/web/courses/:courseId/tasks',
    constraint: '草稿可保存不完整内容，发布前须核验全部关联知识点',
    summary: '创建当前课程的新教学任务草稿。',
  },
  [ROUTE_NAMES.courseTaskEdit]: {
    path: 'tasks/:taskId',
    title: '编辑教学任务',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:task:query',
    apiPrefix: '/api/web/courses/:courseId/tasks/:taskId',
    constraint: '多人协作检测版本冲突，禁止静默覆盖',
    summary: '编辑教学任务草稿并预览确认发布；已发布任务仅可受限纠错与延期。',
  },
  [ROUTE_NAMES.courseTaskProgress]: {
    path: 'tasks/:taskId/progress',
    title: '任务进度',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:task:progress',
    apiPrefix: '/api/web/courses/:courseId/tasks/:taskId/progress',
    constraint: '双重权限：RBAC + 课程成员关系校验；教师仅可只读查看，严禁代标或修改学生进度',
    summary: '只读查看已发布或已撤回任务的分配快照与学生完成事实，支持分页与筛选。',
  },
  [ROUTE_NAMES.courseAnalytics]: {
    path: 'analytics',
    title: '学情分析',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:analytics:query',
    apiPrefix: '/api/web/courses/:courseId/analytics',
    constraint:
      '双重权限：RBAC + 课程成员关系校验；仅统计当前有效学生与已发布任务，归档课程不返回实时值',
    summary: '查看当前课程实时学情概览、任务分析、学生分析与知识点分析，历史成员与选做单列。',
  },
  [ROUTE_NAMES.courseSettings]: {
    path: 'settings',
    title: '课程设置',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:course:query',
    apiPrefix: '/api/web/courses/:courseId',
    constraint: '仅课程负责人可执行编辑与生命周期变更',
    summary: '维护课程基本信息、开课/归档/恢复/删除操作及生命周期历史。',
  },
  [ROUTE_NAMES.tasks]: {
    path: 'tasks',
    title: '教学任务',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:task:list',
    apiPrefix: '/api/web/courses/:courseId/tasks',
    constraint: '按所选课程严格隔离教学任务与知识点关联',
    summary: '先选择授权课程，再管理课程内教学任务与发布确认。',
  },
  [ROUTE_NAMES.analytics]: {
    path: 'analytics',
    title: '学情追踪',
    group: '课程管理',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:analytics:query',
    apiPrefix: '/api/web/courses/:courseId/analytics',
    constraint: '按课程范围聚合，先选择授权课程再查看；独立管理员无教学统计入口与权限',
    summary: '先选择一门授权授课课程，再进入该课程查看实时学情分析与学生任务完成情况。',
  },
  [ROUTE_NAMES.materials]: {
    path: 'materials',
    title: '课程资料',
    group: '课程资源与答疑',
    allowedUserTypes: ['teacher'],
    requiredPermission: 'course:material:list',
    apiPrefix: '/api/web/courses/:courseId/materials',
    constraint: '先选择授权课程，再按课程级资料权限元数据与双重权限访问原件',
    summary: '先选择一门授权授课课程，再管理该课程的教学资料、上传原件与处理状态。',
  },
  [ROUTE_NAMES.qa]: {
    path: 'qa',
    title: '课程问答',
    group: '课程资源与答疑',
    allowedUserTypes: ['teacher'],
    allPermissions: ['course:course:list', 'course:course:query'],
    anyPermission: QA_ENTRY_PERMISSIONS,
    apiPrefix: '/api/web/courses/:courseId/conversations',
    constraint: '先选择授权课程；检索前校验课程成员关系，引用按当前权限实时保护',
    summary: '先选择一门授权授课课程，再进入课程问答完成试问、追问、引用核对与检索诊断。',
  },
  [ROUTE_NAMES.agentTeacher]: {
    path: 'agent-teacher',
    title: '教师助手',
    group: '智能体工作流',
    allowedUserTypes: ['teacher'],
    allPermissions: ['course:course:list', 'course:course:query'],
    anyPermission: TEACHER_ASSISTANT_PERMISSIONS,
    apiPrefix: '/api/web/courses/:courseId/agent',
    constraint: '按课程引导至任务起草、作业批改与班级摘要；确认任务仅建草稿，发布与评分需人工确认',
    summary: '先选择授权课程，再进入课程内完成任务起草、作业批改与班级学情摘要的人工确认。',
  },
  [ROUTE_NAMES.agentApprovals]: {
    path: 'agent-approvals',
    title: '教师助手',
    group: '智能体工作流',
    allowedUserTypes: ['teacher'],
    allPermissions: ['course:course:list', 'course:course:query'],
    anyPermission: TEACHER_ASSISTANT_PERMISSIONS,
    constraint: '已取消跨课程集中确认队列，人工确认均收敛至各授权课程内部页面',
    summary: '旧地址重定向至教师助手引导页。',
  },
  [ROUTE_NAMES.systemUsers]: {
    path: 'system/users',
    title: '用户与角色',
    group: '系统管理',
    requiredPermission: 'system:user:list',
    apiPrefix: '/api/web/system/users',
    constraint: '接口级 @PreAuthorize 权限校验与管理范围隔离，最小必要字段返回',
    summary: '按管理范围筛选查询师生与管理员账号详情。',
  },
  [ROUTE_NAMES.systemSessions]: {
    path: 'system/sessions',
    title: '在线会话',
    group: '系统管理',
    requiredPermission: 'system:session:list',
    apiPrefix: '/api/web/system/sessions',
    constraint: '先按管理范围过滤再分页统计，查询与强退分别校验权限',
    summary: '按用户、终端和登录时间筛选管理范围内的有效会话并执行强制下线。',
  },
  [ROUTE_NAMES.systemAudit]: {
    path: 'system/audit',
    title: '审计日志',
    group: '系统管理',
    requiredPermission: 'system:audit:list',
    apiPrefix: '/api/web/system/audit-logs',
    constraint: '按操作者、目标用户和事件类型三维隔离，只读且脱敏，无编辑、删除与导出入口',
    summary: '追溯管理范围内的安全操作与异常事件详情，绝不泄露凭据或其摘要。',
  },
  [ROUTE_NAMES.systemCourseHandovers]: {
    path: 'system/course-handovers',
    title: '课程异常交接',
    group: '系统管理',
    allowedUserTypes: ['admin'],
    requiredPermission: 'system:course-handover:list',
    apiPrefix: '/api/web/system/course-handovers',
    constraint: '仅独立管理员可处理负责人已禁用课程，不授予管理员教学数据访问权',
    summary: '查看原负责人已禁用的待交接课程最少标识信息并受限交接给启用教师。',
  },
  [ROUTE_NAMES.systemAiModels]: {
    path: 'system/ai-models',
    title: '模型配置',
    group: '系统管理',
    allowedUserTypes: ['admin'],
    requiredPermission: 'system:ai-model:list',
    apiPrefix: '/api/web/system/ai-models',
    constraint: '仅独立管理员可管理；凭据仅显示掩码；启用/停用/恢复须确认并记录审计',
    summary: '管理对话与向量化模型配置版本，执行连通性测试、启用、停用与全局紧急停用恢复。',
  },
  [ROUTE_NAMES.systemAiMonitoring]: {
    path: 'system/ai-monitoring',
    title: 'AI 运行概览',
    group: '系统管理',
    allowedUserTypes: ['admin'],
    requiredPermission: 'system:ai-monitoring:query',
    apiPrefix: '/api/web/system/ai-monitoring',
    constraint: '仅独立管理员可查看；不含教学正文、个人问答或明文凭据',
    summary: '查看生效模型掩码、当日调用/耗时/重试/用量、索引队列、待重建课程及脱敏异常。',
  },
  [ROUTE_NAMES.profile]: {
    path: 'profile',
    title: '个人中心',
    group: '个人设置',
  },
  [ROUTE_NAMES.forbidden]: {
    path: '403',
    title: '无权访问',
    group: '异常提示',
  },
  [ROUTE_NAMES.notFound]: {
    path: ':pathMatch(.*)*',
    title: '页面未找到',
    group: '异常提示',
  },
} as const satisfies Record<AppRouteName, AppPageDefinition>

export function toRouteMeta(name: AppRouteName) {
  const page: AppPageDefinition = APP_PAGES[name]
  return {
    title: page.title,
    ...(page.group !== undefined ? { group: page.group } : {}),
    ...(page.public !== undefined ? { public: page.public } : {}),
    ...(page.allowedUserTypes !== undefined
      ? { allowedUserTypes: [...page.allowedUserTypes] }
      : {}),
    ...(page.requiredPermission !== undefined
      ? { requiredPermission: page.requiredPermission }
      : {}),
    ...(page.allPermissions !== undefined ? { allPermissions: page.allPermissions } : {}),
    ...(page.anyPermission !== undefined ? { anyPermission: page.anyPermission } : {}),
    ...(page.apiPrefix !== undefined ? { apiPrefix: page.apiPrefix } : {}),
    ...(page.constraint !== undefined ? { constraint: page.constraint } : {}),
    ...(page.summary !== undefined ? { summary: page.summary } : {}),
  }
}

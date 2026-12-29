import 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 页面标题，用于面包屑、浏览器标签标题与占位页展示 */
    title?: string
    /** 业务分组名，用于面包屑与占位页展示 */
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
}

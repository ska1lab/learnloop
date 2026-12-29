export type AuditEventType =
  | 'LOGIN_SUCCESS'
  | 'LOGIN_FAILURE'
  | 'LOGIN_RATE_LIMITED'
  | 'LOGOUT'
  | 'SESSION_REVOKED'
  | 'TOKEN_REUSE_DETECTED'
  | 'USER_CREATED'
  | 'USER_IMPORTED'
  | 'USER_UPDATED'
  | 'USERNAME_CHANGED'
  | 'USER_ENABLED'
  | 'USER_DISABLED'
  | 'PASSWORD_CHANGED'
  | 'PASSWORD_RESET'
  | 'ROLE_GRANTED'
  | 'ROLE_REVOKED'
  | 'ACCESS_DENIED'
  | 'MANAGEMENT_SCOPE_DENIED'
  | 'AI_MODEL_CONFIG_CREATED'
  | 'AI_MODEL_CONFIG_UPDATED'
  | 'AI_MODEL_CONFIG_DELETED'
  | 'AI_MODEL_VERSION_TESTED'
  | 'AI_MODEL_ACTIVATED'
  | 'AI_MODEL_DISABLED'
  | 'AI_MODEL_EMERGENCY_DISABLED'
  | 'AI_MODEL_EMERGENCY_RESTORED'
  | 'AI_MAINTENANCE_REBUILD_REQUESTED'
  | 'MATERIAL_UPLOADED'
  | 'MATERIAL_UPDATED'
  | 'MATERIAL_VISIBILITY_GRANTED'
  | 'MATERIAL_VISIBILITY_REVOKED'
  | 'MATERIAL_VERSION_REPLACED'
  | 'MATERIAL_HIDDEN_CONTENT_CONFIRMED'
  | 'MATERIAL_DELETED'
  | 'MATERIAL_RESTORED'
  | 'MATERIAL_PURGED'
  | 'RAG_INDEX_REBUILD_REQUESTED'
  | 'RAG_INDEX_JOB_RETRIED'
  | 'RAG_INDEX_JOB_CANCELLED'
  | 'RAG_INDEX_REBUILD_TARGET_EXCLUDED'

export type AuditResult = 'SUCCESS' | 'FAILURE'

export interface AuditEventOption {
  value: AuditEventType
  label: string
}

export const ALL_AUDIT_EVENT_TYPES: AuditEventOption[] = [
  { value: 'LOGIN_SUCCESS', label: '登录成功' },
  { value: 'LOGIN_FAILURE', label: '登录失败' },
  { value: 'LOGIN_RATE_LIMITED', label: '登录限流' },
  { value: 'LOGOUT', label: '退出登录' },
  { value: 'SESSION_REVOKED', label: '会话撤销' },
  { value: 'TOKEN_REUSE_DETECTED', label: '令牌重用检测' },
  { value: 'USER_CREATED', label: '创建用户' },
  { value: 'USER_IMPORTED', label: '批量导入用户' },
  { value: 'USER_UPDATED', label: '更新用户资料' },
  { value: 'USERNAME_CHANGED', label: '变更登录名' },
  { value: 'USER_ENABLED', label: '启用账号' },
  { value: 'USER_DISABLED', label: '禁用账号' },
  { value: 'PASSWORD_CHANGED', label: '主动改密' },
  { value: 'PASSWORD_RESET', label: '重置密码' },
  { value: 'ROLE_GRANTED', label: '授予角色' },
  { value: 'ROLE_REVOKED', label: '撤销角色' },
  { value: 'ACCESS_DENIED', label: '拒绝访问' },
  { value: 'MANAGEMENT_SCOPE_DENIED', label: '超出管理范围' },
  { value: 'AI_MODEL_CONFIG_CREATED', label: '新增模型配置' },
  { value: 'AI_MODEL_CONFIG_UPDATED', label: '更新模型配置' },
  { value: 'AI_MODEL_CONFIG_DELETED', label: '删除模型配置' },
  { value: 'AI_MODEL_VERSION_TESTED', label: '测试模型版本' },
  { value: 'AI_MODEL_ACTIVATED', label: '启用模型版本' },
  { value: 'AI_MODEL_DISABLED', label: '停用模型' },
  { value: 'AI_MODEL_EMERGENCY_DISABLED', label: '全局紧急停用模型' },
  { value: 'AI_MODEL_EMERGENCY_RESTORED', label: '恢复全局模型' },
  { value: 'AI_MAINTENANCE_REBUILD_REQUESTED', label: '管理员触发维护重建' },
  { value: 'MATERIAL_UPLOADED', label: '上传课程资料' },
  { value: 'MATERIAL_UPDATED', label: '更新课程资料' },
  { value: 'MATERIAL_VISIBILITY_GRANTED', label: '开放资料可见性' },
  { value: 'MATERIAL_VISIBILITY_REVOKED', label: '收回资料可见性' },
  { value: 'MATERIAL_VERSION_REPLACED', label: '替换资料版本' },
  { value: 'MATERIAL_HIDDEN_CONTENT_CONFIRMED', label: '确认隐藏内容' },
  { value: 'MATERIAL_DELETED', label: '删除课程资料' },
  { value: 'MATERIAL_RESTORED', label: '恢复课程资料' },
  { value: 'MATERIAL_PURGED', label: '永久清理资料' },
  { value: 'RAG_INDEX_REBUILD_REQUESTED', label: '请求重建索引' },
  { value: 'RAG_INDEX_JOB_RETRIED', label: '重试索引任务' },
  { value: 'RAG_INDEX_JOB_CANCELLED', label: '取消索引任务' },
  { value: 'RAG_INDEX_REBUILD_TARGET_EXCLUDED', label: '排除重建目标' },
]

/**
 * 兼任管理员的教师可见事件类型白名单（严格 7 项账号管理事件，后端独立执行权威校验）。
 */
export const DUAL_ROLE_TEACHER_AUDIT_EVENT_TYPES: AuditEventOption[] = ALL_AUDIT_EVENT_TYPES.filter(
  (opt) =>
    [
      'USER_CREATED',
      'USER_IMPORTED',
      'USER_UPDATED',
      'USERNAME_CHANGED',
      'USER_ENABLED',
      'USER_DISABLED',
      'PASSWORD_RESET',
    ].includes(opt.value),
)

const EVENT_TYPE_LABEL_MAP: Record<string, string> = Object.fromEntries(
  ALL_AUDIT_EVENT_TYPES.map((opt) => [opt.value, opt.label]),
)

export function formatAuditEventTypeLabel(eventType: AuditEventType | string): string {
  return EVENT_TYPE_LABEL_MAP[eventType] ?? eventType
}

export function formatAuditResultLabel(result: AuditResult | string): string {
  if (result === 'SUCCESS') return '成功'
  if (result === 'FAILURE') return '失败'
  return result
}

export interface AuditLogSummary {
  id: string
  eventId: string
  eventType: AuditEventType
  actorUserId: string | null
  actorUsername: string | null
  actorRealName: string | null
  actorUserType: string | null
  targetUserId: string | null
  targetUsername: string | null
  targetRealName: string | null
  targetUserType: string | null
  sessionId: string | null
  clientType: 'Web' | 'Mobile' | null
  maskedIp: string | null
  result: AuditResult
  reasonCode: string | null
  occurredAt: string
}

export interface AuditLogDetail extends AuditLogSummary {
  detail: Record<string, string | number | boolean | null>
}

export interface AuditLogPageQuery {
  pageNo: number
  pageSize: number
  actorUserId?: string
  actorKeyword?: string
  targetUserId?: string
  targetKeyword?: string
  eventType?: AuditEventType | ''
  result?: AuditResult | ''
  occurredFrom?: string
  occurredTo?: string
}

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

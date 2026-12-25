export type SessionClientType = 'Web' | 'Mobile'

/**
 * 个人登录设备脱敏视图（对齐 GET /api/web/profile/sessions）。
 */
export interface MySessionItem {
  id: string
  clientType: SessionClientType
  deviceInfo: string
  maskedIp: string | null
  loginAt: string
  lastActiveAt: string
  expiresAt: string
  current: boolean
}

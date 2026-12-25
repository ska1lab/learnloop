import type { RoleCode, UserType } from '@/types/user'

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

/**
 * 管理端在线会话脱敏视图（对齐 GET /api/web/system/sessions）。
 */
export interface SystemSessionItem extends MySessionItem {
  userId: string
  username: string
  realName: string
  userType: UserType
  roles: RoleCode[]
}

export interface SystemSessionPageQuery {
  pageNo: number
  pageSize: number
  userId?: string
  keyword?: string
  clientType?: SessionClientType | ''
  loginFrom?: string
  loginTo?: string
}

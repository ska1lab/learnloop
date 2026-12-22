import type { UserInfo } from '@/utils/session'

export type AuthSyncMessage =
  | {
      type: 'SESSION_REFRESHED'
      accessToken: string
      user: UserInfo
      expiresIn: number
      sessionExpiresAt?: string
      syncOrder?: number
      senderId?: string
    }
  | {
      type: 'SESSION_LOGGED_IN'
      accessToken: string
      user: UserInfo
      expiresIn: number
      sessionExpiresAt?: string
      syncOrder?: number
      senderId?: string
    }
  | {
      type: 'SESSION_LOGGED_OUT'
      accessToken?: string
      userId?: string
      syncOrder?: number
      senderId?: string
    }

export interface AuthSyncCapabilities {
  broadcastChannel: boolean
  webLocks: boolean
}

export const AUTH_SYNC_CHANNEL_NAME = 'learnloop_web_auth'
export const AUTH_SESSION_LOCK_NAME = 'learnloop_web_auth_session'

let localSyncOrder = 0
let warnedBroadcastChannel = false
let warnedWebLocks = false

function isBrowserRuntime(): boolean {
  return typeof window !== 'undefined'
}

export function getAuthSyncCapabilities(): AuthSyncCapabilities {
  return {
    broadcastChannel: typeof BroadcastChannel !== 'undefined',
    webLocks: typeof navigator !== 'undefined' && typeof navigator.locks?.request === 'function',
  }
}

export function createSyncSenderId(): string {
  const randomPart =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`
  return `web-${randomPart}`
}

export function nextSyncOrder(observedOrder?: number): number {
  const base = Math.max(localSyncOrder, observedOrder ?? 0)
  const nowScaled = Date.now() * 1000
  localSyncOrder = nowScaled > base ? nowScaled : base + 1
  return localSyncOrder
}

function isValidOrderingMetadata(msg: Record<string, unknown>): boolean {
  if (
    msg.syncOrder !== undefined &&
    (typeof msg.syncOrder !== 'number' || !Number.isFinite(msg.syncOrder))
  ) {
    return false
  }
  if (msg.senderId !== undefined && typeof msg.senderId !== 'string') {
    return false
  }
  return true
}

function isValidSyncMessage(data: unknown): data is AuthSyncMessage {
  if (!data || typeof data !== 'object' || !('type' in data)) {
    return false
  }
  const msg = data as Record<string, unknown>
  if (!isValidOrderingMetadata(msg)) {
    return false
  }
  return (
    msg.type === 'SESSION_REFRESHED' ||
    msg.type === 'SESSION_LOGGED_IN' ||
    msg.type === 'SESSION_LOGGED_OUT'
  )
}

export function createAuthSyncChannel(onMessage: (msg: AuthSyncMessage) => void) {
  if (typeof BroadcastChannel === 'undefined') {
    if (isBrowserRuntime() && !warnedBroadcastChannel) {
      warnedBroadcastChannel = true
      console.warn(
        '[LearnLoop Auth] 当前环境不支持 BroadcastChannel，多标签页会话同步已降级为单标签页模式。',
      )
    }
    return {
      post(_msg: AuthSyncMessage) {},
      close() {},
    }
  }
  const channel = new BroadcastChannel(AUTH_SYNC_CHANNEL_NAME)
  channel.addEventListener('message', (event: MessageEvent<unknown>) => {
    if (isValidSyncMessage(event.data)) {
      onMessage(event.data)
    }
  })
  return {
    post(msg: AuthSyncMessage) {
      channel.postMessage(msg)
    },
    close() {
      channel.close()
    },
  }
}

export async function withSessionLock<T>(task: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && typeof navigator.locks?.request === 'function') {
    return navigator.locks.request(AUTH_SESSION_LOCK_NAME, task)
  }
  if (isBrowserRuntime() && !warnedWebLocks) {
    warnedWebLocks = true
    console.warn(
      '[LearnLoop Auth] 当前环境不支持 Web Locks API，跨标签页登录/续期/登出序列化已降级为标签页内保护。',
    )
  }
  return task()
}

export const withCrossTabRefreshLock = withSessionLock

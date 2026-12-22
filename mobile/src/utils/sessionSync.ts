import type { StudentUser } from '@/store/auth'

export type MobileAuthSyncMessage
  = | {
    type: 'SESSION_REFRESHED'
    accessToken: string
    user: StudentUser
    expiresIn: number
    sessionExpiresAt?: string
    sessionId?: string
    syncOrder?: number
    senderId?: string
  }
  | {
    type: 'SESSION_LOGGED_IN'
    accessToken: string
    user: StudentUser
    expiresIn: number
    sessionExpiresAt?: string
    sessionId?: string
    syncOrder?: number
    senderId?: string
  }
  | {
    type: 'SESSION_LOGGED_OUT'
    accessToken?: string
    sessionId?: string
    syncOrder?: number
    senderId?: string
  }

export interface MobileAuthSyncCapabilities {
  broadcastChannel: boolean
  webLocks: boolean
}

export const MOBILE_AUTH_SYNC_CHANNEL_NAME = 'learnloop_mobile_auth'
export const MOBILE_AUTH_SESSION_LOCK_NAME = 'learnloop_mobile_auth_session'

let localSyncOrder = 0
let fallbackLockBusy = false
const fallbackLockWaiters: Array<() => void> = []
let warnedBroadcastChannel = false
let warnedWebLocks = false

function isBrowserRuntime(): boolean {
  return typeof window !== 'undefined' && typeof document !== 'undefined'
}

export function getMobileAuthSyncCapabilities(): MobileAuthSyncCapabilities {
  return {
    broadcastChannel: typeof BroadcastChannel !== 'undefined',
    webLocks: typeof navigator !== 'undefined' && typeof navigator.locks?.request === 'function',
  }
}

export function createMobileSyncSenderId(): string {
  const randomPart = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`
  return `mobile-${randomPart}`
}

export function nextMobileSyncOrder(observedOrder?: number): number {
  const base = Math.max(localSyncOrder, observedOrder ?? 0)
  const nowScaled = Date.now() * 1000
  localSyncOrder = nowScaled > base ? nowScaled : base + 1
  return localSyncOrder
}

function isValidOrderingMetadata(msg: Record<string, unknown>): boolean {
  if (
    msg.syncOrder !== undefined
    && (typeof msg.syncOrder !== 'number' || !Number.isFinite(msg.syncOrder))
  ) {
    return false
  }
  if (msg.senderId !== undefined && typeof msg.senderId !== 'string') {
    return false
  }
  if (msg.sessionId !== undefined && typeof msg.sessionId !== 'string') {
    return false
  }
  return true
}

function isValidSyncMessage(data: unknown): data is MobileAuthSyncMessage {
  if (!data || typeof data !== 'object' || !('type' in data)) {
    return false
  }
  const msg = data as Record<string, unknown>
  if (!isValidOrderingMetadata(msg)) {
    return false
  }
  if (msg.type === 'SESSION_LOGGED_OUT') {
    return msg.accessToken === undefined || typeof msg.accessToken === 'string'
  }
  if (msg.type === 'SESSION_REFRESHED' || msg.type === 'SESSION_LOGGED_IN') {
    const user = msg.user as Record<string, unknown> | undefined
    return (
      typeof msg.accessToken === 'string'
      && msg.accessToken.length > 0
      && typeof msg.expiresIn === 'number'
      && Boolean(user && typeof user === 'object' && typeof user.username === 'string' && user.role === 'student')
    )
  }
  return false
}

export function createMobileAuthSyncChannel(onMessage: (msg: MobileAuthSyncMessage) => void) {
  if (typeof BroadcastChannel === 'undefined') {
    if (isBrowserRuntime() && !warnedBroadcastChannel) {
      warnedBroadcastChannel = true
      console.warn(
        '[LearnLoop Mobile Auth] 当前环境不支持 BroadcastChannel，多标签页会话同步已降级为单标签页模式。',
      )
    }
    return {
      post(_msg: MobileAuthSyncMessage) {},
      close() {},
    }
  }
  const channel = new BroadcastChannel(MOBILE_AUTH_SYNC_CHANNEL_NAME)
  channel.addEventListener('message', (event: MessageEvent<unknown>) => {
    if (isValidSyncMessage(event.data)) {
      onMessage(event.data)
    }
  })
  return {
    post(msg: MobileAuthSyncMessage) {
      channel.postMessage(msg)
    },
    close() {
      channel.close()
    },
  }
}

function runInFallbackQueue<T>(task: () => Promise<T>): Promise<T> {
  const execute = (): Promise<T> => {
    fallbackLockBusy = true
    let result: Promise<T>
    try {
      result = Promise.resolve(task())
    }
    catch (error) {
      result = Promise.reject(error)
    }
    return result.finally(() => {
      const next = fallbackLockWaiters.shift()
      if (next) {
        next()
      }
      else {
        fallbackLockBusy = false
      }
    })
  }
  if (!fallbackLockBusy) {
    return execute()
  }
  return new Promise<T>((resolve, reject) => {
    fallbackLockWaiters.push(() => {
      execute().then(resolve, reject)
    })
  })
}

export async function withMobileSessionLock<T>(task: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && typeof navigator.locks?.request === 'function') {
    return navigator.locks.request(MOBILE_AUTH_SESSION_LOCK_NAME, task)
  }
  if (isBrowserRuntime() && !warnedWebLocks) {
    warnedWebLocks = true
    console.warn(
      '[LearnLoop Mobile Auth] 当前环境不支持 Web Locks API，已降级为页内串行队列（当前页面内串行执行，不保证多个独立标签页之间具有强互斥能力）。',
    )
  }
  return runInFallbackQueue(task)
}

export const withMobileRefreshLock = withMobileSessionLock

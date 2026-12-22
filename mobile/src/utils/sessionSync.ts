import type { StudentUser } from '@/store/auth'

export type MobileAuthSyncMessage
  = | {
    type: 'SESSION_REFRESHED'
    accessToken: string
    user: StudentUser
    expiresIn: number
    sessionExpiresAt?: string
  }
  | {
    type: 'SESSION_LOGGED_IN'
    accessToken: string
    user: StudentUser
    expiresIn: number
    sessionExpiresAt?: string
  }
  | {
    type: 'SESSION_LOGGED_OUT'
    accessToken?: string
  }

const CHANNEL_NAME = 'learnloop_mobile_auth'
const LOCK_NAME = 'learnloop_mobile_auth_refresh'

function isValidSyncMessage(data: unknown): data is MobileAuthSyncMessage {
  if (!data || typeof data !== 'object' || !('type' in data)) {
    return false
  }
  const msg = data as Record<string, unknown>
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
    return {
      post(_msg: MobileAuthSyncMessage) {},
      close() {},
    }
  }
  const channel = new BroadcastChannel(CHANNEL_NAME)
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

export async function withMobileRefreshLock<T>(task: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && navigator.locks?.request) {
    return navigator.locks.request(LOCK_NAME, task)
  }
  return task()
}

import type { UserInfo } from '@/utils/session'

export type AuthSyncMessage =
  | {
      type: 'SESSION_REFRESHED'
      accessToken: string
      user: UserInfo
      expiresIn: number
      sessionExpiresAt?: string
    }
  | {
      type: 'SESSION_LOGGED_IN'
      accessToken: string
      user: UserInfo
      expiresIn: number
      sessionExpiresAt?: string
    }
  | {
      type: 'SESSION_LOGGED_OUT'
      accessToken?: string
      userId?: string
    }

const CHANNEL_NAME = 'learnloop_web_auth'
const LOCK_NAME = 'learnloop_web_auth_refresh'

export function createAuthSyncChannel(onMessage: (msg: AuthSyncMessage) => void) {
  if (typeof BroadcastChannel === 'undefined') {
    return {
      post(_msg: AuthSyncMessage) {},
      close() {},
    }
  }
  const channel = new BroadcastChannel(CHANNEL_NAME)
  channel.addEventListener('message', (event: MessageEvent<AuthSyncMessage>) => {
    if (event.data && typeof event.data === 'object' && 'type' in event.data) {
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

export async function withCrossTabRefreshLock<T>(task: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && navigator.locks?.request) {
    return navigator.locks.request(LOCK_NAME, task)
  }
  return task()
}

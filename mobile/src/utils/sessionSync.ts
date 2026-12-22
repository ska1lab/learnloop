export type MobileAuthSyncMessage =
  | {
      type: 'SESSION_REFRESHED'
      accessToken: string
      expiresIn: number
      sessionExpiresAt?: string
    }
  | {
      type: 'SESSION_LOGGED_OUT'
      accessToken?: string
    }

const CHANNEL_NAME = 'learnloop_mobile_auth'
const LOCK_NAME = 'learnloop_mobile_auth_refresh'

export function createMobileAuthSyncChannel(onMessage: (msg: MobileAuthSyncMessage) => void) {
  if (typeof BroadcastChannel === 'undefined') {
    return {
      post(_msg: MobileAuthSyncMessage) {},
      close() {},
    }
  }
  const channel = new BroadcastChannel(CHANNEL_NAME)
  channel.addEventListener('message', (event: MessageEvent<MobileAuthSyncMessage>) => {
    if (event.data && typeof event.data === 'object' && 'type' in event.data) {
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

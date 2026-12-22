const storage = new Map<string, unknown>()

const uniMock = {
  getStorageSync: (key: string) => storage.get(key) ?? '',
  setStorageSync: (key: string, value: unknown) => {
    storage.set(key, value)
  },
  removeStorageSync: (key: string) => {
    storage.delete(key)
  },
  showToast: () => {},
  showModal: () => {},
  reLaunch: () => {},
  switchTab: () => {},
  addInterceptor: () => {},
  request: () => {},
}

Object.defineProperty(globalThis, 'uni', {
  value: uniMock,
  writable: true,
  configurable: true,
})

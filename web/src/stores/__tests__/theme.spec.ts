import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useThemeStore } from '@/stores/theme'

const THEME_STORAGE_KEY = 'learnloop_web_theme'

function mockMatchMedia(prefersDark: boolean) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    configurable: true,
    value: vi.fn().mockImplementation((query: string) => ({
      matches: prefersDark && query === '(prefers-color-scheme: dark)',
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  })
}

describe('useThemeStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    document.documentElement.classList.remove('dark')
    mockMatchMedia(false)
  })

  it('defaults to light when storage is empty and system prefers light', () => {
    const store = useThemeStore()
    store.init()

    expect(store.mode).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)
  })

  it('defaults to dark when storage is empty and system prefers dark', () => {
    mockMatchMedia(true)
    const store = useThemeStore()
    store.init()

    expect(store.mode).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })

  it('restores persisted theme from localStorage and ignores invalid values', () => {
    localStorage.setItem(THEME_STORAGE_KEY, 'dark')
    const darkStore = useThemeStore()
    darkStore.init()
    expect(darkStore.mode).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)

    setActivePinia(createPinia())
    localStorage.setItem(THEME_STORAGE_KEY, 'sepia')
    document.documentElement.classList.remove('dark')
    mockMatchMedia(false)
    const fallbackStore = useThemeStore()
    fallbackStore.init()
    expect(fallbackStore.mode).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)
  })

  it('persists theme changes and toggles DOM dark class', () => {
    const store = useThemeStore()
    store.init()

    store.setTheme('dark')
    expect(store.mode).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)

    store.toggleTheme()
    expect(store.mode).toBe('light')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('light')
    expect(document.documentElement.classList.contains('dark')).toBe(false)

    store.toggleTheme()
    expect(store.mode).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
  })
})

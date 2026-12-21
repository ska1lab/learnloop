import type { TabBar } from '@uni-helper/vite-plugin-uni-pages'

export type NativeTabBarItem = TabBar['list'][number] & {
  pagePath: `/${string}` | string
}

export type CustomTabBarItemBadge = number | 'dot'

export interface CustomTabBarItem {
  text: string
  pagePath: `/${string}` | string
  iconType: 'unocss' | 'uiLib' | 'iconfont' | 'image'
  icon: string
  iconActive?: string
  badge?: CustomTabBarItemBadge
  isBulge?: boolean
}

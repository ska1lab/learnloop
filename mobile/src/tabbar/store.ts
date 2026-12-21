import type { CustomTabBarItem, CustomTabBarItemBadge } from './types'
import { computed, reactive, ref } from 'vue'
import { HOME_PAGE } from '@/utils'
import { tabbarList as _tabbarList, selectedTabbarStrategy, TABBAR_STRATEGY_MAP } from './config'

const TABBAR_PATH_STORAGE_KEY = 'learnloop-mobile-tabbar-path'

const baseTabbarList = reactive<CustomTabBarItem[]>(_tabbarList.map(item => ({
  ...item,
  pagePath: item.pagePath.startsWith('/') ? item.pagePath : `/${item.pagePath}`,
})))

const tabbarList = computed(() => baseTabbarList)

export function normalizeRoutePath(path?: string) {
  if (!path) {
    return ''
  }
  const cleanPath = path.split('?')[0]
  return cleanPath.startsWith('/') ? cleanPath : `/${cleanPath}`
}

function resolveTabbarPath(path?: string) {
  const normalized = normalizeRoutePath(path)
  return normalized === '/' ? HOME_PAGE : normalized
}

function findTabbarItemByPath(path?: string) {
  const resolved = resolveTabbarPath(path)
  return resolved ? baseTabbarList.find(item => item.pagePath === resolved) : undefined
}

export function isPageTabbar(path: string) {
  if (selectedTabbarStrategy === TABBAR_STRATEGY_MAP.NO_TABBAR) {
    return false
  }
  return Boolean(findTabbarItemByPath(path))
}

function getCurrentPagePath() {
  const pages = getCurrentPages()
  const currentPage = pages[pages.length - 1]
  return normalizeRoutePath(currentPage?.route)
}

function findTabbarIndexByPath(path?: string) {
  const resolved = resolveTabbarPath(path)
  if (!resolved) {
    return -1
  }
  return tabbarList.value.findIndex(item => item.pagePath === resolved)
}

const curPath = ref<string>(normalizeRoutePath(uni.getStorageSync(TABBAR_PATH_STORAGE_KEY)) || HOME_PAGE)
const prevPath = ref<string>(curPath.value)

const tabbarStore = reactive({
  get curIdx() {
    return findTabbarIndexByPath(curPath.value)
  },
  set curIdx(idx: number) {
    this.setCurIdx(idx)
  },
  get prevIdx() {
    return findTabbarIndexByPath(prevPath.value)
  },
  setCurPath(path: string) {
    const resolved = resolveTabbarPath(path)
    prevPath.value = curPath.value
    curPath.value = resolved
    uni.setStorageSync(TABBAR_PATH_STORAGE_KEY, resolved)
  },
  setCurIdx(idx: number) {
    this.setCurPath(tabbarList.value[idx]?.pagePath || '')
  },
  setTabbarItemBadge(idx: number, badge: CustomTabBarItemBadge) {
    const list = tabbarList.value
    if (list[idx]) {
      list[idx].badge = badge
    }
  },
  setAutoCurIdx(path: string) {
    if (!findTabbarItemByPath(path)) {
      return
    }
    this.setCurPath(path)
  },
  syncCurIdxByCurrentPage() {
    const currentPath = getCurrentPagePath()
    if (currentPath) {
      this.setAutoCurIdx(currentPath)
    }
  },
  syncCurIdxByCurrentPageAsync() {
    setTimeout(() => {
      this.syncCurIdxByCurrentPage()
    }, 0)
  },
  isCurrentRouteTabbarItem(index: number) {
    const item = tabbarList.value[index]
    if (!item) {
      return false
    }
    return findTabbarIndexByPath(getCurrentPagePath()) === index
  },
  restorePrevIdx() {
    if (prevPath.value === curPath.value) {
      return
    }
    this.setCurPath(prevPath.value)
  },
})

export { tabbarList, tabbarStore }

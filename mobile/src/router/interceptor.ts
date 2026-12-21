import { useAuthStore } from '@/store/auth'
import { tabbarStore } from '@/tabbar/store'
import { getLastPage, parseUrlToObj } from '@/utils'
import { LOGIN_PAGE } from '@/utils/toLoginPage'

const PUBLIC_PATHS = new Set<string>([LOGIN_PAGE])

export const navigateToInterceptor = {
  invoke({ url }: { url: string }) {
    if (!url) {
      return
    }
    let { path } = parseUrlToObj(url)

    if (!path.startsWith('/')) {
      const currentPath = getLastPage()?.route || ''
      const normalizedCurrentPath = currentPath.startsWith('/') ? currentPath : `/${currentPath}`
      const baseDir = normalizedCurrentPath.substring(0, normalizedCurrentPath.lastIndexOf('/'))
      path = `${baseDir}/${path}`
    }

    const authStore = useAuthStore()
    if (!PUBLIC_PATHS.has(path) && !authStore.isAuthenticated) {
      uni.reLaunch({ url: LOGIN_PAGE })
      return false
    }

    tabbarStore.setAutoCurIdx(path)
  },
}

export const routeInterceptor = {
  install() {
    uni.addInterceptor('navigateTo', navigateToInterceptor)
    uni.addInterceptor('reLaunch', navigateToInterceptor)
    uni.addInterceptor('redirectTo', navigateToInterceptor)
    uni.addInterceptor('switchTab', navigateToInterceptor)
  },
}

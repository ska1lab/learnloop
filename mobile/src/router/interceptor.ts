import { useAuthStore } from '@/store/auth'
import { tabbarStore } from '@/tabbar/store'
import { getLastPage, parseUrlToObj } from '@/utils'
import { LOGIN_PAGE } from '@/utils/toLoginPage'

const PUBLIC_PATHS = new Set<string>([LOGIN_PAGE])
let pendingRestoreRedirect = false
let pendingTargetUrl = ''

function normalizeTarget(url: string): { path: string, fullUrl: string } {
  const { path: rawPath } = parseUrlToObj(url)
  const queryIndex = url.indexOf('?')
  const querySuffix = queryIndex >= 0 ? url.slice(queryIndex) : ''

  let path = rawPath
  if (!path.startsWith('/')) {
    const currentPath = getLastPage()?.route || ''
    const normalizedCurrentPath = currentPath.startsWith('/') ? currentPath : `/${currentPath}`
    const baseDir = normalizedCurrentPath.substring(0, normalizedCurrentPath.lastIndexOf('/'))
    path = `${baseDir}/${path}`
  }

  return {
    path,
    fullUrl: `${path}${querySuffix}`,
  }
}

export const navigateToInterceptor = {
  invoke({ url }: { url: string }) {
    if (!url) {
      return
    }
    const { path, fullUrl } = normalizeTarget(url)

    if (PUBLIC_PATHS.has(path)) {
      tabbarStore.setAutoCurIdx(path)
      return
    }

    const authStore = useAuthStore()
    if (authStore.isAuthenticated) {
      tabbarStore.setAutoCurIdx(path)
      return
    }

    if (authStore.authStatus === 'initializing') {
      pendingTargetUrl = fullUrl
      if (!pendingRestoreRedirect) {
        pendingRestoreRedirect = true
        void authStore.restoreSession().then((status) => {
          const targetUrl = pendingTargetUrl
          pendingTargetUrl = ''
          pendingRestoreRedirect = false

          if (status === 'authenticated' && targetUrl) {
            uni.reLaunch({ url: targetUrl })
            return
          }
          if (status === 'error') {
            if (targetUrl) {
              authStore.setPendingRestoreTarget(targetUrl)
            }
            uni.showToast({
              icon: 'none',
              title: authStore.restoreError || '会话恢复失败，请检查网络后重试',
            })
            uni.reLaunch({ url: LOGIN_PAGE })
            return
          }
          uni.reLaunch({ url: LOGIN_PAGE })
        })
      }
      return false
    }

    if (authStore.authStatus === 'error') {
      authStore.setPendingRestoreTarget(fullUrl)
      uni.showToast({
        icon: 'none',
        title: authStore.restoreError || '会话恢复失败，请检查网络后重试',
      })
      uni.reLaunch({ url: LOGIN_PAGE })
      return false
    }

    uni.reLaunch({ url: LOGIN_PAGE })
    return false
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

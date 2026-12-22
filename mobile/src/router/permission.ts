import { useAuthStore } from '@/store/auth'
import { tabbarStore } from '@/tabbar/store'
import { LOGIN_PAGE } from '@/utils/toLoginPage'

const PUBLIC_PATHS = new Set<string>([LOGIN_PAGE])
const installedRouters = new WeakSet<object>()

export const permission = {
  install(router: any) {
    if (!router || (typeof router === 'object' && installedRouters.has(router))) {
      return
    }
    if (typeof router === 'object') {
      installedRouters.add(router)
    }

    router.beforeEach(async (to: { path: string, fullPath?: string }, _from: unknown, next: (target?: any) => void) => {
      const path = to.path
      const authStore = useAuthStore()

      if (PUBLIC_PATHS.has(path)) {
        tabbarStore.setAutoCurIdx(path)
        next()
        return
      }

      if (authStore.isAuthenticated) {
        tabbarStore.setAutoCurIdx(path)
        next()
        return
      }

      // H5 冷启动初始化期间等待单飞会话恢复，避免误踢有效用户回登录页
      if (authStore.authStatus === 'initializing') {
        const status = await authStore.restoreSession()
        if (status === 'authenticated') {
          tabbarStore.setAutoCurIdx(path)
          next()
          return
        }
        if (status === 'error') {
          authStore.setPendingRestoreTarget(to.fullPath || path)
          uni.showToast({
            icon: 'none',
            title: authStore.restoreError || '会话恢复失败，请检查网络后重试',
          })
          next(LOGIN_PAGE)
          return
        }
        next(LOGIN_PAGE)
        return
      }

      if (authStore.authStatus === 'error') {
        authStore.setPendingRestoreTarget(to.fullPath || path)
        uni.showToast({
          icon: 'none',
          title: authStore.restoreError || '会话恢复失败，请检查网络后重试',
        })
        next(LOGIN_PAGE)
        return
      }

      next(LOGIN_PAGE)
    })
  },
}

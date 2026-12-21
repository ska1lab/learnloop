import { useAuthStore } from '@/store/auth'
import { tabbarStore } from '@/tabbar/store'
import { LOGIN_PAGE } from '@/utils/toLoginPage'

const PUBLIC_PATHS = new Set<string>([LOGIN_PAGE])

export const permission = {
  install(router: any) {
    router.beforeEach((to: { path: string }, _from: unknown, next: (path?: string) => void) => {
      const path = to.path
      const authStore = useAuthStore()

      if (!PUBLIC_PATHS.has(path) && !authStore.isAuthenticated) {
        next(LOGIN_PAGE)
        return
      }

      tabbarStore.setAutoCurIdx(path)
      next()
    })
  },
}

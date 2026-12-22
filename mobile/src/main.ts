import { createSSRApp } from 'vue'
import App from './App.vue'
import { setMobileRefreshHandler } from './http/http'
import { requestInterceptor } from './http/interceptor'
import { routeInterceptor } from './router/interceptor'

import store from './store'
import { useAuthStore } from './store/auth'
import '@/style/index.scss'
import 'virtual:uno.css'

export function createApp() {
  const app = createSSRApp(App)
  app.use(store)
  app.use(routeInterceptor)
  app.use(requestInterceptor)

  const authStore = useAuthStore()
  setMobileRefreshHandler(() => authStore.refreshSession())
  // #ifdef H5
  if (!authStore.isDevAuthEnabled && authStore.authStatus === 'initializing') {
    void authStore.restoreSession()
  }
  // #endif

  return {
    app,
  }
}

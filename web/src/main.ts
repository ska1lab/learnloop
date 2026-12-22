import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { router } from './router'
import { useAuthStore } from './stores/auth'
import { useThemeStore } from './stores/theme'
import { setAccessTokenProvider, setUnauthorizedHandler } from './utils/request'
import { sanitizeRedirectPath } from './utils/session'
import './assets/main.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)

const themeStore = useThemeStore()
themeStore.init()

const authStore = useAuthStore()
setAccessTokenProvider(() => authStore.accessToken)
setUnauthorizedHandler(({ accessToken }) => {
  if (!authStore.invalidateSession(accessToken)) {
    return
  }
  const current = router.currentRoute.value
  if (current.name !== 'login') {
    void router.replace({
      name: 'login',
      query: { redirect: sanitizeRedirectPath(current.fullPath) },
    })
  }
})

app.mount('#app')

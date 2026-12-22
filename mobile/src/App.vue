<script setup lang="ts">
import { onAppShow, onHide, onLaunch } from '@dcloudio/uni-app'
import { getCurrentInstance, onMounted, onUnmounted } from 'vue'
import { navigateToInterceptor } from '@/router/interceptor'
import { permission } from '@/router/permission'
import { tabbarStore } from '@/tabbar/store'

const { proxy } = (getCurrentInstance() || {}) as any
const router = proxy?.$router

if (router) {
  permission.install(router)
}

onLaunch(() => {})

onAppShow((options) => {
  if (options?.path) {
    const queryEntries = options.query && typeof options.query === 'object'
      ? Object.entries(options.query)
          .filter(([, value]) => value !== undefined && value !== null)
          .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
      : []
    const suffix = queryEntries.length > 0 ? `?${queryEntries.join('&')}` : ''
    navigateToInterceptor.invoke({ url: `/${options.path}${suffix}` })
  }
})

onHide(() => {})

// #ifdef H5
function syncTabbarWhenPageVisible() {
  if (document.visibilityState === 'visible') {
    tabbarStore.syncCurIdxByCurrentPageAsync()
  }
}

onMounted(() => {
  document.addEventListener('visibilitychange', syncTabbarWhenPageVisible)
  window.addEventListener('pageshow', syncTabbarWhenPageVisible)
})

onUnmounted(() => {
  document.removeEventListener('visibilitychange', syncTabbarWhenPageVisible)
  window.removeEventListener('pageshow', syncTabbarWhenPageVisible)
})
// #endif
</script>

<style lang="scss">
</style>

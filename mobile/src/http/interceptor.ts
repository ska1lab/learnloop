import type { CustomRequestOptions } from '@/http/types'
import { useAuthStore } from '@/store/auth'
import { stringifyQuery } from './tools/queryString'

const httpInterceptor = {
  invoke(options: CustomRequestOptions) {
    if (options.query) {
      const queryStr = stringifyQuery(options.query)
      if (queryStr) {
        options.url += options.url.includes('?') ? `&${queryStr}` : `?${queryStr}`
      }
    }

    if (!options.url.startsWith('http')) {
      const baseUrl = (import.meta.env.VITE_SERVER_BASEURL || '').replace(/\/$/, '')
      const proxyPrefix = import.meta.env.VITE_APP_PROXY_PREFIX || '/api'
      const normalizedUrl = options.url.startsWith('/') ? options.url : `/${options.url}`

      // #ifdef H5
      const proxyEnabled = import.meta.env.VITE_APP_PROXY_ENABLE === 'true'
      if (proxyEnabled) {
        // 避免 /api + /api/health 重复拼接
        options.url = normalizedUrl.startsWith(proxyPrefix)
          ? normalizedUrl
          : `${proxyPrefix}${normalizedUrl}`
      }
      else {
        options.url = `${baseUrl}${normalizedUrl}`
      }
      // #endif

      // #ifndef H5
      options.url = `${baseUrl}${normalizedUrl}`
      // #endif
    }

    options.timeout = options.timeout ?? 15000
    options.header = {
      'Content-Type': 'application/json',
      ...options.header,
    }

    const authStore = useAuthStore()
    if (!options.header.Authorization && authStore.accessToken) {
      options.header.Authorization = `Bearer ${authStore.accessToken}`
    }

    return options
  },
}

export const requestInterceptor = {
  install() {
    uni.addInterceptor('request', httpInterceptor)
    uni.addInterceptor('uploadFile', httpInterceptor)
  },
}

import type { CustomRequestOptions } from '@/http/types'
import { useAuthStore } from '@/store/auth'
import { stringifyQuery } from './tools/queryString'

function extractBearerToken(header?: Record<string, any>): string {
  if (!header) {
    return ''
  }
  const rawAuth = header.Authorization ?? header.authorization
  return typeof rawAuth === 'string'
    ? rawAuth.replace(/^Bearer\s+/i, '').trim()
    : ''
}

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
    // 克隆 header，避免污染调用方共享对象（例如 api/auth.ts 中的 COOKIE_HEADERS）
    const clonedHeader: Record<string, any> = {
      ...(options.uploadFile ? {} : { 'Content-Type': 'application/json' }),
      ...(options.header as Record<string, any> | undefined),
    }
    options.header = clonedHeader

    const authStore = useAuthStore()
    const existingAuth = clonedHeader.Authorization ?? clonedHeader.authorization
    if (!existingAuth && authStore.accessToken) {
      clonedHeader.Authorization = `Bearer ${authStore.accessToken}`
    }

    // 记录请求实际发出的令牌快照，供延迟 401 / 100001 归属校验使用
    const dispatchedToken = extractBearerToken(clonedHeader)
    options._dispatchedToken = dispatchedToken
    options._onDispatchedToken?.(dispatchedToken)

    return options
  },
}

export const requestInterceptor = {
  install() {
    uni.addInterceptor('request', httpInterceptor)
    uni.addInterceptor('uploadFile', httpInterceptor)
  },
}

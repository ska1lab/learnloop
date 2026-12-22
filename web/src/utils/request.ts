import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios'
import type { CommonResult } from '@/types/api'
import { readStoredSession } from '@/utils/session'

export interface UnauthorizedContext {
  accessToken?: string
}

type AccessTokenProvider = () => string
type UnauthorizedHandler = (context: UnauthorizedContext) => void

let accessTokenProvider: AccessTokenProvider | null = null
let unauthorizedHandler: UnauthorizedHandler | null = null

export function setAccessTokenProvider(provider: AccessTokenProvider | null) {
  accessTokenProvider = provider
}

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null) {
  unauthorizedHandler = handler
}

export class ApiError extends Error {
  readonly code: number

  constructor(code: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

const rawClient: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '',
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json',
  },
})

function resolveAccessToken(): string {
  if (accessTokenProvider) {
    return accessTokenProvider().trim()
  }
  return readStoredSession()?.accessToken ?? ''
}

function extractBearerToken(config?: InternalAxiosRequestConfig): string | undefined {
  const header = config?.headers?.Authorization
  if (typeof header !== 'string') {
    return undefined
  }
  const match = /^Bearer\s+(.+)$/i.exec(header.trim())
  return match?.[1]?.trim() || undefined
}

rawClient.interceptors.request.use((config) => {
  const token = resolveAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  } else {
    delete config.headers.Authorization
  }
  return config
})

function notifyUnauthorized(config?: InternalAxiosRequestConfig) {
  if (!unauthorizedHandler) {
    return
  }
  unauthorizedHandler({ accessToken: extractBearerToken(config) })
}

rawClient.interceptors.response.use(
  (response) => {
    const payload = response.data as CommonResult<unknown> | undefined
    if (!payload || typeof payload.code !== 'number') {
      throw new ApiError(500, '服务返回格式不符合统一契约')
    }

    if (payload.code === 0) {
      return response
    }

    if (payload.code === 401) {
      notifyUnauthorized(response.config)
    }

    throw new ApiError(payload.code, payload.msg || '请求失败，请稍后重试')
  },
  (error: AxiosError<CommonResult<unknown>>) => {
    const status = error.response?.status
    const body = error.response?.data

    if (status === 401 || body?.code === 401) {
      notifyUnauthorized(error.config)
      throw new ApiError(401, body?.msg || '账号未登录或登录已过期')
    }

    if (body?.msg) {
      throw new ApiError(body.code ?? status ?? 500, body.msg)
    }

    if (error.code === 'ECONNABORTED') {
      throw new ApiError(408, '请求超时，请检查后端服务状态')
    }

    if (!error.response) {
      throw new ApiError(0, '无法连接后端服务，请确认服务已启动（默认端口 8080）')
    }

    throw new ApiError(status ?? 500, `请求失败（HTTP ${status}）`)
  },
)

/**
 * 发起请求并直接解包 CommonResult.data
 */
export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  const response = await rawClient.request<CommonResult<T>>(config)
  return response.data.data
}

/**
 * 发起请求并保留完整 CommonResult（适用于健康检查等需要读取 code/msg 的场景）
 */
export async function requestRaw<T>(config: AxiosRequestConfig): Promise<CommonResult<T>> {
  const response = await rawClient.request<CommonResult<T>>(config)
  return response.data
}

export default rawClient

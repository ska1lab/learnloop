/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 后端 API 基础地址；留空时走 Vite 开发代理 /api -> http://127.0.0.1:8080 */
  readonly VITE_API_BASE_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

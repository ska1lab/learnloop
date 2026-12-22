/// <reference types="vite/client" />

interface ImportMetaEnv {
  /**
   * 仅开发环境（import.meta.env.DEV === true）且显式为 "true" 时启用本地占位预览登录。
   * 生产构建及任何其他取值均默认关闭。
   */
  readonly VITE_ENABLE_DEV_AUTH?: string
  /** 后端 API 基础地址；留空时走 Vite 开发代理 /api -> http://127.0.0.1:8080 */
  readonly VITE_API_BASE_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

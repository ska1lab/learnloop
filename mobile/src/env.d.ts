/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_APP_TITLE: string
  readonly VITE_APP_PORT: string
  readonly VITE_UNI_APPID: string
  readonly VITE_WX_APPID: string
  readonly VITE_APP_PUBLIC_BASE: string
  readonly VITE_APP_ROUTER_MODE: string
  readonly VITE_SERVER_BASEURL: string
  readonly VITE_APP_PROXY_ENABLE: string
  readonly VITE_APP_PROXY_PREFIX: string
  readonly VITE_API_PROXY_TARGET: string
  readonly VITE_ENABLE_DEV_AUTH: string
  readonly VITE_DELETE_CONSOLE: string
  readonly VITE_SHOW_SOURCEMAP: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

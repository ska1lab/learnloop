import { cpSync, createReadStream, existsSync, statSync } from 'node:fs'
import path from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'
import Uni from '@uni-helper/plugin-uni'
import { isMpWeixin } from '@uni-helper/uni-env'
import UniComponents from '@uni-helper/vite-plugin-uni-components'
import UniLayouts from '@uni-helper/vite-plugin-uni-layouts'
import UniManifest from '@uni-helper/vite-plugin-uni-manifest'
import UniPages from '@uni-helper/vite-plugin-uni-pages'
import UniPlatform from '@uni-helper/vite-plugin-uni-platform'
import UniOptimization from '@uni-ku/bundle-optimizer'
import UniKuRoot from '@uni-ku/root'
import dayjs from 'dayjs'
import UnoCSS from 'unocss/vite'
import AutoImport from 'unplugin-auto-import/vite'
import { defineConfig, loadEnv } from 'vite'
import type { Plugin } from 'vite'
import ViteRestart from 'vite-plugin-restart'
import { defineTypesPlugin } from 'vite-plugin-define-types-dts'
import { pdfjsAssetContentType } from './src/utils/pdfjsAssets'

const PDFJS_ASSET_DIRS = ['cmaps', 'standard_fonts', 'wasm', 'iccs'] as const
const PDFJS_VENDOR_PREFIX = '/vendor/pdfjs/'

/**
 * H5 本地提供 PDF.js 的 CMap、标准字体、WASM 与 ICC 资源：
 * 开发期由中间件从 node_modules 读取，构建期复制到产物 /vendor/pdfjs/，不引用外部 CDN。
 */
function pdfjsLocalAssetsPlugin(): Plugin {
  const pdfjsRoot = fileURLToPath(new URL('./node_modules/pdfjs-dist', import.meta.url))
  let outDir = ''

  return {
    name: 'learnloop-pdfjs-local-assets',
    configResolved(config) {
      outDir = path.resolve(config.root, config.build.outDir)
    },
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const url = req.url?.split('?')[0] ?? ''
        if (!url.startsWith(PDFJS_VENDOR_PREFIX)) {
          next()
          return
        }
        let relative: string
        try {
          relative = decodeURIComponent(url.slice(PDFJS_VENDOR_PREFIX.length))
        }
        catch {
          next()
          return
        }
        const filePath = path.normalize(path.join(pdfjsRoot, relative))
        const allowed = PDFJS_ASSET_DIRS.some(
          dir =>
            filePath === path.join(pdfjsRoot, dir)
            || filePath.startsWith(path.join(pdfjsRoot, dir) + path.sep),
        )
        if (!allowed || !existsSync(filePath)) {
          next()
          return
        }
        const stat = statSync(filePath)
        if (!stat.isFile()) {
          next()
          return
        }
        res.statusCode = 200
        res.setHeader('Content-Type', pdfjsAssetContentType(filePath))
        res.setHeader('Content-Length', String(stat.size))
        res.setHeader('Cache-Control', 'public, max-age=31536000, immutable')
        createReadStream(filePath).pipe(res)
      })
    },
    closeBundle() {
      if (!outDir)
        return
      for (const dir of PDFJS_ASSET_DIRS) {
        const source = path.join(pdfjsRoot, dir)
        if (!existsSync(source))
          continue
        cpSync(source, path.join(outDir, 'vendor', 'pdfjs', dir), { recursive: true })
      }
    },
  }
}

export default defineConfig(({ mode }) => {
  const { UNI_PLATFORM } = process.env
  const envDir = path.resolve(process.cwd(), 'env')
  const env = loadEnv(mode, envDir)
  const {
    VITE_APP_PORT = '9000',
    VITE_APP_TITLE = 'LearnLoop 学习端',
    VITE_DELETE_CONSOLE = 'false',
    VITE_APP_PUBLIC_BASE = '/',
    VITE_APP_PROXY_ENABLE = 'true',
    VITE_APP_PROXY_PREFIX = '/api',
    VITE_API_PROXY_TARGET = 'http://127.0.0.1:8080',
  } = env

  const proxyEnabled = VITE_APP_PROXY_ENABLE === 'true'

  return defineConfig({
    envDir: './env',
    base: VITE_APP_PUBLIC_BASE,
    plugins: [
      UniLayouts({
        dts: 'src/types/uni-layouts.d.ts',
      }),
      UniPlatform(),
      UniManifest(),
      UniComponents({
        extensions: ['vue'],
        deep: true,
        directoryAsNamespace: false,
        dts: 'src/types/components.d.ts',
      }),
      UniPages({
        exclude: ['**/components/**/**.*', '**/sections/**/**.*'],
        subPackages: [],
        dts: 'src/types/uni-pages.d.ts',
      }),
      UniOptimization({
        enable: isMpWeixin,
        dts: {
          base: 'src/types',
        },
        logger: false,
      }),
      UniKuRoot({
        excludePages: ['**/components/**/**.*', '**/sections/**/**.*'],
      }),
      Uni(),
      {
        name: 'fix-vite-plugin-vue',
        configResolved(config) {
          const plugin = config.plugins.find(p => p.name === 'vite:vue')
          if (plugin && plugin.api && plugin.api.options) {
            plugin.api.options.devToolsEnabled = false
          }
        },
      },
      UnoCSS(),
      AutoImport({
        imports: ['vue', 'uni-app'],
        dts: 'src/types/auto-import.d.ts',
        dirs: ['src/hooks'],
        vueTemplate: true,
      }),
      ViteRestart({
        restart: ['vite.config.ts'],
      }),
      UNI_PLATFORM === 'h5' && pdfjsLocalAssetsPlugin(),
      UNI_PLATFORM === 'h5' && {
        name: 'html-transform',
        transformIndexHtml(html) {
          return html
            .replace('%BUILD_TIME%', dayjs().format('YYYY-MM-DD HH:mm:ss'))
            .replace('%VITE_APP_TITLE%', VITE_APP_TITLE)
        },
      },
      defineTypesPlugin({
        outputPath: 'src/types/auto-vite-define-types.d.ts',
      }),
    ],
    define: {
      __VITE_APP_PROXY__: proxyEnabled,
    },
    resolve: {
      alias: {
        '@': path.join(process.cwd(), './src'),
      },
    },
    server: {
      host: '0.0.0.0',
      hmr: true,
      port: Number.parseInt(VITE_APP_PORT, 10),
      // 保留 /api 前缀转发至后端（后端路径为 /api/health、/api/mobile/**）
      proxy: proxyEnabled
        ? {
            [VITE_APP_PROXY_PREFIX]: {
              target: VITE_API_PROXY_TARGET,
              changeOrigin: true,
            },
          }
        : undefined,
    },
    esbuild: {
      drop: VITE_DELETE_CONSOLE === 'true' ? ['console', 'debugger'] : [],
    },
    build: {
      sourcemap: false,
      target: 'es6',
      minify: mode === 'development' ? false : 'esbuild',
    },
  })
})

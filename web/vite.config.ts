import { createReadStream, cpSync, existsSync, statSync } from 'node:fs'
import { join, normalize, resolve, sep } from 'node:path'
import { fileURLToPath, URL } from 'node:url'
import { defineConfig, type Plugin } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

const PDFJS_ASSET_DIRS = ['cmaps', 'standard_fonts', 'wasm', 'iccs'] as const
const PDFJS_VENDOR_PREFIX = '/vendor/pdfjs/'

/**
 * 本地提供 PDF.js 的 CMap、标准字体、WASM 与 ICC 资源：
 * 开发期由中间件从 node_modules 读取，构建期复制到产物 /vendor/pdfjs/，不引用外部 CDN。
 */
function pdfjsLocalAssetsPlugin(): Plugin {
  const pdfjsRoot = fileURLToPath(new URL('./node_modules/pdfjs-dist', import.meta.url))
  let outDir = ''

  return {
    name: 'learnloop-pdfjs-local-assets',
    configResolved(config) {
      outDir = resolve(config.root, config.build.outDir)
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
        } catch {
          next()
          return
        }
        const filePath = normalize(join(pdfjsRoot, relative))
        const allowed = PDFJS_ASSET_DIRS.some(
          (dir) =>
            filePath === join(pdfjsRoot, dir) || filePath.startsWith(join(pdfjsRoot, dir) + sep),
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
        const ext = filePath.slice(filePath.lastIndexOf('.')).toLowerCase()
        const contentType =
          ext === '.wasm'
            ? 'application/wasm'
            : ext === '.icc'
              ? 'application/octet-stream'
              : ext === '.js' || ext === '.mjs'
                ? 'text/javascript; charset=utf-8'
                : ext === '.bcmap'
                  ? 'application/octet-stream'
                  : 'application/octet-stream'
        res.statusCode = 200
        res.setHeader('Content-Type', contentType)
        res.setHeader('Content-Length', String(stat.size))
        res.setHeader('Cache-Control', 'public, max-age=31536000, immutable')
        createReadStream(filePath).pipe(res)
      })
    },
    closeBundle() {
      if (!outDir) return
      for (const dir of PDFJS_ASSET_DIRS) {
        const source = join(pdfjsRoot, dir)
        if (!existsSync(source)) continue
        cpSync(source, join(outDir, 'vendor', 'pdfjs', dir), { recursive: true })
      }
    },
  }
}

export default defineConfig({
  plugins: [vue(), tailwindcss(), pdfjsLocalAssetsPlugin()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    host: '::',
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
})

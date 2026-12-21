import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadEnv } from 'vite'

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)

const envDir = path.resolve(__dirname, '../env')
const env = loadEnv('production', envDir)

const VITE_APP_PUBLIC_BASE = env.VITE_APP_PUBLIC_BASE || '/'
const VITE_APP_ROUTER_MODE = env.VITE_APP_ROUTER_MODE || 'hash'

const manifest = {
  name: 'LearnLoop 学习端',
  h5: {
    title: 'LearnLoop 学习端',
    router: {
      mode: VITE_APP_ROUTER_MODE,
      base: VITE_APP_PUBLIC_BASE,
    },
  },
}

const pages = {
  globalStyle: {
    navigationStyle: 'default',
    navigationBarTitleText: 'LearnLoop 学习端',
    navigationBarBackgroundColor: '#F7F8F6',
    navigationBarTextStyle: 'black',
    backgroundColor: '#F7F8F6',
  },
  easycom: {
    autoscan: true,
    custom: {
      '^wd-(.*)': '@wot-ui/ui/components/wd-$1/wd-$1.vue',
    },
  },
  pages: [
    {
      path: 'pages/index/index',
      type: 'home',
      style: {
        navigationStyle: 'custom',
        navigationBarTitleText: '首页',
      },
    },
    {
      path: 'pages/login/index',
      type: 'page',
      style: {
        navigationStyle: 'custom',
        navigationBarTitleText: '登录',
      },
    },
  ],
  subPackages: [],
}

const manifestPath = path.resolve(__dirname, '../src/manifest.json')
const pagesPath = path.resolve(__dirname, '../src/pages.json')
const srcDir = path.resolve(__dirname, '../src')

if (!fs.existsSync(srcDir)) {
  fs.mkdirSync(srcDir, { recursive: true })
}

const MIN_SIZE = '{ }'.length

if (!fs.existsSync(manifestPath) || fs.statSync(manifestPath).size <= MIN_SIZE) {
  fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2))
}

if (!fs.existsSync(pagesPath) || fs.statSync(pagesPath).size <= MIN_SIZE) {
  fs.writeFileSync(pagesPath, JSON.stringify(pages, null, 2))
}

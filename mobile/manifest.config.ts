import path from 'node:path'
import process from 'node:process'
import { defineManifestConfig } from '@uni-helper/vite-plugin-uni-manifest'
import { loadEnv } from 'vite'

function getMode() {
  const args = process.argv.slice(2)
  const modeFlagIndex = args.findIndex(arg => arg === '--mode')
  return modeFlagIndex !== -1 ? args[modeFlagIndex + 1] : args[0] === 'build' ? 'production' : 'development'
}

const env = loadEnv(getMode(), path.resolve(process.cwd(), 'env'))
const {
  VITE_APP_TITLE = 'LearnLoop 学习端',
  VITE_UNI_APPID = '',
  VITE_WX_APPID = '',
  VITE_APP_PUBLIC_BASE = '/',
  VITE_APP_ROUTER_MODE = 'hash',
} = env

export default defineManifestConfig({
  'name': VITE_APP_TITLE,
  'appid': VITE_UNI_APPID,
  'description': 'LearnLoop 课程智能教学辅助平台学生端',
  'versionName': '0.1.0',
  'versionCode': '100',
  'transformPx': false,
  'locale': 'zh-Hans',
  'h5': {
    title: VITE_APP_TITLE,
    router: {
      mode: VITE_APP_ROUTER_MODE as 'history' | 'hash',
      base: VITE_APP_PUBLIC_BASE,
    },
  },
  'app-plus': {
    usingComponents: true,
    nvueStyleCompiler: 'uni-app',
    compilerVersion: 3,
    compatible: {
      ignoreVersion: true,
    },
    splashscreen: {
      alwaysShowBeforeRender: true,
      waiting: true,
      autoclose: true,
      delay: 0,
    },
    modules: {},
    distribute: {
      android: {
        minSdkVersion: 21,
        targetSdkVersion: 30,
        abiFilters: ['armeabi-v7a', 'arm64-v8a'],
      },
      ios: {},
      sdkConfigs: {},
    },
  },
  'mp-weixin': {
    appid: VITE_WX_APPID,
    setting: {
      urlCheck: false,
      es6: true,
      minified: true,
    },
    optimization: {
      subPackages: true,
    },
    mergeVirtualHostAttributes: true,
    usingComponents: true,
  },
  'uniStatistics': {
    enable: false,
  },
  'vueVersion': '3',
})

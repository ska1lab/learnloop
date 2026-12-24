import type { Preset } from 'unocss'
import { presetUni } from '@uni-helper/unocss-preset-uni'
import { presetLegacyCompat } from '@unocss/preset-legacy-compat'
import {
  defineConfig,
  presetIcons,
  transformerDirectives,
  transformerVariantGroup,
} from 'unocss'

export default defineConfig({
  presets: [
    presetUni({
      attributify: false,
    }),
    presetIcons({
      scale: 1.2,
      warn: true,
      extraProperties: {
        'display': 'inline-block',
        'vertical-align': 'middle',
      },
    }),
    presetLegacyCompat({
      commaStyleColorFunction: true,
      legacyColorSpace: true,
    }) as Preset,
  ],
  transformers: [
    transformerDirectives(),
    transformerVariantGroup(),
  ],
  shortcuts: [
    {
      center: 'flex justify-center items-center',
    },
  ],
  safelist: [
    'i-carbon-home',
    'i-carbon-book',
    'i-carbon-chat',
    'i-carbon-user',
    'i-carbon-locked',
    'i-carbon-view',
    'i-carbon-view-off',
    'i-carbon-checkmark-outline',
    'i-carbon-warning-alt',
    'i-carbon-renew',
    'i-carbon-logout',
    'i-carbon-document',
    'i-carbon-task',
    'i-carbon-chart-line',
  ],
  rules: [
    [
      'p-safe',
      {
        padding:
          'env(safe-area-inset-top) env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left)',
      },
    ],
    ['pt-safe', { 'padding-top': 'env(safe-area-inset-top)' }],
    ['pb-safe', { 'padding-bottom': 'env(safe-area-inset-bottom)' }],
  ],
  theme: {
    colors: {
      'primary': 'var(--wot-color-theme, #1F5E5B)',
      'primary-soft': '#4DA89F',
      'accent': '#E4EEEB',
      'surface': '#FFFFFF',
      'canvas': '#F7F8F6',
      'ink': '#17211F',
      'muted': '#5A6663',
      'line': '#DCE3E0',
      'danger': '#B43E32',
    },
    fontSize: {
      '2xs': ['20rpx', '28rpx'],
      '3xs': ['18rpx', '26rpx'],
    },
  },
})

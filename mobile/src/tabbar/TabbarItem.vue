<script setup lang="ts">
import type { CustomTabBarItem } from './types'

defineProps<{
  item: CustomTabBarItem
  index: number
  active?: boolean
}>()
</script>

<template>
  <view class="relative flex flex-col items-center justify-center">
    <view
      v-if="item.iconType === 'unocss' || item.iconType === 'iconfont'"
      class="text-20px"
      :class="item.icon"
    />
    <view class="mt-1 text-11px leading-none" :class="active ? 'font-600' : 'font-400'">
      {{ item.text }}
    </view>
  </view>
</template>

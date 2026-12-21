<script setup lang="ts">
import { customTabbarEnable, needHideNativeTabbar, tabbarCacheEnable } from './config'
import { tabbarList, tabbarStore } from './store'
import TabbarItem from './TabbarItem.vue'

// #ifdef MP-WEIXIN
defineOptions({
  virtualHost: true,
})
// #endif

function handleClick(index: number) {
  if (index === tabbarStore.curIdx && tabbarStore.isCurrentRouteTabbarItem(index)) {
    return
  }
  const list = tabbarList.value
  const target = list[index]
  if (!target) {
    return
  }
  const prevIdx = tabbarStore.curIdx
  tabbarStore.setCurIdx(index)
  const syncAfterNav = () => tabbarStore.syncCurIdxByCurrentPageAsync()
  const restoreOnFail = () => tabbarStore.setCurIdx(prevIdx)

  if (tabbarCacheEnable) {
    uni.switchTab({
      url: target.pagePath,
      success: syncAfterNav,
      fail: restoreOnFail,
    })
  }
  else {
    uni.navigateTo({
      url: target.pagePath,
      success: syncAfterNav,
      fail: restoreOnFail,
    })
  }
}

// #ifndef MP-WEIXIN || MP-ALIPAY
onLoad(() => {
  if (needHideNativeTabbar) {
    uni.hideTabBar({
      fail() {},
    })
  }
})
// #endif

// #ifdef MP-ALIPAY
onMounted(() => {
  if (customTabbarEnable) {
    uni.hideTabBar({
      fail() {},
    })
  }
})
// #endif

const activeColor = 'var(--wot-color-theme, #1F5E5B)'
const inactiveColor = '#5A6663'

function getColorByIndex(index: number) {
  return tabbarStore.curIdx === index ? activeColor : inactiveColor
}
</script>

<template>
  <view v-if="customTabbarEnable" class="ll-tabbar-placeholder pb-safe">
    <view class="ll-tabbar-fixed" @touchmove.stop.prevent>
      <view class="ll-tabbar-inner">
        <view
          v-for="(item, index) in tabbarList"
          :key="item.pagePath"
          class="ll-tabbar-btn"
          :style="{ color: getColorByIndex(index) }"
          @click="handleClick(index)"
        >
          <TabbarItem :item="item" :index="index" :active="tabbarStore.curIdx === index" />
        </view>
      </view>
      <view class="pb-safe" />
    </view>
  </view>
</template>

<style scoped lang="scss">
.ll-tabbar-placeholder {
  height: 56px;
}

.ll-tabbar-fixed {
  position: fixed;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 1000;
  box-sizing: border-box;
  border-top: 1px solid #dce3e0;
  background-color: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(8px);
}

.ll-tabbar-inner {
  display: flex;
  align-items: center;
  height: 56px;
}

.ll-tabbar-btn {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
  transition: opacity 0.15s ease;
}

.ll-tabbar-btn:active {
  opacity: 0.72;
}
</style>

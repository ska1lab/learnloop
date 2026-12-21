<script setup lang="ts">
definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '课程',
  },
})

const plannedItems = [
  '已加入课程列表与课程详情',
  '知识点树与教师发布的学习任务',
  '课程资料浏览与学习进度记录',
]
</script>

<template>
  <view class="ll-page px-4 pb-8 pt-12">
    <view class="mb-5 flex items-center justify-between">
      <view class="text-22px text-[#17211f] font-600">
        课程
      </view>
      <view class="ll-badge ll-badge-muted">
        待开发占位
      </view>
    </view>

    <view class="ll-card mb-4 p-5">
      <view class="mb-3 h-10 w-10 center rounded-12px bg-[#e4eeeb] text-[#1f5e5b]">
        <view class="i-carbon-book text-20px" />
      </view>
      <view class="text-16px text-[#17211f] font-600">
        课程模块尚未接入后端
      </view>
      <view class="mt-1.5 text-13px text-[#5a6663] leading-relaxed">
        后续将对接 <text class="font-500">/api/mobile/course/**</text> 接口，展示学生已加入的课程与任务进度。当前不展示虚假课程数据。
      </view>
    </view>

    <view class="ll-card mb-4 p-4">
      <view class="mb-2.5 text-14px text-[#17211f] font-600">
        规划能力
      </view>
      <view
        v-for="item in plannedItems"
        :key="item"
        class="flex items-center gap-2 border-b border-[#eef2f0] py-2.5 text-13px text-[#17211f] last:border-b-0"
      >
        <view class="i-carbon-task shrink-0 text-16px text-[#4da89f]" />
        <view>{{ item }}</view>
      </view>
    </view>

    <view class="ll-card p-4">
      <view class="text-14px text-[#17211f] font-600">
        课程级隔离约束
      </view>
      <view class="mt-2 text-12px text-[#5a6663] leading-relaxed">
        所有课程、资料与任务查询都将同时校验 RBAC 角色权限与课程成员关系；无法确认成员身份时默认拒绝访问（fail-closed）。
      </view>
    </view>
  </view>
</template>

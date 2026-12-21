<script setup lang="ts">
definePage({
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '答疑',
  },
})

const ragConstraints = [
  '检索前校验用户是否为目标课程成员',
  '按 course_id 与资料权限元数据过滤向量片段',
  '每条回答必须附资料名称、片段内容与位置出处',
  '证据不足或低于阈值时明确拒答，不编造内容',
]
</script>

<template>
  <view class="ll-page px-4 pb-8 pt-12">
    <view class="mb-5 flex items-center justify-between">
      <view class="text-22px text-[#17211f] font-600">
        答疑
      </view>
      <view class="ll-badge ll-badge-muted">
        待开发占位
      </view>
    </view>

    <view class="ll-card mb-4 p-5">
      <view class="mb-3 h-10 w-10 center rounded-12px bg-[#e4eeeb] text-[#1f5e5b]">
        <view class="i-carbon-chat text-20px" />
      </view>
      <view class="text-16px text-[#17211f] font-600">
        课程级 RAG 答疑待接入
      </view>
      <view class="mt-1.5 text-13px text-[#5a6663] leading-relaxed">
        后端 AI 与 pgvector 检索链路就绪后，学生可在此针对具体课程发起可追溯问答，并查看原文引用与拒答提示。
      </view>
    </view>

    <view class="ll-card mb-4 p-4">
      <view class="mb-2.5 text-14px text-[#17211f] font-600">
        RAG 安全与引用规则
      </view>
      <view
        v-for="rule in ragConstraints"
        :key="rule"
        class="flex items-start gap-2 border-b border-[#eef2f0] py-2.5 text-13px text-[#17211f] last:border-b-0"
      >
        <view class="i-carbon-checkmark-outline mt-0.5 shrink-0 text-16px text-[#1f5e5b]" />
        <view class="leading-relaxed">
          {{ rule }}
        </view>
      </view>
    </view>

    <view class="ll-card p-4">
      <view class="text-14px text-[#17211f] font-600">
        StudentAgent 协同说明
      </view>
      <view class="mt-2 text-12px text-[#5a6663] leading-relaxed">
        学生侧智能体（StudentAgent）的工具调用受课程权限约束；涉及学习计划调整等写入动作，必须经过学生确认或修改后才生效。
      </view>
    </view>
  </view>
</template>

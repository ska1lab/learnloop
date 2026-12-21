<script setup lang="ts">
import type { HealthPayload } from '@/api/health'
import { computed, ref } from 'vue'
import { fetchHealth } from '@/api/health'
import { useAuthStore } from '@/store/auth'

definePage({
  type: 'home',
  style: {
    navigationStyle: 'custom',
    navigationBarTitleText: '首页',
  },
})

const authStore = useAuthStore()

const loopStages = [
  { step: '01', title: '任务发布', desc: '接收教师发布的课程与知识点任务' },
  { step: '02', title: '学习执行', desc: '查看资料并按课程范围提问答疑' },
  { step: '03', title: '评价反馈', desc: '沉淀作业结果、薄弱点与错题记录' },
  { step: '04', title: '计划调整', desc: '确认个性化学习计划与复习节奏' },
]

type HealthState = 'idle' | 'loading' | 'success' | 'error'

const healthState = ref<HealthState>('idle')
const healthCode = ref<number | null>(null)
const healthMsg = ref('')
const healthDetail = ref('')

const statusText = computed(() => {
  if (healthState.value === 'loading')
    return '检测中…'
  if (healthState.value === 'success')
    return '连通正常'
  if (healthState.value === 'error')
    return '暂未连通'
  return '未检测'
})

async function checkBackendHealth() {
  healthState.value = 'loading'
  healthCode.value = null
  healthMsg.value = ''
  healthDetail.value = ''

  try {
    const res = await fetchHealth()
    healthState.value = 'success'
    healthCode.value = res.code
    healthMsg.value = res.msg || '服务响应正常'
    healthDetail.value = typeof res.data === 'string'
      ? res.data
      : JSON.stringify(res.data as HealthPayload)
  }
  catch (err: any) {
    healthState.value = 'error'
    healthCode.value = typeof err?.code === 'number' ? err.code : null
    healthMsg.value = err?.message || '无法连接后端服务，请确认后端已启动（默认端口 8080）'
  }
}
</script>

<template>
  <view class="ll-page px-4 pb-8 pt-12">
    <!-- 顶部问候 -->
    <view class="mb-5 flex items-start justify-between">
      <view>
        <view class="text-12px text-[#5a6663]">
          LearnLoop 学生端
        </view>
        <view class="mt-1 text-22px text-[#17211f] font-600 leading-tight">
          {{ authStore.user?.displayName || '未登录访客' }}
        </view>
      </view>
      <view class="ll-badge">
        工程化底座
      </view>
    </view>

    <!-- 教学闭环概览 -->
    <view class="ll-card mb-4 p-4">
      <view class="mb-3 flex items-center justify-between">
        <view class="text-15px text-[#17211f] font-600">
          学习闭环架构
        </view>
        <view class="text-12px text-[#5a6663]">
          4 个阶段
        </view>
      </view>
      <view class="grid grid-cols-2 gap-2.5">
        <view
          v-for="stage in loopStages"
          :key="stage.step"
          class="border border-[#e4ebe8] rounded-12px bg-[#f7f8f6] p-3"
        >
          <view class="text-11px text-[#1f5e5b] font-600">
            {{ stage.step }}
          </view>
          <view class="mt-1 text-14px text-[#17211f] font-600">
            {{ stage.title }}
          </view>
          <view class="mt-1 text-12px text-[#5a6663] leading-snug">
            {{ stage.desc }}
          </view>
        </view>
      </view>
    </view>

    <!-- 后端连通性检测 -->
    <view class="ll-card mb-4 p-4">
      <view class="mb-2 flex items-center justify-between">
        <view class="text-15px text-[#17211f] font-600">
          后端连通性检测
        </view>
        <view
          class="ll-badge"
          :class="healthState === 'error' ? '!bg-[#fdf2f0] !text-[#b43e32]' : healthState === 'success' ? '!bg-[#e4eeeb] !text-[#1f5e5b]' : 'll-badge-muted'"
        >
          {{ statusText }}
        </view>
      </view>
      <view class="mb-3 text-12px text-[#5a6663] leading-relaxed">
        调用 <text class="font-500">GET /api/health</text>（H5 开发态经 Vite 代理至 <text class="font-500">http://127.0.0.1:8080</text>），校验统一 <text class="font-500">CommonResult</text> 响应契约。
      </view>

      <view
        v-if="healthState === 'success' || healthState === 'error'"
        class="mb-3 border rounded-10px px-3 py-2.5 text-12px leading-relaxed"
        :class="healthState === 'success' ? 'border-[#c6deda] bg-[#f2f8f7] text-[#164442]' : 'border-[#eccdc9] bg-[#fdf2f0] text-[#8d2f25]'"
      >
        <view v-if="healthCode !== null">
          code: {{ healthCode }}
        </view>
        <view>{{ healthMsg }}</view>
        <view v-if="healthDetail" class="mt-1 break-all opacity-85">
          data: {{ healthDetail }}
        </view>
      </view>

      <button
        class="h-40px w-full center border-none rounded-10px bg-[#1f5e5b] text-14px text-[#f7fbf9] font-500"
        :disabled="healthState === 'loading'"
        :class="healthState === 'loading' ? 'opacity-70' : ''"
        @click="checkBackendHealth"
      >
        <view class="i-carbon-renew mr-1.5 text-15px" />
        {{ healthState === 'loading' ? '正在检测…' : '检测 /api/health' }}
      </button>
    </view>

    <!-- 当前阶段说明 -->
    <view class="ll-card p-4">
      <view class="text-14px text-[#17211f] font-600">
        当前脚手架范围
      </view>
      <view class="mt-2 text-12px text-[#5a6663] leading-relaxed">
        本阶段仅完成工程底座、统一请求拦截、登录态占位与 4 个基础导航页面，不含任何模拟课程、任务或答疑业务数据。
      </view>
    </view>
  </view>
</template>

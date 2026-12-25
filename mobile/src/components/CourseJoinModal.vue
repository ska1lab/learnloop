<script setup lang="ts">
import type { MobileInvitationJoinResult } from '@/api/courseInvitations'
import { onBeforeUnmount, watch } from 'vue'
import { formatMobileCourseSemester } from '@/api/courses'
import { useCourseInvitationJoin } from '@/composables/useCourseInvitationJoin'
import { useAuthStore } from '@/store/auth'

const props = defineProps<{
  visible: boolean
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  'joined': [result: MobileInvitationJoinResult]
}>()

const joiner = useCourseInvitationJoin()
const auth = useAuthStore()

watch(() => auth.loginEpoch, () => {
  joiner.reset()
  emit('update:visible', false)
}, { flush: 'sync' })
onBeforeUnmount(joiner.reset)

function handleClose() {
  if (joiner.previewing.value || joiner.joining.value)
    return
  joiner.reset()
  emit('update:visible', false)
}

function onInput(event: { detail?: { value?: string } }) {
  joiner.updateCode(event?.detail?.value ?? '')
}

async function onPreview() {
  await joiner.requestPreview()
}

async function onConfirmJoin() {
  const result = await joiner.confirmJoin()
  if (result) {
    emit('update:visible', false)
    emit('joined', result)
  }
}

watch(
  () => props.visible,
  (isVisible) => {
    if (!isVisible) {
      joiner.reset()
    }
  },
)
</script>

<template>
  <view
    v-if="visible"
    class="fixed inset-0 z-50 flex items-center justify-center bg-black/45 px-5"
    @click.self="handleClose"
  >
    <view class="max-w-360px w-full rounded-16px bg-white p-5 shadow-lg">
      <view class="flex items-start justify-between gap-2">
        <view>
          <view class="text-16px text-[#17211f] font-600">
            凭邀请码加入课程
          </view>
          <view class="mt-1 text-12px text-[#5a6663] leading-relaxed">
            输入教师发放的 8 位邀请码（不区分大小写），先预览确认后再加入。
          </view>
        </view>
        <button
          class="m-0 border-none bg-transparent px-1 py-0 text-18px text-[#5a6663] leading-none"
          :disabled="joiner.previewing.value || joiner.joining.value"
          @click="handleClose"
        >
          ×
        </button>
      </view>

      <view class="mt-4 flex items-center gap-2">
        <input
          :value="joiner.codeInput.value"
          :maxlength="16"
          placeholder="例如：AB23CD89"
          :disabled="joiner.previewing.value || joiner.joining.value"
          class="h-40px flex-1 border border-[#cfd8d4] rounded-10px bg-[#f7f8f6] px-3 text-14px text-[#17211f] tracking-wider font-mono uppercase"
          @input="onInput"
          @confirm="onPreview"
        >
        <button
          class="m-0 h-40px shrink-0 border border-[#1f5e5b] rounded-10px bg-white px-3.5 text-13px text-[#1f5e5b] font-500"
          :disabled="joiner.previewing.value || joiner.joining.value"
          @click="onPreview"
        >
          {{ joiner.previewing.value ? '校验中…' : '预览课程' }}
        </button>
      </view>

      <view
        v-if="joiner.errorMessage.value"
        class="mt-3 rounded-10px bg-[#fbeae8] px-3 py-2.5 text-12px text-[#b43e32] leading-relaxed"
      >
        {{ joiner.errorMessage.value }}
      </view>

      <view
        v-if="joiner.preview.value"
        class="mt-3 border border-[#1f5e5b]/30 rounded-12px bg-[#f2f7f5] p-3.5"
      >
        <view class="text-11px text-[#1f5e5b] font-500">
          预览确认（加入前不开放教学内容）
        </view>
        <view class="mt-1.5 text-15px text-[#17211f] font-600">
          {{ joiner.preview.value.courseName }}
        </view>
        <view class="mt-1 text-12px text-[#5a6663]">
          教学班：{{ joiner.preview.value.className }}
        </view>
        <view class="mt-0.5 text-12px text-[#5a6663]">
          学期：{{ formatMobileCourseSemester(joiner.preview.value.academicYear, joiner.preview.value.term) }}
        </view>
        <view class="mt-0.5 text-12px text-[#5a6663]">
          负责人：{{ joiner.preview.value.ownerName }}
        </view>
      </view>

      <view class="mt-4 flex items-center gap-2.5">
        <button
          class="m-0 h-40px flex-1 border border-[#cfd8d4] rounded-10px bg-white text-13px text-[#17211f]"
          :disabled="joiner.previewing.value || joiner.joining.value"
          @click="handleClose"
        >
          取消
        </button>
        <button
          class="m-0 h-40px flex-1 rounded-10px border-none bg-[#1f5e5b] text-13px text-white font-500"
          :class="!joiner.canJoin.value ? 'opacity-50' : ''"
          :disabled="!joiner.canJoin.value"
          @click="onConfirmJoin"
        >
          {{ joiner.joining.value ? '加入中…' : '确认加入' }}
        </button>
      </view>
    </view>
  </view>
</template>

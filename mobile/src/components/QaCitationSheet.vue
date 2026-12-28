<script setup lang="ts">
import type { MobileQaCitation, MobileQaCitationDetail, MobileQaExpandDirection } from '@/api/qa'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { fetchMobileQaCitationApi } from '@/api/qa'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import {
  describeMobileQaError,
  isForbiddenMobileQaError,
} from '@/utils/qaFormat'
import {
  mobileQaAuthKey,
  mobileQaPermissionsKey,
  mobileQaPermissionsLost,
} from '@/utils/qaStorage'

const props = withDefaults(
  defineProps<{
    open: boolean
    courseId: string
    conversationId: string
    turnId: string
    citation: MobileQaCitation | null
    canPreviewMaterial?: boolean
  }>(),
  { canPreviewMaterial: false },
)

const emit = defineEmits<{ close: [], forbidden: [message?: string], restricted: [] }>()

const authStore = useAuthStore()
const authIdentityKey = computed(() =>
  mobileQaAuthKey(authStore.user, authStore.loginEpoch, Boolean(authStore.accessToken)),
)
const permissionsKey = computed(() => mobileQaPermissionsKey(authStore.user))
const detail = ref<MobileQaCitationDetail | null>(null)
const loading = ref(false)
const error = ref('')
let seq = 0
let previousOverflow: string | null = null
let previousAuthKey = authIdentityKey.value
let closeEmittedForAuth = false

const title = computed(() => `[${props.citation?.number ?? detail.value?.number ?? ''}] 引用原文`)

function lockScroll() {
  if (typeof document === 'undefined' || !document.body || previousOverflow !== null)
    return
  previousOverflow = document.body.style.overflow
  document.body.style.overflow = 'hidden'
}

function unlockScroll() {
  if (typeof document === 'undefined' || !document.body || previousOverflow === null)
    return
  document.body.style.overflow = previousOverflow
  previousOverflow = null
}

function isValidCitationDetail(
  detail: MobileQaCitationDetail | null | undefined,
  citationId: string,
  citationNumber?: number,
): boolean {
  if (!detail || typeof detail !== 'object')
    return false
  if (typeof detail.id !== 'string' || detail.id !== citationId)
    return false
  if (typeof citationNumber === 'number' && detail.number !== citationNumber)
    return false
  if (
    typeof detail.materialId !== 'string'
    || !detail.materialId.trim()
    || typeof detail.materialName !== 'string'
    || typeof detail.versionId !== 'string'
    || !detail.versionId.trim()
    || typeof detail.versionNo !== 'number'
    || typeof detail.displayLocation !== 'string'
    || typeof detail.snippet !== 'string'
    || typeof detail.currentVersion !== 'boolean'
    || typeof detail.oldVersion !== 'boolean'
  ) {
    return false
  }
  const validExcerpt = (value: unknown) => value == null
    || (typeof value === 'object'
      && typeof (value as { displayLocation?: unknown }).displayLocation === 'string'
      && typeof (value as { snippet?: unknown }).snippet === 'string')
  return validExcerpt(detail.previous)
    && validExcerpt(detail.next)
    && (detail.expand == null || detail.expand === 'PREV' || detail.expand === 'NEXT')
}

async function load(expand?: MobileQaExpandDirection) {
  const currentSeq = ++seq
  const citationId = props.citation?.id
  if (!props.open || !citationId) {
    detail.value = null
    loading.value = false
    error.value = ''
    return
  }
  const targetCourse = props.courseId
  const targetConversation = props.conversationId
  const targetTurn = props.turnId
  const authStamp = authIdentityKey.value
  loading.value = true
  error.value = ''
  try {
    const res = await fetchMobileQaCitationApi(targetCourse, targetConversation, targetTurn, citationId, expand)
    if (
      currentSeq !== seq
      || authStamp !== authIdentityKey.value
      || props.citation?.id !== citationId
      || targetCourse !== props.courseId
      || targetConversation !== props.conversationId
      || targetTurn !== props.turnId
    ) {
      return
    }
    if (!isValidCitationDetail(res, citationId, props.citation?.number)) {
      detail.value = null
      error.value = '服务端返回的引用数据与当前请求不一致'
      return
    }
    detail.value = res
  }
  catch (err) {
    if (
      currentSeq !== seq
      || authStamp !== authIdentityKey.value
      || props.citation?.id !== citationId
      || targetCourse !== props.courseId
      || targetConversation !== props.conversationId
      || targetTurn !== props.turnId
    ) {
      return
    }
    if (isForbiddenMobileQaError(err)) {
      detail.value = null
      emit('forbidden', describeMobileQaError(err))
      return
    }
    if (isMobileApiError(err) && err.code === 300408) {
      detail.value = null
      emit('restricted')
      return
    }
    detail.value = null
    error.value = describeMobileQaError(err, '加载引用原文失败')
  }
  finally {
    if (currentSeq === seq)
      loading.value = false
  }
}

function close() {
  unlockScroll()
  emit('close')
}

function openCurrentMaterial() {
  if (
    !props.canPreviewMaterial
    || !detail.value
    || !detail.value.currentVersion
    || detail.value.oldVersion
  ) {
    return
  }
  close()
  uni.navigateTo({
    url: `/pages/course/material-detail?courseId=${encodeURIComponent(props.courseId)}&materialId=${encodeURIComponent(detail.value.materialId)}`,
  })
}

function invalidateForAuthChange() {
  const hadSensitiveState = Boolean(props.open || detail.value || loading.value || error.value)
  seq += 1
  detail.value = null
  loading.value = false
  error.value = ''
  unlockScroll()
  if (hadSensitiveState && !closeEmittedForAuth) {
    closeEmittedForAuth = true
    emit('close')
  }
}

watch(
  authIdentityKey,
  (nextKey) => {
    if (nextKey === previousAuthKey)
      return
    previousAuthKey = nextKey
    invalidateForAuthChange()
  },
  { flush: 'sync' },
)

watch(permissionsKey, (nextKey, previousKey) => {
  if (mobileQaPermissionsLost(previousKey, nextKey))
    invalidateForAuthChange()
}, { flush: 'sync' })

watch(
  () => [props.open, props.citation?.id] as const,
  ([open, citationId]) => {
    if (!open || !citationId) {
      // 关闭或卸载时同步失效在途引用请求，避免迟到响应在隐藏/重开后重新暴露。
      seq += 1
      detail.value = null
      loading.value = false
      error.value = ''
      unlockScroll()
    }
  },
  { immediate: true, flush: 'sync' },
)

watch(
  () => [props.open, props.citation?.id, props.courseId, props.conversationId, props.turnId] as const,
  () => {
    if (props.open && props.citation?.id) {
      closeEmittedForAuth = false
      lockScroll()
    }
    else {
      unlockScroll()
    }
    void load()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  seq += 1
  unlockScroll()
})
</script>

<template>
  <view
    v-if="open && citation"
    class="fixed inset-0 z-50 flex flex-col justify-end bg-black/45"
    data-testid="qa-citation-sheet"
    @click.self="close"
  >
    <view class="max-h-75vh overflow-y-auto rounded-t-16px bg-white px-4 pb-6 pt-4" @touchmove.stop>
      <view class="mb-3 flex items-center justify-between gap-2">
        <view class="text-15px text-[#17211f] font-600">
          {{ title }}
        </view>
        <button
          class="m-0 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]"
          data-testid="qa-citation-close"
          @click="close"
        >
          关闭
        </button>
      </view>

      <view v-if="loading" class="text-12px text-[#5a6663]" data-testid="qa-citation-loading">
        正在按 citationId 读取原文…
      </view>

      <view v-else-if="error" class="rounded-10px bg-[#fdf2f0] px-3 py-2.5 text-12px text-[#b43e32]" data-testid="qa-citation-error">
        <view>{{ error }}</view>
        <button class="m-0 mt-2 h-30px border border-[#cfd8d4] rounded-8px bg-white px-3 text-12px text-[#17211f]" @click="load()">
          重试
        </button>
      </view>

      <template v-else-if="detail">
        <view class="flex flex-wrap items-center gap-2">
          <text class="text-14px text-[#17211f] font-600">{{ detail.materialName }}</text>
          <text class="rounded-full bg-[#eef2f0] px-2 py-0.5 text-10px text-[#17211f]">v{{ detail.versionNo }}</text>
          <text v-if="detail.oldVersion" class="rounded-full bg-[#fef3e2] px-2 py-0.5 text-10px text-[#9a5b13]" data-testid="qa-citation-old-version">历史版本</text>
          <text v-else class="rounded-full bg-[#e4eeeb] px-2 py-0.5 text-10px text-[#1f5e5b]" data-testid="qa-citation-current-version">当前版本</text>
        </view>
        <view class="mt-2 text-11px text-[#5a6663]" data-testid="qa-citation-location">
          原文位置：{{ detail.displayLocation }}
        </view>
        <view class="mt-2 whitespace-pre-wrap break-words rounded-10px bg-[#f7f8f6] p-3 text-13px text-[#17211f] leading-relaxed" data-testid="qa-citation-snippet">
          {{ detail.snippet }}
        </view>
        <button
          v-if="canPreviewMaterial && detail.currentVersion && !detail.oldVersion"
          class="m-0 mt-2 h-34px w-full border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#1f5e5b]"
          data-testid="qa-citation-open-material"
          @click="openCurrentMaterial"
        >
          查看当前版本资料
        </button>
        <view class="mt-3 flex gap-2">
          <button class="m-0 h-34px flex-1 border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]" :disabled="loading" data-testid="qa-citation-expand-prev" @click="load('PREV')">
            上一片段
          </button>
          <button class="m-0 h-34px flex-1 border border-[#cfd8d4] rounded-8px bg-white text-12px text-[#17211f]" :disabled="loading" data-testid="qa-citation-expand-next" @click="load('NEXT')">
            下一片段
          </button>
        </view>
        <view v-if="detail.previous" class="mt-3 border border-[#eef2f0] rounded-10px p-3" data-testid="qa-citation-previous">
          <view class="mb-1 text-11px text-[#5a6663]">
            上一片段 · {{ detail.previous.displayLocation }}
          </view>
          <view class="whitespace-pre-wrap break-words text-12px text-[#17211f] leading-relaxed">
            {{ detail.previous.snippet }}
          </view>
        </view>
        <view v-if="detail.next" class="mt-3 border border-[#eef2f0] rounded-10px p-3" data-testid="qa-citation-next">
          <view class="mb-1 text-11px text-[#5a6663]">
            下一片段 · {{ detail.next.displayLocation }}
          </view>
          <view class="whitespace-pre-wrap break-words text-12px text-[#17211f] leading-relaxed">
            {{ detail.next.snippet }}
          </view>
        </view>
        <view v-if="detail.oldVersion" class="mt-2 text-11px text-[#5a6663] leading-relaxed">
          该引用指向历史版本，仅展示已保存片段与相邻片段，不提供原件下载。
        </view>
      </template>
    </view>
  </view>
</template>

<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { uploadAvatar } from '@/api/avatar'
import { Avatar, AvatarFallback } from '@/components/ui/avatar'
import { Button } from '@/components/ui/button'
import { useAuthStore } from '@/stores/auth'
import { downloadAvatar } from '@/utils/request'

const props = defineProps<{
  url?: string | null
  initial: string
  editable?: boolean
  managedId?: string
  size: string
}>()
const emit = defineEmits<{ uploaded: [url: string] }>()
const auth = useAuthStore()
const preview = ref('')
const input = ref<HTMLInputElement>()
const busy = ref(false)
const error = ref('')
let disposed = false
onUnmounted(() => {
  disposed = true
})

watch(
  [() => props.url, () => auth.loginEpoch, () => auth.user?.id],
  async ([url], _, cleanup) => {
    preview.value = ''
    if (!url || !auth.user) return
    let active = true
    let objectUrl = ''
    cleanup(() => {
      active = false
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    })
    try {
      const blob = await downloadAvatar(url)
      if (active) {
        objectUrl = URL.createObjectURL(blob)
        preview.value = objectUrl
      }
    } catch {
      // 文件缺失或无权访问时保留首字默认图。
    }
  },
  { immediate: true },
)

async function upload() {
  const file = input.value?.files?.[0]
  if (!file || !input.value || busy.value || !props.editable || !auth.user) return
  input.value.value = ''
  busy.value = true
  error.value = ''
  const epoch = auth.loginEpoch
  const actorId = auth.user.id
  const id = props.managedId
  try {
    const result = await uploadAvatar(file, id)
    if (epoch !== auth.loginEpoch || auth.user?.id !== actorId) return
    if (!id) auth.user.avatarUrl = result.avatarUrl
    else if (!disposed && id === props.managedId && props.editable)
      emit('uploaded', result.avatarUrl)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '上传失败，请重试'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <Avatar :class="size">
    <img
      v-if="preview"
      :src="preview"
      alt="用户头像"
      class="size-full object-cover"
      @error="preview = ''"
    />
    <AvatarFallback v-else data-testid="avatar-fallback">{{ initial }}</AvatarFallback>
  </Avatar>
  <div v-if="editable" class="flex flex-col gap-1">
    <input
      ref="input"
      data-testid="avatar-file"
      hidden
      type="file"
      accept="image/jpeg,image/png,image/webp"
      @change="upload"
    />
    <Button
      type="button"
      variant="outline"
      size="sm"
      :disabled="busy"
      title="JPG、PNG 或 WebP，最大 2 MB"
      @click="input?.click()"
      >{{ busy ? '上传中…' : '更换头像' }}</Button
    >
    <span v-if="error" role="alert" class="text-xs text-destructive">{{ error }}</span>
  </div>
</template>

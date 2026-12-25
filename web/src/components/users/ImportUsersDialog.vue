<script setup lang="ts">
import { ref, onBeforeUnmount } from 'vue'
import {
  DialogRoot,
  DialogPortal,
  DialogOverlay,
  DialogContent,
  DialogTitle,
  DialogDescription,
} from 'reka-ui'
import { downloadUserTemplateApi, importSystemUsersApi } from '@/api/users'
import { Button } from '@/components/ui/button'
import type { ImportCredential, ImportRowError } from '@/types/user'
import { credentialsWorkbook, loadWriter, saveWorkbook } from '@/utils/userCredentialsWorkbook'
import { isApiError } from '@/utils/request'

const emit = defineEmits<{ close: []; imported: [] }>()
const fields: Record<string, string> = {
  username: '登录名',
  realName: '姓名',
  userType: '用户类型',
  college: '学院',
  major: '专业',
  grade: '年级',
  className: '行政班级',
  professionalTitle: '职称',
}
const picker = ref<HTMLInputElement>()
const file = ref<File>()
const busy = ref(false)
const error = ref('')
const errors = ref<ImportRowError[]>([])
const count = ref(0)
const downloaded = ref(false)
let credentials: ImportCredential[] = []
let disposed = false

function resetFile() {
  file.value = undefined
  if (picker.value) picker.value.value = ''
}

function clear() {
  disposed = true
  resetFile()
  credentials = []
}
onBeforeUnmount(clear)
function close() {
  if (busy.value) return
  if (credentials.length && !window.confirm('尚未下载初始凭据。关闭后只能重置密码，确认关闭？'))
    return
  clear()
  emit('close')
}

function select(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  file.value = undefined
  errors.value = []
  error.value = ''
  if (!selected) return
  if (
    !selected.name.toLowerCase().endsWith('.xlsx') ||
    !selected.size ||
    selected.size > 2 * 1024 * 1024
  ) {
    error.value = '请选择非空且不超过 2 MB 的 .xlsx 文件'
    input.value = ''
    return
  }
  file.value = selected
}
async function template() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const blob = await downloadUserTemplateApi()
    if (!disposed) saveWorkbook(blob, 'learnloop-user-import-template.xlsx')
  } catch (e) {
    error.value = isApiError(e) ? e.message : '模板下载失败，请重试'
  } finally {
    busy.value = false
  }
}

async function submit() {
  if (!file.value || busy.value || count.value) return
  busy.value = true
  error.value = ''
  errors.value = []
  let submitted = false
  try {
    await loadWriter()
    if (disposed) return
    submitted = true
    const result = await importSystemUsersApi(file.value)
    if (disposed) return
    resetFile()
    if (!result.imported) {
      errors.value = result.errors
      return
    }
    count.value = result.successCount
    credentials = result.credentials
    emit('imported')
  } catch (e) {
    if (!submitted) error.value = '凭据生成组件加载失败，尚未提交，请重试'
    else if (
      isApiError(e) &&
      ['business', 'forbidden', 'unauthorized', 'rate_limited'].includes(e.kind)
    )
      error.value = e.message
    else {
      error.value = '导入结果未确认，请先核对用户列表和审计记录，避免重复开户。'
      resetFile()
    }
  } finally {
    busy.value = false
  }
}

async function download() {
  if (!credentials.length || busy.value) return
  busy.value = true
  error.value = ''
  try {
    const blob = await credentialsWorkbook(credentials)
    if (disposed) return
    saveWorkbook(
      blob,
      'learnloop-initial-credentials-' +
        new Date()
          .toISOString()
          .replace(/[^0-9]/g, '')
          .slice(0, 14) +
        '.xlsx',
    )
    credentials = []
    downloaded.value = true
  } catch {
    error.value = '凭据文件生成失败，请在关闭前重试下载。'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && close()">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/45" />
      <DialogContent
        class="fixed left-1/2 top-1/2 z-50 flex max-h-[90dvh] w-[min(36rem,92vw)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-auto rounded-xl border bg-background p-6 text-foreground shadow-lg"
      >
        <DialogTitle class="text-lg font-semibold">批量导入师生</DialogTitle>
        <DialogDescription class="text-sm text-muted-foreground">{{
          count
            ? '已成功创建 ' + count + ' 个账号，首次登录须修改密码。'
            : '仅支持 .xlsx，每批最多 500 行、2 MB。任一行有误，整批不开户。'
        }}</DialogDescription>
        <template v-if="!count">
          <Button
            variant="outline"
            class="self-start"
            :disabled="busy"
            data-testid="download-template"
            @click="template"
            >下载模板</Button
          >
          <p class="text-sm">
            登录名、姓名、用户类型必填。登录名请用文本保留前导零。学生填 student，教师填 teacher。
          </p>
          <label class="grid gap-2 text-sm"
            >选择填写好的模板
            <input
              ref="picker"
              type="file"
              accept=".xlsx"
              :disabled="busy"
              class="min-w-0 rounded-md border p-2 file:mr-3 file:font-medium"
              @change="select"
            />
          </label>
          <div v-if="errors.length" role="alert" class="space-y-2 text-sm">
            <p class="font-medium text-destructive">
              发现 {{ errors.length }} 处错误，未创建任何账号。请修正后重新选择文件。
            </p>
            <div class="max-h-52 overflow-auto rounded-md border">
              <table class="w-full text-left">
                <thead class="sticky top-0 bg-muted">
                  <tr>
                    <th class="p-2">行号</th>
                    <th>字段</th>
                    <th>原因</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(issue, index) in errors" :key="index" class="border-t">
                    <td class="whitespace-nowrap p-2">第 {{ issue.row }} 行</td>
                    <td class="whitespace-nowrap pr-3">{{ fields[issue.field] ?? issue.field }}</td>
                    <td>{{ issue.message }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </template>
        <p v-else class="rounded-md bg-muted p-3 text-sm">
          {{
            downloaded
              ? '已发起下载，初始凭据已清除。请妥善保管文件。'
              : '初始凭据仅可下载一次。请安全交付，丢失后只能重置密码。'
          }}
        </p>
        <p v-if="error" role="alert" class="text-sm text-destructive">{{ error }}</p>
        <div class="flex justify-end gap-2">
          <Button variant="outline" :disabled="busy" data-testid="close-import" @click="close"
            >关闭</Button
          >
          <Button
            v-if="!count"
            :disabled="busy || !file"
            data-testid="submit-import"
            @click="submit"
            >{{ busy ? '处理中…' : '确认导入' }}</Button
          >
          <Button
            v-else-if="!downloaded"
            :disabled="busy"
            data-testid="download-credentials"
            @click="download"
            >下载初始凭据</Button
          >
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

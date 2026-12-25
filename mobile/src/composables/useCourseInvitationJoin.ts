import type { MobileInvitationJoinResult, MobileInvitationPreview } from '@/api/courseInvitations'
import { computed, ref, watch } from 'vue'
import {
  COURSE_INVITATION_UNAVAILABLE_CODE,
  COURSE_MEMBER_ALREADY_JOINED_CODE,
  COURSE_MEMBER_CONDITION_NOT_MET_CODE,
  joinCourseInvitationApi,
  previewCourseInvitationApi,
} from '@/api/courseInvitations'
import { isMobileApiError } from '@/http/tools/enum'
import { useAuthStore } from '@/store/auth'
import { useMobileCourseStore } from '@/store/mobileCourse'

export function normalizeInvitationCodeInput(raw: string): string {
  return raw.trim().toUpperCase()
}

function mapInvitationError(err: unknown, fallback: string): string {
  if (isMobileApiError(err)) {
    if (err.type === 'rate_limited' || err.statusCode === 429 || err.code === 429) {
      return err.message || '尝试次数过多，请 10 分钟后再试'
    }
    if (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503) {
      return err.message || '邀请码服务暂不可用，请稍后重试'
    }
    if (err.statusCode === 403 || err.code === 403) {
      return err.message || '当前账号无权使用课程邀请码，登录会话保持有效'
    }
    if (err.code === COURSE_INVITATION_UNAVAILABLE_CODE) {
      return '邀请码不可用，请核对后重试'
    }
    if (err.code === COURSE_MEMBER_ALREADY_JOINED_CODE) {
      return '您已加入该课程'
    }
    if (err.code === COURSE_MEMBER_CONDITION_NOT_MET_CODE) {
      return err.message || '您曾被教师移出该课程，请联系授课教师手动恢复'
    }
    return err.message || fallback
  }
  return err instanceof Error && err.message ? err.message : fallback
}

export function useCourseInvitationJoin(onSessionChange?: () => void) {
  const auth = useAuthStore()
  const courseStore = useMobileCourseStore()

  const codeInput = ref('')
  const preview = ref<MobileInvitationPreview | null>(null)
  const previewedCode = ref('')
  const previewing = ref(false)
  const joining = ref(false)
  const errorMessage = ref('')
  let previewSeq = 0

  const canJoin = computed(() =>
    Boolean(
      preview.value
      && previewedCode.value
      && normalizeInvitationCodeInput(codeInput.value) === previewedCode.value
      && !previewing.value
      && !joining.value,
    ),
  )

  function updateCode(nextValue: string) {
    if (joining.value)
      return
    const changed = normalizeInvitationCodeInput(nextValue) !== normalizeInvitationCodeInput(codeInput.value)
    codeInput.value = nextValue
    // 输入变更立即作废旧预览与迟到响应，防止误确认旧课程
    if (changed) {
      previewSeq += 1
      previewing.value = false
      preview.value = null
      previewedCode.value = ''
      errorMessage.value = ''
    }
  }

  function reset() {
    previewSeq += 1
    codeInput.value = ''
    preview.value = null
    previewedCode.value = ''
    previewing.value = false
    joining.value = false
    errorMessage.value = ''
  }

  // 其他标签页退出时只清除会话，不一定推进 loginEpoch。
  watch([() => auth.loginEpoch, () => auth.sessionId, () => auth.user?.id], () => {
    reset()
    onSessionChange?.()
  }, { flush: 'sync' })

  async function requestPreview(): Promise<boolean> {
    if (previewing.value || joining.value)
      return false
    const normalized = normalizeInvitationCodeInput(codeInput.value)
    if (!normalized) {
      errorMessage.value = '请输入 8 位课程邀请码'
      preview.value = null
      previewedCode.value = ''
      return false
    }

    const seq = ++previewSeq
    previewing.value = true
    preview.value = null
    previewedCode.value = ''
    errorMessage.value = ''

    try {
      const result = await previewCourseInvitationApi(normalized)
      if (seq !== previewSeq)
        return false
      preview.value = result
      previewedCode.value = normalized
      return true
    }
    catch (err) {
      if (seq !== previewSeq)
        return false
      preview.value = null
      previewedCode.value = ''
      errorMessage.value = mapInvitationError(err, '预览课程失败，请重试')
      return false
    }
    finally {
      if (seq === previewSeq) {
        previewing.value = false
      }
    }
  }

  async function confirmJoin(): Promise<MobileInvitationJoinResult | null> {
    if (!canJoin.value)
      return null
    const targetCode = previewedCode.value
    const seq = previewSeq
    joining.value = true
    errorMessage.value = ''

    try {
      const joined = await joinCourseInvitationApi(targetCode)
      if (seq !== previewSeq)
        return null
      await courseStore.loadCourses('ONGOING')
      if (seq !== previewSeq)
        return null
      reset()
      return joined
    }
    catch (err) {
      if (seq !== previewSeq)
        return null
      // 加入前失效或已被重置/关闭/归档：清除旧预览要求重新预览
      if (isMobileApiError(err) && (err.statusCode === 403 || [
        403,
        COURSE_INVITATION_UNAVAILABLE_CODE,
        COURSE_MEMBER_ALREADY_JOINED_CODE,
        COURSE_MEMBER_CONDITION_NOT_MET_CODE,
      ].includes(err.code ?? 0))) {
        preview.value = null
        previewedCode.value = ''
      }
      errorMessage.value = mapInvitationError(err, '加入课程失败，请重试')
      return null
    }
    finally {
      if (seq === previewSeq)
        joining.value = false
    }
  }

  return {
    codeInput,
    preview,
    previewedCode,
    previewing,
    joining,
    errorMessage,
    canJoin,
    updateCode,
    reset,
    requestPreview,
    confirmJoin,
  }
}

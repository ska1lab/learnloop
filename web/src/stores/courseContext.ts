import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { fetchCourseDetailApi } from '@/api/courses'
import type { CourseDetail } from '@/types/course'
import { isApiError } from '@/utils/request'

export type CourseContextErrorKind = 'forbidden' | 'service_unavailable' | 'other' | null

export const useCourseContextStore = defineStore('courseContext', () => {
  const currentCourse = ref<CourseDetail | null>(null)
  const activeCourseId = ref<string>('')
  const loading = ref(false)
  const error = ref('')
  const errorKind = ref<CourseContextErrorKind>(null)
  const forbiddenMessage = ref('')

  let requestSeq = 0
  let abortController: AbortController | null = null

  const hasCourse = computed(() => Boolean(currentCourse.value))

  function abortInFlight() {
    if (abortController) {
      abortController.abort()
      abortController = null
    }
  }

  function clearErrorState() {
    error.value = ''
    errorKind.value = null
    forbiddenMessage.value = ''
  }

  async function loadCourse(courseId: string): Promise<CourseDetail | null> {
    const normalizedId = courseId.trim()
    abortInFlight()

    if (!normalizedId) {
      requestSeq += 1
      activeCourseId.value = ''
      currentCourse.value = null
      loading.value = false
      error.value = '无效的课程标识'
      errorKind.value = 'other'
      forbiddenMessage.value = ''
      return null
    }

    // 切换课程时立即清空旧课程数据，防止旧课程信息在新路由下闪现
    currentCourse.value = null
    activeCourseId.value = normalizedId
    clearErrorState()
    loading.value = true

    const seq = ++requestSeq
    const controller = new AbortController()
    abortController = controller

    try {
      const detail = await fetchCourseDetailApi(normalizedId, controller.signal)
      if (seq !== requestSeq || activeCourseId.value !== normalizedId) {
        return null
      }
      currentCourse.value = detail
      return detail
    } catch (err) {
      if (seq !== requestSeq || activeCourseId.value !== normalizedId) {
        return null
      }
      if (isApiError(err) && err.kind === 'canceled') {
        return null
      }
      currentCourse.value = null
      if (isApiError(err) && err.kind === 'forbidden') {
        // 403 访问被拒绝：仅清空失效课程上下文，绝不清除认证会话
        const msg = err.message || '无权访问该课程或您已不再是该课程教师成员'
        errorKind.value = 'forbidden'
        forbiddenMessage.value = msg
        error.value = msg
      } else if (isApiError(err) && err.kind === 'service_unavailable') {
        errorKind.value = 'service_unavailable'
        error.value = err.message || '课程服务暂不可用，请稍后重试'
      } else {
        errorKind.value = 'other'
        error.value = err instanceof Error && err.message ? err.message : '加载课程详情失败，请重试'
      }
      return null
    } finally {
      if (seq === requestSeq) {
        loading.value = false
        if (abortController === controller) {
          abortController = null
        }
      }
    }
  }

  function setCourse(course: CourseDetail) {
    activeCourseId.value = course.id
    currentCourse.value = course
    clearErrorState()
  }

  function markForbidden(message?: string) {
    abortInFlight()
    requestSeq += 1
    loading.value = false
    currentCourse.value = null
    const msg = message || '无权访问该课程或您已不再是该课程教师成员'
    errorKind.value = 'forbidden'
    forbiddenMessage.value = msg
    error.value = msg
  }

  function reset() {
    abortInFlight()
    requestSeq += 1
    currentCourse.value = null
    activeCourseId.value = ''
    loading.value = false
    clearErrorState()
  }

  return {
    currentCourse,
    activeCourseId,
    loading,
    error,
    errorKind,
    forbiddenMessage,
    hasCourse,
    loadCourse,
    setCourse,
    markForbidden,
    reset,
  }
})

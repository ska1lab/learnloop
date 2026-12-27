import type { MobileCourseAnalytics } from '@/api/courseAnalytics'
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE, fetchMobileCourseAnalyticsApi } from '@/api/courseAnalytics'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileAnalyticsErrorType
  = | 'forbidden'
    | 'batch_unavailable'
    | 'service_unavailable'
    | 'other'
    | null

function isForbiddenError(err: unknown): boolean {
  return isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)
}

function isBatchUnavailableError(err: unknown): boolean {
  return isMobileApiError(err) && err.code === COURSE_ANALYTICS_BATCH_UNAVAILABLE_CODE
}

function isServiceUnavailableError(err: unknown): boolean {
  return isMobileApiError(err) && (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503)
}

function errorMessage(err: unknown, fallback: string): string {
  return err instanceof Error && err.message ? err.message : fallback
}

export const useMobileAnalyticsStore = defineStore('mobileAnalytics', () => {
  // 按课程缓存本人学情；切换课程不会闪现其他课程数据
  const cache = ref<Record<string, MobileCourseAnalytics>>({})
  const activeCourseId = ref('')
  const loading = ref(false)
  const error = ref('')
  const errorType = ref<MobileAnalyticsErrorType>(null)
  let seq = 0

  function getAnalytics(courseId: string): MobileCourseAnalytics | null {
    const id = courseId.trim()
    if (!id)
      return null
    return cache.value[id] ?? null
  }

  function removeCachedCourse(courseId: string) {
    const next = { ...cache.value }
    delete next[courseId]
    cache.value = next
  }

  function clearCache(expectedCourseId?: string) {
    if (expectedCourseId) {
      const id = expectedCourseId.trim()
      if (!id)
        return
      removeCachedCourse(id)
      if (activeCourseId.value === id) {
        seq += 1
        activeCourseId.value = ''
        loading.value = false
        error.value = ''
        errorType.value = null
      }
      return
    }
    seq += 1
    cache.value = {}
    activeCourseId.value = ''
    loading.value = false
    error.value = ''
    errorType.value = null
  }

  async function loadAnalytics(courseId: string): Promise<MobileCourseAnalytics | null> {
    const normalized = courseId.trim()
    const requestSeq = ++seq
    if (activeCourseId.value !== normalized)
      activeCourseId.value = normalized
    error.value = ''
    errorType.value = null

    if (!normalized) {
      loading.value = false
      errorType.value = 'other'
      error.value = '无效的课程标识'
      return null
    }

    loading.value = true
    try {
      const res = await fetchMobileCourseAnalyticsApi(normalized)
      if (requestSeq !== seq || activeCourseId.value !== normalized)
        return null
      cache.value = { ...cache.value, [normalized]: res }
      return res
    }
    catch (err) {
      if (requestSeq !== seq || activeCourseId.value !== normalized)
        return null
      if (isForbiddenError(err)) {
        // 403：清除该课程本人学情缓存，避免越权后仍显示旧数据；登录会话保持有效
        removeCachedCourse(normalized)
        errorType.value = 'forbidden'
        error.value = errorMessage(err, '无权访问该课程或您已不再是该课程成员')
      }
      else if (isBatchUnavailableError(err)) {
        removeCachedCourse(normalized)
        errorType.value = 'batch_unavailable'
        error.value = '该课程统计批次暂不可用：暂无可用的归档学情快照或不包含本人记录，不展示实时值。'
      }
      else if (isServiceUnavailableError(err)) {
        errorType.value = 'service_unavailable'
        error.value = errorMessage(err, '学情服务暂不可用，请稍后重试')
      }
      else {
        errorType.value = 'other'
        error.value = errorMessage(err, '加载本人学习概览失败，请稍后重试')
      }
      return null
    }
    finally {
      if (requestSeq === seq && activeCourseId.value === normalized) {
        loading.value = false
      }
    }
  }

  return {
    cache,
    activeCourseId,
    loading,
    error,
    errorType,
    getAnalytics,
    loadAnalytics,
    clearCache,
  }
})

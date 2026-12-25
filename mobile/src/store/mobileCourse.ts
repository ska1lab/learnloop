import type { MobileCourseCard, MobileCourseDetail, MobileCourseStatus } from '@/api/courses'
import { defineStore } from 'pinia'
import { ref } from 'vue'
import {
  fetchMobileCourseDetailApi,
  fetchMobileCoursesApi,
  leaveMobileCourseApi,
} from '@/api/courses'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileCourseErrorType = 'forbidden' | 'service_unavailable' | 'other' | null

function isForbiddenError(err: unknown): boolean {
  return isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)
}

function isServiceUnavailableError(err: unknown): boolean {
  return isMobileApiError(err) && (err.type === 'service_unavailable' || err.statusCode === 503 || err.code === 503)
}

export const useMobileCourseStore = defineStore('mobileCourse', () => {
  const courses = ref<MobileCourseCard[]>([])
  const total = ref(0)
  const activeFilter = ref<MobileCourseStatus>('ONGOING')
  const loadingList = ref(false)
  const listError = ref('')
  const listErrorType = ref<MobileCourseErrorType>(null)

  const currentCourse = ref<MobileCourseDetail | null>(null)
  const activeCourseId = ref('')
  const loadingDetail = ref(false)
  const detailError = ref('')
  const detailErrorType = ref<MobileCourseErrorType>(null)
  const leaving = ref(false)

  let listSeq = 0
  let detailSeq = 0

  async function loadCourses(status?: MobileCourseStatus, pageNo = 1, pageSize = 20) {
    const targetStatus = status ?? activeFilter.value
    const tabChanged = activeFilter.value !== targetStatus
    activeFilter.value = targetStatus
    if (tabChanged) {
      // 切换进行中/已归档页签时立即清空旧列表，避免新页签下短暂展示旧状态课程（H02）
      courses.value = []
      total.value = 0
    }
    const seq = ++listSeq
    loadingList.value = true
    listError.value = ''
    listErrorType.value = null

    try {
      const res = await fetchMobileCoursesApi({ pageNo, pageSize, status: targetStatus })
      if (seq !== listSeq)
        return
      courses.value = res.list
      total.value = res.total
    }
    catch (err) {
      if (seq !== listSeq)
        return
      courses.value = []
      total.value = 0
      if (isForbiddenError(err)) {
        listErrorType.value = 'forbidden'
        listError.value = err instanceof Error && err.message ? err.message : '当前账号无权查看课程列表'
      }
      else if (isServiceUnavailableError(err)) {
        listErrorType.value = 'service_unavailable'
        listError.value = err instanceof Error && err.message ? err.message : '课程服务暂不可用，请稍后重试'
      }
      else {
        listErrorType.value = 'other'
        listError.value = err instanceof Error && err.message ? err.message : '加载课程列表失败，请重试'
      }
    }
    finally {
      if (seq === listSeq) {
        loadingList.value = false
      }
    }
  }

  async function loadCourseDetail(courseId: string): Promise<MobileCourseDetail | null> {
    const normalized = courseId.trim()
    const seq = ++detailSeq
    // 切换课程时立即清空旧课程详情，防止同名课程间切换闪现旧数据（H02）
    currentCourse.value = null
    activeCourseId.value = normalized
    detailError.value = ''
    detailErrorType.value = null

    if (!normalized) {
      loadingDetail.value = false
      detailErrorType.value = 'other'
      detailError.value = '无效的课程标识'
      return null
    }

    loadingDetail.value = true
    try {
      const detail = await fetchMobileCourseDetailApi(normalized)
      if (seq !== detailSeq || activeCourseId.value !== normalized)
        return null
      currentCourse.value = detail
      return detail
    }
    catch (err) {
      if (seq !== detailSeq || activeCourseId.value !== normalized)
        return null
      currentCourse.value = null
      if (isForbiddenError(err)) {
        // 403 访问被拒或已被移出：立即清理本地该课缓存，保留登录会话
        courses.value = courses.value.filter(item => item.id !== normalized)
        detailErrorType.value = 'forbidden'
        detailError.value = err instanceof Error && err.message
          ? err.message
          : '无权访问该课程或您已不再是该课程成员，登录会话保持有效'
      }
      else if (isServiceUnavailableError(err)) {
        detailErrorType.value = 'service_unavailable'
        detailError.value = err instanceof Error && err.message ? err.message : '课程服务暂不可用，请稍后重试'
      }
      else {
        detailErrorType.value = 'other'
        detailError.value = err instanceof Error && err.message ? err.message : '加载课程详情失败，请重试'
      }
      return null
    }
    finally {
      if (seq === detailSeq && activeCourseId.value === normalized) {
        loadingDetail.value = false
      }
    }
  }

  async function leaveCourse(courseId: string): Promise<{ ok: boolean, error?: string, forbidden?: boolean, statusNotAllowed?: boolean }> {
    if (leaving.value)
      return { ok: false, error: '正在处理中，请稍候' }
    const normalized = courseId.trim()
    leaving.value = true
    try {
      await leaveMobileCourseApi(normalized)
      courses.value = courses.value.filter(item => item.id !== normalized)
      if (activeCourseId.value === normalized) {
        currentCourse.value = null
        activeCourseId.value = ''
      }
      return { ok: true }
    }
    catch (err) {
      if (isForbiddenError(err)) {
        courses.value = courses.value.filter(item => item.id !== normalized)
        if (activeCourseId.value === normalized) {
          currentCourse.value = null
          detailErrorType.value = 'forbidden'
          detailError.value = '您已不再是该课程成员，登录会话保持有效'
        }
        return { ok: false, forbidden: true, error: '您已不再是该课程成员' }
      }
      if (isMobileApiError(err) && err.code === 200002) {
        return { ok: false, statusNotAllowed: true, error: err.message || '课程已归档，当前只读' }
      }
      const message = err instanceof Error && err.message ? err.message : '退课失败，请稍后重试'
      return { ok: false, error: message }
    }
    finally {
      leaving.value = false
    }
  }

  function clearCourseDetail(expectedCourseId?: string) {
    if (expectedCourseId && activeCourseId.value !== expectedCourseId)
      return
    detailSeq += 1
    currentCourse.value = null
    activeCourseId.value = ''
    loadingDetail.value = false
    detailError.value = ''
    detailErrorType.value = null
  }

  function reset() {
    listSeq += 1
    detailSeq += 1
    courses.value = []
    total.value = 0
    activeFilter.value = 'ONGOING'
    loadingList.value = false
    listError.value = ''
    listErrorType.value = null
    currentCourse.value = null
    activeCourseId.value = ''
    loadingDetail.value = false
    detailError.value = ''
    detailErrorType.value = null
    leaving.value = false
  }

  return {
    courses,
    total,
    activeFilter,
    loadingList,
    listError,
    listErrorType,
    currentCourse,
    activeCourseId,
    loadingDetail,
    detailError,
    detailErrorType,
    leaving,
    loadCourses,
    loadCourseDetail,
    leaveCourse,
    clearCourseDetail,
    reset,
  }
})

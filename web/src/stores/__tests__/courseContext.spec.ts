import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchCourseDetailApi } from '@/api/courses'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import type { CourseDetail } from '@/types/course'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courses', () => ({
  fetchCourseDetailApi: vi.fn(),
}))

const mockedFetchDetail = vi.mocked(fetchCourseDetailApi)

function makeCourse(id: string, name: string): CourseDetail {
  return {
    id,
    courseNo: `C2026000${id}`,
    name,
    className: `${name} 1班`,
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: '2026-09-01',
    endDate: '2027-01-15',
    owner: { userId: '2', realName: '张老师', username: 'T10001' },
    status: 'ONGOING',
    version: 1,
    myCourseRole: 'OWNER',
    studentCount: 40,
    teacherCount: 1,
    dateReminder: null,
    allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    updateTime: '2026-12-20T08:00:00Z',
    description: `${name} 简介`,
    objective: `${name} 目标`,
    openedAt: '2026-09-01T01:00:00Z',
    archivedAt: null,
    createTime: '2026-08-20T01:00:00Z',
    lifecycleHistory: [],
  }
}

describe('useCourseContextStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    mockedFetchDetail.mockReset()
  })

  it('aborts prior request and ignores stale response when switching courses', async () => {
    const store = useCourseContextStore()
    let resolveA!: (value: CourseDetail) => void
    let resolveB!: (value: CourseDetail) => void
    const signals: AbortSignal[] = []

    mockedFetchDetail.mockImplementation((courseId, signal) => {
      if (signal) signals.push(signal)
      return new Promise<CourseDetail>((resolve) => {
        if (courseId === '101') resolveA = resolve
        else resolveB = resolve
      })
    })

    const promiseA = store.loadCourse('101')
    expect(store.loading).toBe(true)
    expect(store.activeCourseId).toBe('101')

    const promiseB = store.loadCourse('202')
    expect(signals[0]?.aborted).toBe(true)
    expect(store.currentCourse).toBeNull()
    expect(store.activeCourseId).toBe('202')

    // Course B resolves first
    resolveB(makeCourse('202', '操作系统'))
    await promiseB
    expect(store.currentCourse?.id).toBe('202')
    expect(store.currentCourse?.name).toBe('操作系统')
    expect(store.loading).toBe(false)

    // Course A resolves later — must NOT overwrite course B
    resolveA(makeCourse('101', '数据结构'))
    await promiseA
    expect(store.currentCourse?.id).toBe('202')
    expect(store.currentCourse?.name).toBe('操作系统')
  })

  it('clears course state on 403 forbidden without clearing auth session', async () => {
    const auth = useAuthStore()
    auth.setSession('valid-teacher-token', {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:course:query'],
    })

    const store = useCourseContextStore()
    store.setCourse(makeCourse('101', '旧课程'))

    mockedFetchDetail.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        message: '您已不是该课程教师成员',
      }),
    )

    const result = await store.loadCourse('102')
    expect(result).toBeNull()
    expect(store.currentCourse).toBeNull()
    expect(store.errorKind).toBe('forbidden')
    expect(store.forbiddenMessage).toBe('您已不是该课程教师成员')
    // Auth session MUST remain intact
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('valid-teacher-token')
  })

  it('exposes service_unavailable error when backend returns 503', async () => {
    const store = useCourseContextStore()
    mockedFetchDetail.mockRejectedValueOnce(
      new ApiError({
        kind: 'service_unavailable',
        code: 503,
        httpStatus: 503,
        message: '数据库暂不可用',
      }),
    )

    const result = await store.loadCourse('101')
    expect(result).toBeNull()
    expect(store.currentCourse).toBeNull()
    expect(store.errorKind).toBe('service_unavailable')
    expect(store.error).toBe('数据库暂不可用')
  })
})

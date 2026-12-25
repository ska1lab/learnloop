// @vitest-environment node
import type { MobileCourseCard, MobileCourseDetail } from '@/api/courses'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as courseApi from '@/api/courses'
import { createHttpError } from '@/http/tools/enum'
import { useMobileCourseStore } from '@/store/mobileCourse'

vi.mock('@/api/courses', () => ({
  fetchMobileCoursesApi: vi.fn(),
  fetchMobileCourseDetailApi: vi.fn(),
  leaveMobileCourseApi: vi.fn(),
}))

const mockedList = vi.mocked(courseApi.fetchMobileCoursesApi)
const mockedDetail = vi.mocked(courseApi.fetchMobileCourseDetailApi)
const mockedLeave = vi.mocked(courseApi.leaveMobileCourseApi)

const cardA: MobileCourseCard = {
  id: '101',
  courseNo: 'LL-2026A',
  name: '数据库原理',
  className: '软件1班',
  academicYear: 2026,
  term: 'FIRST',
  coverKey: 'preset-emerald',
  startDate: '2026-09-01',
  endDate: '2027-01-10',
  status: 'ONGOING',
  owner: { userId: '1', realName: '王老师', username: 'T10001' },
  joinedAt: '2026-09-01T00:00:00Z',
  updateTime: '2026-12-20T00:00:00Z',
}

const detailA: MobileCourseDetail = {
  ...cardA,
  description: '数据库课程',
  objective: '掌握 SQL',
  openedAt: '2026-09-01T00:00:00Z',
  archivedAt: null,
  teachers: [
    { userId: '1', username: 'T10001', realName: '王老师', college: '计算机学院', professionalTitle: '教授', isOwner: true },
  ],
  canLeave: true,
  readOnly: false,
}

const detailB: MobileCourseDetail = {
  ...detailA,
  id: '202',
  courseNo: 'LL-2026B',
  className: '软件2班',
  status: 'ARCHIVED',
  canLeave: false,
  readOnly: true,
}

describe('useMobileCourseStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('prevents stale response from overwriting current course detail when switching same-name courses (H02)', async () => {
    let resolveA!: (val: MobileCourseDetail) => void
    mockedDetail
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolveA = resolve
      }))
      .mockResolvedValueOnce(detailB)

    const store = useMobileCourseStore()
    const pA = store.loadCourseDetail('101')
    await store.loadCourseDetail('202')
    expect(store.currentCourse?.id).toBe('202')
    expect(store.currentCourse?.className).toBe('软件2班')

    resolveA(detailA)
    await pA
    expect(store.currentCourse?.id).toBe('202')
    expect(store.currentCourse?.className).toBe('软件2班')
  })

  it('clears course cache on 403 without wiping store-unrelated session state', async () => {
    mockedList.mockResolvedValue({ list: [cardA], total: 1 })
    mockedDetail.mockRejectedValue(
      createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权访问该课程' }),
    )

    const store = useMobileCourseStore()
    await store.loadCourses('ONGOING')
    expect(store.courses).toHaveLength(1)

    await store.loadCourseDetail('101')
    expect(store.currentCourse).toBeNull()
    expect(store.detailErrorType).toBe('forbidden')
    expect(store.courses).toHaveLength(0)
  })

  it('removes course after successful active leave', async () => {
    mockedList.mockResolvedValue({ list: [cardA], total: 1 })
    mockedDetail.mockResolvedValue(detailA)
    mockedLeave.mockResolvedValue()

    const store = useMobileCourseStore()
    await store.loadCourses('ONGOING')
    await store.loadCourseDetail('101')
    const outcome = await store.leaveCourse('101')

    expect(outcome.ok).toBe(true)
    expect(store.currentCourse).toBeNull()
    expect(store.courses).toHaveLength(0)
  })

  it('exposes service unavailable error cleanly when backend returns 503', async () => {
    mockedList.mockRejectedValue(
      createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '服务暂不可用' }),
    )

    const store = useMobileCourseStore()
    await store.loadCourses('ONGOING')
    expect(store.courses).toHaveLength(0)
    expect(store.listErrorType).toBe('service_unavailable')
  })

  it('clears prior tab courses immediately when switching between ONGOING and ARCHIVED', async () => {
    mockedList.mockResolvedValueOnce({ list: [cardA], total: 1 })
    const store = useMobileCourseStore()
    await store.loadCourses('ONGOING')
    expect(store.courses).toHaveLength(1)

    let resolveArchived!: (val: { list: MobileCourseCard[], total: number }) => void
    mockedList.mockImplementationOnce(() => new Promise((resolve) => {
      resolveArchived = resolve
    }))
    const pending = store.loadCourses('ARCHIVED')
    expect(store.courses).toHaveLength(0)
    expect(store.loadingList).toBe(true)

    resolveArchived({ list: [], total: 0 })
    await pending
    expect(store.loadingList).toBe(false)
  })
})

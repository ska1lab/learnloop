import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchCoursesApi } from '@/api/courses'
import { ROUTE_NAMES } from '@/config/pages'
import GlobalMaterialsView from '@/views/GlobalMaterialsView.vue'

const push = vi.fn()

vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
}))

vi.mock('@/api/courses', () => ({ fetchCoursesApi: vi.fn() }))

async function flushAsync() {
  for (let i = 0; i < 5; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('GlobalMaterialsView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    push.mockReset()
    vi.mocked(fetchCoursesApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountView() {
    app = createApp(GlobalMaterialsView)
    app.component('RouterLink', { render: () => null })
    app.mount(container!)
  }

  function byTestId<T extends HTMLElement = HTMLElement>(id: string): T {
    const el = document.body.querySelector<T>(`[data-testid="${id}"]`)
    if (!el) throw new Error(`Missing testid ${id}`)
    return el
  }

  it('lists authorized courses and navigates to the course materials workspace', async () => {
    vi.mocked(fetchCoursesApi).mockResolvedValue({
      list: [
        {
          id: '42',
          name: '高等数学',
          status: 'ACTIVE',
          className: '计科2301',
          academicYear: '2025-2026',
          term: 1,
          myCourseRole: 'OWNER',
        },
      ],
      total: 1,
    } as never)
    mountView()
    await flushAsync()

    expect(fetchCoursesApi).toHaveBeenCalledWith({ pageNo: 1, pageSize: 50 })
    expect(byTestId('global-material-course-42').textContent).toContain('高等数学')
    byTestId('enter-course-materials-42').click()
    expect(push).toHaveBeenCalledWith({
      name: ROUTE_NAMES.courseMaterials,
      params: { courseId: '42' },
    })
  })

  it('renders empty state and error with retry', async () => {
    vi.mocked(fetchCoursesApi).mockResolvedValueOnce({ list: [], total: 0 } as never)
    mountView()
    await flushAsync()
    expect(byTestId('global-materials-empty').textContent).toContain('当前没有可管理的授课课程')

    vi.mocked(fetchCoursesApi).mockRejectedValueOnce(new Error('课程服务异常'))
    byTestId('global-materials-view')
      .querySelectorAll('button')
      .forEach((button) => {
        if (button.textContent?.includes('刷新课程')) button.click()
      })
    await flushAsync()
    expect(byTestId('global-materials-error').textContent).toContain('课程服务异常')
    const retry = Array.from(document.body.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('重试'),
    )
    vi.mocked(fetchCoursesApi).mockResolvedValueOnce({
      list: [
        {
          id: '7',
          name: '线性代数',
          status: 'ACTIVE',
          className: '计科2301',
          academicYear: '2025-2026',
          term: 2,
          myCourseRole: 'COLLABORATOR',
        },
      ],
      total: 1,
    } as never)
    retry?.click()
    await flushAsync()
    expect(byTestId('global-material-course-7')).toBeTruthy()
  })
})

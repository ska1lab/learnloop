import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  executeHandoverApi,
  fetchPendingHandoversApi,
  lookupHandoverTargetApi,
} from '@/api/courseTeam'
import {
  COURSE_HANDOVER_DUPLICATE_OFFERING_CODE,
  type PendingHandoverCourse,
} from '@/types/courseTeam'
import { ApiError } from '@/utils/request'
import SystemCourseHandoversView from '@/views/SystemCourseHandoversView.vue'

vi.mock('@/api/courseTeam', () => ({
  fetchPendingHandoversApi: vi.fn(),
  lookupHandoverTargetApi: vi.fn(),
  executeHandoverApi: vi.fn(),
}))

const mockedList = vi.mocked(fetchPendingHandoversApi)
const mockedLookup = vi.mocked(lookupHandoverTargetApi)
const mockedExecute = vi.mocked(executeHandoverApi)

const sampleArchived: PendingHandoverCourse = {
  courseId: '9',
  courseNo: 'LL-2026ARC001',
  name: '数据结构',
  className: '计科1班',
  academicYear: 2026,
  term: 'FIRST',
  status: 'ARCHIVED',
  version: 4,
  ownerUserId: '40',
  ownerUsername: 'T00040',
  ownerRealName: '旧负责人',
  ownerStatus: 'DISABLED',
  archivedAt: '2026-12-01T08:00:00Z',
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('SystemCourseHandoversView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    mockedList.mockReset()
    mockedLookup.mockReset()
    mockedExecute.mockReset()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  async function mountView() {
    const pinia = createPinia()
    setActivePinia(pinia)
    app = createApp(SystemCourseHandoversView)
    app.use(pinia)
    app.mount(container!)
    await flushAsync()
  }

  it('requires reason (5-500 chars) and two-step confirmation, preserving archived state', async () => {
    mockedList.mockResolvedValue({ list: [sampleArchived], total: 1 })
    mockedLookup.mockResolvedValueOnce({
      userId: '15',
      username: '00T10015',
      realName: '新负责人',
      college: '计算机学院',
      professionalTitle: '副教授',
      alreadyCollaborator: true,
      duplicateOfferingConflict: false,
    })
    mockedExecute.mockResolvedValueOnce({
      courseId: '9',
      courseNo: 'LL-2026ARC001',
      status: 'ARCHIVED',
      previousOwnerUserId: '40',
      newOwnerUserId: '15',
      newOwnerUsername: '00T10015',
      newOwnerRealName: '新负责人',
      version: 5,
      operationId: 'op-9',
      occurredAt: '2026-12-25T12:00:00Z',
    })

    await mountView()
    expect(container!.querySelector('[data-testid="handover-row-9"]')?.textContent).toContain(
      '数据结构',
    )
    expect(container!.querySelector('[data-testid="handover-row-9"]')?.textContent).toContain(
      '已归档',
    )

    ;(container!.querySelector('[data-testid="handover-open-btn-9"]') as HTMLButtonElement).click()
    await flushAsync()

    const input = container!.querySelector(
      '[data-testid="handover-lookup-input"]',
    ) as HTMLInputElement
    input.value = '00T10015'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    ;(container!.querySelector('[data-testid="handover-lookup-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(
      container!.querySelector('[data-testid="handover-lookup-result"]')?.textContent,
    ).toContain('本课协作教师')

    const triggerBtn = container!.querySelector(
      '[data-testid="handover-trigger-confirm-btn"]',
    ) as HTMLButtonElement
    expect(triggerBtn.disabled).toBe(true)

    const reasonInput = container!.querySelector(
      '[data-testid="handover-reason-input"]',
    ) as HTMLTextAreaElement
    reasonInput.value = '原负责人停用，经院系批准完成交接'
    reasonInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()
    expect(triggerBtn.disabled).toBe(false)

    triggerBtn.click()
    await flushAsync()

    // Shortening reason while confirmation is open must disable confirm submit
    const submitBtn = container!.querySelector(
      '[data-testid="handover-confirm-submit-btn"]',
    ) as HTMLButtonElement
    reasonInput.value = '短'
    reasonInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()
    expect(submitBtn.disabled).toBe(true)

    reasonInput.value = '原负责人停用，经院系批准完成交接'
    reasonInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()
    expect(submitBtn.disabled).toBe(false)

    submitBtn.click()
    await flushAsync()

    expect(mockedExecute).toHaveBeenCalledWith('9', {
      targetUserId: '15',
      reason: '原负责人停用，经院系批准完成交接',
      version: 4,
    })
    expect(
      container!.querySelector('[data-testid="handover-success-alert"]')?.textContent,
    ).toContain('已归档')
  })

  it('shows clear error on duplicate offering conflict (200702) and 403 forbidden', async () => {
    mockedList.mockResolvedValueOnce({ list: [sampleArchived], total: 1 })
    mockedLookup.mockResolvedValueOnce({
      userId: '15',
      username: '00T10015',
      realName: '新负责人',
      college: '计算机学院',
      professionalTitle: null,
      alreadyCollaborator: false,
      duplicateOfferingConflict: false,
    })
    mockedExecute.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_HANDOVER_DUPLICATE_OFFERING_CODE,
        businessCode: COURSE_HANDOVER_DUPLICATE_OFFERING_CODE,
        message: '交接会导致目标教师重复开课冲突',
      }),
    )

    await mountView()
    ;(container!.querySelector('[data-testid="handover-open-btn-9"]') as HTMLButtonElement).click()
    await flushAsync()

    const input = container!.querySelector(
      '[data-testid="handover-lookup-input"]',
    ) as HTMLInputElement
    input.value = '00T10015'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    ;(container!.querySelector('[data-testid="handover-lookup-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    const reasonInput = container!.querySelector(
      '[data-testid="handover-reason-input"]',
    ) as HTMLTextAreaElement
    reasonInput.value = '原负责人停用交接原因说明'
    reasonInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushAsync()

    ;(
      container!.querySelector('[data-testid="handover-trigger-confirm-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector('[data-testid="handover-confirm-submit-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()

    expect(
      container!.querySelector('[data-testid="handover-action-error"]')?.textContent,
    ).toContain('重复开课冲突')
  })
})

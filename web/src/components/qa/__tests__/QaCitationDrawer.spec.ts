import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchQaCitationApi } from '@/api/qa'
import QaCitationDrawer from '@/components/qa/QaCitationDrawer.vue'
import { ApiError } from '@/utils/request'

vi.mock('@/api/qa', () => ({
  fetchQaCitationApi: vi.fn(),
}))

const mockedFetch = vi.mocked(fetchQaCitationApi)

async function flush() {
  for (let i = 0; i < 4; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('QaCitationDrawer', () => {
  let app: App | null = null
  let container: HTMLDivElement

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    document.body.innerHTML = ''
  })

  it('loads by citationId, shows version marker and forwards PREV/NEXT expand', async () => {
    mockedFetch
      .mockResolvedValueOnce({
        id: 'cit1',
        number: 1,
        materialId: 'm1',
        materialName: '课件',
        versionId: 'v1',
        versionNo: 1,
        displayLocation: '第 1 页',
        snippet: '原文片段',
        currentVersion: false,
        oldVersion: true,
        expand: null,
        previous: null,
        next: null,
      })
      .mockResolvedValueOnce({
        id: 'cit1',
        number: 1,
        materialId: 'm1',
        materialName: '课件',
        versionId: 'v1',
        versionNo: 1,
        displayLocation: '第 1 页',
        snippet: '原文片段',
        currentVersion: false,
        oldVersion: true,
        expand: 'PREV',
        previous: { chunkIndex: 0, unitIndex: 0, displayLocation: '第 1 页', snippet: '上一段' },
        next: null,
      })
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
    })
    app.mount(container)
    await flush()
    expect(mockedFetch).toHaveBeenCalledWith(
      '10',
      '20',
      '30',
      'cit1',
      undefined,
      expect.any(AbortSignal),
    )
    expect(container.querySelector('[data-testid="qa-citation-old-version"]')).toBeTruthy()
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')?.textContent).toContain(
      '原文片段',
    )
    ;(
      container.querySelector('[data-testid="qa-citation-expand-prev"]') as HTMLButtonElement
    ).click()
    await flush()
    expect(mockedFetch).toHaveBeenLastCalledWith(
      '10',
      '20',
      '30',
      'cit1',
      'PREV',
      expect.any(AbortSignal),
    )
    expect(container.querySelector('[data-testid="qa-citation-previous"]')?.textContent).toContain(
      '上一段',
    )
  })

  it('shows protected citation error from 300408', async () => {
    mockedFetch.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300408,
        businessCode: 300408,
        message: '当前引用受保护，无法查看原文',
      }),
    )
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
    })
    app.mount(container)
    await flush()
    expect(container.querySelector('[data-testid="qa-citation-error"]')?.textContent).toContain(
      '当前引用受保护',
    )
  })
})

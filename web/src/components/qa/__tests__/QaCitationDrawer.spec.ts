import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, type App } from 'vue'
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
    vi.resetAllMocks()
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

  it('emits restricted and clears detail on 300408, and emits forbidden on 403', async () => {
    const onRestricted = vi.fn()
    const onForbidden = vi.fn()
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
      onRestricted,
      onForbidden,
    })
    app.mount(container)
    await flush()
    expect(onRestricted).toHaveBeenCalledTimes(1)
    expect(onForbidden).not.toHaveBeenCalled()
    expect(container.querySelector('[data-testid="qa-citation-error"]')).toBeNull()
    app.unmount()

    mockedFetch.mockRejectedValueOnce(
      new ApiError({
        kind: 'forbidden',
        code: 403,
        httpStatus: 403,
        businessCode: 403,
        message: '无权访问',
      }),
    )
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
      onRestricted,
      onForbidden,
    })
    app.mount(container)
    await flush()
    expect(onForbidden).toHaveBeenCalledTimes(1)
    expect(onRestricted).toHaveBeenCalledTimes(1)
  })

  it('rejects citation detail for another citation id or number and shows valid detail only', async () => {
    const detail = {
      id: 'cit1',
      number: 1,
      materialId: 'm1',
      materialName: '正确课件',
      versionId: 'v1',
      versionNo: 1,
      displayLocation: '第 1 页',
      snippet: '正确原文',
      currentVersion: true,
      oldVersion: false,
      expand: null,
      previous: null,
      next: null,
    }
    mockedFetch
      .mockResolvedValueOnce({
        ...detail,
        id: 'cit-other',
        materialName: '外部课件',
        snippet: '外部原文',
      })
      .mockResolvedValueOnce({
        ...detail,
        number: 2,
        materialName: '外部编号课件',
        snippet: '外部编号原文',
      })
      .mockResolvedValueOnce(detail)
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
    })
    app.mount(container)
    await flush()
    expect(container.textContent).not.toContain('外部课件')
    expect(container.textContent).not.toContain('外部原文')
    expect(container.querySelector('[data-testid="qa-citation-snippet"]')).toBeNull()
    app.unmount()

    const reopened = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
    })
    reopened.mount(container)
    await flush()
    expect(container.textContent).not.toContain('外部编号课件')
    expect(container.textContent).not.toContain('外部编号原文')
    reopened.unmount()

    const valid = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
    })
    valid.mount(container)
    await flush()
    expect(container.textContent).toContain('正确课件')
    expect(container.textContent).toContain('正确原文')
    valid.unmount()
    app = null
  })

  it('shows the current-version material link only with permission and hides it for old versions', async () => {
    const detail = {
      id: 'cit1',
      number: 1,
      materialId: 'm1',
      materialName: '课件',
      versionId: 'v1',
      versionNo: 1,
      displayLocation: '第 1 页',
      snippet: '原文片段',
      currentVersion: true,
      oldVersion: false,
      expand: null,
      previous: null,
      next: null,
    }
    mockedFetch.mockResolvedValueOnce(detail)
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
      canPreviewMaterial: false,
    })
    app.component('RouterLink', {
      props: { to: { type: [String, Object], default: '' } },
      render() {
        return h('a', { 'data-testid': 'qa-citation-open-material', href: '#' })
      },
    })
    app.mount(container)
    await flush()
    expect(container.querySelector('[data-testid="qa-citation-open-material"]')).toBeNull()
    app.unmount()

    mockedFetch.mockResolvedValueOnce(detail)
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
      canPreviewMaterial: true,
    })
    app.component('RouterLink', {
      props: { to: { type: [String, Object], default: '' } },
      render() {
        return h('a', { 'data-testid': 'qa-citation-open-material', href: '#' })
      },
    })
    app.mount(container)
    await flush()
    expect(container.querySelector('[data-testid="qa-citation-open-material"]')).toBeTruthy()
    app.unmount()

    mockedFetch.mockResolvedValueOnce({ ...detail, currentVersion: false, oldVersion: true })
    app = createApp(QaCitationDrawer, {
      open: true,
      courseId: '10',
      conversationId: '20',
      turnId: '30',
      citation: { id: 'cit1', number: 1, masked: false },
      canPreviewMaterial: true,
    })
    app.component('RouterLink', {
      props: { to: { type: [String, Object], default: '' } },
      render() {
        return h('a', { 'data-testid': 'qa-citation-open-material', href: '#' })
      },
    })
    app.mount(container)
    await flush()
    expect(container.querySelector('[data-testid="qa-citation-open-material"]')).toBeNull()
  })
})

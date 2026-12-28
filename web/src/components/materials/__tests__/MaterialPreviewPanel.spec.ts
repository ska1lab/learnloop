import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import { fetchMaterialOriginalApi, materialOriginalUrl } from '@/api/materials'
import { ApiError } from '@/utils/request'
import { openPdfPreview, type PdfPreviewController } from '@/utils/pdfPreview'
import MaterialPreviewPanel from '@/components/materials/MaterialPreviewPanel.vue'
import type { MaterialFileFormat } from '@/types/material'

vi.mock('@/api/materials', () => ({
  fetchMaterialOriginalApi: vi.fn(),
  materialOriginalUrl: vi.fn(
    (courseId: string, materialId: string, versionId: string) =>
      `/api/web/courses/${courseId}/materials/${materialId}/versions/${versionId}/original`,
  ),
}))

vi.mock('@/utils/pdfPreview', () => ({
  openPdfPreview: vi.fn(),
}))

async function flushAsync() {
  for (let i = 0; i < 5; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function byTestId<T extends HTMLElement = HTMLElement>(id: string): T {
  const el = document.querySelector<T>(`[data-testid="${id}"]`)
  if (!el) throw new Error(`Missing testid ${id}`)
  return el
}

function maybeTestId(id: string) {
  return document.querySelector(`[data-testid="${id}"]`)
}

function arrayBufferOf(text: string): ArrayBuffer {
  const bytes = new TextEncoder().encode(text)
  const buffer = new ArrayBuffer(bytes.byteLength)
  new Uint8Array(buffer).set(bytes)
  return buffer
}

describe('MaterialPreviewPanel', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialOriginalApi).mockReset()
    vi.mocked(materialOriginalUrl).mockClear()
    vi.mocked(openPdfPreview).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountPanel(props: {
    fileFormat: MaterialFileFormat | null
    versionId?: string
    fileName?: string
  }) {
    const onForbidden = vi.fn()
    app = createApp(MaterialPreviewPanel, {
      courseId: '42',
      materialId: 'm/1',
      versionId: props.versionId ?? 'v/1',
      fileFormat: props.fileFormat,
      fileName: props.fileName ?? '讲义.md',
      onForbidden,
    })
    app.mount(container!)
    return { onForbidden }
  }

  it('renders MD as escaped plain text stripping BOM without v-html or external markup', async () => {
    vi.mocked(fetchMaterialOriginalApi).mockResolvedValue({
      status: 200,
      data: arrayBufferOf('\uFEFF# 标题 <script>window.__xss=1</script> <img src=x>'),
      contentType: 'text/markdown',
      contentDisposition: null,
      contentRange: null,
    })
    mountPanel({ fileFormat: 'MD' })
    await flushAsync()

    expect(fetchMaterialOriginalApi).toHaveBeenCalledWith('42', 'm/1', 'v/1', {
      signal: expect.any(AbortSignal),
    })
    const pre = byTestId('material-preview-text')
    expect(pre.tagName).toBe('PRE')
    expect(pre.textContent).toContain('# 标题 <script>window.__xss=1</script> <img src=x>')
    expect(pre.textContent?.startsWith('\uFEFF')).toBe(false)
    expect(container?.querySelector('script')).toBeNull()
    expect(container?.querySelector('img')).toBeNull()
  })

  it('shows explicit unavailable errors and retries plain text load', async () => {
    vi.mocked(fetchMaterialOriginalApi)
      .mockRejectedValueOnce(
        new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '' }),
      )
      .mockResolvedValueOnce({
        status: 200,
        data: arrayBufferOf('重试成功正文'),
        contentType: 'text/plain',
        contentDisposition: null,
        contentRange: null,
      })
    mountPanel({ fileFormat: 'TXT' })
    await flushAsync()

    expect(byTestId('material-preview-error').textContent).toContain('403')
    expect(maybeTestId('material-preview-text')).toBeNull()
    byTestId<HTMLButtonElement>('material-preview-error-retry').click()
    await flushAsync()
    expect(byTestId('material-preview-text').textContent).toBe('重试成功正文')

    app?.unmount()
    container?.replaceChildren()
    vi.mocked(fetchMaterialOriginalApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300105,
        businessCode: 300105,
        httpStatus: 403,
        message: '资料当前不可访问',
      }),
    )
    mountPanel({ fileFormat: 'TXT' })
    await flushAsync()
    expect(byTestId('material-preview-error').textContent).toContain('300105')
  })

  it('explains PPTX/DOCX unsupported preview without calling original API', async () => {
    mountPanel({ fileFormat: 'PPTX' })
    await flushAsync()
    expect(byTestId('material-preview-unsupported').textContent).toContain('PPTX 暂不支持在线预览')
    expect(byTestId('material-preview-unsupported').textContent).toContain('下载原件')
    expect(fetchMaterialOriginalApi).not.toHaveBeenCalled()
    expect(maybeTestId('material-preview-text')).toBeNull()
    expect(maybeTestId('material-pdf-preview')).toBeNull()
  })

  it('renders unavailable notice when version or format is missing', async () => {
    mountPanel({ fileFormat: null, versionId: '' })
    await flushAsync()
    expect(byTestId('material-preview-unavailable')).toBeTruthy()
    expect(fetchMaterialOriginalApi).not.toHaveBeenCalled()
  })

  it('loads PDF via authenticated Range controller, pages through renderPage, and destroys on unmount', async () => {
    const renderPage = vi.fn().mockResolvedValue({ width: 120, height: 200 })
    const destroy = vi.fn()
    const controller: PdfPreviewController = {
      pageCount: 2,
      renderPage,
      destroy,
    }
    vi.mocked(openPdfPreview).mockResolvedValue(controller)
    mountPanel({ fileFormat: 'PDF', fileName: '讲义.pdf' })
    await flushAsync()

    expect(openPdfPreview).toHaveBeenCalledWith(
      '/api/web/courses/42/materials/m/1/versions/v/1/original',
      { signal: expect.any(AbortSignal) },
    )
    const canvas = byTestId<HTMLCanvasElement>('material-pdf-canvas')
    expect(renderPage).toHaveBeenCalledWith(1, canvas, { maxWidth: 860 })
    expect(byTestId('material-pdf-page-info').textContent).toContain('第 1 / 2 页')
    expect(byTestId<HTMLButtonElement>('material-pdf-prev').disabled).toBe(true)

    byTestId<HTMLButtonElement>('material-pdf-next').click()
    await flushAsync()
    expect(renderPage).toHaveBeenLastCalledWith(2, canvas, { maxWidth: 860 })
    expect(byTestId('material-pdf-page-info').textContent).toContain('第 2 / 2 页')
    expect(byTestId<HTMLButtonElement>('material-pdf-next').disabled).toBe(true)

    byTestId<HTMLButtonElement>('material-pdf-prev').click()
    await flushAsync()
    expect(renderPage).toHaveBeenLastCalledWith(1, canvas, { maxWidth: 860 })

    app?.unmount()
    app = null
    expect(destroy).toHaveBeenCalledTimes(1)
  })

  it('emits forbidden and clears displayed restricted text when reloading returns 403', async () => {
    const version = ref('v/1')
    const onForbidden = vi.fn()
    vi.mocked(fetchMaterialOriginalApi)
      .mockResolvedValueOnce({
        status: 200,
        data: arrayBufferOf('内部受限文本'),
        contentType: 'text/plain',
        contentDisposition: null,
        contentRange: null,
      })
      .mockRejectedValueOnce(
        new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '原件禁止预览' }),
      )
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialPreviewPanel, {
              courseId: '42',
              materialId: 'm/1',
              versionId: version.value,
              fileFormat: 'TXT',
              fileName: 'a.txt',
              onForbidden,
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    expect(byTestId('material-preview-text').textContent).toBe('内部受限文本')

    version.value = 'v/2'
    await flushAsync()
    expect(onForbidden).toHaveBeenCalledWith('原件禁止预览')
    expect(maybeTestId('material-preview-text')).toBeNull()
    expect(byTestId('material-preview-error').textContent).toContain('403')
  })

  it('emits forbidden when PDF rendering hits a 403 range error', async () => {
    const controller: PdfPreviewController = {
      pageCount: 1,
      renderPage: vi
        .fn()
        .mockRejectedValue(
          new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: 'PDF 禁止读取' }),
        ),
      destroy: vi.fn(),
    }
    vi.mocked(openPdfPreview).mockResolvedValue(controller)
    const { onForbidden } = mountPanel({ fileFormat: 'PDF', fileName: 'a.pdf' })
    await flushAsync()
    expect(onForbidden).toHaveBeenCalledWith('PDF 禁止读取')
    expect(byTestId('material-preview-error').textContent).toContain('403')
  })

  it('displays PDF range error 300110 and retries loading', async () => {
    const controller: PdfPreviewController = {
      pageCount: 1,
      renderPage: vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'business',
          code: 300110,
          businessCode: 300110,
          httpStatus: 416,
          message: 'Range 无效',
        }),
      ),
      destroy: vi.fn(),
    }
    vi.mocked(openPdfPreview).mockResolvedValue(controller)
    mountPanel({ fileFormat: 'PDF', fileName: 'a.pdf' })
    await flushAsync()

    expect(byTestId('material-preview-error').textContent).toContain('300110')
    expect(openPdfPreview).toHaveBeenCalledTimes(1)
    byTestId<HTMLButtonElement>('material-preview-error-retry').click()
    await flushAsync()
    expect(openPdfPreview).toHaveBeenCalledTimes(2)
  })
})

// @vitest-environment node
import type { MobileMaterialDetail } from '@/api/materials'
import type { MobilePdfPreviewController } from '@/utils/pdfPreview'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, nextTick, reactive, ssrContextKey, unref } from 'vue'
import * as materialApi from '@/api/materials'
import { createHttpError } from '@/http/tools/enum'
import MaterialDetail from '@/pages/course/material-detail.vue'
import { useAuthStore } from '@/store/auth'
import { useMobileMaterialsStore } from '@/store/mobileMaterials'
import * as pdfPreview from '@/utils/pdfPreview'

const hooks = vi.hoisted(() => ({
  onLoad: vi.fn(),
  onShow: vi.fn(),
  onHide: vi.fn(),
  onUnload: vi.fn(),
}))
vi.mock('@dcloudio/uni-app', () => hooks)

const route = vi.hoisted(() => ({
  path: '/pages/course/material-detail',
  query: {} as Record<string, unknown>,
}))
vi.mock('vue-router', () => ({ useRoute: () => reactive(route) }))

vi.mock('pdfjs-dist/build/pdf.worker.min.mjs?url', () => ({ default: '/assets/pdf.worker.min.js' }))

vi.mock('@/api/materials', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/materials')>()
  return {
    ...actual,
    fetchMobileMaterialDetailApi: vi.fn(),
    fetchMobileMaterialOriginalBinaryApi: vi.fn(),
    fetchMobileMaterialOriginalBlobApi: vi.fn(),
    triggerMobileBlobDownload: vi.fn(),
  }
})

vi.mock('@/utils/pdfPreview', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/utils/pdfPreview')>()
  return {
    ...actual,
    openMobilePdfPreview: vi.fn(),
  }
})

const mockedDetail = vi.mocked(materialApi.fetchMobileMaterialDetailApi)
const mockedBinary = vi.mocked(materialApi.fetchMobileMaterialOriginalBinaryApi)
const mockedBlob = vi.mocked(materialApi.fetchMobileMaterialOriginalBlobApi)
const mockedTrigger = vi.mocked(materialApi.triggerMobileBlobDownload)
const mockedOpenPdf = vi.mocked(pdfPreview.openMobilePdfPreview)

let scope: ReturnType<typeof effectScope>

function makeDetail(overrides: Partial<MobileMaterialDetail> = {}): MobileMaterialDetail {
  return {
    id: 'm1',
    name: '第一章 课件',
    description: '索引概述',
    category: 'COURSEWARE',
    version: 1,
    currentVersionId: 'v1',
    versionNo: 1,
    originalFileName: 'ch1.pdf',
    fileFormat: 'PDF',
    sizeBytes: 2048,
    updateTime: '2026-12-28T08:00:00Z',
    knowledgePoints: [{ id: '11', name: 'B+树索引', status: 'ACTIVE' }],
    ...overrides,
  }
}

function bytesOf(text: string): ArrayBuffer {
  const bytes = new TextEncoder().encode(text)
  const buffer = new ArrayBuffer(bytes.byteLength)
  new Uint8Array(buffer).set(bytes)
  return buffer
}

function setupPage(query: Record<string, unknown>) {
  route.query = query
  const app = createSSRApp(MaterialDetail).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (MaterialDetail as any).setup(
    {},
    { attrs: {}, slots: {}, emit: vi.fn(), expose: vi.fn() },
  )))
  hooks.onLoad.mock.calls.at(-1)![0](query)
  hooks.onShow.mock.calls.at(-1)![0]()
  return page as any
}

async function changeQuery(query: Record<string, unknown>) {
  reactive(route).query = query
  await nextTick()
}

function setupFakeDocument() {
  const canvases: any[] = []
  const host = {
    clientWidth: 300,
    children: [] as any[],
    querySelector: vi.fn((selector: string) => {
      if (selector.includes('data-material-pdf-canvas')) {
        return host.children.find(child => child.attrs['data-material-pdf-canvas'] === 'true') ?? null
      }
      return null
    }),
    appendChild: vi.fn((child: any) => {
      host.children.push(child)
    }),
    replaceChildren: vi.fn(() => {
      host.children.length = 0
    }),
  }
  const doc = {
    visibilityState: 'visible',
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    getElementById: vi.fn((id: string) => (id === 'mobile-material-pdf-host' ? host : null)),
    createElement: vi.fn((tag: string) => {
      if (tag !== 'canvas') {
        throw new Error(`unexpected tag ${tag}`)
      }
      const attrs: Record<string, string> = {}
      const canvas = {
        attrs,
        style: {} as Record<string, string>,
        width: 0,
        height: 0,
        setAttribute: vi.fn((name: string, value: string) => {
          attrs[name] = value
        }),
      }
      canvases.push(canvas)
      return canvas
    }),
  }
  vi.stubGlobal('document', doc)
  return { doc, host, canvases }
}

function makePdfController(pageCount = 2) {
  return {
    pageCount,
    renderPage: vi.fn<MobilePdfPreviewController['renderPage']>(async () => ({
      width: 600,
      height: 800,
    })),
    destroy: vi.fn(),
  } satisfies MobilePdfPreviewController
}

describe('materialDetail page', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    scope = effectScope()
    setActivePinia(createPinia())
    vi.stubGlobal('definePage', vi.fn())
  })

  afterEach(() => {
    scope.stop()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('navigates to material-scoped QA with its ID and without its name', async () => {
    useAuthStore().setSession('token', {
      username: 'S001',
      displayName: '学生',
      role: 'student',
      userType: 'student',
      permissions: ['course:qa:ask'],
    })
    mockedDetail.mockResolvedValueOnce(makeDetail())
    const navigateTo = vi.fn()
    vi.stubGlobal('uni', { ...uni, navigateTo })
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    page.askAboutMaterial()
    expect(navigateTo).toHaveBeenCalledExactlyOnceWith({
      url: '/pages/qa/chat?courseId=101&scopeType=MATERIALS&materialIds=m1&fresh=1',
    })
  })

  it('loads detail and TXT/Markdown original as plain UTF-8 text without HTML execution', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({
      name: '课程说明',
      fileFormat: 'MD',
      originalFileName: '说明.md',
      knowledgePoints: [{ id: '11', name: 'B+树索引', status: 'ACTIVE' }],
    }))
    mockedBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: bytesOf('\uFEFF# 标题\n<img src=x onerror=alert(1)>'),
      header: { 'content-type': 'text/markdown' },
    })

    const page = setupPage({ courseId: '101', materialId: 'm1' })

    await vi.waitFor(() => expect(mockedBinary).toHaveBeenCalledTimes(1))
    expect(mockedDetail).toHaveBeenCalledWith('101', 'm1')
    expect(mockedBinary).toHaveBeenCalledWith('101', 'm1', 'v1', {
      signal: expect.any(AbortSignal),
    })
    await vi.waitFor(() => expect(unref(page.previewMode)).toBe('text'))
    await vi.waitFor(() => expect(unref(page.previewLoading)).toBe(false))
    expect(unref(page.previewError)).toBe('')
    expect(unref(page.textContent)).toBe('# 标题\n<img src=x onerror=alert(1)>')
    expect(unref(page.previewDescription)).toContain('纯文本')
    const store = useMobileMaterialsStore()
    expect(store.currentDetail?.name).toBe('课程说明')
    expect(store.currentDetail?.knowledgePoints).toEqual([{ id: '11', name: 'B+树索引', status: 'ACTIVE' }])
    expect(mockedOpenPdf).not.toHaveBeenCalled()
  })

  it('shows retryable preview errors for TXT/MD without clearing detail, then reloads on retry', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT', originalFileName: 'a.txt' }))
    mockedBinary
      .mockRejectedValueOnce(createHttpError({
        type: 'service_unavailable',
        statusCode: 503,
        code: 503,
        message: '服务暂不可用',
      }))
      .mockResolvedValueOnce({
        statusCode: 200,
        data: bytesOf('hello text'),
        header: { 'content-type': 'text/plain' },
      })

    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.previewLoading)).toBe(false))
    await vi.waitFor(() => expect(unref(page.previewError)).toContain('服务暂不可用'))
    expect(unref(page.previewMode)).toBe('text')
    expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1')

    page.retryPreview()
    await vi.waitFor(() => expect(unref(page.textContent)).toBe('hello text'))
    expect(unref(page.previewError)).toBe('')
    expect(mockedBinary).toHaveBeenCalledTimes(2)
  })

  it('opens PDF preview through authenticated Range controller and renders page navigation', async () => {
    const { host } = setupFakeDocument()
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PDF', originalFileName: 'ch1.pdf' }))
    const controller = makePdfController()
    mockedOpenPdf.mockResolvedValueOnce(controller)

    const page = setupPage({ courseId: '101', materialId: 'm1' })

    await vi.waitFor(() => expect(controller.renderPage).toHaveBeenCalledTimes(1))
    expect(mockedOpenPdf).toHaveBeenCalledWith('101', 'm1', 'v1', { signal: expect.any(AbortSignal) })
    expect(controller.renderPage.mock.calls[0][0]).toBe(1)
    expect(controller.renderPage.mock.calls[0][2]).toEqual({ maxWidth: 300 })
    expect(unref(page.previewMode)).toBe('pdf')
    expect(unref(page.previewLoading)).toBe(false)
    expect(unref(page.previewError)).toBe('')
    expect(unref(page.pdfPage)).toBe(1)
    expect(unref(page.pdfPageCount)).toBe(2)
    expect(unref(page.pdfRendering)).toBe(false)
    expect(host.children).toHaveLength(1)
    expect(host.children[0].attrs['data-testid']).toBe('material-pdf-canvas')
    expect(host.children[0].attrs['data-material-pdf-canvas']).toBe('true')

    page.goNextPdfPage()
    await vi.waitFor(() => expect(controller.renderPage).toHaveBeenCalledTimes(2))
    expect(controller.renderPage.mock.calls[1][0]).toBe(2)
    expect(unref(page.pdfPage)).toBe(2)

    page.goNextPdfPage()
    expect(controller.renderPage).toHaveBeenCalledTimes(2)

    page.goPrevPdfPage()
    await vi.waitFor(() => expect(controller.renderPage).toHaveBeenCalledTimes(3))
    expect(controller.renderPage.mock.calls[2][0]).toBe(1)

    // 网格渲染失败时显示可重试错误；重试将销毁旧控制器并以目标页码重新打开 Range 预览
    const reopenedController = makePdfController()
    mockedOpenPdf.mockResolvedValueOnce(reopenedController)
    controller.renderPage.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 416,
      code: 300110,
      message: '请求的字节范围无效',
    }))
    page.goNextPdfPage()
    await vi.waitFor(() => expect(unref(page.pdfRenderError)).toContain('300110'))
    expect(unref(page.pdfRendering)).toBe(false)
    expect(unref(page.pdfPage)).toBe(2)
    expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1')

    page.retryPdfPage()
    await vi.waitFor(() => expect(reopenedController.renderPage).toHaveBeenCalledTimes(1))
    expect(controller.destroy).toHaveBeenCalledTimes(1)
    expect(controller.renderPage).toHaveBeenCalledTimes(4)
    expect(reopenedController.renderPage.mock.calls[0]![0]).toBe(2)
    await vi.waitFor(() => expect(unref(page.pdfRenderError)).toBe(''))
    expect(unref(page.pdfPage)).toBe(2)

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(reopenedController.destroy).toHaveBeenCalledTimes(1)
    expect(host.replaceChildren).toHaveBeenCalled()
    expect(useMobileMaterialsStore().getCachedDetail('101', 'm1')).toBeNull()
  })

  it('shows explanation for PPTX/DOCX without fake preview and downloads original bytes per click', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({
      fileFormat: 'PPTX',
      originalFileName: 'slides.pptx',
    }))
    const file = { blob: new Blob(['pptx-bytes']), fileName: 'slides.pptx', contentType: 'application/vnd.ms-powerpoint' }
    mockedBlob.mockResolvedValue(file)
    mockedTrigger.mockReturnValueOnce(false).mockReturnValueOnce(true)

    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await nextTick()
    expect(unref(page.previewMode)).toBe('document')
    expect(mockedOpenPdf).not.toHaveBeenCalled()
    expect(mockedBinary).not.toHaveBeenCalled()

    await page.handleDownload()
    expect(mockedBlob).toHaveBeenCalledWith('101', 'm1', 'v1', 'slides.pptx', expect.any(AbortSignal))
    expect(unref(page.downloadError)).toContain('不支持文件下载')
    expect(unref(page.downloadNotice)).toBe('')
    expect(unref(page.downloading)).toBe(false)

    await page.handleDownload()
    expect(mockedBlob).toHaveBeenCalledTimes(2)
    expect(mockedTrigger).toHaveBeenLastCalledWith(file.blob, 'slides.pptx')
    expect(unref(page.downloadError)).toBe('')
    expect(unref(page.downloadNotice)).toContain('slides.pptx')
  })

  it('shows explicit range error when opening a PDF fails with 300110 and supports preview retry', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PDF' }))
    mockedOpenPdf
      .mockRejectedValueOnce(createHttpError({
        type: 'http',
        statusCode: 416,
        code: 300110,
        message: '请求的字节范围无效',
      }))
      .mockResolvedValueOnce(makePdfController())

    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.previewError)).toContain('300110'))
    expect(unref(page.previewLoading)).toBe(false)
    expect(unref(page.previewMode)).toBe('pdf')
    expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1')

    page.retryPreview()
    await vi.waitFor(() => expect(mockedOpenPdf).toHaveBeenCalledTimes(2))
    await vi.waitFor(() => expect(unref(page.previewError)).toBe(''))
    await vi.waitFor(() => expect(unref(page.pdfPageCount)).toBe(2))
  })

  it('clears session caches and shows forbidden state when detail, preview or download returns 403', async () => {
    // 详情 403
    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问该资料',
    }))
    let page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.pageForbidden)).toBe(true))
    expect(unref(page.forbiddenText)).toBe('无权访问该资料')
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(unref(page.previewMode)).toBe('none')

    // 预览 403
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT' }))
    mockedBinary.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问原件',
    }))
    const previewPage = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(previewPage.pageForbidden)).toBe(true))
    expect(unref(previewPage.forbiddenText)).toBe('无权访问原件')
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(unref(previewPage.previewMode)).toBe('none')

    // 下载 403
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'DOCX', originalFileName: 'doc.docx' }))
    mockedBlob.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权下载原件',
    }))
    const downloadPage = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await downloadPage.handleDownload()
    expect(unref(downloadPage.pageForbidden)).toBe(true)
    expect(unref(downloadPage.forbiddenText)).toBe('无权下载原件')
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(unref(downloadPage.downloading)).toBe(false)
    page = null
  })

  it('clears detail cache and shows unavailable state on 300105/300108/300109 and can retry detail', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT' }))
    mockedBinary.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 300109,
      message: '资料原件缺失',
    }))
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.pageUnavailable)).toBe(true))
    expect(unref(page.unavailableText)).toContain('300109')
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(useMobileMaterialsStore().getCachedDetail('101', 'm1')).toBeNull()
    expect(unref(page.previewMode)).toBe('none')

    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT' }))
    mockedBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: bytesOf('restored text'),
      header: { 'content-type': 'text/plain' },
    })
    page.retryDetail()
    await vi.waitFor(() => expect(unref(page.textContent)).toBe('restored text'))
    expect(unref(page.pageUnavailable)).toBe(false)
    expect(unref(page.previewMode)).toBe('text')
    expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1')
  })

  it('clears detail cache and shows unavailable state when download hits purged or missing original', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'DOCX', originalFileName: 'doc.docx' }))
    mockedBlob.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 300108,
      message: '資料原件已清理',
    }))
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await page.handleDownload()
    expect(unref(page.pageUnavailable)).toBe(true)
    expect(unref(page.unavailableText)).toContain('300108')
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(useMobileMaterialsStore().getCachedDetail('101', 'm1')).toBeNull()
    expect(unref(page.downloadError)).toBe('')
  })

  it('keeps detail and surfaces download errors other than forbidden or unavailable codes', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PDF' }))
    mockedBlob.mockRejectedValueOnce(createHttpError({
      type: 'network',
      message: '',
    }))
    const toast = vi.fn()
    vi.stubGlobal('uni', { ...uni, showToast: toast })
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await page.handleDownload()
    expect(unref(page.pageForbidden)).toBe(false)
    expect(unref(page.pageUnavailable)).toBe(false)
    expect(unref(page.downloadError)).toContain('无法连接')
    expect(unref(page.downloading)).toBe(false)
    expect(toast).toHaveBeenCalledWith({ icon: 'none', title: expect.stringContaining('无法连接') })
  })

  it('reports invalid ids without calling detail API and clears on query change or unload', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm1', fileFormat: 'PDF' }))
    mockedOpenPdf.mockResolvedValueOnce(makePdfController())
    const page = setupPage({ courseId: '101', materialId: '' })
    await vi.waitFor(() => expect(unref(page.hasLoadError)).toBe(true))
    expect(useMobileMaterialsStore().detailError).toContain('无效')
    expect(mockedDetail).not.toHaveBeenCalled()
    expect(mockedOpenPdf).not.toHaveBeenCalled()

    await changeQuery({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await vi.waitFor(() => expect(mockedOpenPdf).toHaveBeenCalledTimes(1))
    const controller = await mockedOpenPdf.mock.results[0].value
    expect(controller.destroy).not.toHaveBeenCalled()

    mockedDetail.mockResolvedValueOnce(makeDetail({ id: 'm2', fileFormat: 'PPTX' }))
    await changeQuery({ courseId: '101', materialId: 'm2' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m2'))
    expect(controller.destroy).toHaveBeenCalledTimes(1)
    await vi.waitFor(() => expect(unref(page.previewMode)).toBe('document'))
    expect(unref(page.courseId)).toBe('101')
    expect(unref(page.materialId)).toBe('m2')

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(useMobileMaterialsStore().currentDetail).toBeNull()
    expect(useMobileMaterialsStore().getCachedDetail('101', 'm1')).toBeNull()
    expect(useMobileMaterialsStore().getCachedDetail('101', 'm2')).toBeNull()
  })

  it('reopens the PDF preview at the target page when navigating after a render failure', async () => {
    setupFakeDocument()
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PDF', originalFileName: 'ch1.pdf' }))
    const first = makePdfController(3)
    const reopened = makePdfController(3)
    mockedOpenPdf.mockResolvedValueOnce(first).mockResolvedValueOnce(reopened)
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(first.renderPage).toHaveBeenCalledTimes(1))
    expect(first.renderPage.mock.calls[0]![0]).toBe(1)

    first.renderPage.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 416,
      code: 300110,
      message: '请求的字节范围无效',
    }))
    page.goNextPdfPage()
    await vi.waitFor(() => expect(unref(page.pdfRenderError)).toContain('300110'))
    expect(unref(page.pdfPage)).toBe(2)

    page.goNextPdfPage()
    await vi.waitFor(() => expect(reopened.renderPage).toHaveBeenCalledTimes(1))
    expect(mockedOpenPdf).toHaveBeenCalledTimes(2)
    expect(first.destroy).toHaveBeenCalledTimes(1)
    expect(reopened.renderPage.mock.calls[0]![0]).toBe(3)
    await vi.waitFor(() => expect(unref(page.pdfRenderError)).toBe(''))
    expect(unref(page.pdfPage)).toBe(3)

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(reopened.destroy).toHaveBeenCalledTimes(1)
  })

  it('aborts an in-flight original download on unload and ignores the late file result', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PPTX', originalFileName: 'slides.pptx' }))
    let capturedSignal: AbortSignal | undefined
    let resolveFile!: (value: Awaited<ReturnType<typeof materialApi.fetchMobileMaterialOriginalBlobApi>>) => void
    const pendingFile = new Promise<Awaited<ReturnType<typeof materialApi.fetchMobileMaterialOriginalBlobApi>>>((resolve) => {
      resolveFile = resolve
    })
    mockedBlob.mockImplementationOnce((_courseId, _materialId, _versionId, _fallback, signal) => {
      capturedSignal = signal
      return pendingFile
    })
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(useMobileMaterialsStore().currentDetail?.id).toBe('m1'))
    await nextTick()

    const downloadPromise = page.handleDownload()
    await vi.waitFor(() => expect(mockedBlob).toHaveBeenCalledTimes(1))
    expect(capturedSignal).toBeInstanceOf(AbortSignal)
    expect(capturedSignal?.aborted).toBe(false)
    expect(unref(page.downloading)).toBe(true)

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(capturedSignal?.aborted).toBe(true)
    expect(unref(page.downloading)).toBe(false)
    resolveFile({ blob: new Blob(['late']), fileName: 'slides.pptx', contentType: 'application/octet-stream' })
    await downloadPromise
    expect(mockedTrigger).not.toHaveBeenCalled()
    expect(unref(page.downloadNotice)).toBe('')
  })

  it('previews TXT content encoded with GB18030 by falling back from strict UTF-8', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({
      fileFormat: 'TXT',
      originalFileName: 'gbk.txt',
    }))
    const gbk = new Uint8Array([0xD6, 0xD0, 0xCE, 0xC4])
    const buffer = gbk.buffer.slice(0)
    mockedBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: buffer,
      header: { 'content-type': 'text/plain' },
    })
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.textContent)).toBe('中文'))
    expect(unref(page.previewError)).toBe('')
  })

  it('aborts a pending PDF open on unload and destroys any late controller without rendering', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({ fileFormat: 'PDF', originalFileName: 'ch1.pdf' }))
    let capturedSignal: AbortSignal | undefined
    let resolveOpen!: (controller: MobilePdfPreviewController) => void
    mockedOpenPdf.mockImplementationOnce((_courseId, _materialId, _versionId, options) => {
      capturedSignal = options?.signal
      return new Promise((resolve) => {
        resolveOpen = resolve
      })
    })
    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(mockedOpenPdf).toHaveBeenCalledTimes(1))
    expect(capturedSignal).toBeInstanceOf(AbortSignal)
    expect(capturedSignal?.aborted).toBe(false)

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(capturedSignal?.aborted).toBe(true)
    const late = makePdfController()
    resolveOpen(late)
    await vi.waitFor(() => expect(late.destroy).toHaveBeenCalledTimes(1))
    expect(late.renderPage).not.toHaveBeenCalled()
    expect(unref(page.previewMode)).toBe('none')
  })

  it('aborts an in-flight text preview request on closePreview/unload', async () => {
    mockedDetail.mockResolvedValueOnce(makeDetail({
      fileFormat: 'TXT',
      originalFileName: 'notes.txt',
    }))
    let capturedSignal: AbortSignal | undefined
    mockedBinary.mockImplementationOnce((_c, _m, _v, options) => {
      capturedSignal = options?.signal
      return new Promise(() => undefined)
    })
    setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(mockedBinary).toHaveBeenCalledTimes(1))
    expect(capturedSignal).toBeInstanceOf(AbortSignal)
    expect(capturedSignal?.aborted).toBe(false)

    hooks.onUnload.mock.calls.at(-1)![0]()
    expect(capturedSignal?.aborted).toBe(true)
  })

  it('clears pageForbidden and restarts preview when refresh succeeds after access is restored', async () => {
    mockedDetail
      .mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT', originalFileName: 'notes.txt' }))
      .mockResolvedValueOnce(makeDetail({ fileFormat: 'TXT', originalFileName: 'notes.txt' }))
    mockedBinary
      .mockRejectedValueOnce(createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权访问' }))
      .mockResolvedValueOnce({
        statusCode: 200,
        data: bytesOf('恢复后的内容'),
        header: { 'content-type': 'text/plain' },
      })

    const page = setupPage({ courseId: '101', materialId: 'm1' })
    await vi.waitFor(() => expect(unref(page.isForbidden)).toBe(true))

    await page.refresh()
    await vi.waitFor(() => expect(unref(page.isForbidden)).toBe(false))
    await vi.waitFor(() => expect(unref(page.textContent)).toBe('恢复后的内容'))
  })
})

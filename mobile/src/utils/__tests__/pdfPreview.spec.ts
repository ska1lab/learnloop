// @vitest-environment node
import type { HttpBinaryResponse } from '@/http/types'
import { fetchMobileMaterialOriginalBinaryApi } from '@/api/materials'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createHttpError, isMobileApiError } from '@/http/tools/enum'
import {
  buildMobilePdfRangeHeader,
  MOBILE_PDF_INITIAL_CHUNK_BYTES,
  openMobilePdfPreview,
  parseMobilePdfContentRangeTotal,
} from '@/utils/pdfPreview'

const pdfjsMock = vi.hoisted(() => {
  const state = {
    transports: [] as any[],
    loadingTasks: [] as any[],
    pages: [] as any[],
    workerSrc: '',
  }
  class FakeRangeTransport {
    length: number
    initialData: Uint8Array
    progressiveDone: boolean
    contentDispositionFilename?: string
    ranges: Array<{ begin: number, chunk: Uint8Array }> = []
    requestCalls: Array<{ begin: number, end: number }> = []
    constructor(length: number, initialData: Uint8Array, progressiveDone = false, contentDispositionFilename?: string) {
      this.length = length
      this.initialData = initialData
      this.progressiveDone = progressiveDone
      this.contentDispositionFilename = contentDispositionFilename
    }

    onDataRange(begin: number, chunk: Uint8Array) {
      this.ranges.push({ begin, chunk })
    }

    requestDataRange(begin: number, end: number) {
      this.requestCalls.push({ begin, end })
    }
  }
  const getDocument = vi.fn((options: Record<string, any>) => {
    if (options.range) {
      state.transports.push(options.range)
    }
    const task = {
      options,
      destroy: vi.fn(async () => undefined),
      promise: Promise.resolve({
        numPages: 2,
        getPage: vi.fn(async (pageNumber: number) => {
          const page = state.pages[pageNumber - 1] ?? state.pages[0]
          return page
        }),
      }),
    }
    state.loadingTasks.push(task)
    return task
  })
  return {
    state,
    module: {
      GlobalWorkerOptions: {
        get workerSrc() {
          return state.workerSrc
        },
        set workerSrc(value: string) {
          state.workerSrc = value
        },
      },
      PDFDataRangeTransport: FakeRangeTransport,
      getDocument,
    },
  }
})

vi.mock('@/api/materials', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/materials')>()
  return {
    ...actual,
    fetchMobileMaterialOriginalBinaryApi: vi.fn(),
  }
})

vi.mock('pdfjs-dist', () => pdfjsMock.module)
vi.mock('pdfjs-dist/build/pdf.worker.min.mjs?url', () => ({ default: '/assets/pdf.worker.min.js' }))

function makePage(width = 600, height = 800) {
  const renderTask = {
    promise: Promise.resolve(),
    cancel: vi.fn(),
  }
  const page = {
    getViewport: vi.fn(({ scale }: { scale: number }) => ({ width: width * scale, height: height * scale })),
    render: vi.fn(() => renderTask),
    cleanup: vi.fn(),
  }
  pdfjsMock.state.pages.push(page)
  return { page, renderTask }
}

function makeCanvas() {
  return { width: 0, height: 0, style: {} } as any
}

const mockedDefaultFetcher = vi.mocked(fetchMobileMaterialOriginalBinaryApi)

function binaryResponse(overrides: Partial<HttpBinaryResponse> = {}): HttpBinaryResponse {
  return {
    statusCode: 206,
    data: new Uint8Array(64).buffer,
    header: {
      'content-type': 'application/pdf',
      'content-range': 'bytes 0-63/100',
      'content-disposition': 'inline',
    },
    ...overrides,
  }
}

describe('mobile pdfPreview', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockedDefaultFetcher.mockReset()
    pdfjsMock.state.transports = []
    pdfjsMock.state.loadingTasks = []
    pdfjsMock.state.pages = []
    pdfjsMock.state.workerSrc = ''
  })

  it('builds byte range headers and parses total length from Content-Range safely', () => {
    expect(MOBILE_PDF_INITIAL_CHUNK_BYTES).toBe(65536)
    expect(buildMobilePdfRangeHeader(0, 65536)).toBe('bytes=0-65535')
    expect(buildMobilePdfRangeHeader(65536, 131072)).toBe('bytes=65536-131071')
    expect(buildMobilePdfRangeHeader(10, 10)).toBe('bytes=10-10')
    expect(parseMobilePdfContentRangeTotal('bytes 0-63/100')).toBe(100)
    expect(parseMobilePdfContentRangeTotal('bytes 0-1/*')).toBeNull()
    expect(parseMobilePdfContentRangeTotal('invalid')).toBeNull()
    expect(parseMobilePdfContentRangeTotal(null)).toBeNull()
    expect(parseMobilePdfContentRangeTotal('bytes 0-1/0')).toBeNull()
  })

  it('opens a protected Range PDF, renders pages with viewport scaling and requests only missing ranges', async () => {
    const { page, renderTask } = makePage(600, 800)
    const requested: string[] = []
    const fetcher = vi.fn(async (range: string) => {
      requested.push(range)
      if (range === 'bytes=0-65535') {
        return binaryResponse({
          header: {
            'content-type': 'application/pdf',
            'content-range': 'bytes 0-65535/100000',
          },
          data: new Uint8Array(65536).buffer,
        })
      }
      return binaryResponse({
        header: {
          'content-type': 'application/pdf',
          'content-range': 'bytes 65536-131071/100000',
        },
        data: new Uint8Array(65536).buffer,
      })
    })

    const controller = await openMobilePdfPreview('101', '7', '9', { fetcher })
    expect(requested).toEqual(['bytes=0-65535'])
    expect(pdfjsMock.state.workerSrc).toBe('/assets/pdf.worker.min.js')
    expect(pdfjsMock.state.loadingTasks[0].options).toMatchObject({
      disableAutoFetch: true,
      disableStream: true,
      cMapUrl: '/vendor/pdfjs/cmaps/',
      cMapPacked: true,
      standardFontDataUrl: '/vendor/pdfjs/standard_fonts/',
      wasmUrl: '/vendor/pdfjs/wasm/',
      iccUrl: '/vendor/pdfjs/iccs/',
    })
    const transport = pdfjsMock.state.transports[0]
    expect(transport.length).toBe(100000)
    expect(transport.initialData.byteLength).toBe(65536)

    // 模拟 PDF.js 向传输层索取后续分片
    transport.requestDataRange(65536, 131072)
    await vi.waitFor(() => expect(transport.ranges.length).toBe(1))
    expect(requested).toContain('bytes=65536-131071')
    expect(transport.ranges[0].chunk.byteLength).toBe(65536)

    expect(controller.pageCount).toBe(2)
    const canvas = makeCanvas()
    const result = await controller.renderPage(1, canvas, { maxWidth: 360, devicePixelRatio: 2 })
    expect(result).toEqual({ width: 720, height: 960 })
    expect(canvas.width).toBe(720)
    expect(canvas.height).toBe(960)
    expect(canvas.style).toEqual({ width: '360px', height: '480px' })
    expect(page.getViewport).toHaveBeenNthCalledWith(1, { scale: 1 })
    expect(page.getViewport).toHaveBeenNthCalledWith(2, { scale: 0.6 })
    expect(page.render).toHaveBeenCalledWith(expect.objectContaining({
      canvas,
      viewport: { width: 360, height: 480 },
      transform: [2, 0, 0, 2, 0, 0],
    }))
    expect(page.cleanup).toHaveBeenCalledTimes(1)

    await expect(controller.renderPage(3, canvas)).rejects.toThrow('页码超出范围')

    controller.destroy()
    expect(pdfjsMock.state.loadingTasks[0].destroy).toHaveBeenCalledTimes(1)
    controller.destroy()
    expect(pdfjsMock.state.loadingTasks[0].destroy).toHaveBeenCalledTimes(1)
    expect(renderTask.cancel).not.toHaveBeenCalled()
    await expect(controller.renderPage(1, canvas)).rejects.toMatchObject({ type: 'canceled' })
  })

  it('supports a full 200 original response and rejects missing range metadata', async () => {
    makePage()
    const fullFetcher = vi.fn(async () => binaryResponse({
      statusCode: 200,
      header: { 'content-type': 'application/pdf' },
      data: new Uint8Array(12).buffer,
    }))
    const controller = await openMobilePdfPreview('101', '7', '9', { fetcher: fullFetcher })
    expect(pdfjsMock.state.transports[0].length).toBe(12)
    controller.destroy()

    const missingRangeFetcher = vi.fn(async () => binaryResponse({
      statusCode: 206,
      header: { 'content-type': 'application/pdf' },
    }))
    const error = await openMobilePdfPreview('101', '7', '9', { fetcher: missingRangeFetcher }).catch(err => err)
    expect(isMobileApiError(error)).toBe(true)
    expect(error.type).toBe('invalid_response')
  })

  it('destroys loadingTask and rejects pending getPage promptly when a Range fetch fails with 403', async () => {
    const pendingPage = new Promise<any>(() => undefined)
    let failNext = false
    const fetcher = vi.fn(async () => {
      if (failNext) {
        throw createHttpError({
          type: 'http',
          statusCode: 403,
          code: 403,
          message: '无权访问该课程资料',
        })
      }
      return binaryResponse()
    })
    pdfjsMock.module.getDocument.mockImplementationOnce((options: Record<string, any>) => {
      if (options.range) {
        pdfjsMock.state.transports.push(options.range)
      }
      const task = {
        options,
        destroy: vi.fn(async () => undefined),
        promise: Promise.resolve({
          numPages: 2,
          getPage: vi.fn(() => pendingPage),
        }),
      }
      pdfjsMock.state.loadingTasks.push(task)
      return task
    })

    const controller = await openMobilePdfPreview('101', '7', '9', { fetcher })
    const transport = pdfjsMock.state.transports[0]
    const task = pdfjsMock.state.loadingTasks[0]

    const renderPromise = controller.renderPage(2, makeCanvas()).catch(err => err)
    await vi.waitFor(() => expect(fetcher).toHaveBeenCalledTimes(1))
    failNext = true
    transport.requestDataRange(64, 128)

    const error = await renderPromise
    expect(isMobileApiError(error)).toBe(true)
    expect((error as any).statusCode).toBe(403)
    expect(transport.ranges).toHaveLength(0)
    expect(task.destroy).toHaveBeenCalledTimes(1)
    controller.destroy()
  })

  it('aborts loadingTask and surfaces original range API errors instead of passing empty chunks', async () => {
    makePage()
    let failNext = false
    const fetcher = vi.fn(async () => {
      if (failNext) {
        throw createHttpError({
          type: 'http',
          statusCode: 416,
          code: 300110,
          message: '请求的字节范围无效',
        })
      }
      return binaryResponse()
    })
    const controller = await openMobilePdfPreview('101', '7', '9', { fetcher })
    const transport = pdfjsMock.state.transports[0]
    const task = pdfjsMock.state.loadingTasks[0]
    failNext = true
    transport.requestDataRange(64, 128)
    await vi.waitFor(() => expect(task.destroy).toHaveBeenCalledTimes(1))
    expect(transport.ranges).toHaveLength(0)

    const canvas = makeCanvas()
    const error = await controller.renderPage(1, canvas).catch(err => err)
    expect(isMobileApiError(error)).toBe(true)
    expect(error.statusCode).toBe(416)
    expect(error.code).toBe(300110)
    controller.destroy()
  })

  it('uses the authenticated default fetcher with AbortSignal and ignores late chunks after destroy', async () => {
    let resolveSecond!: (value: HttpBinaryResponse) => void
    const second = new Promise<HttpBinaryResponse>((resolve) => {
      resolveSecond = resolve
    })
    mockedDefaultFetcher
      .mockResolvedValueOnce(binaryResponse({
        header: { 'content-type': 'application/pdf', 'content-range': 'bytes 0-63/100' },
        data: new Uint8Array(64).buffer,
      }))
      .mockReturnValueOnce(second)
    makePage()

    const controller = await openMobilePdfPreview('101', '7', '9')
    expect(mockedDefaultFetcher).toHaveBeenCalledWith('101', '7', '9', {
      range: 'bytes=0-65535',
      signal: expect.any(AbortSignal),
    })
    const signal = mockedDefaultFetcher.mock.calls[0]![3]!.signal as AbortSignal
    expect(signal.aborted).toBe(false)

    const transport = pdfjsMock.state.transports[0]
    transport.requestDataRange(64, 128)
    await vi.waitFor(() => expect(mockedDefaultFetcher).toHaveBeenCalledTimes(2))
    expect(mockedDefaultFetcher.mock.calls[1]![3]).toEqual({
      range: 'bytes=64-127',
      signal,
    })
    expect(transport.ranges).toHaveLength(0)

    controller.destroy()
    expect(signal.aborted).toBe(true)
    resolveSecond(binaryResponse({
      header: { 'content-type': 'application/pdf', 'content-range': 'bytes 64-127/100' },
      data: new Uint8Array(64).buffer,
    }))
    await Promise.resolve()
    await Promise.resolve()
    expect(transport.ranges).toHaveLength(0)
  })

  it('rejects subsequent renders as canceled after a failed range destroys the controller', async () => {
    makePage()
    let failNext = false
    const fetcher = vi.fn(async () => {
      if (failNext) {
        throw createHttpError({
          type: 'http',
          statusCode: 416,
          code: 300110,
          message: '请求的字节范围无效',
        })
      }
      return binaryResponse()
    })
    const controller = await openMobilePdfPreview('101', '7', '9', { fetcher })
    const transport = pdfjsMock.state.transports[0]
    const task = pdfjsMock.state.loadingTasks[0]
    failNext = true
    transport.requestDataRange(64, 128)
    await vi.waitFor(() => expect(task.destroy).toHaveBeenCalledTimes(1))
    failNext = false

    const canvas = makeCanvas()
    const firstError = await controller.renderPage(1, canvas).catch(err => err)
    expect(isMobileApiError(firstError)).toBe(true)
    expect((firstError as any).code).toBe(300110)

    const secondError = await controller.renderPage(1, canvas).catch(err => err)
    expect(isMobileApiError(secondError)).toBe(true)
    expect((secondError as any).type).toBe('canceled')
    controller.destroy()
  })

  it('keeps the newer active render task when an overlapping render finishes after it starts', async () => {
    const cancelFirst = vi.fn()
    const cancelSecond = vi.fn()
    let rejectFirst!: (reason: unknown) => void
    let resolveSecond!: () => void
    const firstTask = {
      promise: new Promise<void>((_, reject) => {
        rejectFirst = reject
      }),
      cancel: cancelFirst,
    }
    const secondTask = {
      promise: new Promise<void>((resolve) => {
        resolveSecond = resolve
      }),
      cancel: cancelSecond,
    }
    const firstPage = {
      getViewport: vi.fn(() => ({ width: 600, height: 800 })),
      render: vi.fn(() => firstTask),
      cleanup: vi.fn(),
    }
    const secondPage = {
      getViewport: vi.fn(() => ({ width: 600, height: 800 })),
      render: vi.fn(() => secondTask),
      cleanup: vi.fn(),
    }
    pdfjsMock.state.pages = [firstPage, secondPage]
    const controller = await openMobilePdfPreview('101', '7', '9', {
      fetcher: vi.fn(async () => binaryResponse()),
    })

    const firstRender = controller.renderPage(1, makeCanvas()).catch(err => err)
    await vi.waitFor(() => expect(firstPage.render).toHaveBeenCalledTimes(1))
    const secondRender = controller.renderPage(2, makeCanvas()).catch(err => err)
    await vi.waitFor(() => expect(secondPage.render).toHaveBeenCalledTimes(1))
    expect(cancelFirst).toHaveBeenCalledTimes(1)

    rejectFirst(Object.assign(new Error('cancelled'), { name: 'RenderingCancelledException' }))
    const firstError = await firstRender
    expect(isMobileApiError(firstError)).toBe(true)
    expect((firstError as any).type).toBe('canceled')

    controller.destroy()
    expect(cancelSecond).toHaveBeenCalledTimes(1)
    resolveSecond()
    const secondError = await secondRender
    expect(isMobileApiError(secondError)).toBe(true)
    expect((secondError as any).type).toBe('canceled')
  })

  it('aborts an in-flight initial Range request when the external signal aborts and detaches listeners', async () => {
    const external = new AbortController()
    const removeSpy = vi.spyOn(external.signal, 'removeEventListener')
    let rejectInitial!: (reason: unknown) => void
    const pendingInitial = new Promise<HttpBinaryResponse>((_, reject) => {
      rejectInitial = reject
    })
    mockedDefaultFetcher.mockReturnValueOnce(pendingInitial)

    const opening = openMobilePdfPreview('101', '7', '9', { signal: external.signal })
    await vi.waitFor(() => expect(mockedDefaultFetcher).toHaveBeenCalledTimes(1))
    expect(mockedDefaultFetcher).toHaveBeenCalledWith('101', '7', '9', {
      range: 'bytes=0-65535',
      signal: expect.any(AbortSignal),
    })
    const internalSignal = mockedDefaultFetcher.mock.calls[0]![3]!.signal as AbortSignal
    expect(internalSignal.aborted).toBe(false)

    external.abort()
    expect(internalSignal.aborted).toBe(true)
    rejectInitial(createHttpError({ type: 'canceled', message: '请求已取消' }))
    const error = await opening.catch(err => err)
    expect(isMobileApiError(error)).toBe(true)
    expect((error as any).type).toBe('canceled')
    expect(removeSpy).toHaveBeenCalledWith('abort', expect.any(Function))
  })

  it('rejects immediately when the external signal is already aborted without starting a fetch', async () => {
    const external = new AbortController()
    external.abort()
    const error = await openMobilePdfPreview('101', '7', '9', { signal: external.signal }).catch(err => err)
    expect(isMobileApiError(error)).toBe(true)
    expect((error as any).type).toBe('canceled')
    expect(mockedDefaultFetcher).not.toHaveBeenCalled()
  })

  it('detaches the external abort listener when the preview is destroyed', async () => {
    const external = new AbortController()
    const addSpy = vi.spyOn(external.signal, 'addEventListener')
    const removeSpy = vi.spyOn(external.signal, 'removeEventListener')
    mockedDefaultFetcher.mockResolvedValueOnce(binaryResponse({
      header: { 'content-type': 'application/pdf', 'content-range': 'bytes 0-63/100' },
      data: new Uint8Array(64).buffer,
    }))
    const controller = await openMobilePdfPreview('101', '7', '9', { signal: external.signal })
    expect(addSpy).toHaveBeenCalledWith('abort', expect.any(Function), { once: true })
    controller.destroy()
    expect(removeSpy).toHaveBeenCalledWith('abort', expect.any(Function))
  })
})

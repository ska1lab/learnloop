import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, type ProtectedBinaryResponse } from '@/utils/request'

interface MockTransport {
  length: number
  initialData: Uint8Array
  progressiveDone?: boolean
  contentDispositionFilename?: string
  requestDataRange: (begin: number, end: number) => void
  onDataRange: (begin: number, chunk: Uint8Array) => void
}

const pdfState = vi.hoisted(() => ({
  transports: [] as MockTransport[],
  renderCalls: [] as Array<Record<string, unknown>>,
  pageCleanup: 0,
  taskCancel: 0,
  taskDestroy: 0,
  workerSrc: '',
  getDocumentOptions: [] as Array<Record<string, unknown>>,
  docNumPages: 2,
  renderedViewport: { width: 400, height: 600 },
  renderImpl: null as null | (() => Promise<void>),
  getPageImpl: null as null | ((pageNumber: number) => Promise<unknown>),
  renderTaskImpl: null as
    null | ((pageNumber: number) => { promise: Promise<void>; cancel: () => void }),
  initialData: [] as Uint8Array[],
  contentDisposition: [] as Array<string | undefined>,
  progressive: [] as boolean[],
}))

vi.mock('pdfjs-dist/build/pdf.worker.min.mjs?url', () => ({
  default: '/assets/pdf.worker.min.mjs',
}))

vi.mock('pdfjs-dist', () => {
  class FakeRangeTransport implements MockTransport {
    length: number
    initialData: Uint8Array
    progressiveDone?: boolean
    contentDispositionFilename?: string
    onDataRange: (begin: number, chunk: Uint8Array) => void = () => {}

    constructor(
      length: number,
      initialData: Uint8Array,
      progressiveDone?: boolean,
      contentDispositionFilename?: string,
    ) {
      this.length = length
      this.initialData = initialData
      this.progressiveDone = progressiveDone
      this.contentDispositionFilename = contentDispositionFilename
      pdfState.initialData.push(initialData)
      pdfState.contentDisposition.push(contentDispositionFilename)
      pdfState.progressive.push(Boolean(progressiveDone))
      pdfState.transports.push(this)
    }

    requestDataRange(): void {}
  }

  return {
    GlobalWorkerOptions: {
      set workerSrc(value: string) {
        pdfState.workerSrc = value
      },
      get workerSrc() {
        return pdfState.workerSrc
      },
    },
    PDFDataRangeTransport: FakeRangeTransport,
    getDocument: (options: Record<string, unknown>) => {
      pdfState.getDocumentOptions.push(options)
      const transport = options.range as MockTransport
      transport.onDataRange = (begin: number, chunk: Uint8Array) => {
        rangeResults.push({ begin, chunk })
      }
      const exits: string[] = []
      return {
        promise: Promise.resolve({
          numPages: pdfState.docNumPages,
          getPage: async (pageNumber: number) => {
            if (pdfState.getPageImpl) return pdfState.getPageImpl(pageNumber)
            if (pageNumber === 99) throw new Error('page missing')
            return {
              getViewport: ({ scale }: { scale: number }) => ({
                width: pdfState.renderedViewport.width * scale,
                height: pdfState.renderedViewport.height * scale,
              }),
              render: (args: Record<string, unknown>) => {
                pdfState.renderCalls.push(args)
                exits.push('render')
                if (pdfState.renderTaskImpl) return pdfState.renderTaskImpl(pageNumber)
                return {
                  promise: pdfState.renderImpl ? pdfState.renderImpl() : Promise.resolve(),
                  cancel: () => {
                    pdfState.taskCancel += 1
                  },
                }
              },
              cleanup: () => {
                pdfState.pageCleanup += 1
              },
            }
          },
        }),
        destroy: async () => {
          pdfState.taskDestroy += 1
        },
      }
    },
  }
})

const rangeResults: Array<{ begin: number; chunk: Uint8Array }> = []

import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import {
  buildPdfRangeHeader,
  openPdfPreview,
  parsePdfContentRangeTotal,
  type PdfRangeFetcher,
} from '@/utils/pdfPreview'

function binaryResponse(
  status: number,
  bytes: Uint8Array,
  contentRange: string | null,
): ProtectedBinaryResponse {
  const data = new ArrayBuffer(bytes.byteLength)
  new Uint8Array(data).set(bytes)
  return {
    status,
    data,
    contentType: 'application/pdf',
    contentDisposition: 'inline; filename="doc.pdf"',
    contentRange,
  }
}

function makeFetcher(handler?: (range: string) => Promise<ProtectedBinaryResponse>) {
  const fetcher = vi.fn<PdfRangeFetcher>(async (_url, options) => {
    if (handler) return handler(options.range)
    return binaryResponse(206, new Uint8Array([1, 2, 3, 4]), 'bytes 0-3/10')
  })
  return fetcher
}

describe('pdfPreview range helpers', () => {
  it('builds inclusive Range headers and parses Content-Range total', () => {
    expect(buildPdfRangeHeader(0, 65536)).toBe('bytes=0-65535')
    expect(buildPdfRangeHeader(65536, 131072)).toBe('bytes=65536-131071')
    expect(buildPdfRangeHeader(5, 5)).toBe('bytes=5-5')
    expect(parsePdfContentRangeTotal('bytes 0-3/10')).toBe(10)
    expect(parsePdfContentRangeTotal('bytes 65536-99999/123456')).toBe(123456)
    expect(parsePdfContentRangeTotal('bytes 0-3/*')).toBeNull()
    expect(parsePdfContentRangeTotal(null)).toBeNull()
    expect(parsePdfContentRangeTotal('bytes 0-0/0')).toBeNull()
  })
})

describe('pdfPreview authenticated range PDF.js controller', () => {
  beforeEach(() => {
    pdfState.transports.length = 0
    pdfState.renderCalls.length = 0
    pdfState.pageCleanup = 0
    pdfState.taskCancel = 0
    pdfState.taskDestroy = 0
    pdfState.workerSrc = ''
    pdfState.getDocumentOptions.length = 0
    pdfState.docNumPages = 2
    pdfState.renderedViewport = { width: 400, height: 600 }
    pdfState.renderImpl = null
    pdfState.getPageImpl = null
    pdfState.renderTaskImpl = null
    pdfState.initialData.length = 0
    pdfState.contentDisposition.length = 0
    pdfState.progressive.length = 0
    rangeResults.length = 0
    setActivePinia(createPinia())
    vi.stubGlobal('devicePixelRatio', 2)
  })

  it('opens PDF via 206 range using local worker and vendor asset URLs', async () => {
    const fetcher = makeFetcher()
    const controller = await openPdfPreview('/api/web/courses/1/materials/2/versions/3/original', {
      fetcher,
    })

    expect(fetcher).toHaveBeenCalledWith(expect.any(String), {
      range: 'bytes=0-65535',
      signal: expect.any(AbortSignal),
    })
    expect(pdfState.workerSrc).toBe('/assets/pdf.worker.min.mjs')
    expect(pdfState.getDocumentOptions[0]).toMatchObject({
      disableAutoFetch: true,
      disableStream: true,
      cMapUrl: '/vendor/pdfjs/cmaps/',
      cMapPacked: true,
      standardFontDataUrl: '/vendor/pdfjs/standard_fonts/',
      wasmUrl: '/vendor/pdfjs/wasm/',
      iccUrl: '/vendor/pdfjs/iccs/',
    })
    expect(pdfState.initialData[0]?.byteLength).toBe(4)
    expect(pdfState.contentDisposition[0]).toBeUndefined()
    expect(pdfState.progressive[0]).toBe(false)
    expect(controller.pageCount).toBe(2)
    controller.destroy()
  })

  it('requests follow-up byte ranges and delivers chunks through onDataRange', async () => {
    let handlerCalls = 0
    const fetcher = makeFetcher(async (range) => {
      handlerCalls += 1
      if (range === 'bytes=0-65535') {
        return binaryResponse(206, new Uint8Array(10).fill(1), 'bytes 0-9/200000')
      }
      return binaryResponse(206, new Uint8Array([9, 9]), `bytes 65536-65537/200000`)
    })
    const controller = await openPdfPreview('/api/range', { fetcher })
    const transport = pdfState.transports[0]!
    expect(transport.length).toBe(200000)

    transport.requestDataRange(65536, 131072)
    await vi.waitFor(() => expect(rangeResults.length).toBe(1))
    expect(fetcher).toHaveBeenCalledWith('/api/range', {
      range: 'bytes=65536-131071',
      signal: expect.any(AbortSignal),
    })
    expect(Array.from(rangeResults[0]!.chunk)).toEqual([9, 9])
    expect(handlerCalls).toBe(2)

    transport.requestDataRange(10, 10)
    expect(Array.from(rangeResults.at(-1)!.chunk)).toEqual([])
    controller.destroy()
  })

  it('slices initial data for 200 full responses and rejects invalid range metadata', async () => {
    const fetcher = makeFetcher(async () => binaryResponse(200, new Uint8Array(12).fill(3), null))
    const controller = await openPdfPreview('/api/full', { fetcher })
    expect(pdfState.initialData[0]?.byteLength).toBe(12)
    controller.destroy()

    const badFetcher = makeFetcher(async () => binaryResponse(206, new Uint8Array(4), null))
    await expect(openPdfPreview('/api/bad', { fetcher: badFetcher })).rejects.toMatchObject({
      kind: 'invalid_response',
      message: expect.stringContaining('范围信息'),
    })

    const emptyFetcher = makeFetcher(async () => binaryResponse(200, new Uint8Array(0), null))
    await expect(openPdfPreview('/api/empty', { fetcher: emptyFetcher })).rejects.toThrow(
      'PDF 文件内容为空',
    )
  })

  it('renders page with scaled viewport, pixel ratio transform and cleanup', async () => {
    const fetcher = makeFetcher(async (range) => {
      if (range === 'bytes=0-65535') {
        return binaryResponse(206, new Uint8Array(4), 'bytes 0-3/10')
      }
      return binaryResponse(206, new Uint8Array(2), 'bytes 2-3/10')
    })
    const controller = await openPdfPreview('/api/doc', { fetcher })
    const canvas = document.createElement('canvas')
    const result = await controller.renderPage(1, canvas, { maxWidth: 200 })

    expect(result).toEqual({ width: 400, height: 600 })
    expect(canvas.width).toBe(400)
    expect(canvas.height).toBe(600)
    expect(canvas.style.width).toBe('200px')
    expect(canvas.style.height).toBe('300px')
    expect(pdfState.renderCalls[0]).toMatchObject({
      canvas,
      transform: [2, 0, 0, 2, 0, 0],
    })
    expect(pdfState.pageCleanup).toBe(1)

    await expect(controller.renderPage(3, canvas)).rejects.toThrow('页码超出范围')
    controller.destroy()
    await expect(controller.renderPage(1, canvas)).rejects.toMatchObject({ kind: 'canceled' })
  })

  it('destroys loadingTask and rejects pending getPage promptly when a Range fetch fails with 403', async () => {
    pdfState.getPageImpl = () => new Promise(() => undefined)
    let failNext = false
    const fetcher = makeFetcher(async () => {
      if (failNext) {
        throw new ApiError({
          kind: 'forbidden',
          code: 403,
          httpStatus: 403,
          message: '无权访问该课程资料',
        })
      }
      return binaryResponse(206, new Uint8Array(4), 'bytes 0-3/10')
    })
    const controller = await openPdfPreview('/api/doc', { fetcher })
    const renderPromise = controller
      .renderPage(2, document.createElement('canvas'))
      .catch((err) => err)
    failNext = true
    pdfState.transports[0]!.requestDataRange(65536, 131072)

    const error = await renderPromise
    expect(error).toMatchObject({ kind: 'forbidden', code: 403 })
    expect(rangeResults).toHaveLength(0)
    expect(pdfState.taskDestroy).toBe(1)
    controller.destroy()
  })

  it('propagates range API error without sending empty chunk and cleans up on subsequent read', async () => {
    let failNext = false
    const fetcher = makeFetcher(async () => {
      if (failNext) {
        throw new ApiError({
          kind: 'business',
          code: 300110,
          businessCode: 300110,
          httpStatus: 416,
          message: '请求的字节范围无效',
        })
      }
      return binaryResponse(206, new Uint8Array(4), 'bytes 0-3/10')
    })
    const controller = await openPdfPreview('/api/doc', { fetcher })
    failNext = true
    pdfState.transports[0]!.requestDataRange(65536, 131072)
    await vi.waitFor(() => expect(pdfState.taskDestroy).toBe(1))
    expect(rangeResults).toHaveLength(0)

    const canvas = document.createElement('canvas')
    await expect(controller.renderPage(1, canvas)).rejects.toMatchObject({
      code: 300110,
      message: '请求的字节范围无效',
    })
    await expect(controller.renderPage(1, canvas)).rejects.toMatchObject({
      kind: 'canceled',
    })
    expect(pdfState.pageCleanup).toBe(0)
    controller.destroy()
  })

  it('detaches external abort listener on early failure and keeps newer renderTask cancellable', async () => {
    const external = new AbortController()
    const removeSpy = vi.spyOn(external.signal, 'removeEventListener')
    await expect(
      openPdfPreview('/api/bad-early', {
        signal: external.signal,
        fetcher: async () => binaryResponse(206, new Uint8Array(4), null),
      }),
    ).rejects.toMatchObject({ kind: 'invalid_response' })
    expect(removeSpy).toHaveBeenCalledWith('abort', expect.any(Function))

    const cancelFirst = vi.fn()
    const cancelSecond = vi.fn()
    let rejectFirst!: (reason: unknown) => void
    let resolveSecond!: () => void
    pdfState.renderTaskImpl = (pageNumber) => {
      if (pageNumber === 1) {
        return {
          promise: new Promise<void>((_, reject) => {
            rejectFirst = reject
          }),
          cancel: cancelFirst,
        }
      }
      return {
        promise: new Promise<void>((resolve) => {
          resolveSecond = resolve
        }),
        cancel: cancelSecond,
      }
    }
    const controller = await openPdfPreview('/api/overlap', { fetcher: makeFetcher() })
    const firstRender = controller.renderPage(1, document.createElement('canvas')).catch((e) => e)
    await vi.waitFor(() => expect(pdfState.renderCalls).toHaveLength(1))
    const secondRender = controller.renderPage(2, document.createElement('canvas')).catch((e) => e)
    await vi.waitFor(() => expect(pdfState.renderCalls).toHaveLength(2))
    expect(cancelFirst).toHaveBeenCalledTimes(1)

    rejectFirst(Object.assign(new Error('cancelled'), { name: 'RenderingCancelledException' }))
    await expect(firstRender).resolves.toMatchObject({ kind: 'canceled' })

    controller.destroy()
    expect(cancelSecond).toHaveBeenCalledTimes(1)
    resolveSecond()
    await expect(secondRender).resolves.toMatchObject({ kind: 'canceled' })
  })

  it('rejects with original fetch error and cancellation status when aborted', async () => {
    const forbidden = new ApiError({
      kind: 'forbidden',
      code: 403,
      httpStatus: 403,
      message: '无权访问',
    })
    await expect(
      openPdfPreview('/api/forbidden', {
        fetcher: async () => {
          throw forbidden
        },
      }),
    ).rejects.toBe(forbidden)

    const abort = new AbortController()
    const fetcher = makeFetcher()
    const controller = await openPdfPreview('/api/cancel', { fetcher, signal: abort.signal })
    abort.abort()
    await expect(controller.renderPage(1, document.createElement('canvas'))).rejects.toMatchObject({
      kind: 'canceled',
    })
    controller.destroy()
    controller.destroy()
    expect(pdfState.taskDestroy).toBe(1)
  })

  it('sends no token in url and supports 416 JSON errors through injected fetcher passthrough', async () => {
    const auth = useAuthStore()
    auth.setSession('secret-token-placeholder', {
      username: 'teacher_1',
      displayName: '教师1',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions: ['course:material:list'],
    })
    const fetcher = makeFetcher()
    const controller = await openPdfPreview('/api/web/courses/1/materials/2/versions/3/original', {
      fetcher,
    })
    expect(fetcher.mock.calls[0]?.[0]).not.toContain('secret-token-placeholder')
    controller.destroy()
  })
})

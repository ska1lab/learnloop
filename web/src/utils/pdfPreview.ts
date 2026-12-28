import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy, RenderTask } from 'pdfjs-dist'
import pdfWorkerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url'
import {
  ApiError,
  fetchProtectedBinary,
  isApiError,
  type ProtectedBinaryResponse,
} from '@/utils/request'

export const PDF_INITIAL_CHUNK_BYTES = 64 * 1024

export interface PdfRangeFetchOptions {
  range: string
  signal?: AbortSignal
}

export type PdfRangeFetcher = (
  url: string,
  options: PdfRangeFetchOptions,
) => Promise<ProtectedBinaryResponse>

export interface PdfRenderOptions {
  maxWidth?: number
  /** 设备像素比，默认取 window.devicePixelRatio（缺失时为 1） */
  devicePixelRatio?: number
}

export interface PdfRenderResult {
  width: number
  height: number
}

export interface PdfPreviewController {
  pageCount: number
  renderPage(
    pageNumber: number,
    canvas: HTMLCanvasElement,
    options?: PdfRenderOptions,
  ): Promise<PdfRenderResult>
  destroy(): void
}

export interface OpenPdfPreviewOptions {
  signal?: AbortSignal
  fetcher?: PdfRangeFetcher
}

let workerConfigured = false

function vendorAssetUrl(relativePath: string): string {
  const base = (import.meta.env.BASE_URL || '/').replace(/\/?$/, '/')
  return `${base}vendor/pdfjs/${relativePath}`
}

export function buildPdfRangeHeader(begin: number, endExclusive: number): string {
  const last = Math.max(begin, endExclusive - 1)
  return `bytes=${begin}-${last}`
}

export function parsePdfContentRangeTotal(header: string | null | undefined): number | null {
  if (!header) return null
  const match = /bytes\s+\d+-\d+\/(\d+)/i.exec(header)
  if (!match?.[1]) return null
  const total = Number(match[1])
  return Number.isSafeInteger(total) && total > 0 ? total : null
}

function toUint8Array(buffer: ArrayBuffer): Uint8Array {
  return new Uint8Array(buffer)
}

function defaultRangeFetcher(url: string, options: PdfRangeFetchOptions) {
  return fetchProtectedBinary(url, {
    range: options.range,
    signal: options.signal,
    timeout: 120000,
  })
}

function describePdfLoadError(error: unknown, fallbackError: unknown): Error {
  if (isApiError(fallbackError)) {
    return fallbackError
  }
  if (isApiError(error)) {
    return error
  }
  if (error instanceof Error && error.name === 'AbortException') {
    return new ApiError({ kind: 'canceled', code: null, message: '预览已取消' })
  }
  return new Error('PDF 文件解析失败，文件可能已损坏或格式无效')
}

/**
 * 通过逐请求鉴权的 HTTP Range 打开 PDF 原件，返回按页渲染控制器。
 * 仅使用本地打包的 PDF.js worker/CMap/字体资源，不依赖外部 CDN，不将令牌放入 URL。
 */
export async function openPdfPreview(
  url: string,
  options: OpenPdfPreviewOptions = {},
): Promise<PdfPreviewController> {
  const fetchRange: PdfRangeFetcher = options.fetcher ?? defaultRangeFetcher
  const abortController = new AbortController()
  const externalSignal = options.signal
  let externallyAborted = false
  let loadingTask: PDFDocumentLoadingTask | null = null
  let pdfDocument: PDFDocumentProxy | null = null
  let activeRenderTask: RenderTask | null = null
  let destroyed = false
  let lastRangeError: unknown = null
  let rejectRangeFailure: ((error: Error) => void) | null = null
  const rangeFailurePromise = new Promise<never>((_, reject) => {
    rejectRangeFailure = reject
  })
  rangeFailurePromise.catch(() => undefined)

  const destroyLoadingTask = () => {
    const task = loadingTask
    loadingTask = null
    if (task) {
      void task.destroy().catch(() => undefined)
    }
  }

  let detachExternalAbort = () => {}
  if (externalSignal) {
    if (externalSignal.aborted) {
      externallyAborted = true
      abortController.abort()
    } else {
      const onExternalAbort = () => {
        externallyAborted = true
        abortController.abort()
        destroyLoadingTask()
      }
      externalSignal.addEventListener('abort', onExternalAbort, { once: true })
      detachExternalAbort = () => externalSignal.removeEventListener('abort', onExternalAbort)
    }
  }

  const canceledError = () => new ApiError({ kind: 'canceled', code: null, message: '预览已取消' })
  if (abortController.signal.aborted) {
    detachExternalAbort()
    throw canceledError()
  }

  const failRange = (error: unknown) => {
    if (lastRangeError === null) {
      lastRangeError = error
    }
    const described = describePdfLoadError(lastRangeError, lastRangeError)
    abortController.abort()
    destroyLoadingTask()
    rejectRangeFailure?.(described)
  }

  let totalLength: number | null
  let initialData: Uint8Array
  try {
    const initialResponse = await fetchRange(url, {
      range: `bytes=0-${PDF_INITIAL_CHUNK_BYTES - 1}`,
      signal: abortController.signal,
    })
    if (abortController.signal.aborted) {
      throw canceledError()
    }

    totalLength = parsePdfContentRangeTotal(initialResponse.contentRange)
    initialData = toUint8Array(initialResponse.data)
    if (initialResponse.status === 200) {
      totalLength = initialData.byteLength
    } else if (initialResponse.status !== 206 || totalLength === null) {
      throw new ApiError({
        kind: 'invalid_response',
        code: null,
        httpStatus: initialResponse.status,
        message: 'PDF 预览响应缺少有效的范围信息',
      })
    }
    if (totalLength <= 0) {
      throw new Error('PDF 文件内容为空')
    }
    if (initialData.byteLength > totalLength) {
      initialData = initialData.subarray(0, totalLength)
    }
  } catch (error) {
    detachExternalAbort()
    throw error
  }

  let pdfjs: typeof import('pdfjs-dist')
  try {
    pdfjs = await import('pdfjs-dist')
    if (abortController.signal.aborted) {
      throw canceledError()
    }
  } catch (error) {
    detachExternalAbort()
    throw error
  }
  if (!workerConfigured) {
    pdfjs.GlobalWorkerOptions.workerSrc = pdfWorkerUrl
    workerConfigured = true
  }

  class AuthenticatedRangeTransport extends pdfjs.PDFDataRangeTransport {
    override requestDataRange(begin: number, end: number): void {
      if (destroyed || abortController.signal.aborted) {
        return
      }
      if (end <= begin || begin < 0) {
        this.onDataRange(begin, new Uint8Array(0))
        return
      }
      fetchRange(url, {
        range: buildPdfRangeHeader(begin, end),
        signal: abortController.signal,
      })
        .then((response) => {
          if (destroyed || abortController.signal.aborted) {
            return
          }
          let bytes = toUint8Array(response.data)
          if (response.status === 200) {
            // 服务端忽略 Range 时，截取 PDF.js 需要的片段，避免错位
            bytes = bytes.subarray(begin, Math.min(end, bytes.byteLength))
          } else if (response.status !== 206) {
            throw new ApiError({
              kind: 'invalid_response',
              code: null,
              httpStatus: response.status,
              message: 'PDF 分段读取失败',
            })
          }
          this.onDataRange(begin, bytes)
        })
        .catch((error: unknown) => {
          if (!destroyed) {
            // PDFDataRangeTransport 没有错误回调，传空分片会挂起 ChunkedStreamManager；
            // 直接终止 loadingTask 并让挂起中的 Promise 立即返回原始错误。
            failRange(error)
          }
        })
    }
  }

  const transport = new AuthenticatedRangeTransport(totalLength, initialData, false, undefined)

  try {
    loadingTask = pdfjs.getDocument({
      range: transport,
      disableAutoFetch: true,
      disableStream: true,
      cMapUrl: vendorAssetUrl('cmaps/'),
      cMapPacked: true,
      standardFontDataUrl: vendorAssetUrl('standard_fonts/'),
      wasmUrl: vendorAssetUrl('wasm/'),
      iccUrl: vendorAssetUrl('iccs/'),
    })
    pdfDocument = await Promise.race([loadingTask.promise, rangeFailurePromise])
    if (abortController.signal.aborted && lastRangeError === null) {
      throw canceledError()
    }
  } catch (error) {
    destroyLoadingTask()
    detachExternalAbort()
    throw describePdfLoadError(error, lastRangeError)
  }

  const takeRangeError = () => {
    const error = lastRangeError
    lastRangeError = null
    return error
  }

  const checkAborted = () => {
    const rangeError = takeRangeError()
    if (rangeError) {
      throw describePdfLoadError(rangeError, rangeError)
    }
    if (destroyed || externallyAborted || abortController.signal.aborted) {
      throw canceledError()
    }
  }

  const controller: PdfPreviewController = {
    get pageCount() {
      return pdfDocument?.numPages ?? 0
    },

    async renderPage(pageNumber, canvas, renderOptions = {}) {
      checkAborted()
      if (!pdfDocument) {
        throw new Error('PDF 预览已关闭')
      }
      if (pageNumber < 1 || pageNumber > pdfDocument.numPages) {
        throw new Error('页码超出范围')
      }
      if (activeRenderTask) {
        activeRenderTask.cancel()
        activeRenderTask = null
      }
      let page: PDFPageProxy | null = null
      let task: RenderTask | null = null
      try {
        page = await Promise.race([pdfDocument.getPage(pageNumber), rangeFailurePromise])
        checkAborted()
        const baseViewport = page.getViewport({ scale: 1 })
        const maxWidth =
          renderOptions.maxWidth && renderOptions.maxWidth > 0 ? renderOptions.maxWidth : null
        const scale = maxWidth ? Math.min(Math.max(maxWidth / baseViewport.width, 0.2), 2) : 1
        const dpr =
          renderOptions.devicePixelRatio ??
          (typeof window !== 'undefined' && window.devicePixelRatio > 0
            ? window.devicePixelRatio
            : 1)
        const pixelRatio = Math.min(Math.max(dpr, 1), 3)
        const viewport = page.getViewport({ scale })
        canvas.width = Math.max(1, Math.floor(viewport.width * pixelRatio))
        canvas.height = Math.max(1, Math.floor(viewport.height * pixelRatio))
        canvas.style.width = `${Math.floor(viewport.width)}px`
        canvas.style.height = `${Math.floor(viewport.height)}px`
        task = page.render({
          canvas,
          viewport,
          transform: pixelRatio !== 1 ? [pixelRatio, 0, 0, pixelRatio, 0, 0] : undefined,
        })
        activeRenderTask = task
        await Promise.race([task.promise, rangeFailurePromise])
        checkAborted()
        return { width: canvas.width, height: canvas.height }
      } catch (error) {
        const rangeError = takeRangeError()
        if (rangeError) {
          throw describePdfLoadError(rangeError, rangeError)
        }
        if (isApiError(error)) {
          throw error
        }
        if (error instanceof Error && error.name === 'RenderingCancelledException') {
          throw canceledError()
        }
        throw new Error('PDF 页面渲染失败', { cause: error })
      } finally {
        if (activeRenderTask === task) {
          activeRenderTask = null
        }
        page?.cleanup()
      }
    },

    destroy() {
      if (destroyed) return
      destroyed = true
      detachExternalAbort()
      abortController.abort()
      if (activeRenderTask) {
        activeRenderTask.cancel()
        activeRenderTask = null
      }
      pdfDocument = null
      destroyLoadingTask()
    },
  }

  return controller
}

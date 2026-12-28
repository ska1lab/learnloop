import type { HttpBinaryResponse } from '@/http/types'
import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy, RenderTask } from 'pdfjs-dist'
import pdfWorkerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url'
import { fetchMobileMaterialOriginalBinaryApi } from '@/api/materials'
import { createHttpError, isMobileApiError } from '@/http/tools/enum'

export const MOBILE_PDF_INITIAL_CHUNK_BYTES = 64 * 1024

export type MobilePdfRangeFetcher = (range: string) => Promise<HttpBinaryResponse>

export interface MobilePdfRenderOptions {
  maxWidth?: number
  devicePixelRatio?: number
}

export interface MobilePdfRenderResult {
  width: number
  height: number
}

export interface MobilePdfPreviewController {
  pageCount: number
  renderPage: (
    pageNumber: number,
    canvas: HTMLCanvasElement,
    options?: MobilePdfRenderOptions,
  ) => Promise<MobilePdfRenderResult>
  destroy: () => void
}

export interface OpenMobilePdfPreviewOptions {
  fetcher?: MobilePdfRangeFetcher
  signal?: AbortSignal
}

let workerConfigured = false

function vendorAssetUrl(relativePath: string): string {
  const base = (import.meta.env.BASE_URL || '/').replace(/\/?$/, '/')
  return `${base}vendor/pdfjs/${relativePath}`
}

export function buildMobilePdfRangeHeader(begin: number, endExclusive: number): string {
  const last = Math.max(begin, endExclusive - 1)
  return `bytes=${begin}-${last}`
}

export function parseMobilePdfContentRangeTotal(header: string | null | undefined): number | null {
  if (!header)
    return null
  const match = /bytes\s+\d+-\d+\/(\d+)/i.exec(header)
  if (!match?.[1])
    return null
  const total = Number(match[1])
  return Number.isSafeInteger(total) && total > 0 ? total : null
}

function invalidResponse(message: string, statusCode?: number) {
  return createHttpError({
    type: 'invalid_response',
    statusCode,
    message,
  })
}

function describeMobilePdfError(error: unknown, fallbackError: unknown): Error {
  if (isMobileApiError(fallbackError)) {
    return fallbackError
  }
  if (isMobileApiError(error)) {
    return error
  }
  if (error instanceof Error && error.name === 'AbortException') {
    return createHttpError({ type: 'canceled', message: '预览已取消' })
  }
  return new Error('PDF 文件解析失败，文件可能已损坏或格式无效')
}

/**
 * 学生 H5 通过逐请求鉴权的 HTTP Range 打开 PDF 原件并逐页渲染。
 * 仅使用本地静态资源（worker/CMap/字体/WASM），不依赖外部 CDN，不将令牌放入 URL。
 */
export async function openMobilePdfPreview(
  courseId: string,
  materialId: string,
  versionId: string,
  options: OpenMobilePdfPreviewOptions = {},
): Promise<MobilePdfPreviewController> {
  const abortController = new AbortController()
  let loadingTask: PDFDocumentLoadingTask | null = null
  let pdfDocument: PDFDocumentProxy | null = null
  let destroyed = false
  let lastRangeError: unknown = null
  let activeRenderTask: RenderTask | null = null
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
  if (options.signal) {
    if (options.signal.aborted) {
      abortController.abort()
    }
    else {
      const onExternalAbort = () => {
        abortController.abort()
        destroyLoadingTask()
      }
      options.signal.addEventListener('abort', onExternalAbort, { once: true })
      detachExternalAbort = () => options.signal?.removeEventListener('abort', onExternalAbort)
    }
  }
  const canceledPreviewError = () => createHttpError({ type: 'canceled', message: '预览已取消' })
  if (abortController.signal.aborted) {
    detachExternalAbort()
    throw canceledPreviewError()
  }
  const fetchRange: MobilePdfRangeFetcher = options.fetcher
    ?? (range => fetchMobileMaterialOriginalBinaryApi(courseId, materialId, versionId, {
      range,
      signal: abortController.signal,
    }))

  const failRange = (error: unknown) => {
    if (lastRangeError === null) {
      lastRangeError = error
    }
    const described = describeMobilePdfError(lastRangeError, lastRangeError)
    abortController.abort()
    destroyLoadingTask()
    rejectRangeFailure?.(described)
  }

  let totalLength: number | null
  let initialData: Uint8Array
  try {
    const initialResponse = await fetchRange(`bytes=0-${MOBILE_PDF_INITIAL_CHUNK_BYTES - 1}`)
    if (abortController.signal.aborted) {
      throw canceledPreviewError()
    }
    totalLength = parseMobilePdfContentRangeTotal(initialResponse.header['content-range'])
    initialData = new Uint8Array(initialResponse.data)
    if (initialResponse.statusCode === 200) {
      totalLength = initialData.byteLength
    }
    else if (initialResponse.statusCode !== 206 || totalLength === null) {
      throw invalidResponse('PDF 预览响应缺少有效的范围信息', initialResponse.statusCode)
    }
    if (totalLength <= 0) {
      throw new Error('PDF 文件内容为空')
    }
    if (initialData.byteLength > totalLength) {
      initialData = initialData.subarray(0, totalLength)
    }
  }
  catch (error) {
    detachExternalAbort()
    throw error
  }

  let pdfjs: typeof import('pdfjs-dist')
  try {
    pdfjs = await import('pdfjs-dist')
    if (abortController.signal.aborted) {
      throw canceledPreviewError()
    }
  }
  catch (error) {
    detachExternalAbort()
    throw error
  }
  if (!workerConfigured) {
    pdfjs.GlobalWorkerOptions.workerSrc = pdfWorkerUrl
    workerConfigured = true
  }

  class MobileAuthenticatedRangeTransport extends pdfjs.PDFDataRangeTransport {
    override requestDataRange(begin: number, end: number): void {
      if (destroyed || abortController.signal.aborted) {
        return
      }
      if (end <= begin || begin < 0) {
        this.onDataRange(begin, new Uint8Array(0))
        return
      }
      fetchRange(buildMobilePdfRangeHeader(begin, end))
        .then((response) => {
          if (destroyed || abortController.signal.aborted) {
            return
          }
          let bytes = new Uint8Array(response.data)
          if (response.statusCode === 200) {
            bytes = bytes.subarray(begin, Math.min(end, bytes.byteLength))
          }
          else if (response.statusCode !== 206) {
            throw invalidResponse('PDF 分段读取失败', response.statusCode)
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

  const transport = new MobileAuthenticatedRangeTransport(totalLength, initialData, false, undefined)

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
      throw canceledPreviewError()
    }
  }
  catch (error) {
    destroyLoadingTask()
    detachExternalAbort()
    throw describeMobilePdfError(error, lastRangeError)
  }

  const takeRangeError = () => {
    const error = lastRangeError
    lastRangeError = null
    return error
  }

  const checkReady = () => {
    const rangeError = takeRangeError()
    if (rangeError) {
      throw describeMobilePdfError(rangeError, rangeError)
    }
    if (destroyed || abortController.signal.aborted) {
      throw createHttpError({ type: 'canceled', message: '预览已取消' })
    }
  }

  const controller: MobilePdfPreviewController = {
    get pageCount() {
      return pdfDocument?.numPages ?? 0
    },

    async renderPage(pageNumber, canvas, renderOptions = {}) {
      checkReady()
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
      let renderTask: RenderTask | null = null
      try {
        page = await Promise.race([pdfDocument.getPage(pageNumber), rangeFailurePromise])
        checkReady()
        const baseViewport = page.getViewport({ scale: 1 })
        const maxWidth = renderOptions.maxWidth && renderOptions.maxWidth > 0 ? renderOptions.maxWidth : null
        const scale = maxWidth ? Math.min(Math.max(maxWidth / baseViewport.width, 0.2), 2) : 1
        const dpr = renderOptions.devicePixelRatio
          ?? (typeof window !== 'undefined' && window.devicePixelRatio > 0 ? window.devicePixelRatio : 1)
        const pixelRatio = Math.min(Math.max(dpr, 1), 3)
        const viewport = page.getViewport({ scale })
        canvas.width = Math.max(1, Math.floor(viewport.width * pixelRatio))
        canvas.height = Math.max(1, Math.floor(viewport.height * pixelRatio))
        canvas.style.width = `${Math.floor(viewport.width)}px`
        canvas.style.height = `${Math.floor(viewport.height)}px`
        renderTask = page.render({
          canvas,
          viewport,
          transform: pixelRatio !== 1 ? [pixelRatio, 0, 0, pixelRatio, 0, 0] : undefined,
        })
        activeRenderTask = renderTask
        await Promise.race([renderTask.promise, rangeFailurePromise])
        checkReady()
        return { width: canvas.width, height: canvas.height }
      }
      catch (error) {
        const rangeError = takeRangeError()
        if (rangeError) {
          throw describeMobilePdfError(rangeError, rangeError)
        }
        if (isMobileApiError(error)) {
          throw error
        }
        if (error instanceof Error && error.name === 'RenderingCancelledException') {
          throw createHttpError({ type: 'canceled', message: '预览已取消' })
        }
        throw new Error('PDF 页面渲染失败')
      }
      finally {
        if (activeRenderTask === renderTask) {
          activeRenderTask = null
        }
        page?.cleanup()
      }
    },

    destroy() {
      if (destroyed)
        return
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

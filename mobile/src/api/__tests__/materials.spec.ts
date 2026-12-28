// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  decodeMobileMaterialText,
  describeMobileMaterialError,
  fetchMobileMaterialDetailApi,
  fetchMobileMaterialOriginalBinaryApi,
  fetchMobileMaterialOriginalBlobApi,
  fetchMobileMaterialsApi,
  formatMobileMaterialSize,
  isMobileMaterialForbidden,
  isMobileMaterialRangeErrorCode,
  isMobileMaterialUnavailableCode,
  MOBILE_MATERIAL_CATEGORY_OPTIONS,
  MOBILE_MATERIAL_ERROR_CODES,
  mobileMaterialCategoryLabel,
  mobileMaterialFormatLabel,
  mobileMaterialOriginalPath,
  parseContentDispositionFileName,
  triggerMobileBlobDownload,
} from '@/api/materials'
import { http, httpBinary } from '@/http/http'
import { createHttpError } from '@/http/tools/enum'

vi.mock('@/http/http', () => ({
  http: vi.fn(),
  httpBinary: vi.fn(),
}))

const mockedHttp = vi.mocked(http)
const mockedHttpBinary = vi.mocked(httpBinary)

describe('mobile material api', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('lists and reads visible materials only under the course-scoped mobile endpoint', async () => {
    mockedHttp.mockResolvedValue({ list: [], total: 0 } as any)

    await fetchMobileMaterialsApi('c 1/2', {
      keyword: '  索引  ',
      category: '',
      knowledgePointId: '',
      pageNo: 2,
      pageSize: 10,
    })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/c%201%2F2/materials',
      method: 'GET',
      query: { keyword: '索引', pageNo: 2, pageSize: 10 },
      hideErrorToast: true,
    })

    await fetchMobileMaterialsApi('101', { category: 'HANDOUT', knowledgePointId: '11' })
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials',
      method: 'GET',
      query: { category: 'HANDOUT', knowledgePointId: '11' },
      hideErrorToast: true,
    })

    mockedHttp.mockResolvedValue({} as any)
    await fetchMobileMaterialDetailApi('101', 'm/7')
    expect(mockedHttp).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials/m%2F7',
      method: 'GET',
      hideErrorToast: true,
    })
  })

  it('requests original bytes through authenticated binary http with optional Range header', async () => {
    const rangeResponse = {
      statusCode: 206,
      data: new ArrayBuffer(4),
      header: { 'content-range': 'bytes 0-3/12', 'content-type': 'application/pdf' },
    }
    mockedHttpBinary.mockResolvedValue(rangeResponse)

    const response = await fetchMobileMaterialOriginalBinaryApi('101', '7', '9', { range: 'bytes=0-65535' })
    expect(response).toBe(rangeResponse)
    expect(mobileMaterialOriginalPath('101', '7', '9')).toBe('/api/mobile/courses/101/materials/7/versions/9/original')
    expect(mockedHttpBinary).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials/7/versions/9/original',
      method: 'GET',
      header: { Range: 'bytes=0-65535' },
      timeout: 120000,
      hideErrorToast: true,
    })

    await fetchMobileMaterialOriginalBinaryApi('101', '7', '9')
    expect(mockedHttpBinary).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials/7/versions/9/original',
      method: 'GET',
      header: {},
      timeout: 120000,
      hideErrorToast: true,
    })

    const controller = new AbortController()
    await fetchMobileMaterialOriginalBinaryApi('101', '7', '9', {
      range: 'bytes=0-1023',
      signal: controller.signal,
    })
    expect(mockedHttpBinary).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials/7/versions/9/original',
      method: 'GET',
      header: { Range: 'bytes=0-1023' },
      timeout: 120000,
      cancelSignal: controller.signal,
      hideErrorToast: true,
    })
  })

  it('builds original blobs using content disposition file name with fallback', async () => {
    const helloBytes = new TextEncoder().encode('hello')
    const helloBuffer = new ArrayBuffer(helloBytes.byteLength)
    new Uint8Array(helloBuffer).set(helloBytes)
    mockedHttpBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: helloBuffer,
      header: {
        'content-type': 'text/plain; charset=utf-8',
        'content-disposition': 'attachment; filename="fallback.txt"; filename*=UTF-8\'\'%E8%AE%B2%E4%B9%89.txt',
      },
    })
    const file = await fetchMobileMaterialOriginalBlobApi('101', '7', '9', 'original.txt')
    expect(file.fileName).toBe('讲义.txt')
    expect(file.contentType).toBe('text/plain; charset=utf-8')
    expect(file.blob.type).toBe('text/plain; charset=utf-8')
    expect(await file.blob.text()).toBe('hello')

    mockedHttpBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: new ArrayBuffer(0),
      header: { 'content-type': 'application/octet-stream' },
    })
    const fallback = await fetchMobileMaterialOriginalBlobApi('101', '7', '9', '原始文件.pdf')
    expect(fallback.fileName).toBe('原始文件.pdf')

    const controller = new AbortController()
    mockedHttpBinary.mockResolvedValueOnce({
      statusCode: 200,
      data: helloBuffer,
      header: { 'content-type': 'text/plain; charset=utf-8' },
    })
    await fetchMobileMaterialOriginalBlobApi('101', '7', '9', '原始文件.txt', controller.signal)
    expect(mockedHttpBinary).toHaveBeenLastCalledWith({
      url: '/api/mobile/courses/101/materials/7/versions/9/original',
      method: 'GET',
      header: {},
      timeout: 120000,
      cancelSignal: controller.signal,
      hideErrorToast: true,
    })
  })

  it('parses RFC 5987 and quoted plain disposition file names safely', () => {
    expect(parseContentDispositionFileName(null)).toBeNull()
    expect(parseContentDispositionFileName('attachment')).toBeNull()
    expect(parseContentDispositionFileName('attachment; filename="report 1.pdf"')).toBe('report 1.pdf')
    expect(parseContentDispositionFileName('attachment; filename=plain.md')).toBe('plain.md')
    expect(parseContentDispositionFileName('attachment; filename*=UTF-8\'\'%E8%AF%BE%E4%BB%B6.pdf')).toBe('课件.pdf')
    expect(parseContentDispositionFileName('attachment; filename*=UTF-8\'\'%E0%A4%A; filename="fallback.pdf"')).toBe('fallback.pdf')
  })

  it('formats labels and sizes for mobile display', () => {
    expect(mobileMaterialCategoryLabel('COURSEWARE')).toBe('课件')
    expect(mobileMaterialCategoryLabel('HANDOUT')).toBe('讲义')
    expect(mobileMaterialCategoryLabel('LAB_GUIDE')).toBe('实验指导')
    expect(mobileMaterialCategoryLabel('UNKNOWN')).toBe('UNKNOWN')
    expect(mobileMaterialCategoryLabel(null)).toBe('未分类')
    expect(mobileMaterialFormatLabel('PDF')).toBe('PDF')
    expect(mobileMaterialFormatLabel('MD')).toBe('Markdown')
    expect(mobileMaterialFormatLabel('PPTX')).toBe('PPTX')
    expect(mobileMaterialFormatLabel(null)).toBe('未知格式')
    expect(formatMobileMaterialSize(0)).toBe('0 B')
    expect(formatMobileMaterialSize(1024)).toBe('1.0 KiB')
    expect(formatMobileMaterialSize(1024 * 1024 * 2)).toBe('2.00 MiB')
    expect(formatMobileMaterialSize(-1)).toBe('—')
    expect(MOBILE_MATERIAL_CATEGORY_OPTIONS.map(option => option.value)).toEqual([
      'COURSEWARE',
      'HANDOUT',
      'LAB_GUIDE',
      'EXERCISES',
      'REFERENCE',
      'OTHER',
    ])
  })

  it('classifies forbidden, unavailable and range errors with explicit codes and safe messages', () => {
    const forbidden = createHttpError({ type: 'http', statusCode: 403, code: 403, message: '无权访问该资料' })
    expect(isMobileMaterialForbidden(forbidden)).toBe(true)
    expect(describeMobileMaterialError(forbidden, 'fallback')).toBe('无权访问该资料')
    expect(isMobileMaterialForbidden(new Error('x'))).toBe(false)

    const unavailableCodes = [
      MOBILE_MATERIAL_ERROR_CODES.NOT_FOUND,
      MOBILE_MATERIAL_ERROR_CODES.NOT_AVAILABLE,
      MOBILE_MATERIAL_ERROR_CODES.PURGED,
      MOBILE_MATERIAL_ERROR_CODES.ORIGINAL_MISSING,
    ]
    for (const code of unavailableCodes) {
      const err = createHttpError({ type: 'business', statusCode: 200, code, message: 'backend' })
      expect(isMobileMaterialUnavailableCode(code)).toBe(true)
      expect(isMobileMaterialUnavailableCode(300110)).toBe(false)
      expect(describeMobileMaterialError(err)).toContain(String(code))
    }
    expect(isMobileMaterialRangeErrorCode(300110)).toBe(true)
    expect(describeMobileMaterialError(
      createHttpError({ type: 'http', statusCode: 416, code: 300110, message: '请求的字节范围无效' }),
    )).toContain('300110')

    expect(describeMobileMaterialError(
      createHttpError({ type: 'business', statusCode: 200, code: 300008, message: 'x' }),
    )).toBe('当前资料版本需教师确认后方可开放（300008）')
    expect(describeMobileMaterialError(
      createHttpError({ type: 'rate_limited', statusCode: 429, code: 429, message: '限流' }),
    )).toBe('限流')
    expect(describeMobileMaterialError(
      createHttpError({ type: 'service_unavailable', statusCode: 503, code: 503, message: '' }),
    )).toContain('服务暂不可用')
    expect(describeMobileMaterialError(
      createHttpError({ type: 'timeout', message: '' }),
    )).toContain('超时')
    expect(describeMobileMaterialError(
      createHttpError({ type: 'network', message: '' }),
    )).toContain('无法连接')
    expect(describeMobileMaterialError(
      createHttpError({ type: 'canceled', message: '' }),
    )).toBe('操作已取消')
    expect(describeMobileMaterialError(new Error('boom'), 'fallback')).toBe('boom')
    expect(describeMobileMaterialError(null, 'fallback')).toBe('fallback')
  })

  it('decodes UTF-8/UTF-16 BOM, BOM-less UTF-16 and GB18030 text previews', () => {
    expect(decodeMobileMaterialText(new Uint8Array([0xEF, 0xBB, 0xBF, 0xE4, 0xB8, 0xAD, 0xE6, 0x96, 0x87]))).toBe('中文')
    expect(decodeMobileMaterialText(new Uint8Array([0xFF, 0xFE, 0x2D, 0x4E, 0x87, 0x65]))).toBe('中文')
    expect(decodeMobileMaterialText(new Uint8Array([0xFE, 0xFF, 0x4E, 0x2D, 0x65, 0x87]))).toBe('中文')
    expect(decodeMobileMaterialText(new Uint8Array([0x48, 0x00, 0x69, 0x00]))).toBe('Hi')
    expect(decodeMobileMaterialText(new Uint8Array([0x00, 0x48, 0x00, 0x69]))).toBe('Hi')
    expect(decodeMobileMaterialText(new Uint8Array([0xD6, 0xD0, 0xCE, 0xC4]))).toBe('中文')
  })

  it('does not pretend to download when no H5 document is available', () => {
    expect(triggerMobileBlobDownload(new Blob(['x']), 'a.txt')).toBe(false)
  })

  it('triggers an H5 anchor download and revokes the object URL after the short cleanup delay', () => {
    vi.useFakeTimers()
    const click = vi.fn()
    const remove = vi.fn()
    const anchor = {
      href: '',
      download: '',
      rel: '',
      style: {} as Record<string, string>,
      click,
      remove,
    }
    const createElement = vi.fn(() => anchor)
    const appendChild = vi.fn()
    vi.stubGlobal('document', { createElement, body: { appendChild } })
    const createObjectURL = vi.fn(() => 'blob:material-download')
    const revokeObjectURL = vi.fn()
    vi.stubGlobal('URL', { createObjectURL, revokeObjectURL })

    expect(triggerMobileBlobDownload(new Blob(['x']), '课件.pdf')).toBe(true)
    expect(createElement).toHaveBeenCalledWith('a')
    expect(createObjectURL).toHaveBeenCalledTimes(1)
    expect(anchor.href).toBe('blob:material-download')
    expect(anchor.download).toBe('课件.pdf')
    expect(anchor.rel).toBe('noopener')
    expect(anchor.style.display).toBe('none')
    expect(appendChild).toHaveBeenCalledWith(anchor)
    expect(click).toHaveBeenCalledTimes(1)
    expect(remove).toHaveBeenCalledTimes(1)
    expect(revokeObjectURL).not.toHaveBeenCalled()

    vi.advanceTimersByTime(999)
    expect(revokeObjectURL).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:material-download')
  })
})

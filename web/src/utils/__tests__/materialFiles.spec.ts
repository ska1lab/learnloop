import { afterEach, describe, expect, it, vi } from 'vitest'
import { MATERIAL_ERROR_CODES } from '@/types/material'
import {
  decodeMaterialText,
  defaultMaterialName,
  describeMaterialError,
  detectMaterialFormat,
  formatFileSize,
  generateIdempotencyKey,
  isMaterialInvalidationCode,
  parseContentDispositionFileName,
  triggerBlobDownload,
  validateMaterialFile,
} from '@/utils/materialFiles'
import { ApiError } from '@/utils/request'

function makeFile(name: string, size: number, content?: string) {
  if (content !== undefined) return new File([content], name)
  const file = new File([], name)
  Object.defineProperty(file, 'size', { value: size })
  return file
}

describe('material file validation and formatting', () => {
  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  it('detects supported extensions case-insensitively and rejects unknown ones', () => {
    expect(detectMaterialFormat('A.PDF')).toBe('PDF')
    expect(detectMaterialFormat('b.pptx')).toBe('PPTX')
    expect(detectMaterialFormat('c.Docx')).toBe('DOCX')
    expect(detectMaterialFormat('notes.txt')).toBe('TXT')
    expect(detectMaterialFormat('readme.md')).toBe('MD')
    expect(detectMaterialFormat('readme.markdown')).toBe('MD')
    expect(detectMaterialFormat('archive.zip')).toBeNull()
    expect(detectMaterialFormat('noext')).toBeNull()
    expect(detectMaterialFormat('trailing.')).toBeNull()
  })

  it('validates format, non-empty and per-format size limits', () => {
    expect(validateMaterialFile(makeFile('bad.exe', 10, 'x')).error).toContain('不支持的文件格式')
    expect(validateMaterialFile(makeFile('empty.pdf', 0, '')).error).toContain('内容为空')

    const pdfOk = validateMaterialFile(makeFile('ok.pdf', 50 * 1024 * 1024))
    expect(pdfOk).toEqual({ format: 'PDF' })
    expect(validateMaterialFile(makeFile('big.pdf', 50 * 1024 * 1024 + 1)).error).toContain(
      '50 MiB',
    )

    expect(validateMaterialFile(makeFile('big.pptx', 50 * 1024 * 1024 + 1)).error).toContain('PPTX')
    expect(validateMaterialFile(makeFile('ok.docx', 30 * 1024 * 1024)).format).toBe('DOCX')
    expect(validateMaterialFile(makeFile('big.docx', 30 * 1024 * 1024 + 1)).error).toContain(
      '30 MiB',
    )
    expect(validateMaterialFile(makeFile('ok.txt', 5 * 1024 * 1024)).format).toBe('TXT')
    expect(validateMaterialFile(makeFile('big.md', 5 * 1024 * 1024 + 1)).error).toContain('5 MiB')
  })

  it('derives default names and formats sizes', () => {
    expect(defaultMaterialName('第1章 讲义.pdf')).toBe('第1章 讲义')
    expect(defaultMaterialName('.hidden')).toBe('.hidden')
    expect(defaultMaterialName('http://x')).toBe('http://x')
    expect(defaultMaterialName('a'.repeat(300) + '.pdf')).toHaveLength(200)

    expect(formatFileSize(null)).toBe('—')
    expect(formatFileSize(-1)).toBe('—')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(2048)).toBe('2.0 KiB')
    expect(formatFileSize(3 * 1024 * 1024)).toBe('3.00 MiB')
    expect(formatFileSize(2 * 1024 * 1024 * 1024)).toBe('2.00 GiB')
  })

  it('generates idempotency keys with prefix and parses disposition file names', () => {
    expect(generateIdempotencyKey('material')).toMatch(/^material-[0-9a-f-]+$/)
    expect(
      parseContentDispositionFileName("attachment; filename*=UTF-8''%E8%AF%BE%E4%BB%B6.pdf"),
    ).toBe('课件.pdf')
    expect(parseContentDispositionFileName('attachment; filename="report.pdf"')).toBe('report.pdf')
    expect(parseContentDispositionFileName('attachment; filename=plain.pdf')).toBe('plain.pdf')
    expect(parseContentDispositionFileName('attachment; filename="%E0%A4%A"')).toBe('%E0%A4%A')
    expect(parseContentDispositionFileName(null)).toBeNull()
    expect(parseContentDispositionFileName('inline')).toBeNull()
  })

  it('decodes UTF-8/UTF-16 BOM, BOM-less UTF-16 and GB18030 text previews', () => {
    expect(
      decodeMaterialText(new Uint8Array([0xef, 0xbb, 0xbf, 0xe4, 0xb8, 0xad, 0xe6, 0x96, 0x87])),
    ).toBe('中文')
    expect(decodeMaterialText(new Uint8Array([0xff, 0xfe, 0x2d, 0x4e, 0x87, 0x65]))).toBe('中文')
    expect(decodeMaterialText(new Uint8Array([0xfe, 0xff, 0x4e, 0x2d, 0x65, 0x87]))).toBe('中文')
    expect(decodeMaterialText(new Uint8Array([0x48, 0x00, 0x69, 0x00]))).toBe('Hi')
    expect(decodeMaterialText(new Uint8Array([0x00, 0x48, 0x00, 0x69]))).toBe('Hi')
    expect(decodeMaterialText(new Uint8Array([0xd6, 0xd0, 0xce, 0xc4]))).toBe('中文')
  })

  it('creates object URL download link then revokes it later', () => {
    vi.useFakeTimers()
    const createObjectURL = vi.fn(() => 'blob:test-url')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})

    triggerBlobDownload(new Blob(['x'], { type: 'text/plain' }), 'note.txt')

    expect(createObjectURL).toHaveBeenCalledTimes(1)
    expect(clickSpy).toHaveBeenCalledTimes(1)
    const anchor = clickSpy.mock.instances[0] as HTMLAnchorElement
    expect(anchor.download).toBe('note.txt')
    expect(anchor.href).toBe('blob:test-url')
    expect(anchor.rel).toBe('noopener')
    expect(document.body.contains(anchor)).toBe(false)
    expect(revokeObjectURL).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1000)
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:test-url')
  })
})

describe('material error descriptions and invalidation classification', () => {
  it('classifies unavailable/purged/original missing/range codes as invalidation', () => {
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.NOT_AVAILABLE)).toBe(true)
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.PURGED)).toBe(true)
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.NOT_FOUND)).toBe(true)
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.ORIGINAL_MISSING)).toBe(true)
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.RANGE_NOT_SATISFIABLE)).toBe(true)
    expect(isMaterialInvalidationCode(MATERIAL_ERROR_CODES.FILE_INVALID)).toBe(false)
    expect(isMaterialInvalidationCode(undefined)).toBe(false)
  })

  it('maps ApiErrors to clear messages and keeps fallback for non-ApiError', () => {
    const conflict = new ApiError({
      kind: 'business',
      code: 300901,
      businessCode: 300901,
      httpStatus: 409,
      message: '',
    })
    expect(describeMaterialError(conflict, '失败')).toContain('300901')
    expect(describeMaterialError(conflict, '失败')).toContain('刷新')

    const hidden = new ApiError({
      kind: 'business',
      code: 300008,
      businessCode: 300008,
      httpStatus: 400,
      message: '',
    })
    expect(describeMaterialError(hidden, '失败')).toContain('隐藏')
    expect(
      describeMaterialError(new ApiError({ kind: 'forbidden', code: 403, message: '' }), '失败'),
    ).toContain('无权访问')
    expect(
      describeMaterialError(new ApiError({ kind: 'rate_limited', code: 429, message: '' }), '失败'),
    ).toContain('频繁')
    expect(
      describeMaterialError(
        new ApiError({ kind: 'service_unavailable', code: 503, message: '维护中' }),
        '失败',
      ),
    ).toBe('维护中')
    expect(
      describeMaterialError(new ApiError({ kind: 'canceled', code: null, message: '' }), '失败'),
    ).toBe('操作已取消')
    expect(describeMaterialError({ kind: 'forged', code: 1, message: '伪造' }, '失败')).toBe(
      '失败，请稍后重试',
    )
    expect(describeMaterialError('oops', '上传失败')).toBe('上传失败，请稍后重试')
    expect(describeMaterialError(new Error('网络出错'), '上传失败')).toBe('网络出错')
  })
})

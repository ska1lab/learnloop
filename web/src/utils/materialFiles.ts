import {
  MATERIAL_ERROR_CODES,
  MATERIAL_ERROR_LABELS,
  type MaterialFileFormat,
} from '@/types/material'
import { isApiError } from '@/utils/request'

export const MAX_UPLOAD_BATCH_FILES = 10
export const UPLOAD_CONCURRENCY = 2
export const MATERIAL_ACCEPT = '.pdf,.pptx,.docx,.txt,.md,.markdown'

const FORMAT_RULES: Record<MaterialFileFormat, { maxBytes: number; maxLabel: string }> = {
  PDF: { maxBytes: 50 * 1024 * 1024, maxLabel: '50 MiB' },
  PPTX: { maxBytes: 50 * 1024 * 1024, maxLabel: '50 MiB' },
  DOCX: { maxBytes: 30 * 1024 * 1024, maxLabel: '30 MiB' },
  TXT: { maxBytes: 5 * 1024 * 1024, maxLabel: '5 MiB' },
  MD: { maxBytes: 5 * 1024 * 1024, maxLabel: '5 MiB' },
}

export function detectMaterialFormat(fileName: string): MaterialFileFormat | null {
  const lower = fileName.toLowerCase()
  const dot = lower.lastIndexOf('.')
  if (dot < 0 || dot === lower.length - 1) return null
  const ext = lower.slice(dot + 1)
  switch (ext) {
    case 'pdf':
      return 'PDF'
    case 'pptx':
      return 'PPTX'
    case 'docx':
      return 'DOCX'
    case 'txt':
      return 'TXT'
    case 'md':
    case 'markdown':
      return 'MD'
    default:
      return null
  }
}

export function validateMaterialFile(file: File): { format?: MaterialFileFormat; error?: string } {
  const format = detectMaterialFormat(file.name)
  if (!format) {
    return {
      error: `不支持的文件格式「${file.name}」，仅支持 PDF、PPTX、DOCX、TXT 或 Markdown`,
    }
  }
  if (file.size <= 0) {
    return { error: `文件「${file.name}」内容为空` }
  }
  const max = FORMAT_RULES[format].maxBytes
  if (file.size > max) {
    return {
      error: `文件「${file.name}」超过 ${format} 格式上限 ${FORMAT_RULES[format].maxLabel}`,
    }
  }
  return { format }
}

export function defaultMaterialName(fileName: string): string {
  const dot = fileName.lastIndexOf('.')
  const base = (dot > 0 ? fileName.slice(0, dot) : fileName).trim()
  return (base || fileName).slice(0, 200)
}

export function formatFileSize(bytes: number | null | undefined): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KiB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MiB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GiB`
}

export function generateIdempotencyKey(prefix = 'material'): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`
}

export function parseContentDispositionFileName(header: string | null | undefined): string | null {
  if (!header) return null
  const starMatch = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(header)
  if (starMatch?.[1]) {
    try {
      const decoded = decodeURIComponent(starMatch[1].trim().replace(/^"|"$/g, ''))
      if (decoded) return decoded
    } catch {
      // fall through to ASCII filename
    }
  }
  const plainMatch =
    /filename\s*=\s*"([^"]+)"/i.exec(header) ?? /filename\s*=\s*([^;]+)/i.exec(header)
  if (plainMatch?.[1]) {
    const name = plainMatch[1].trim()
    if (name) return name
  }
  return null
}

export function triggerBlobDownload(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob)
  try {
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = fileName
    anchor.rel = 'noopener'
    anchor.style.display = 'none'
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
  } finally {
    // 延迟释放，避免部分浏览器在点击后立即撤销导致下载失败
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}

/**
 * 解码 TXT/MD 原件用于纯文本预览：识别 UTF-8/UTF-16 BOM、无 BOM UTF-16 模式，
 * 严格 UTF-8 失败后回退 GB18030，与后端文本解析的常见中文编码保持一致。
 */
export function decodeMaterialText(input: ArrayBuffer | Uint8Array): string {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length >= 3 && bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf) {
    return new TextDecoder('utf-8', { fatal: false })
      .decode(bytes.subarray(3))
      .replace(/^\uFEFF/, '')
  }
  if (bytes.length >= 2 && bytes[0] === 0xff && bytes[1] === 0xfe) {
    return new TextDecoder('utf-16le', { fatal: false }).decode(bytes.subarray(2))
  }
  if (bytes.length >= 2 && bytes[0] === 0xfe && bytes[1] === 0xff) {
    return new TextDecoder('utf-16be', { fatal: false }).decode(bytes.subarray(2))
  }
  if (bytes.length >= 4 && bytes.length % 2 === 0) {
    let evenNul = 0
    let oddNul = 0
    const pairs = bytes.length / 2
    for (let i = 0; i < bytes.length; i += 2) {
      if (bytes[i] === 0) evenNul += 1
      if (bytes[i + 1] === 0) oddNul += 1
    }
    if (evenNul * 4 >= pairs && oddNul === 0) {
      return new TextDecoder('utf-16be', { fatal: false }).decode(bytes)
    }
    if (oddNul * 4 >= pairs && evenNul === 0) {
      return new TextDecoder('utf-16le', { fatal: false }).decode(bytes)
    }
  }
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    try {
      return new TextDecoder('gb18030', { fatal: true }).decode(bytes)
    } catch {
      return new TextDecoder('utf-8', { fatal: false }).decode(bytes)
    }
  }
}

export function describeMaterialError(err: unknown, fallback: string): string {
  if (!isApiError(err)) {
    return err instanceof Error && err.message ? err.message : `${fallback}，请稍后重试`
  }
  if (err.kind === 'forbidden') {
    return err.message || '无权访问该课程资料，或已不再具备课程访问权限（403）'
  }
  if (err.kind === 'rate_limited') {
    return err.message || '操作过于频繁，请稍后重试'
  }
  if (err.kind === 'service_unavailable') {
    return err.message || '服务暂不可用，请稍后重试'
  }
  if (err.kind === 'timeout') {
    return err.message || '请求超时，请稍后重试'
  }
  if (err.kind === 'network') {
    return err.message || '无法连接后端服务，请稍后重试'
  }
  if (err.kind === 'canceled') {
    return '操作已取消'
  }
  if (err.businessCode && MATERIAL_ERROR_LABELS[err.businessCode]) {
    if (err.businessCode === MATERIAL_ERROR_CODES.VERSION_CONFLICT) {
      return '数据已被其他操作修改，已刷新列表，请核对后重试（300901）'
    }
    return err.message || MATERIAL_ERROR_LABELS[err.businessCode]
  }
  return err.message || `${fallback}，请稍后重试`
}

export function isMaterialInvalidationCode(code: number | undefined): boolean {
  return (
    code === MATERIAL_ERROR_CODES.NOT_AVAILABLE ||
    code === MATERIAL_ERROR_CODES.PURGED ||
    code === MATERIAL_ERROR_CODES.NOT_FOUND ||
    code === MATERIAL_ERROR_CODES.ORIGINAL_MISSING ||
    code === MATERIAL_ERROR_CODES.RANGE_NOT_SATISFIABLE
  )
}

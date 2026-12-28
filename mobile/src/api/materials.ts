import type { HttpBinaryResponse, PageResult } from '@/http/types'
import { http, httpBinary } from '@/http/http'
import { isMobileApiError } from '@/http/tools/enum'

export type MobileMaterialCategory
  = | 'COURSEWARE'
    | 'HANDOUT'
    | 'LAB_GUIDE'
    | 'EXERCISES'
    | 'REFERENCE'
    | 'OTHER'

export type MobileMaterialFileFormat = 'PDF' | 'PPTX' | 'DOCX' | 'TXT' | 'MD'

export interface MobileMaterialKnowledgePoint {
  id: string
  name: string
  status: string
}

export interface MobileMaterialListItem {
  id: string
  name: string
  description: string | null
  category: MobileMaterialCategory | string
  currentVersionId: string
  versionNo: number
  originalFileName: string
  fileFormat: MobileMaterialFileFormat | string
  sizeBytes: number
  updateTime: string | null
}

export interface MobileMaterialDetail {
  id: string
  name: string
  description: string | null
  category: MobileMaterialCategory | string
  version: number
  currentVersionId: string
  versionNo: number
  originalFileName: string
  fileFormat: MobileMaterialFileFormat | string
  sizeBytes: number
  updateTime: string | null
  knowledgePoints: MobileMaterialKnowledgePoint[]
}

export interface MobileMaterialQuery {
  keyword?: string
  category?: MobileMaterialCategory | ''
  knowledgePointId?: string
  pageNo?: number
  pageSize?: number
}

export const MOBILE_MATERIAL_CATEGORY_OPTIONS: Array<{
  value: MobileMaterialCategory
  label: string
}> = [
  { value: 'COURSEWARE', label: '课件' },
  { value: 'HANDOUT', label: '讲义' },
  { value: 'LAB_GUIDE', label: '实验指导' },
  { value: 'EXERCISES', label: '习题' },
  { value: 'REFERENCE', label: '参考资料' },
  { value: 'OTHER', label: '其他' },
]

const CATEGORY_LABELS: Record<string, string> = {
  COURSEWARE: '课件',
  HANDOUT: '讲义',
  LAB_GUIDE: '实验指导',
  EXERCISES: '习题',
  REFERENCE: '参考资料',
  OTHER: '其他',
}

const FORMAT_LABELS: Record<string, string> = {
  PDF: 'PDF',
  PPTX: 'PPTX',
  DOCX: 'DOCX',
  TXT: 'TXT',
  MD: 'Markdown',
}

export const MOBILE_MATERIAL_ERROR_CODES = {
  NOT_FOUND: 300101,
  NOT_AVAILABLE: 300105,
  PURGED: 300108,
  ORIGINAL_MISSING: 300109,
  RANGE_NOT_SATISFIABLE: 300110,
} as const

const MATERIAL_ERROR_LABELS: Record<number, string> = {
  300001: '请提交单个资料文件',
  300002: '文件内容为空',
  300003: '文件格式无效或内容损坏',
  300004: '文件大小超出该格式上限',
  300005: '仅支持 PDF、PPTX、DOCX、TXT 或 Markdown 文件',
  300006: '不支持包含宏的文档',
  300007: '文件名无效或过长',
  300008: '当前资料版本需教师确认后方可开放',
  300009: '当前资料版本暂不可开放',
  300010: '当前资料版本不可确认',
  300101: '资料不存在或不可用',
  300102: '课程资料配额不足',
  300103: '本课程已存在相同内容的资料',
  300104: '当前资料已有待处理的替换版本',
  300105: '资料当前不可访问或已清理',
  300106: '资料不在回收站中',
  300107: '资料已超过可恢复期限',
  300108: '资料原件已永久清理',
  300109: '资料原件缺失，无法读取',
  300110: '请求的字节范围无效',
  300111: '资料版本不存在',
  300112: '版本当前状态不允许发布或切换',
  300901: '数据已被其他操作修改，请刷新后核对',
  300902: '请求参数已变化，请重试',
  300903: '请求缺少有效标识',
}

export function mobileMaterialCategoryLabel(category: string | null | undefined): string {
  if (!category)
    return '未分类'
  return CATEGORY_LABELS[category] ?? category
}

export function mobileMaterialFormatLabel(format: string | null | undefined): string {
  if (!format)
    return '未知格式'
  return FORMAT_LABELS[format] ?? format
}

export function formatMobileMaterialSize(bytes: number | null | undefined): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0)
    return '—'
  if (bytes < 1024)
    return `${bytes} B`
  if (bytes < 1024 * 1024)
    return `${(bytes / 1024).toFixed(1)} KiB`
  if (bytes < 1024 * 1024 * 1024)
    return `${(bytes / (1024 * 1024)).toFixed(2)} MiB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GiB`
}

export function isMobileMaterialForbidden(err: unknown): boolean {
  return isMobileApiError(err) && (err.statusCode === 403 || err.code === 403)
}

export function isMobileMaterialUnavailableCode(code: number | null | undefined): boolean {
  return (
    code === MOBILE_MATERIAL_ERROR_CODES.NOT_FOUND
    || code === MOBILE_MATERIAL_ERROR_CODES.NOT_AVAILABLE
    || code === MOBILE_MATERIAL_ERROR_CODES.PURGED
    || code === MOBILE_MATERIAL_ERROR_CODES.ORIGINAL_MISSING
  )
}

export function isMobileMaterialRangeErrorCode(code: number | null | undefined): boolean {
  return code === MOBILE_MATERIAL_ERROR_CODES.RANGE_NOT_SATISFIABLE
}

export function describeMobileMaterialError(err: unknown, fallback = '操作失败，请稍后重试'): string {
  if (!isMobileApiError(err)) {
    return err instanceof Error && err.message ? err.message : `${fallback}`
  }
  if (err.statusCode === 403 || err.code === 403) {
    return err.message || '无权访问该资料或课程（403），请确认课程成员关系'
  }
  if (err.type === 'rate_limited') {
    return err.message || '操作过于频繁，请稍后重试'
  }
  if (err.type === 'service_unavailable') {
    return err.message || '服务暂不可用，请稍后重试'
  }
  if (err.type === 'timeout') {
    return err.message || '请求超时，请稍后重试'
  }
  if (err.type === 'network') {
    return err.message || '无法连接后端服务，请稍后重试'
  }
  if (err.type === 'canceled') {
    return '操作已取消'
  }
  const code = typeof err.code === 'number' ? err.code : null
  if (code !== null && MATERIAL_ERROR_LABELS[code]) {
    if (code === 300110) {
      return '请求的字节范围无效，无法读取资料分段（300110）'
    }
    if (code === 300108) {
      return '资料原件已永久清理，无法访问（300108）'
    }
    if (code === 300109) {
      return '资料原件缺失，无法读取（300109）'
    }
    if (code === 300105) {
      return '资料当前不可访问或已清理（300105）'
    }
    if (code === 300101) {
      return '资料不存在或不可用（300101）'
    }
    const label = MATERIAL_ERROR_LABELS[code]
    return err.message && err.message !== label ? `${label}（${code}）` : `${label}（${code}）`
  }
  return err.message || fallback
}

function sanitizeMaterialQuery(query: MobileMaterialQuery): Record<string, string | number> {
  const params: Record<string, string | number> = {}
  const keyword = query.keyword?.trim()
  if (keyword)
    params.keyword = keyword
  if (query.category)
    params.category = query.category
  if (query.knowledgePointId)
    params.knowledgePointId = query.knowledgePointId
  if (query.pageNo != null)
    params.pageNo = query.pageNo
  if (query.pageSize != null)
    params.pageSize = query.pageSize
  return params
}

export function fetchMobileMaterialsApi(
  courseId: string,
  query: MobileMaterialQuery = {},
): Promise<PageResult<MobileMaterialListItem>> {
  return http<PageResult<MobileMaterialListItem>>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/materials`,
    method: 'GET',
    query: sanitizeMaterialQuery(query),
    hideErrorToast: true,
  })
}

export function fetchMobileMaterialDetailApi(
  courseId: string,
  materialId: string,
): Promise<MobileMaterialDetail> {
  return http<MobileMaterialDetail>({
    url: `/api/mobile/courses/${encodeURIComponent(courseId)}/materials/${encodeURIComponent(materialId)}`,
    method: 'GET',
    hideErrorToast: true,
  })
}

export function mobileMaterialOriginalPath(
  courseId: string,
  materialId: string,
  versionId: string,
): string {
  return `/api/mobile/courses/${encodeURIComponent(courseId)}/materials/${encodeURIComponent(materialId)}/versions/${encodeURIComponent(versionId)}/original`
}

export function fetchMobileMaterialOriginalBinaryApi(
  courseId: string,
  materialId: string,
  versionId: string,
  options: { range?: string, signal?: AbortSignal } = {},
): Promise<HttpBinaryResponse> {
  const header: Record<string, string> = {}
  if (options.range) {
    header.Range = options.range
  }
  return httpBinary({
    url: mobileMaterialOriginalPath(courseId, materialId, versionId),
    method: 'GET',
    header,
    timeout: 120000,
    ...(options.signal ? { cancelSignal: options.signal } : {}),
    hideErrorToast: true,
  })
}

export function parseContentDispositionFileName(header: string | null | undefined): string | null {
  if (!header)
    return null
  const starMatch = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(header)
  if (starMatch?.[1]) {
    try {
      const decoded = decodeURIComponent(starMatch[1].trim().replace(/^"|"$/g, ''))
      if (decoded)
        return decoded
    }
    catch {
      // fall through to ASCII filename
    }
  }
  const plainMatch = /filename\s*=\s*"([^"]+)"/i.exec(header) ?? /filename\s*=\s*([^;]+)/i.exec(header)
  if (plainMatch?.[1]) {
    const name = plainMatch[1].trim()
    if (name)
      return name
  }
  return null
}

export interface MobileMaterialOriginalFile {
  blob: Blob
  fileName: string
  contentType: string
}

export async function fetchMobileMaterialOriginalBlobApi(
  courseId: string,
  materialId: string,
  versionId: string,
  fallbackFileName: string,
  signal?: AbortSignal,
): Promise<MobileMaterialOriginalFile> {
  const response = await fetchMobileMaterialOriginalBinaryApi(
    courseId,
    materialId,
    versionId,
    signal ? { signal } : {},
  )
  const fileName = parseContentDispositionFileName(response.header['content-disposition']) ?? fallbackFileName
  const contentType = response.header['content-type'] || 'application/octet-stream'
  return {
    blob: new Blob([response.data], { type: contentType }),
    fileName,
    contentType,
  }
}

/**
 * 解码 TXT/MD 原件用于纯文本预览：识别 UTF-8/UTF-16 BOM、无 BOM UTF-16 模式，
 * 严格 UTF-8 失败后回退 GB18030，与后端文本解析的常见中文编码保持一致。
 */
export function decodeMobileMaterialText(input: ArrayBuffer | Uint8Array): string {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length >= 3 && bytes[0] === 0xEF && bytes[1] === 0xBB && bytes[2] === 0xBF) {
    return new TextDecoder('utf-8', { fatal: false }).decode(bytes.subarray(3)).replace(/^\uFEFF/, '')
  }
  if (bytes.length >= 2 && bytes[0] === 0xFF && bytes[1] === 0xFE) {
    return new TextDecoder('utf-16le', { fatal: false }).decode(bytes.subarray(2))
  }
  if (bytes.length >= 2 && bytes[0] === 0xFE && bytes[1] === 0xFF) {
    return new TextDecoder('utf-16be', { fatal: false }).decode(bytes.subarray(2))
  }
  if (bytes.length >= 4 && bytes.length % 2 === 0) {
    let evenNul = 0
    let oddNul = 0
    const pairs = bytes.length / 2
    for (let i = 0; i < bytes.length; i += 2) {
      if (bytes[i] === 0)
        evenNul += 1
      if (bytes[i + 1] === 0)
        oddNul += 1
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
  }
  catch {
    try {
      return new TextDecoder('gb18030', { fatal: true }).decode(bytes)
    }
    catch {
      return new TextDecoder('utf-8', { fatal: false }).decode(bytes)
    }
  }
}

/** 仅在 H5 侧触发浏览器保存；非 H5 环境无操作 */
export function triggerMobileBlobDownload(blob: Blob, fileName: string): boolean {
  // #ifdef H5
  if (typeof document === 'undefined' || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return false
  }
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
  }
  finally {
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
  return true
  // #endif
  // #ifndef H5

  return false
  // #endif
}

export type MaterialCategory =
  'COURSEWARE' | 'HANDOUT' | 'LAB_GUIDE' | 'EXERCISES' | 'REFERENCE' | 'OTHER'

export type MaterialVisibility = 'TEACHER_ONLY' | 'ALL_COURSE'

export type MaterialIndexStatus = 'PENDING' | 'INDEXING' | 'READY' | 'FAILED'

export type MaterialHiddenContentStatus = 'CLEAR' | 'HIDDEN_DETECTED' | 'INDETERMINATE'

export type MaterialVersionState = 'CURRENT' | 'CANDIDATE' | 'HISTORY' | 'INVALIDATED' | 'PURGED'

export type MaterialFileFormat = 'PDF' | 'PPTX' | 'DOCX' | 'TXT' | 'MD'

export type MaterialView = 'all' | 'processing' | 'failed' | 'trash'

export interface MaterialVersionSummary {
  id: string
  versionNo: number
  originalFileName: string
  fileFormat: MaterialFileFormat | null
  sizeBytes: number | null
  indexStatus: MaterialIndexStatus
  hiddenContentStatus: MaterialHiddenContentStatus
  hiddenConfirmed: boolean
  hiddenConfirmedAt: string | null
  failureCode: string | null
}

export interface MaterialVersion {
  id: string
  versionNo: number
  originalFileName: string
  fileFormat: MaterialFileFormat | null
  sizeBytes: number | null
  state: MaterialVersionState
  indexStatus: MaterialIndexStatus
  hiddenContentStatus: MaterialHiddenContentStatus
  hiddenConfirmed: boolean
  hiddenConfirmedAt: string | null
  failureCode: string | null
  failureReason: string | null
  createTime: string | null
}

export interface MaterialKnowledgePoint {
  id: string
  name: string
  status: string
}

export interface MaterialListItem {
  id: string
  name: string
  description: string | null
  category: MaterialCategory
  visibility: MaterialVisibility
  version: number
  deleted: boolean
  deletedAt: string | null
  updateTime: string | null
  currentVersion: MaterialVersionSummary | null
}

export interface MaterialDetail {
  id: string
  name: string
  description: string | null
  category: MaterialCategory
  visibility: MaterialVisibility
  version: number
  deleted: boolean
  deletedAt: string | null
  purgedAt: string | null
  createTime: string | null
  updateTime: string | null
  currentVersionId: string | null
  versions: MaterialVersion[]
  knowledgePoints: MaterialKnowledgePoint[]
}

export interface MaterialQuota {
  quotaBytes: number
  usedBytes: number
  remainingBytes: number
  nearLimit: boolean
}

export interface MaterialUploadResult {
  materialId: string
  versionId: string
}

export interface MaterialPageQuery {
  view?: MaterialView
  keyword?: string
  category?: MaterialCategory
  knowledgePointId?: string
  visibility?: MaterialVisibility
  indexStatus?: MaterialIndexStatus
  pageNo?: number
  pageSize?: number
}

export interface MaterialUpdatePayload {
  expectedVersion: number
  name?: string
  description?: string
  category?: MaterialCategory
  visibility?: MaterialVisibility
  knowledgePointIds?: string[]
}

export interface MobileMaterialListItem {
  id: string
  name: string
  description: string | null
  category: MaterialCategory
  currentVersionId: string
  versionNo: number
  originalFileName: string
  fileFormat: MaterialFileFormat
  sizeBytes: number
  updateTime: string | null
}

export interface MobileMaterialDetail {
  id: string
  name: string
  description: string | null
  category: MaterialCategory
  version: number
  currentVersionId: string
  versionNo: number
  originalFileName: string
  fileFormat: MaterialFileFormat
  sizeBytes: number
  updateTime: string | null
  knowledgePoints: MaterialKnowledgePoint[]
}

export const MATERIAL_ERROR_CODES = {
  FILE_REQUIRED: 300001,
  FILE_EMPTY: 300002,
  FILE_INVALID: 300003,
  FILE_TOO_LARGE: 300004,
  FORMAT_UNSUPPORTED: 300005,
  MACRO_NOT_ALLOWED: 300006,
  FILENAME_INVALID: 300007,
  HIDDEN_CONTENT_UNCONFIRMED: 300008,
  HIDDEN_CONTENT_INDETERMINATE: 300009,
  HIDDEN_CONFIRM_NOT_ALLOWED: 300010,
  NOT_FOUND: 300101,
  QUOTA_EXCEEDED: 300102,
  DUPLICATE_FILE: 300103,
  CANDIDATE_EXISTS: 300104,
  NOT_AVAILABLE: 300105,
  NOT_DELETED: 300106,
  RESTORE_EXPIRED: 300107,
  PURGED: 300108,
  ORIGINAL_MISSING: 300109,
  RANGE_NOT_SATISFIABLE: 300110,
  VERSION_NOT_FOUND: 300111,
  VERSION_NOT_PUBLISHABLE: 300112,
  VERSION_CONFLICT: 300901,
  IDEMPOTENCY_CONFLICT: 300902,
  IDEMPOTENCY_KEY_REQUIRED: 300903,
} as const

export const MATERIAL_ERROR_LABELS: Record<number, string> = {
  300001: '请提交单个资料文件',
  300002: '文件内容为空',
  300003: '文件格式无效或内容损坏',
  300004: '文件大小超出该格式上限',
  300005: '仅支持 PDF、PPTX、DOCX、TXT 或 Markdown 文件',
  300006: '不支持包含宏的文档',
  300007: '文件名无效或过长',
  300008: '当前版本含隐藏页或演讲者备注，需教师确认后才能对全课开放',
  300009: '当前版本隐藏内容检测不可靠，不能对学生开放',
  300010: '仅检测到隐藏内容的版本可执行确认',
  300101: '资料不存在或不可用',
  300102: '课程资料配额不足，无法上传该文件',
  300103: '本课程已存在相同内容的资料',
  300104: '当前资料已有待处理的替换版本',
  300105: '资料当前不可访问或已清理',
  300106: '资料不在回收站中',
  300107: '资料已超过可恢复期限',
  300108: '资料内容已永久清理',
  300109: '资料原件缺失，无法读取',
  300110: '请求的字节范围无效',
  300111: '资料版本不存在',
  300112: '版本当前状态不允许发布或切换',
  300901: '数据已被其他操作修改，请刷新后核对',
  300902: '同一请求标识提交了不同参数',
  300903: '缺少或无效的 Idempotency-Key',
}

export const MATERIAL_CATEGORY_OPTIONS: Array<{ value: MaterialCategory; label: string }> = [
  { value: 'COURSEWARE', label: '课件' },
  { value: 'HANDOUT', label: '讲义' },
  { value: 'LAB_GUIDE', label: '实验指导' },
  { value: 'EXERCISES', label: '习题' },
  { value: 'REFERENCE', label: '参考资料' },
  { value: 'OTHER', label: '其他' },
]

export const MATERIAL_CATEGORY_LABELS: Record<MaterialCategory, string> = {
  COURSEWARE: '课件',
  HANDOUT: '讲义',
  LAB_GUIDE: '实验指导',
  EXERCISES: '习题',
  REFERENCE: '参考资料',
  OTHER: '其他',
}

export const MATERIAL_VISIBILITY_LABELS: Record<MaterialVisibility, string> = {
  TEACHER_ONLY: '仅教师可见',
  ALL_COURSE: '对全课开放',
}

export const MATERIAL_INDEX_STATUS_LABELS: Record<MaterialIndexStatus, string> = {
  PENDING: '待处理',
  INDEXING: '处理中',
  READY: '已就绪',
  FAILED: '索引失败',
}

export const MATERIAL_HIDDEN_STATUS_LABELS: Record<MaterialHiddenContentStatus, string> = {
  CLEAR: '未发现隐藏内容',
  HIDDEN_DETECTED: '检测到隐藏内容',
  INDETERMINATE: '隐藏内容检测不可靠',
}

export const MATERIAL_VERSION_STATE_LABELS: Record<MaterialVersionState, string> = {
  CURRENT: '当前版本',
  CANDIDATE: '待发布候选',
  HISTORY: '历史版本',
  INVALIDATED: '已失效',
  PURGED: '已清理',
}

export const MATERIAL_FORMAT_LABELS: Record<MaterialFileFormat, string> = {
  PDF: 'PDF',
  PPTX: 'PPTX',
  DOCX: 'DOCX',
  TXT: 'TXT',
  MD: 'Markdown',
}

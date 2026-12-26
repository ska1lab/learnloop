/**
 * 将后端返回的 UTC ISO-8601 时间字符串格式化为本地可读时间。
 */
export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
}

const BEIJING_OFFSET_MS = 8 * 60 * 60 * 1000

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

/**
 * 将北京时间（Asia/Shanghai，UTC+8）分钟输入值（YYYY-MM-DDTHH:mm）转换为 UTC ISO-8601 分钟起点。
 * 不依赖浏览器本地时区。
 */
export function beijingMinuteToUtcIso(localMinute: string | null | undefined): string | null {
  const trimmed = localMinute?.trim()
  if (!trimmed) return null
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(trimmed)
  if (!match) return null
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const hour = Number(match[4])
  const minute = Number(match[5])
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59) {
    return null
  }
  const asUtcMs = Date.UTC(year, month - 1, day, hour, minute, 0, 0) - BEIJING_OFFSET_MS
  const d = new Date(asUtcMs)
  if (Number.isNaN(d.getTime())) return null
  // Verify calendar rollover did not happen (e.g., Feb 31)
  const checkBeijing = new Date(asUtcMs + BEIJING_OFFSET_MS)
  if (
    checkBeijing.getUTCFullYear() !== year ||
    checkBeijing.getUTCMonth() + 1 !== month ||
    checkBeijing.getUTCDate() !== day ||
    checkBeijing.getUTCHours() !== hour ||
    checkBeijing.getUTCMinutes() !== minute
  ) {
    return null
  }
  return `${d.getUTCFullYear()}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}T${pad2(d.getUTCHours())}:${pad2(d.getUTCMinutes())}:00Z`
}

/**
 * 将后端返回的 UTC ISO-8601 时间字符串转换为北京时间 input[type="datetime-local"] 值（YYYY-MM-DDTHH:mm）。
 */
export function utcIsoToBeijingInput(iso: string | null | undefined): string {
  if (!iso) return ''
  const ms = Date.parse(iso)
  if (Number.isNaN(ms)) return ''
  const bjt = new Date(ms + BEIJING_OFFSET_MS)
  return `${bjt.getUTCFullYear()}-${pad2(bjt.getUTCMonth() + 1)}-${pad2(bjt.getUTCDate())}T${pad2(bjt.getUTCHours())}:${pad2(bjt.getUTCMinutes())}`
}

/**
 * 将后端返回的 UTC ISO-8601 时间字符串格式化为北京时间分钟展示文本（不依赖浏览器本地时区）。
 */
export function formatUtcToBeijingMinute(iso: string | null | undefined): string {
  const input = utcIsoToBeijingInput(iso)
  if (!input) return '不限截止时间'
  return `${input.replace('T', ' ')}（北京时间）`
}

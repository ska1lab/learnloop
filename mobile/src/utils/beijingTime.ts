/**
 * 统一将后端 UTC ISO 时间转换为北京时间（UTC+8）展示。
 * 仅使用 Date 的 UTC 分量计算，不依赖设备时区；无效输入返回空字符串。
 */

const UTC_ISO_PATTERN = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.\d{1,9})?)?(?:Z|\+00:00)$/
const BEIJING_OFFSET_MS = 8 * 60 * 60 * 1000

interface BeijingParts {
  year: string
  month: string
  day: string
  hour: string
  minute: string
  second: string
}

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

function toBeijingParts(iso?: string | null): BeijingParts | null {
  if (!iso || typeof iso !== 'string') {
    return null
  }
  const match = UTC_ISO_PATTERN.exec(iso.trim())
  if (!match) {
    return null
  }
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const hour = Number(match[4])
  const minute = Number(match[5])
  const second = match[6] ? Number(match[6]) : 0
  if (
    month < 1 || month > 12
    || day < 1 || day > 31
    || hour > 23 || minute > 59 || second > 59
  ) {
    return null
  }
  const utcMs = Date.UTC(year, month - 1, day, hour, minute, second)
  // 校验真实日期（例如拒绝 2026-02-30）
  const check = new Date(utcMs)
  if (
    check.getUTCFullYear() !== year
    || check.getUTCMonth() !== month - 1
    || check.getUTCDate() !== day
  ) {
    return null
  }
  const beijing = new Date(utcMs + BEIJING_OFFSET_MS)
  return {
    year: String(beijing.getUTCFullYear()),
    month: pad2(beijing.getUTCMonth() + 1),
    day: pad2(beijing.getUTCDate()),
    hour: pad2(beijing.getUTCHours()),
    minute: pad2(beijing.getUTCMinutes()),
    second: pad2(beijing.getUTCSeconds()),
  }
}

/** 格式化为北京时间 `YYYY-MM-DD HH:mm`；无效或空值返回 fallback。 */
export function formatBeijingDateTime(iso?: string | null, fallback = ''): string {
  const parts = toBeijingParts(iso)
  if (!parts) {
    return fallback
  }
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`
}

/** 格式化为北京时间 `YYYY-MM-DD HH:mm:ss`（用于进度事件追溯）；无效或空值返回 fallback。 */
export function formatBeijingDateTimeSeconds(iso?: string | null, fallback = ''): string {
  const parts = toBeijingParts(iso)
  if (!parts) {
    return fallback
  }
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}:${parts.second}`
}

/** 格式化为北京时间 `YYYY-MM-DD`；无效或空值返回 fallback。 */
export function formatBeijingDate(iso?: string | null, fallback = ''): string {
  const parts = toBeijingParts(iso)
  if (!parts) {
    return fallback
  }
  return `${parts.year}-${parts.month}-${parts.day}`
}

export function isValidUtcIso(iso?: string | null): boolean {
  return toBeijingParts(iso) !== null
}

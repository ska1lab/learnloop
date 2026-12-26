// @vitest-environment node
import { describe, expect, it } from 'vitest'
import {
  formatBeijingDate,
  formatBeijingDateTime,
  formatBeijingDateTimeSeconds,
  isValidUtcIso,
} from '@/utils/beijingTime'

describe('beijingTime', () => {
  it('formats UTC instants in Beijing time around the 23:59 boundary', () => {
    expect(formatBeijingDateTime('2026-12-28T15:59:00Z')).toBe('2026-12-28 23:59')
    expect(formatBeijingDateTime('2026-12-28T15:59:59.999999Z')).toBe('2026-12-28 23:59')
    expect(formatBeijingDateTime('2026-12-28T16:00:00Z')).toBe('2026-12-29 00:00')
    expect(formatBeijingDate('2026-12-28T16:00:00Z')).toBe('2026-12-29')
    expect(formatBeijingDateTimeSeconds('2026-12-28T16:00:05Z')).toBe('2026-12-29 00:00:05')
  })

  it('handles year rollover and fractional seconds independently of device timezone', () => {
    expect(formatBeijingDateTime('2026-12-31T16:05:00Z')).toBe('2027-01-01 00:05')
    expect(formatBeijingDateTime('2026-12-31T15:59:59.123456Z')).toBe('2026-12-31 23:59')
    expect(formatBeijingDateTimeSeconds('2026-12-31T16:00:00.5Z')).toBe('2027-01-01 00:00:00')
    expect(formatBeijingDateTime('2026-02-28T16:00:00Z')).toBe('2026-03-01 00:00')
  })

  it('returns fallback for empty or invalid input', () => {
    expect(formatBeijingDateTime(null, '—')).toBe('—')
    expect(formatBeijingDateTime('', '—')).toBe('—')
    expect(formatBeijingDateTime('not-a-date', '—')).toBe('—')
    expect(formatBeijingDateTime('2026-02-30T10:00:00Z', '—')).toBe('—')
    expect(formatBeijingDateTime('2026-12-28T10:00:00+08:00', '—')).toBe('—')
    expect(isValidUtcIso('2026-12-28T15:59:00Z')).toBe(true)
    expect(isValidUtcIso('2026-12-28T24:00:00Z')).toBe(false)
  })
})

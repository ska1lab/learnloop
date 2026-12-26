import { describe, expect, it } from 'vitest'
import { beijingMinuteToUtcIso, formatUtcToBeijingMinute, utcIsoToBeijingInput } from '@/utils/date'

describe('Beijing minute <-> UTC ISO helpers', () => {
  it('converts Beijing 23:59 minute-start to UTC 15:59:00Z regardless of browser timezone', () => {
    expect(beijingMinuteToUtcIso('2026-12-28T23:59')).toBe('2026-12-28T15:59:00Z')
    expect(beijingMinuteToUtcIso('2026-12-29T00:00')).toBe('2026-12-28T16:00:00Z')
    expect(beijingMinuteToUtcIso('')).toBeNull()
    expect(beijingMinuteToUtcIso('2026-02-30T10:00')).toBeNull()
  })

  it('formats UTC ISO back to Beijing datetime-local value and readable text', () => {
    expect(utcIsoToBeijingInput('2026-12-28T15:59:00Z')).toBe('2026-12-28T23:59')
    expect(utcIsoToBeijingInput('2026-12-28T16:00:00Z')).toBe('2026-12-29T00:00')
    expect(formatUtcToBeijingMinute('2026-12-28T15:59:00Z')).toBe('2026-12-28 23:59（北京时间）')
    expect(formatUtcToBeijingMinute(null)).toBe('不限截止时间')
  })
})

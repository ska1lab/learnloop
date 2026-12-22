import { afterEach, describe, expect, it, vi } from 'vitest'
import * as requestModule from '@/utils/request'
import { fetchHealth, isValidHealthPayload } from '@/api/health'

describe('health API contract validation', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('accepts valid HealthPayload matching HealthController', async () => {
    const validPayload = {
      status: 'UP',
      service: 'learnloop-admin',
      timestamp: '2026-12-22T05:00:00Z',
    }
    vi.spyOn(requestModule, 'requestRaw').mockResolvedValue({
      code: 0,
      data: validPayload,
      msg: '',
      success: true,
    })

    const result = await fetchHealth()
    expect(result.data).toEqual(validPayload)
    expect(isValidHealthPayload(validPayload)).toBe(true)
  })

  it.each([
    ['null', null],
    ['string', 'UP'],
    ['empty object', {}],
    ['array', []],
    [
      'wrong status',
      { status: 'DOWN', service: 'learnloop-admin', timestamp: '2026-12-22T05:00:00Z' },
    ],
    [
      'wrong service',
      { status: 'UP', service: 'other-service', timestamp: '2026-12-22T05:00:00Z' },
    ],
    ['missing timestamp', { status: 'UP', service: 'learnloop-admin' }],
    ['empty timestamp', { status: 'UP', service: 'learnloop-admin', timestamp: '   ' }],
    ['invalid timestamp', { status: 'UP', service: 'learnloop-admin', timestamp: 'not-a-date' }],
  ])('rejects invalid health payload: %s', async (_label, invalidData) => {
    expect(isValidHealthPayload(invalidData)).toBe(false)
    vi.spyOn(requestModule, 'requestRaw').mockResolvedValue({
      code: 0,
      data: invalidData,
      msg: '',
      success: true,
    })

    await expect(fetchHealth()).rejects.toMatchObject({
      name: 'ApiError',
      kind: 'invalid_response',
      code: null,
    })
  })
})

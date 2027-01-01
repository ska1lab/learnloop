// @vitest-environment node
import { expect, it, vi } from 'vitest'
import { fetchRecentFeedbackApi } from '@/api/feedback'
import { http } from '@/http/http'

vi.mock('@/http/http', () => ({ http: vi.fn() }))

it('requests recent feedback from the session identity endpoint with no extra params or toast', async () => {
  vi.mocked(http).mockResolvedValue({ items: [] })
  await fetchRecentFeedbackApi()

  expect(http).toHaveBeenCalledTimes(1)
  const [options] = vi.mocked(http).mock.calls[0]!
  expect(options).toEqual({
    url: '/api/mobile/feedback/recent',
    method: 'GET',
    hideErrorToast: true,
  })
  expect(options).not.toHaveProperty('query')
  expect(options).not.toHaveProperty('data')
})

// @vitest-environment node
import { expect, it, vi } from 'vitest'
import { studyPlan } from '@/api/studyPlan'
import { http } from '@/http/http'

vi.mock('@/http/http', () => ({ http: vi.fn() }))

it('uses plan scoped endpoints and keeps identity and draft edits explicit', async () => {
  const api = studyPlan('42')
  const item = { date: '2026-12-30', content: '复习', estimatedMinutes: 30, type: 'POINT' as const, pointId: '7' }
  await api.create({ goal: '通过考试', dailyBudgetMinutes: 60, items: [item] })
  await api.generate('通过考试', 60)
  await api.adjust(2, [{ id: '9', version: 1 }])
  await api.confirm('5', {
    goal: '编辑目标',
    dailyBudgetMinutes: 80,
    items: [{ ...item, id: '3' }],
  })
  await api.reject('5')
  await api.updateShare('5', true)
  await api.completeItem('3', 2)
  await api.deleteItem('3', 2)
  const calls = vi.mocked(http).mock.calls.map(([options]) => options)
  expect(calls[0]).toMatchObject({ url: '/api/mobile/courses/42/study-plan', method: 'POST' })
  expect(calls[0].data).toEqual({
    goal: '通过考试',
    dailyBudgetMinutes: 60,
    items: [{ date: '2026-12-30', content: '复习', estimatedMinutes: 30, type: 'POINT', pointId: '7' }],
  })
  expect(calls[1]).toMatchObject({
    url: '/api/mobile/courses/42/study-plan/generations',
    method: 'POST',
    data: { authorized: true, goal: '通过考试', dailyBudgetMinutes: 60 },
  })
  expect(calls[1].idempotentRetry).not.toBe(true)
  expect(calls[2]).toMatchObject({
    url: '/api/mobile/courses/42/study-plan/adjustments',
    method: 'POST',
    data: { authorized: true, planVersion: 2, mistakes: [{ id: '9', version: 1 }] },
  })
  expect(calls[2].idempotentRetry).not.toBe(true)
  expect(calls[3]).toMatchObject({
    url: '/api/mobile/courses/42/study-plan/drafts/5/confirm',
    method: 'POST',
    idempotentRetry: true,
  })
  expect(calls[3].data).toEqual({
    goal: '编辑目标',
    dailyBudgetMinutes: 80,
    items: [{ id: '3', date: '2026-12-30', content: '复习', estimatedMinutes: 30, type: 'POINT', pointId: '7' }],
  })
  expect(calls[5]).toMatchObject({
    url: '/api/mobile/courses/42/study-plan/share',
    method: 'PUT',
    data: { planId: '5', enabled: true },
  })
  expect(calls[6]).toMatchObject({ url: '/api/mobile/courses/42/study-plan/items/3/completion', method: 'PUT', data: { completed: true, version: 2 } })
  expect(calls[7]).toMatchObject({ url: '/api/mobile/courses/42/study-plan/items/3', method: 'DELETE', query: { version: 2 } })
})

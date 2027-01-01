// @vitest-environment node
import { expect, it, vi } from 'vitest'
import { learningRecords } from '@/api/learningRecords'
import { http } from '@/http/http'

vi.mock('@/http/http', () => ({ http: vi.fn() }))

it('keeps identity and generated text out of manual writes and never retries generation automatically', async () => {
  const api = learningRecords('42')
  const note = { type: 'NOTE' as const, title: '笔记', body: '原文', pointId: null, generated: '受限内容', ownerId: 9 }
  await api.save(note)
  await api.generate('7', 2)
  await api.confirm('9', 2, '编辑结果')
  const [save, generate, confirm] = vi.mocked(http).mock.calls.map(([options]) => options)
  expect(save.data).toEqual({ type: 'NOTE', title: '笔记', body: '原文', pointId: null })
  expect(generate).toMatchObject({ url: '/api/mobile/courses/42/learning-records/7/generate', method: 'POST', data: { authorized: true, version: 2 } })
  expect(generate.idempotentRetry).not.toBe(true)
  expect(confirm.data).toEqual({ version: 2, text: '编辑结果' })
})

it('sends pointId only when the learner filters by a knowledge point', async () => {
  vi.mocked(http).mockReset()
  vi.mocked(http).mockResolvedValue({ items: [], readOnly: false })
  const api = learningRecords('42')
  await api.list()
  await api.list('5')
  await api.list('')

  const calls = vi.mocked(http).mock.calls.map(([options]) => options)
  expect(calls[0]).toMatchObject({
    url: '/api/mobile/courses/42/learning-records',
    method: 'GET',
  })
  expect(calls[0]!.query).toBeUndefined()
  expect(calls[1]!.query).toEqual({ pointId: '5' })
  expect(calls[2]!.query).toEqual({ pointId: '' })
})

// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, ssrContextKey } from 'vue'
import Records from '@/pages/course/learning-records.vue'
import { useAuthStore } from '@/store/auth'

const api = vi.hoisted(() => ({ list: vi.fn(), get: vi.fn(), generate: vi.fn(), reject: vi.fn(), confirm: vi.fn() }))
vi.mock('@/api/learningRecords', () => ({ learningRecords: () => api }))
vi.mock('@/api/courseKnowledge', () => ({ fetchMobileKnowledgeTreeApi: vi.fn().mockRejectedValue({ code: 403 }) }))
vi.mock('@/composables/useCoursePage', () => ({ useCoursePage: (_key: unknown, set: (id: string) => void) => {
  set('1')
  return () => true
} }))

const scope = effectScope()
afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
})

it('keeps the original when rejecting a preview and clears private data on access loss', async () => {
  setActivePinia(createPinia())
  useAuthStore().setSession('token', { username: 's', role: 'student', displayName: '学生', permissions: ['course:record:manage', 'course:agent:record:generate'] })
  vi.stubGlobal('definePage', vi.fn())
  vi.stubGlobal('uni', { ...uni, showModal: vi.fn(async () => ({ confirm: true })) })
  const row = { id: '3', type: 'NOTE', title: '笔记', body: '原文', version: 1, pointId: null, citations: [] }
  api.list.mockResolvedValue({ items: [row], readOnly: false })
  api.get.mockResolvedValue(row)
  api.generate.mockResolvedValue({ id: '9', text: '建议', citations: [] })
  const app = createSSRApp(Records).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (Records as any).setup({}, { expose: vi.fn() })))
  await page.refresh()
  await page.openRecord(page.rows.value[0])
  expect(api.get).toHaveBeenCalledWith('3')
  expect(page.current.value.generated).toBeUndefined()
  page.current.value = { ...row, generated: '收权前分析', citations: [{ snippet: '旧引用' }] }
  await page.generate()
  expect(page.draft.value.text).toBe('建议')
  await page.decide(false)
  expect(api.reject).toHaveBeenCalledWith('9')
  expect(api.confirm).not.toHaveBeenCalled()
  expect(api.get).toHaveBeenCalledTimes(2)
  expect(page.current.value.generated).toBeUndefined()
  expect(page.current.value.citations).toEqual([])
  await page.generate()
  api.generate.mockRejectedValueOnce({ code: 400410 })
  await page.generate()
  expect(page.draft.value).toBeUndefined()
  expect(page.form.value.body).toBe('原文')
  api.list.mockRejectedValueOnce({ code: 403 })
  await page.refresh()
  expect(page.rows.value).toEqual([])
  expect(page.form.value.body).toBe('')
})

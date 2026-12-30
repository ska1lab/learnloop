// @vitest-environment node
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, expect, it, vi } from 'vitest'
import { createSSRApp, effectScope, ssrContextKey } from 'vue'
import Records from '@/pages/course/learning-records.vue'
import { useAuthStore } from '@/store/auth'

const api = vi.hoisted(() => ({ list: vi.fn(), get: vi.fn(), generate: vi.fn(), reject: vi.fn(), confirm: vi.fn() }))
const routeState = vi.hoisted(() => ({
  courseId: '1',
  tab: undefined as string | undefined,
  onSet: undefined as undefined | ((courseId: string, resourceId: string, query?: Record<string, unknown>) => void),
}))
vi.mock('@/api/learningRecords', () => ({ learningRecords: () => api }))
vi.mock('@/api/courseKnowledge', () => ({ fetchMobileKnowledgeTreeApi: vi.fn().mockRejectedValue({ code: 403 }) }))
vi.mock('@/composables/useCoursePage', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/composables/useCoursePage')>()
  return {
    ...actual,
    useCoursePage: (_key: unknown, set: (id: string, resourceId: string, query?: Record<string, unknown>) => void) => {
      routeState.onSet = set
      set(routeState.courseId, '', routeState.tab === undefined ? {} : { tab: routeState.tab })
      return () => true
    },
  }
})

let scope: ReturnType<typeof effectScope>
afterEach(() => {
  routeState.courseId = '1'
  routeState.tab = undefined
  routeState.onSet = undefined
  scope?.stop()
  vi.clearAllMocks()
  vi.unstubAllGlobals()
})

it('applies tab query whitelist, enforces archived read-only, and clears stale course data on switch', async () => {
  scope = effectScope()
  setActivePinia(createPinia())
  useAuthStore().setSession('token', { username: 's', role: 'student', displayName: '学生', permissions: ['course:record:manage', 'course:agent:record:generate'] })
  vi.stubGlobal('definePage', vi.fn())
  vi.stubGlobal('uni', { ...uni, showModal: vi.fn(async () => ({ confirm: true })) })

  routeState.courseId = '10'
  routeState.tab = 'MISTAKE'
  api.list.mockResolvedValueOnce({
    items: [{ id: 'm1', type: 'MISTAKE', title: '错题A', body: '题干' }],
    readOnly: true,
  })
  const app = createSSRApp(Records).provide(ssrContextKey, {})
  const page = scope.run(() => app.runWithContext(() => (Records as any).setup({}, { expose: vi.fn() })))
  expect(page.tab.value).toBe('MISTAKE')
  expect(page.loaded.value).toBe(false)

  await page.refresh()
  expect(page.loaded.value).toBe(true)
  expect(page.readOnly.value).toBe(true)
  expect(page.visibleRows.value).toHaveLength(1)
  expect(page.visibleRows.value[0].id).toBe('m1')
  await page.openRecord()
  expect(page.editing.value).toBe(false)
  await page.save()
  expect(api.list).toHaveBeenCalledTimes(1)

  // Invalid tab falls back to NOTE and switching course clears previous course rows.
  let resolveOld!: (value: unknown) => void
  api.list.mockImplementationOnce(() => new Promise((resolve) => {
    resolveOld = resolve
  }))
  const staleRefresh = page.refresh()
  routeState.onSet?.('20', '', { tab: 'INVALID' })
  expect(page.courseId.value).toBe('20')
  expect(page.tab.value).toBe('NOTE')
  expect(page.rows.value).toEqual([])
  resolveOld({ items: [{ id: 'stale', type: 'NOTE', title: '旧课数据', body: 'old' }], readOnly: false })
  await staleRefresh
  expect(page.rows.value).toEqual([])

  // Explicit NOTE query opens NOTE tab.
  routeState.onSet?.('30', '', { tab: 'note' })
  expect(page.courseId.value).toBe('30')
  expect(page.tab.value).toBe('NOTE')
})

it('keeps the original when rejecting a preview and clears private data on access loss', async () => {
  scope = effectScope()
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

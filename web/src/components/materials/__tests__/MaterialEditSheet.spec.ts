import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import { fetchMaterialDetailApi, updateMaterialApi } from '@/api/materials'
import { ApiError } from '@/utils/request'
import type { MaterialDetail } from '@/types/material'
import MaterialEditSheet from '@/components/materials/MaterialEditSheet.vue'

vi.mock('@/api/materials', () => ({
  fetchMaterialDetailApi: vi.fn(),
  updateMaterialApi: vi.fn(),
}))

function makeDetail(overrides: Partial<MaterialDetail> = {}): MaterialDetail {
  return {
    id: 'm1',
    name: '第一章课件',
    description: '旧描述',
    category: 'COURSEWARE',
    visibility: 'TEACHER_ONLY',
    version: 3,
    deleted: false,
    deletedAt: null,
    purgedAt: null,
    createTime: null,
    updateTime: null,
    currentVersionId: 'v1',
    versions: [],
    knowledgePoints: [{ id: 'kp-1', name: '线性方程组', status: 'ACTIVE' }],
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 5; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function byTestId<T extends HTMLElement = HTMLElement>(id: string): T {
  const el = document.body.querySelector<T>(`[data-testid="${id}"]`)
  if (!el) throw new Error(`Missing testid ${id}`)
  return el
}

function setValue(testId: string, value: string, eventName = 'input') {
  const el = byTestId<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(testId)
  el.value = value
  el.dispatchEvent(new Event(eventName, { bubbles: true }))
}

describe('MaterialEditSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockReset()
    vi.mocked(updateMaterialApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountSheet(options: { canUpdate?: boolean; readOnlyCourse?: boolean } = {}) {
    const onUpdated = vi.fn()
    const onRefresh = vi.fn()
    const onForbidden = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(MaterialEditSheet, {
      open: true,
      courseId: '42',
      materialId: 'm1',
      canUpdate: options.canUpdate ?? true,
      readOnlyCourse: options.readOnlyCourse ?? false,
      allNodesFlat: [
        {
          id: 'kp-1',
          parentId: null,
          name: '线性方程组',
          fullPath: '第一章 / 线性方程组',
          nodeType: 'POINT',
          sortOrder: 1,
          status: 'ACTIVE',
          children: [],
        },
      ],
      onUpdated,
      onRefresh,
      onForbidden,
      'onUpdate:open': onUpdateOpen,
    })
    app.mount(container!)
    return { onUpdated, onRefresh, onForbidden, onUpdateOpen }
  }

  it('loads detail, submits only changed fields with expectedVersion, and blocks no-op submissions', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    const updatedDetail = makeDetail({ name: '新名称', version: 4 })
    vi.mocked(updateMaterialApi).mockResolvedValue(updatedDetail)
    const { onUpdated, onUpdateOpen } = mountSheet()
    await flushAsync()

    expect(byTestId<HTMLInputElement>('material-edit-name-input').value).toBe('第一章课件')
    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(byTestId('material-edit-error').textContent).toContain('未检测到任何修改')
    expect(updateMaterialApi).not.toHaveBeenCalled()

    setValue('material-edit-name-input', '  新名称  ')
    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(updateMaterialApi).toHaveBeenCalledWith('42', 'm1', {
      expectedVersion: 3,
      name: '新名称',
    })
    expect(onUpdated).toHaveBeenCalledWith(updatedDetail)
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
  })

  it('submits visibility and description changes and maps 300008/300009 errors clearly', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    vi.mocked(updateMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300008,
          businessCode: 300008,
          httpStatus: 409,
          message: '',
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300009,
          businessCode: 300009,
          httpStatus: 409,
          message: '',
        }),
      )
      .mockResolvedValueOnce(makeDetail({ visibility: 'ALL_COURSE', version: 4 }))
    const { onRefresh, onUpdated } = mountSheet()
    await flushAsync()

    setValue('material-edit-visibility-select', 'ALL_COURSE', 'change')
    setValue('material-edit-description-input', '新描述')
    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(updateMaterialApi).toHaveBeenLastCalledWith('42', 'm1', {
      expectedVersion: 3,
      description: '新描述',
      visibility: 'ALL_COURSE',
    })
    expect(byTestId('material-edit-error').textContent).toContain('300008')
    expect(onRefresh).toHaveBeenCalledTimes(1)

    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(byTestId('material-edit-error').textContent).toContain('300009')
    expect(onRefresh).toHaveBeenCalledTimes(1)

    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(onUpdated).toHaveBeenCalledTimes(1)
    expect(byTestId<HTMLSelectElement>('material-edit-visibility-select').value).toBe('ALL_COURSE')
  })

  it('refreshes and reloads detail on 300901 conflict while keeping form usable', async () => {
    vi.mocked(fetchMaterialDetailApi)
      .mockResolvedValueOnce(makeDetail())
      .mockResolvedValueOnce(makeDetail({ version: 4, name: '冲突后名称' }))
    vi.mocked(updateMaterialApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300901,
        businessCode: 300901,
        httpStatus: 409,
        message: '',
      }),
    )
    const { onRefresh } = mountSheet()
    await flushAsync()
    setValue('material-edit-name-input', '本地名称')
    byTestId('material-edit-submit').click()
    await flushAsync()

    expect(byTestId('material-edit-error').textContent).toContain('300901')
    expect(onRefresh).toHaveBeenCalledTimes(1)
    expect(fetchMaterialDetailApi).toHaveBeenCalledTimes(2)
    expect(byTestId<HTMLInputElement>('material-edit-name-input').value).toBe('冲突后名称')
  })

  it('ignores a completed update response after unmount', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    let resolveUpdate!: (value: MaterialDetail) => void
    const pending = new Promise<MaterialDetail>((resolve) => {
      resolveUpdate = resolve
    })
    vi.mocked(updateMaterialApi).mockReturnValue(pending)
    const { onUpdated, onUpdateOpen } = mountSheet()
    await flushAsync()
    setValue('material-edit-name-input', '卸载后的名称')
    byTestId('material-edit-submit').click()
    await flushAsync()
    expect(updateMaterialApi).toHaveBeenCalledTimes(1)

    app?.unmount()
    app = null
    resolveUpdate(makeDetail({ name: '卸载后的名称', version: 4 }))
    await flushAsync()
    expect(onUpdated).not.toHaveBeenCalled()
    expect(onUpdateOpen).not.toHaveBeenCalled()
  })

  it('shows read-only state for archived course or missing update permission and propagates 403', async () => {
    vi.mocked(fetchMaterialDetailApi).mockResolvedValue(makeDetail())
    mountSheet({ readOnlyCourse: true })
    await flushAsync()
    expect(byTestId('material-edit-readonly-hint').textContent).toContain('课程已归档')
    expect(byTestId<HTMLButtonElement>('material-edit-submit').disabled).toBe(true)
    expect(byTestId<HTMLInputElement>('material-edit-name-input').disabled).toBe(true)

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(fetchMaterialDetailApi).mockRejectedValueOnce(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无权编辑' }),
    )
    const { onForbidden, onUpdateOpen } = mountSheet()
    await flushAsync()
    expect(onForbidden).toHaveBeenCalledWith('无权编辑')
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
  })

  it('does not leak 300901 conflict message onto another material switched during reload', async () => {
    const materialId = ref<string | null>('m1')
    let resolveReload!: (value: MaterialDetail) => void
    vi.mocked(fetchMaterialDetailApi)
      .mockResolvedValueOnce(makeDetail({ id: 'm1', name: '旧资料', version: 3 }))
      .mockReturnValueOnce(
        new Promise<MaterialDetail>((resolve) => {
          resolveReload = resolve
        }),
      )
      .mockResolvedValueOnce(makeDetail({ id: 'm2', name: '新资料', version: 1 }))
    vi.mocked(updateMaterialApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300901,
        businessCode: 300901,
        httpStatus: 409,
        message: '旧资料版本冲突（300901）',
      }),
    )
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialEditSheet, {
              open: true,
              courseId: '42',
              materialId: materialId.value,
              readOnlyCourse: false,
              canUpdate: true,
              allNodesFlat: [],
              onUpdated: vi.fn(),
              onRefresh: vi.fn(),
              onForbidden: vi.fn(),
              'onUpdate:open': vi.fn(),
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    setValue('material-edit-name-input', '修改旧资料')
    byTestId('material-edit-submit').click()
    await flushAsync()

    materialId.value = 'm2'
    await flushAsync()
    resolveReload(makeDetail({ id: 'm1', name: '旧资料', version: 4 }))
    await flushAsync()

    expect(byTestId<HTMLInputElement>('material-edit-name-input').value).toBe('新资料')
    expect(document.body.textContent).not.toContain('旧资料版本冲突')
  })
})

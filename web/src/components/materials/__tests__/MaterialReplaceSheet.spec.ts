import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import { replaceMaterialApi } from '@/api/materials'
import { ApiError } from '@/utils/request'
import MaterialReplaceSheet from '@/components/materials/MaterialReplaceSheet.vue'

vi.mock('@/api/materials', () => ({ replaceMaterialApi: vi.fn() }))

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

function maybeTestId(id: string) {
  return document.body.querySelector(`[data-testid="${id}"]`)
}

function chooseFile(file: File) {
  const input = byTestId<HTMLInputElement>('material-replace-file-input')
  Object.defineProperty(input, 'files', { value: [file], configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
}

describe('MaterialReplaceSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(replaceMaterialApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountSheet(options: { readOnlyCourse?: boolean; expectedVersion?: number } = {}) {
    const onReplaced = vi.fn()
    const onRefresh = vi.fn()
    const onForbidden = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(MaterialReplaceSheet, {
      open: true,
      courseId: '42',
      materialId: 'm1',
      materialName: '第一章课件',
      expectedVersion: options.expectedVersion ?? 5,
      readOnlyCourse: options.readOnlyCourse ?? false,
      onReplaced,
      onRefresh,
      onForbidden,
      'onUpdate:open': onUpdateOpen,
    })
    app.mount(container!)
    return { onReplaced, onRefresh, onForbidden, onUpdateOpen }
  }

  it('rejects invalid files, submits valid replacement with expectedVersion and idempotency key', async () => {
    vi.mocked(replaceMaterialApi).mockResolvedValue({ materialId: 'm1', versionId: 'v6' })
    const { onReplaced, onUpdateOpen } = mountSheet()
    await flushAsync()

    chooseFile(new File(['x'], 'bad.exe'))
    await flushAsync()
    expect(byTestId('material-replace-file-error').textContent).toContain('不支持的文件格式')
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)

    const valid = new File(['%PDF-1.7'], '新版.pdf', { type: 'application/pdf' })
    chooseFile(valid)
    await flushAsync()
    expect(byTestId('material-replace-file-info').textContent).toContain('新版.pdf')
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(false)
    expect(document.body.textContent).toContain('不提供候选激活操作')

    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(replaceMaterialApi).toHaveBeenCalledTimes(1)
    const [courseId, materialId, input, key] = vi.mocked(replaceMaterialApi).mock.calls[0]!
    expect(courseId).toBe('42')
    expect(materialId).toBe('m1')
    expect(input).toEqual({ file: valid, expectedVersion: 5 })
    expect(key).toMatch(/^material-replace-/)
    expect(onReplaced).toHaveBeenCalledTimes(1)
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
  })

  it('shows 300104 candidate conflict, blocks retry after 300901 until refreshed version arrives, and surfaces 403', async () => {
    vi.mocked(replaceMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300104,
          businessCode: 300104,
          httpStatus: 409,
          message: '',
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '',
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '禁替换' }),
      )
    const version = ref(5)
    const onRefresh = vi.fn()
    const onForbidden = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialReplaceSheet, {
              open: true,
              courseId: '42',
              materialId: 'm1',
              materialName: '第一章课件',
              expectedVersion: version.value,
              readOnlyCourse: false,
              onReplaced: vi.fn(),
              onRefresh,
              onForbidden,
              'onUpdate:open': onUpdateOpen,
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    chooseFile(new File(['%PDF'], 'a.pdf'))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(byTestId('material-replace-error').textContent).toContain('300104')

    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(byTestId('material-replace-error').textContent).toContain('300901')
    expect(onRefresh).toHaveBeenCalledTimes(1)
    expect(maybeTestId('material-replace-file-info')).toBeNull()
    expect(byTestId('material-replace-refreshing').textContent).toContain('刷新完成前')
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(true)
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)
    const clearedKey = vi.mocked(replaceMaterialApi).mock.calls[1]![3]
    expect(clearedKey).toBe(vi.mocked(replaceMaterialApi).mock.calls[0]![3])

    chooseFile(new File(['%PDF'], 'blocked.pdf'))
    await flushAsync()
    expect(maybeTestId('material-replace-file-info')).toBeNull()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(replaceMaterialApi).toHaveBeenCalledTimes(2)

    version.value = 6
    await flushAsync()
    expect(maybeTestId('material-replace-refreshing')).toBeNull()
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(false)
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)

    chooseFile(new File(['%PDF'], 'retry.pdf'))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(vi.mocked(replaceMaterialApi).mock.calls[2]![2]).toMatchObject({ expectedVersion: 6 })
    const freshKey = vi.mocked(replaceMaterialApi).mock.calls[2]![3]
    expect(freshKey).toBeTruthy()
    expect(freshKey).not.toBe(clearedKey)
    expect(onForbidden).toHaveBeenCalledWith('禁替换')
    expect(onUpdateOpen).toHaveBeenCalledWith(false)
  })

  it('uses refreshed parent expectedVersion after 300901 and aborts in-flight submit on unmount', async () => {
    const version = ref(5)
    const onReplaced = vi.fn()
    const onRefresh = vi.fn(() => {
      version.value = 6
    })
    const onUpdateOpen = vi.fn()
    vi.mocked(replaceMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '',
        }),
      )
      .mockResolvedValueOnce({ materialId: 'm1', versionId: 'v7' })
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialReplaceSheet, {
              open: true,
              courseId: '42',
              materialId: 'm1',
              materialName: '第一章课件',
              expectedVersion: version.value,
              readOnlyCourse: false,
              onReplaced,
              onRefresh,
              onUpdateOpen,
              'onUpdate:open': onUpdateOpen,
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    chooseFile(new File(['%PDF-1.7'], 'old.pdf'))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(onRefresh).toHaveBeenCalledTimes(1)
    expect(version.value).toBe(6)
    expect(maybeTestId('material-replace-file-info')).toBeNull()

    const latest = new File(['%PDF-1.7'], 'new.pdf')
    chooseFile(latest)
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(vi.mocked(replaceMaterialApi).mock.calls[1]![2]).toEqual({
      file: latest,
      expectedVersion: 6,
    })
    expect(vi.mocked(replaceMaterialApi).mock.calls[1]![3]).not.toBe(
      vi.mocked(replaceMaterialApi).mock.calls[0]![3],
    )
    expect(onReplaced).toHaveBeenCalledTimes(1)
  })

  it('aborts an in-flight replace request on unmount without emitting completion events', async () => {
    let resolveRequest!: (value: { materialId: string; versionId: string }) => void
    let rejectRequest!: (reason?: unknown) => void
    const pending = new Promise<{ materialId: string; versionId: string }>((resolve, reject) => {
      resolveRequest = resolve
      rejectRequest = reject
    })
    const signals: Array<AbortSignal | undefined> = []
    vi.mocked(replaceMaterialApi).mockImplementation((_c, _m, _i, _k, signal) => {
      signals.push(signal)
      return pending
    })
    const onReplaced = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(MaterialReplaceSheet, {
      open: true,
      courseId: '42',
      materialId: 'm1',
      materialName: '第一章课件',
      expectedVersion: 5,
      readOnlyCourse: false,
      onReplaced,
      onRefresh: vi.fn(),
      onForbidden: vi.fn(),
      'onUpdate:open': onUpdateOpen,
    })
    app.mount(container!)
    await flushAsync()
    chooseFile(new File(['%PDF'], 'a.pdf'))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(signals[0]?.aborted).toBe(false)

    app.unmount()
    app = null
    expect(signals[0]?.aborted).toBe(true)
    resolveRequest({ materialId: 'm1', versionId: 'v6' })
    await flushAsync()
    expect(onReplaced).not.toHaveBeenCalled()
    expect(onUpdateOpen).not.toHaveBeenCalled()
    expect(rejectRequest).toBeTypeOf('function')
  })

  it('disables replacement for archived courses and keeps submit disabled without file', async () => {
    mountSheet({ readOnlyCourse: true })
    await flushAsync()
    expect(byTestId('material-replace-readonly-hint').textContent).toContain('课程已归档')
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(true)
    expect(byTestId<HTMLButtonElement>('material-replace-submit').disabled).toBe(true)
    expect(maybeTestId('material-replace-file-info')).toBeNull()
  })

  it('unlocks awaitingRefresh when parent refreshing finishes with an unchanged version', async () => {
    const refreshing = ref(false)
    vi.mocked(replaceMaterialApi).mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: 300901,
        businessCode: 300901,
        httpStatus: 409,
        message: '版本冲突',
      }),
    )
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialReplaceSheet, {
              open: true,
              courseId: '42',
              materialId: 'm1',
              materialName: '第一章课件',
              expectedVersion: 5,
              readOnlyCourse: false,
              refreshing: refreshing.value,
              onReplaced: vi.fn(),
              onRefresh: () => {
                refreshing.value = true
              },
              onForbidden: vi.fn(),
              'onUpdate:open': vi.fn(),
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    chooseFile(new File(['%PDF-1.7'], 'v5.pdf'))
    await flushAsync()
    byTestId('material-replace-submit').click()
    await flushAsync()
    expect(refreshing.value).toBe(true)
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(true)

    refreshing.value = false
    await flushAsync()
    expect(byTestId<HTMLInputElement>('material-replace-file-input').disabled).toBe(false)
  })
})

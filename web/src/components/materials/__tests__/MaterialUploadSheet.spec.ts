import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import { uploadMaterialApi } from '@/api/materials'
import { ApiError } from '@/utils/request'
import type { MaterialUploadResult } from '@/types/material'
import MaterialUploadSheet from '@/components/materials/MaterialUploadSheet.vue'

vi.mock('@/api/materials', () => ({ uploadMaterialApi: vi.fn() }))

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

function makeFile(name: string, size = 10) {
  if (size === 10) return new File(['0123456789'], name, { type: 'application/pdf' })
  const file = new File([], name)
  Object.defineProperty(file, 'size', { value: size })
  return file
}

function chooseFiles(files: File[]) {
  const input = byTestId<HTMLInputElement>('material-upload-file-input')
  Object.defineProperty(input, 'files', { value: files, configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
}

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

describe('MaterialUploadSheet', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    vi.mocked(uploadMaterialApi).mockReset()
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  function mountSheet(open = true) {
    const onUploaded = vi.fn()
    const onRefresh = vi.fn()
    const onForbidden = vi.fn()
    const onUpdateOpen = vi.fn()
    app = createApp(MaterialUploadSheet, {
      open,
      courseId: '42',
      allNodesFlat: [],
      onUploaded,
      onRefresh,
      onForbidden,
      'onUpdate:open': onUpdateOpen,
    })
    app.mount(container!)
    return { onUploaded, onRefresh, onForbidden, onUpdateOpen }
  }

  it('rejects batches over 10 files and marks invalid/oversized files locally', async () => {
    mountSheet()
    await flushAsync()
    expect(byTestId('material-upload-empty')).toBeTruthy()

    chooseFiles(Array.from({ length: 11 }, (_, i) => makeFile(`f${i}.pdf`)))
    await flushAsync()
    expect(byTestId('material-upload-form-error').textContent).toContain('最多上传 10 份')
    expect(document.body.querySelector('[data-testid="material-upload-queue"]')).toBeNull()

    chooseFiles([makeFile('bad.exe'), makeFile('huge.pdf', 50 * 1024 * 1024 + 1)])
    await flushAsync()
    expect(byTestId('material-upload-item-upload-1').textContent).toContain('bad.exe')
    expect(byTestId('material-upload-error-upload-1').textContent).toContain('不支持的文件格式')
    expect(byTestId('material-upload-error-upload-2').textContent).toContain('50 MiB')
    expect(byTestId('material-upload-start-btn').textContent).toContain('开始上传')

    byTestId('material-upload-start-btn').click()
    await flushAsync()
    expect(byTestId('material-upload-form-error').textContent).toContain(
      '请先选择待上传的合法资料文件',
    )
    expect(uploadMaterialApi).not.toHaveBeenCalled()
  })

  it('uploads at most 2 concurrent files with shared metadata and unique idempotency keys', async () => {
    const pending: Array<ReturnType<typeof deferred<MaterialUploadResult>>> = []
    vi.mocked(uploadMaterialApi).mockImplementation((_courseId, _input, _key, signal) => {
      expect(signal).toBeInstanceOf(AbortSignal)
      const d = deferred<MaterialUploadResult>()
      pending.push(d)
      return d.promise
    })
    const { onUploaded } = mountSheet()
    await flushAsync()

    const desc = byTestId<HTMLTextAreaElement>('material-upload-description-input')
    desc.value = '共用简介'
    desc.dispatchEvent(new Event('input', { bubbles: true }))
    const category = byTestId<HTMLSelectElement>('material-upload-category-select')
    category.value = 'HANDOUT'
    category.dispatchEvent(new Event('change', { bubbles: true }))
    chooseFiles([makeFile('a.pdf'), makeFile('b.pdf'), makeFile('c.pdf')])
    await flushAsync()

    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(vi.mocked(uploadMaterialApi).mock.calls[0]![1]).toMatchObject({
      name: 'a',
      description: '共用简介',
      category: 'HANDOUT',
    })
    expect(vi.mocked(uploadMaterialApi).mock.calls[1]![1]).toMatchObject({ name: 'b' })
    const keys = vi.mocked(uploadMaterialApi).mock.calls.map((call) => call[2])
    expect(new Set(keys).size).toBe(2)
    expect(byTestId('material-upload-status-upload-3').textContent).toContain('待上传')

    pending[0]!.resolve({ materialId: 'm1', versionId: 'v1' })
    await flushAsync()
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('已上传')
    expect(uploadMaterialApi).toHaveBeenCalledTimes(3)
    expect(byTestId('material-upload-status-upload-3').textContent).toContain('上传中')
    expect(onUploaded).toHaveBeenCalledWith({ materialId: 'm1', versionId: 'v1' })

    pending[1]!.resolve({ materialId: 'm2', versionId: 'v2' })
    pending[2]!.resolve({ materialId: 'm3', versionId: 'v3' })
    await flushAsync()
    expect(byTestId('material-upload-status-upload-3').textContent).toContain('已上传')
    expect(onUploaded).toHaveBeenCalledTimes(3)
  })

  it('retries a failed item with the same idempotency key and refreshes on conflict codes', async () => {
    vi.mocked(uploadMaterialApi)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300102,
          businessCode: 300102,
          httpStatus: 400,
          message: '',
        }),
      )
      .mockResolvedValueOnce({ materialId: 'm1', versionId: 'v1' })
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'business',
          code: 300901,
          businessCode: 300901,
          httpStatus: 409,
          message: '',
        }),
      )
    const { onRefresh, onUploaded } = mountSheet()
    await flushAsync()

    chooseFiles([makeFile('retry.pdf')])
    await flushAsync()
    byTestId('material-upload-start-btn').click()
    await flushAsync()
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('失败')
    expect(byTestId('material-upload-error-upload-1').textContent).toContain('配额不足')
    const firstKey = vi.mocked(uploadMaterialApi).mock.calls[0]![2]

    byTestId('material-upload-retry-upload-1').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(vi.mocked(uploadMaterialApi).mock.calls[1]![2]).toBe(firstKey)
    expect(vi.mocked(uploadMaterialApi).mock.calls[1]![1]).toEqual(
      vi.mocked(uploadMaterialApi).mock.calls[0]![1],
    )
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('已上传')
    expect(onUploaded).toHaveBeenCalledTimes(1)

    chooseFiles([makeFile('conflict.pdf')])
    await flushAsync()
    byTestId('material-upload-start-btn').click()
    await flushAsync()
    expect(byTestId('material-upload-error-upload-2').textContent).toContain('300901')
    expect(onRefresh).toHaveBeenCalledTimes(1)
  })

  it('stops queued items when cancelled, when 403 closes the sheet, and when unmounted', async () => {
    // 取消上传：3 份文件并发 2，第 3 份不得在取消后被继续提交
    const firstRun: Array<ReturnType<typeof deferred<MaterialUploadResult>>> = []
    const firstSignals: Array<AbortSignal | undefined> = []
    vi.mocked(uploadMaterialApi).mockImplementation((_courseId, _input, _key, signal) => {
      const d = deferred<MaterialUploadResult>()
      firstRun.push(d)
      firstSignals.push(signal)
      return d.promise
    })
    mountSheet()
    await flushAsync()
    chooseFiles([makeFile('one.pdf'), makeFile('two.pdf'), makeFile('three.pdf')])
    await flushAsync()
    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)

    byTestId<HTMLButtonElement>('material-upload-cancel-btn').click()
    await flushAsync()
    expect(firstSignals[0]?.aborted).toBe(true)
    expect(firstSignals[1]?.aborted).toBe(true)
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('失败')
    expect(byTestId('material-upload-status-upload-2').textContent).toContain('失败')
    expect(byTestId('material-upload-error-upload-1').textContent).toContain('结果可能尚未确认')
    expect(document.querySelector('[data-testid="material-upload-cancel-btn"]')).toBeNull()
    expect(byTestId<HTMLButtonElement>('material-upload-start-btn').disabled).toBe(false)
    firstRun[0]!.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    firstRun[1]!.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(byTestId('material-upload-status-upload-3').textContent).toContain('待上传')

    // 403 后父组件关闭面板：仍在途的另一项被中止，队列不再继续
    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    const pendingSecond = deferred<MaterialUploadResult>()
    const forbiddenSignals: Array<AbortSignal | undefined> = []
    vi.mocked(uploadMaterialApi)
      .mockReset()
      .mockImplementation((_courseId, input, _key, signal) => {
        forbiddenSignals.push(signal)
        if (input.file.name === 'forbidden.pdf') {
          return Promise.reject(
            new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无上传权' }),
          )
        }
        return pendingSecond.promise
      })
    const open = ref(true)
    const onForbidden = vi.fn(() => {
      open.value = false
    })
    app = createApp(
      defineComponent({
        setup() {
          return () =>
            h(MaterialUploadSheet, {
              open: open.value,
              courseId: '42',
              allNodesFlat: [],
              onForbidden,
              'onUpdate:open': (value: boolean) => {
                open.value = value
              },
            })
        },
      }),
    )
    app.mount(container!)
    await flushAsync()
    chooseFiles([makeFile('forbidden.pdf'), makeFile('pending.pdf'), makeFile('queued.pdf')])
    await flushAsync()
    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(onForbidden).toHaveBeenCalledWith('无上传权')
    expect(open.value).toBe(false)
    expect(forbiddenSignals[1]?.aborted).toBe(true)
    pendingSecond.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)

    // 卸载时中止在途请求且不继续队列
    app.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    const unmountSignals: Array<AbortSignal | undefined> = []
    const pendingUnmount: Array<ReturnType<typeof deferred<MaterialUploadResult>>> = []
    vi.mocked(uploadMaterialApi)
      .mockReset()
      .mockImplementation((_courseId, _input, _key, signal) => {
        unmountSignals.push(signal)
        const d = deferred<MaterialUploadResult>()
        pendingUnmount.push(d)
        return d.promise
      })
    mountSheet()
    await flushAsync()
    chooseFiles([makeFile('u1.pdf'), makeFile('u2.pdf'), makeFile('u3.pdf')])
    await flushAsync()
    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    ;(app as App | null)?.unmount()
    app = null
    expect(unmountSignals[0]?.aborted).toBe(true)
    expect(unmountSignals[1]?.aborted).toBe(true)
    pendingUnmount[0]!.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    pendingUnmount[1]!.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
  })

  it('allows restarting immediately after cancel and ignores late results from the cancelled run', async () => {
    const calls: Array<ReturnType<typeof deferred<MaterialUploadResult>>> = []
    vi.mocked(uploadMaterialApi).mockImplementation(() => {
      const d = deferred<MaterialUploadResult>()
      calls.push(d)
      return d.promise
    })
    const { onUploaded } = mountSheet()
    await flushAsync()
    chooseFiles([makeFile('a.pdf'), makeFile('b.pdf')])
    await flushAsync()
    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)

    byTestId<HTMLButtonElement>('material-upload-cancel-btn').click()
    await flushAsync()
    expect(byTestId<HTMLButtonElement>('material-upload-start-btn').disabled).toBe(false)

    byTestId<HTMLButtonElement>('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(4)
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('上传中')
    expect(byTestId('material-upload-status-upload-2').textContent).toContain('上传中')

    // 旧批次迟到的成功结果不得覆盖新批次状态或触发 uploaded
    calls[0]!.resolve({ materialId: 'old-1', versionId: 'old-v1' })
    calls[1]!.resolve({ materialId: 'old-2', versionId: 'old-v2' })
    await flushAsync()
    expect(onUploaded).not.toHaveBeenCalled()
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('上传中')
    expect(byTestId('material-upload-status-upload-2').textContent).toContain('上传中')

    calls[2]!.resolve({ materialId: 'new-1', versionId: 'new-v1' })
    await flushAsync()
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('已上传')
    expect(onUploaded).toHaveBeenCalledTimes(1)
    expect(onUploaded).toHaveBeenCalledWith({ materialId: 'new-1', versionId: 'new-v1' })
  })

  it('stops remaining uploads on 403 and reports aborted uploads with uncertain-result guidance', async () => {
    const first = deferred<MaterialUploadResult>()
    vi.mocked(uploadMaterialApi)
      .mockImplementationOnce(() => first.promise)
      .mockResolvedValueOnce({ materialId: 'never', versionId: 'never' })
    const { onForbidden } = mountSheet()
    await flushAsync()
    chooseFiles([makeFile('one.pdf'), makeFile('two.pdf')])
    await flushAsync()
    byTestId('material-upload-start-btn').click()
    await flushAsync()
    expect(uploadMaterialApi).toHaveBeenCalledTimes(2)
    first.reject(
      new ApiError({ kind: 'forbidden', code: 403, httpStatus: 403, message: '无上传权' }),
    )
    await flushAsync()
    expect(byTestId('material-upload-form-error').textContent).toContain('无上传权')
    expect(onForbidden).toHaveBeenCalledWith('无上传权')
    expect(byTestId('material-upload-status-upload-1').textContent).toContain('失败')

    app?.unmount()
    app = null
    document.body.innerHTML = ''
    container = document.createElement('div')
    document.body.appendChild(container)
    const pending = deferred<MaterialUploadResult>()
    vi.mocked(uploadMaterialApi)
      .mockReset()
      .mockImplementationOnce(() => pending.promise)
    mountSheet()
    await flushAsync()
    chooseFiles([makeFile('cancel.pdf')])
    await flushAsync()
    byTestId('material-upload-start-btn').click()
    await flushAsync()
    byTestId('material-upload-cancel-btn').click()
    await flushAsync()
    expect(vi.mocked(uploadMaterialApi).mock.calls[0]![3]?.aborted).toBe(true)
    pending.reject(new ApiError({ kind: 'canceled', code: null, message: '请求已取消' }))
    await flushAsync()
    expect(byTestId('material-upload-error-upload-1').textContent).toContain('结果可能尚未确认')
  })
})

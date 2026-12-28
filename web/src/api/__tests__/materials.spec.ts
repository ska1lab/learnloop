import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  confirmHiddenContentApi,
  deleteMaterialApi,
  fetchMaterialDetailApi,
  fetchMaterialOriginalApi,
  fetchMaterialOriginalBlobApi,
  fetchMaterialQuotaApi,
  fetchMaterialsApi,
  materialOriginalUrl,
  replaceMaterialApi,
  restoreMaterialApi,
  updateMaterialApi,
  uploadMaterialApi,
} from '@/api/materials'
import { fetchProtectedBinary, request } from '@/utils/request'

vi.mock('@/utils/request', () => ({
  request: vi.fn(),
  fetchProtectedBinary: vi.fn(),
  isApiError: vi.fn(() => false),
}))

function makeFile(name = '课件.pdf', content = 'pdf-bytes') {
  return new File([content], name, { type: 'application/pdf' })
}

describe('materials web api wrappers', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(request).mockResolvedValue({} as never)
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('lists materials with sanitized query and encodes course/material ids', async () => {
    const signal = new AbortController().signal
    await fetchMaterialsApi(
      'course/1',
      {
        view: 'all',
        keyword: '  线性代数  ',
        category: 'COURSEWARE',
        knowledgePointId: 'kp-1',
        visibility: 'ALL_COURSE',
        indexStatus: 'READY',
        pageNo: 2,
        pageSize: 20,
      },
      signal,
    )
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/course%2F1/materials',
      method: 'GET',
      params: {
        view: 'all',
        keyword: '线性代数',
        category: 'COURSEWARE',
        knowledgePointId: 'kp-1',
        visibility: 'ALL_COURSE',
        indexStatus: 'READY',
        pageNo: 2,
        pageSize: 20,
      },
      signal,
    })

    await fetchMaterialsApi('42', { keyword: '   ' })
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials',
      method: 'GET',
      params: {},
      signal: undefined,
    })
  })

  it('fetches quota, detail and uses encoded original url', async () => {
    await fetchMaterialQuotaApi('42')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/quota',
      method: 'GET',
      signal: undefined,
    })

    await fetchMaterialDetailApi('42', 'm/1')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/m%2F1',
      method: 'GET',
      signal: undefined,
    })

    expect(materialOriginalUrl('course/1', 'm/1', 'v/1')).toBe(
      '/api/web/courses/course%2F1/materials/m%2F1/versions/v%2F1/original',
    )
  })

  it('uploads multipart form with repeated knowledgePointIds, cleared content-type and idempotency key', async () => {
    const file = makeFile()
    await uploadMaterialApi(
      '42',
      {
        file,
        name: '第一章课件',
        description: '  课程说明  ',
        category: 'COURSEWARE',
        knowledgePointIds: ['kp-1', 'kp-2'],
      },
      'upload-key-1',
    )

    const call = vi.mocked(request).mock.calls.at(-1)?.[0]
    expect(call?.url).toBe('/api/web/courses/42/materials')
    expect(call?.method).toBe('POST')
    expect(call?.timeout).toBe(120000)
    expect(call?.headers).toEqual({ 'Content-Type': undefined, 'Idempotency-Key': 'upload-key-1' })
    expect(call?.data).toBeInstanceOf(FormData)
    const form = call?.data as FormData
    expect(form.get('name')).toBe('第一章课件')
    expect(form.get('description')).toBe('课程说明')
    expect(form.get('category')).toBe('COURSEWARE')
    expect(form.getAll('knowledgePointIds')).toEqual(['kp-1', 'kp-2'])
    expect((form.get('file') as File).name).toBe('课件.pdf')

    await uploadMaterialApi(
      '42',
      { file, name: '仅名称', description: '   ', category: 'OTHER' },
      'upload-key-2',
    )
    const secondForm = vi.mocked(request).mock.calls.at(-1)?.[0].data as FormData
    expect(secondForm.get('description')).toBeNull()
    expect(secondForm.getAll('knowledgePointIds')).toEqual([])
  })

  it('replaces with expectedVersion query and idempotency header', async () => {
    const file = makeFile('新版.pdf')
    await replaceMaterialApi('42', 'm/1', { file, expectedVersion: 7 }, 'replace-key-1')

    const call = vi.mocked(request).mock.calls.at(-1)?.[0]
    expect(call?.url).toBe('/api/web/courses/42/materials/m%2F1/replace')
    expect(call?.method).toBe('POST')
    expect(call?.params).toEqual({ expectedVersion: 7 })
    expect(call?.headers).toEqual({
      'Content-Type': undefined,
      'Idempotency-Key': 'replace-key-1',
    })
    expect(call?.timeout).toBe(120000)
    const form = call?.data as FormData
    expect((form.get('file') as File).name).toBe('新版.pdf')
    expect(form.get('expectedVersion')).toBeNull()
  })

  it('updates, confirms hidden content, deletes, restores with exact payloads', async () => {
    const payload = {
      expectedVersion: 3,
      name: '新名称',
      description: '新描述',
      category: 'HANDOUT' as const,
      visibility: 'ALL_COURSE' as const,
      knowledgePointIds: ['kp-9'],
    }
    await updateMaterialApi('42', 'm1', payload)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/m1',
      method: 'PATCH',
      data: payload,
    })

    await confirmHiddenContentApi('42', 'm1', 'v/1')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/m1/versions/v%2F1/confirm-hidden-content',
      method: 'POST',
      data: {},
    })

    await deleteMaterialApi('42', 'm1', 9)
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/m1',
      method: 'DELETE',
      params: { expectedVersion: 9 },
    })

    await restoreMaterialApi('42', 'm1')
    expect(request).toHaveBeenLastCalledWith({
      url: '/api/web/courses/42/materials/m1/restore',
      method: 'POST',
      data: {},
    })
  })

  it('fetches original via protected range helper and builds blob with parsed file name', async () => {
    const buffer = new Uint8Array([1, 2, 3]).buffer
    vi.mocked(fetchProtectedBinary).mockResolvedValue({
      status: 206,
      data: buffer,
      contentType: 'application/pdf',
      contentDisposition: "attachment; filename*=UTF-8''%E8%AF%BE%E4%BB%B6.pdf",
      contentRange: 'bytes 0-2/100',
    })

    const rangeResult = await fetchMaterialOriginalApi('42', 'm1', 'v1', { range: 'bytes=0-2' })
    expect(fetchProtectedBinary).toHaveBeenLastCalledWith(
      '/api/web/courses/42/materials/m1/versions/v1/original',
      { range: 'bytes=0-2' },
    )
    expect(rangeResult.data).toBe(buffer)

    const file = await fetchMaterialOriginalBlobApi('42', 'm1', 'v1', 'fallback.pdf')
    expect(file.fileName).toBe('课件.pdf')
    expect(file.blob.type).toBe('application/pdf')
    expect(file.blob.size).toBe(3)

    vi.mocked(fetchProtectedBinary).mockResolvedValue({
      status: 200,
      data: buffer,
      contentType: '',
      contentDisposition: null,
      contentRange: null,
    })
    const fallback = await fetchMaterialOriginalBlobApi('42', 'm1', 'v1', 'fallback.pdf')
    expect(fallback.fileName).toBe('fallback.pdf')
    expect(fallback.blob.type).toBe('application/octet-stream')
  })
})

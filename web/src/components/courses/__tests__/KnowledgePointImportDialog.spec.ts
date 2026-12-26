import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import {
  confirmKnowledgeImportApi,
  downloadKnowledgeImportTemplateApi,
  previewKnowledgeImportApi,
} from '@/api/courseKnowledge'
import KnowledgePointImportDialog from '@/components/courses/KnowledgePointImportDialog.vue'
import {
  COURSE_IMPORT_PREVIEW_CHANGED_CODE,
  type KnowledgePointImportPreview,
  type KnowledgePointImportResult,
} from '@/types/courseKnowledge'
import { ApiError } from '@/utils/request'

vi.mock('@/api/courseKnowledge', () => ({
  downloadKnowledgeImportTemplateApi: vi.fn(),
  previewKnowledgeImportApi: vi.fn(),
  confirmKnowledgeImportApi: vi.fn(),
}))

vi.mock('@/utils/userCredentialsWorkbook', () => ({
  saveWorkbook: vi.fn(),
}))

const mockedDownload = vi.mocked(downloadKnowledgeImportTemplateApi)
const mockedPreview = vi.mocked(previewKnowledgeImportApi)
const mockedConfirm = vi.mocked(confirmKnowledgeImportApi)

function makePreview(
  overrides?: Partial<KnowledgePointImportPreview>,
): KnowledgePointImportPreview {
  return {
    courseId: '101',
    totalRows: 3,
    newChapterCount: 1,
    newPointCount: 1,
    skipCount: 1,
    errorCount: 0,
    canCommit: true,
    previewVersion: 'v1.abc123',
    catalogVersion: 'cat-1',
    errors: [],
    skippedRows: [
      {
        rowNumber: 2,
        fullPath: '第一章 / 关系模型',
        reasonCode: 'POINT_ALREADY_EXISTS',
        message: '同路径知识点已存在，跳过且不覆盖原内容',
      },
    ],
    previewTree: [
      {
        nodeType: 'CHAPTER',
        name: '第二章',
        fullPath: '第二章',
        depth: 1,
        action: 'CREATE',
        existingId: null,
        existingStatus: 'ACTIVE',
        difficulty: null,
        estimatedMinutes: null,
        isKeyPoint: false,
        children: [
          {
            nodeType: 'POINT',
            name: '事务基础',
            fullPath: '第二章 / 事务基础',
            depth: 2,
            action: 'CREATE',
            existingId: null,
            existingStatus: 'ACTIVE',
            difficulty: 'BASIC',
            estimatedMinutes: 30,
            isKeyPoint: true,
            children: [],
          },
        ],
      },
    ],
    ...overrides,
  }
}

function makeXlsxFile(name = 'kp.xlsx', size = 2048): File {
  return new File([new Uint8Array(size)], name, {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
}

async function flush() {
  for (let i = 0; i < 6; i++) {
    await Promise.resolve()
  }
  await nextTick()
}

describe('KnowledgePointImportDialog', () => {
  let host: HTMLDivElement
  let app: App | null = null

  beforeEach(() => {
    vi.clearAllMocks()
    host = document.createElement('div')
    document.body.appendChild(host)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    host.remove()
    document.body.innerHTML = ''
  })

  function mountDialog(
    props?: Partial<{
      open: boolean
      courseId: string
      courseName: string
      className: string
      writable: boolean
    }>,
  ) {
    const events = {
      imported: vi.fn(),
      forbidden: vi.fn(),
      statusChanged: vi.fn(),
      updateOpen: vi.fn(),
    }
    app = createApp(KnowledgePointImportDialog, {
      open: true,
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      writable: true,
      'onUpdate:open': events.updateOpen,
      onImported: events.imported,
      onForbidden: events.forbidden,
      onStatusChanged: events.statusChanged,
      ...props,
    })
    app.mount(host)
    return events
  }

  function pickFile(file: File) {
    const input = document.body.querySelector(
      '[data-testid="kp-import-file-input"]',
    ) as HTMLInputElement
    Object.defineProperty(input, 'files', { value: [file], configurable: true })
    input.dispatchEvent(new Event('change'))
  }

  it('shows target course, previews, confirms, and emits imported', async () => {
    mockedDownload.mockResolvedValue(new Blob(['xlsx']))
    mockedPreview.mockResolvedValue(makePreview())
    const result: KnowledgePointImportResult = {
      operationId: 'op-1',
      totalRows: 3,
      createdChapterCount: 1,
      createdPointCount: 1,
      skippedCount: 1,
      failedCount: 0,
    }
    mockedConfirm.mockResolvedValue(result)

    const events = mountDialog()
    await flush()

    const dialog = document.body.querySelector('[data-testid="kp-import-dialog"]')!
    expect(dialog.textContent).toContain('数据库原理')
    expect(dialog.textContent).toContain('软件1班')

    const confirmBtn = () =>
      document.body.querySelector('[data-testid="kp-import-confirm-btn"]') as HTMLButtonElement
    expect(confirmBtn().disabled).toBe(true)

    const file = makeXlsxFile()
    pickFile(file)
    await flush()

    ;(
      document.body.querySelector('[data-testid="kp-import-preview-btn"]') as HTMLButtonElement
    ).click()
    await flush()

    expect(mockedPreview).toHaveBeenCalledWith('101', file)
    expect(document.body.querySelector('[data-testid="kp-import-summary"]')?.textContent).toContain(
      '新增章节 1',
    )
    expect(confirmBtn().disabled).toBe(false)

    confirmBtn().click()
    await flush()

    expect(mockedConfirm).toHaveBeenCalledWith('101', file, 'v1.abc123')
    expect(events.imported).toHaveBeenCalledWith(result)
    expect(document.body.querySelector('[data-testid="kp-import-success"]')).not.toBeNull()
  })

  it('disables confirm on conflict or no-op preview and forces re-preview on 200803', async () => {
    mockedPreview.mockResolvedValueOnce(
      makePreview({
        canCommit: false,
        errorCount: 1,
        errors: [
          {
            rowNumber: 3,
            field: 'level1Chapter',
            reasonCode: 'MISSING_LEVEL1_CHAPTER',
            message: '填写二级章节时必须同时填写一级章节',
          },
        ],
      }),
    )
    mountDialog()
    await flush()

    const file = makeXlsxFile()
    pickFile(file)
    await flush()
    ;(
      document.body.querySelector('[data-testid="kp-import-preview-btn"]') as HTMLButtonElement
    ).click()
    await flush()

    expect(document.body.querySelector('[data-testid="kp-import-conflicts"]')).not.toBeNull()
    expect(
      (document.body.querySelector('[data-testid="kp-import-confirm-btn"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)

    // No-op preview (all skipped, 0 new) also disables confirm
    mockedPreview.mockResolvedValueOnce(
      makePreview({
        newChapterCount: 0,
        newPointCount: 0,
        skipCount: 2,
        errorCount: 0,
        canCommit: true,
      }),
    )
    ;(
      document.body.querySelector('[data-testid="kp-import-preview-btn"]') as HTMLButtonElement
    ).click()
    await flush()
    expect(document.body.querySelector('[data-testid="kp-import-noop-alert"]')).not.toBeNull()
    expect(
      (document.body.querySelector('[data-testid="kp-import-confirm-btn"]') as HTMLButtonElement)
        .disabled,
    ).toBe(true)

    // Valid preview then 200803 clears preview and asks teacher to re-preview
    mockedPreview.mockResolvedValueOnce(makePreview())
    mockedConfirm.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_IMPORT_PREVIEW_CHANGED_CODE,
        businessCode: COURSE_IMPORT_PREVIEW_CHANGED_CODE,
        message: '导入预览已变化，请重新预览',
      }),
    )
    ;(
      document.body.querySelector('[data-testid="kp-import-preview-btn"]') as HTMLButtonElement
    ).click()
    await flush()
    ;(
      document.body.querySelector('[data-testid="kp-import-confirm-btn"]') as HTMLButtonElement
    ).click()
    await flush()

    expect(document.body.querySelector('[data-testid="kp-import-summary"]')).toBeNull()
    expect(document.body.querySelector('[data-testid="kp-import-error"]')?.textContent).toContain(
      '导入预览已变化',
    )
  })

  it('invalidates stale preview when replacing file', async () => {
    let resolveFirst!: (val: KnowledgePointImportPreview) => void
    mockedPreview.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveFirst = resolve
        }),
    )
    mountDialog()
    await flush()

    pickFile(makeXlsxFile('old.xlsx'))
    await flush()
    ;(
      document.body.querySelector('[data-testid="kp-import-preview-btn"]') as HTMLButtonElement
    ).click()
    await flush()

    // Pick another file before first preview returns
    pickFile(makeXlsxFile('new.xlsx'))
    await flush()
    resolveFirst(makePreview({ previewVersion: 'v1.stale' }))
    await flush()

    expect(document.body.querySelector('[data-testid="kp-import-summary"]')).toBeNull()
  })
})

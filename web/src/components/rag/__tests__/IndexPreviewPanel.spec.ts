import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { fetchRagIndexPreviewApi } from '@/api/ragIndex'
import IndexPreviewPanel from '@/components/rag/IndexPreviewPanel.vue'
import { ApiError } from '@/utils/request'

vi.mock('@/api/ragIndex', () => ({ fetchRagIndexPreviewApi: vi.fn() }))
const mockedFetch = vi.mocked(fetchRagIndexPreviewApi)

async function flush() {
  for (let i = 0; i < 4; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

describe('IndexPreviewPanel', () => {
  let app: App | null = null
  let container: HTMLDivElement
  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })
  afterEach(() => {
    app?.unmount()
    document.body.innerHTML = ''
  })

  it('renders structured units, table rows, warnings and escapes html', async () => {
    mockedFetch.mockResolvedValueOnce({
      versionId: 'v1',
      format: 'PPTX',
      coverage: { totalPages: 2, pagesWithText: 1, emptyPages: [2] },
      warnings: [{ code: 'HIDDEN_CONTENT_EXCLUDED', message: '<script>x</script>' }],
      units: [
        {
          unitIndex: 0,
          kind: 'SLIDE',
          displayLocation: '第 1 页',
          location: {
            pageNumber: 1,
            slideNumber: 1,
            slideTitle: '标题',
            headingPath: [],
            paragraphStart: null,
            paragraphEnd: null,
            tableNumber: null,
            rowStart: null,
            rowEnd: null,
            lineStart: null,
            lineEnd: null,
          },
          blocks: [
            {
              type: 'HEADING',
              text: '<img src=x onerror=alert(1)>标题',
              rows: null,
              language: null,
              lineStart: null,
              lineEnd: null,
            },
            {
              type: 'TABLE',
              text: null,
              rows: [
                ['列1', '列2'],
                ['a', '<b>b</b>'],
              ],
              language: null,
              lineStart: null,
              lineEnd: null,
            },
          ],
        },
      ],
    })
    app = createApp(IndexPreviewPanel, { courseId: '10', materialId: '20', versionId: 'v1' })
    app.mount(container)
    await flush()
    expect(mockedFetch).toHaveBeenCalledWith('10', '20', 'v1', expect.any(AbortSignal))
    expect(container.querySelector('[data-testid="rag-preview-coverage"]')?.textContent).toContain(
      '空白页 2',
    )
    expect(container.querySelector('[data-testid="rag-preview-warnings"]')?.textContent).toContain(
      '<script>x</script>',
    )
    expect(container.querySelector('[data-testid="rag-preview-block-0-0"]')?.textContent).toContain(
      '<img src=x onerror=alert(1)>标题',
    )
    expect(container.querySelector('[data-testid="rag-preview-table-0-1"]')?.textContent).toContain(
      '<b>b</b>',
    )
    expect(container.querySelector('img')).toBeNull()
    expect(container.querySelector('script')).toBeNull()
  })

  it('shows empty state when preview is unavailable (300209)', async () => {
    mockedFetch.mockRejectedValueOnce(
      new ApiError({ kind: 'business', code: 300209, businessCode: 300209, message: '暂无预览' }),
    )
    app = createApp(IndexPreviewPanel, { courseId: '10', materialId: '20', versionId: 'v1' })
    app.mount(container)
    await flush()
    expect(container.querySelector('[data-testid="rag-preview-empty"]')).toBeTruthy()
  })
})

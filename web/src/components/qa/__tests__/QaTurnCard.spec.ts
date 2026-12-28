import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, type App } from 'vue'
import QaTurnCard from '@/components/qa/QaTurnCard.vue'
import type { QaTurnVO } from '@/types/qa'

function makeTurn(overrides: Partial<QaTurnVO> = {}): QaTurnVO {
  return {
    id: 't1',
    conversationId: 'c1',
    courseId: 'course1',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '索引加速查询[1]。<script>alert(1)</script>',
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: 'INTERNAL_SECRET_CODE',
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [
      {
        id: 'cit1',
        number: 1,
        masked: false,
        materialName: '第一章 <img src=x onerror=alert(1)>',
        displayLocation: '第 1 页',
        versionNo: 1,
      },
    ],
    ...overrides,
  }
}

function mount(turn: QaTurnVO, canRetry = false) {
  const container = document.createElement('div')
  document.body.appendChild(container)
  const app: App | null = createApp(QaTurnCard, { turn, canRetry })
  app.mount(container)
  return { app, container }
}

afterEach(() => {
  document.body.innerHTML = ''
})

describe('QaTurnCard', () => {
  it('renders answer text with citations safely without executing html or exposing failureCode', () => {
    const { container, app } = mount(makeTurn())
    expect(container.querySelector('[data-testid="qa-answer-body"]')?.textContent).toContain(
      '<script>alert(1)</script>',
    )
    expect(container.querySelector('script')).toBeNull()
    expect(container.querySelector('img')).toBeNull()
    expect(container.textContent).not.toContain('INTERNAL_SECRET_CODE')
    expect(container.querySelector('[data-testid="qa-citation-chip-1"]')).toBeTruthy()
    app.unmount()
  })

  it('shows protected banner and hides answer, citations and copy actions', () => {
    const { container, app } = mount(
      makeTurn({
        protectedContent: true,
        protectionReason: 'RESTRICTED',
        protectionMessage: '部分依据当前不可访问',
        answerText: 'SECRET_ANSWER_SHOULD_NOT_RENDER',
        citations: [{ number: 1, masked: true, versionNo: 1 }],
      }),
    )
    expect(container.querySelector('[data-testid="qa-protected-banner"]')?.textContent).toContain(
      '部分依据当前不可访问',
    )
    expect(
      container.querySelector('[data-testid="qa-protected-citations"]')?.textContent,
    ).toContain('[1] v1')
    expect(container.textContent).not.toContain('SECRET_ANSWER_SHOULD_NOT_RENDER')
    expect(container.querySelector('[data-testid="qa-copy-answer-btn"]')).toBeNull()
    expect(container.querySelector('[data-testid="qa-citation-chip-1"]')).toBeNull()
    app.unmount()
  })

  it('shows refusal guidance instead of answer controls for real backend refusal payload', () => {
    const { container, app } = mount(
      makeTurn({
        businessResult: 'INSUFFICIENT_EVIDENCE',
        answerText: '当前课程资料依据不足',
        citations: [],
      }),
      true,
    )
    expect(container.querySelector('[data-testid="qa-business-message"]')?.textContent).toContain(
      '依据不足',
    )
    expect(container.querySelector('[data-testid="qa-answer-body"]')).toBeNull()
    expect(container.querySelector('[data-testid="qa-copy-answer-btn"]')).toBeNull()
    expect(container.querySelector('[data-testid="qa-retry-btn"]')).toBeTruthy()
    app.unmount()
  })

  it('emits copy and citation events', () => {
    const container = document.createElement('div')
    document.body.appendChild(container)
    const onCopy = vi.fn()
    const onCitation = vi.fn()
    const app = createApp(QaTurnCard, { turn: makeTurn(), onCopy, onCitation })
    app.mount(container)
    ;(container.querySelector('[data-testid="qa-copy-answer-btn"]') as HTMLButtonElement).click()
    expect(onCopy).toHaveBeenCalledWith(false)
    ;(container.querySelector('[data-testid="qa-citation-chip-1"]') as HTMLButtonElement).click()
    expect(onCitation).toHaveBeenCalledWith(expect.objectContaining({ id: 'cit1' }))
    app.unmount()
  })
})

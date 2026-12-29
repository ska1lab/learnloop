// @vitest-environment node
import type { MobileQaTurn } from '@/api/qa'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import QaTurnCard from '@/components/QaTurnCard.vue'

function makeTurn(overrides: Partial<MobileQaTurn> = {}): MobileQaTurn {
  return {
    id: 't1',
    conversationId: 'c1',
    courseId: '10',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '索引加速查询[1]。<script>alert(1)</script>',
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: 'SECRET_CODE',
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [{ id: 'cit1', number: 1, masked: false, materialName: '课件 <img src=x>', displayLocation: '第 1 页', versionNo: 1 }],
    ...overrides,
  }
}

async function render(turn: MobileQaTurn, props: Record<string, unknown> = {}) {
  const app = createSSRApp(QaTurnCard, { turn, ...props })
  app.use(createPinia())
  return renderToString(app)
}

describe('mobile QaTurnCard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('renders answer and citations as text without executing html or exposing failureCode', async () => {
    const html = await render(makeTurn())
    expect(html).toContain('索引加速查询')
    expect(html).toContain('&lt;script&gt;alert(1)&lt;/script&gt;')
    expect(html).not.toContain('SECRET_CODE')
    expect(html).toContain('qa-chat-citation-1')
    expect(html).not.toContain('<script>')
  })

  it('shows protected banner and hides copy/citation controls', async () => {
    const html = await render(makeTurn({
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      protectionMessage: '部分依据当前不可访问',
      answerText: 'SECRET_ANSWER',
      citations: [{ number: 1, masked: true, versionNo: 1 }],
    }))
    expect(html).toContain('qa-chat-protected-banner')
    expect(html).toContain('部分依据当前不可访问')
    expect(html).toContain('qa-chat-protected-citations')
    expect(html).toContain('[1] v1')
    expect(html).not.toContain('SECRET_ANSWER')
    expect(html).not.toContain('qa-chat-copy-btn')
  })

  it('renders refusal guidance instead of answer controls for real backend refusal payload', async () => {
    const html = await render(makeTurn({
      businessResult: 'INSUFFICIENT_EVIDENCE',
      answerText: '当前课程资料依据不足',
      citations: [],
    }), { canRetry: true })
    expect(html).toContain('qa-chat-business-message')
    expect(html).toContain('依据不足')
    expect(html).not.toContain('qa-chat-answer-body')
    expect(html).not.toContain('qa-chat-copy-btn')
    expect(html).toContain('qa-chat-retry-btn')
  })
})

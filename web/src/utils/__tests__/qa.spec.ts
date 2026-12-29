import { describe, expect, it } from 'vitest'
import type { QaTurnVO } from '@/types/qa'
import {
  buildQaCopyText,
  qaPollDelayMs,
  qaScopeLabel,
  splitQaAnswerCitations,
  validateQaQuestion,
  validateQaScope,
} from '@/utils/qa'

function turn(overrides: Partial<QaTurnVO> = {}): QaTurnVO {
  return {
    id: '1',
    conversationId: '2',
    courseId: '3',
    question: '什么是索引？',
    executionStatus: 'COMPLETED',
    businessResult: 'ANSWERED',
    answerText: '索引用于加速查询[99]。[1]',
    protectedContent: false,
    protectionReason: null,
    protectionMessage: null,
    failureCode: null,
    acceptedAt: null,
    startedAt: null,
    completedAt: null,
    citations: [
      {
        id: '11',
        number: 1,
        materialName: '课件',
        versionNo: 1,
        displayLocation: '第 1 页',
        snippet: '原文',
      },
      {
        id: '12',
        number: 2,
        materialName: '<script>alert(1)</script>',
        displayLocation: '第 2 页',
      },
    ],
    ...overrides,
  }
}

describe('qa utils', () => {
  it('splits only citations present on server and keeps unknown or html as plain text', () => {
    const segments = splitQaAnswerCitations(
      '<b>x</b>[99][1]<img src=x onerror=alert(1)>',
      turn().citations,
    )
    expect(segments.map((s) => s.type)).toEqual(['text', 'citation', 'text'])
    expect(segments[0].text).toBe('<b>x</b>[99]')
    expect(segments[1].number).toBe(1)
    expect(segments[2].text).toBe('<img src=x onerror=alert(1)>')
  })

  it('builds copy text and refuses protected content', () => {
    expect(buildQaCopyText(turn(), false)).toBe('索引用于加速查询[99]。[1]')
    expect(buildQaCopyText(turn(), true)).toContain('[1] 课件 v1 第 1 页')
    expect(buildQaCopyText(turn({ protectedContent: true }), false)).toBe('')
  })

  it('validates scope bounds and question limits', () => {
    expect(validateQaScope({ type: 'ALL_COURSE' })).toBe('')
    expect(validateQaScope({ type: 'MATERIALS', materialIds: [] })).not.toBe('')
    expect(
      validateQaScope({ type: 'MATERIALS', materialIds: ['1', '2', '3', '4', '5', '6'] }),
    ).not.toBe('')
    expect(validateQaScope({ type: 'MATERIALS', materialIds: ['1', '1'] })).toBe('')
    expect(validateQaScope({ type: 'KNOWLEDGE_POINT', knowledgePointId: '' })).not.toBe('')
    expect(validateQaQuestion('   ')).not.toBe('')
    expect(validateQaQuestion('x'.repeat(2001))).not.toBe('')
  })

  it('formats scope labels and backed-off poll delays', () => {
    expect(qaScopeLabel({ type: 'MATERIALS', materialIds: ['1'] })).toBe('指定资料（1 份）')
    expect(qaScopeLabel({ type: 'KNOWLEDGE_POINT', knowledgePointId: '2' }, { '2': '索引' })).toBe(
      '指定知识点：索引',
    )
    expect(qaScopeLabel({ type: 'ALL_COURSE' })).toBe('全课资料')
    expect(qaPollDelayMs(1)).toBe(1500)
    expect(qaPollDelayMs(2)).toBe(3000)
    expect(qaPollDelayMs(5)).toBe(5000)
  })
})

// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { createHttpError, HttpErrorType } from '@/http/tools/enum'
import {
  buildMobileQaCopyText,
  describeMobileQaError,
  mobileQaPollDelayMs,
  mobileQaScopeLabel,
  splitMobileQaAnswerCitations,
  validateMobileQaQuestion,
  validateMobileQaScope,
} from '@/utils/qaFormat'

describe('mobile qaFormat', () => {
  it('splits only server citations and keeps html or unknown numbers as plain text', () => {
    const segments = splitMobileQaAnswerCitations('<script>x</script>[7][1]', [
      { id: 'c1', number: 1, materialName: '讲义' },
    ])
    expect(segments.map(s => s.type)).toEqual(['text', 'citation'])
    expect(segments[0].text).toBe('<script>x</script>[7]')
    expect(segments[1].citation?.id).toBe('c1')
    const onlyHtml = splitMobileQaAnswerCitations('<img src=x onerror=1>', [])
    expect(onlyHtml).toEqual([{ type: 'text', text: '<img src=x onerror=1>' }])
  })

  it('validates question and scope rules and formats labels', () => {
    expect(validateMobileQaQuestion('')).not.toBe('')
    expect(validateMobileQaQuestion('x'.repeat(2001))).not.toBe('')
    expect(validateMobileQaScope({ type: 'MATERIALS', materialIds: [] })).not.toBe('')
    expect(validateMobileQaScope({ type: 'MATERIALS', materialIds: ['1', '2', '3', '4', '5', '6'] })).not.toBe('')
    expect(validateMobileQaScope({ type: 'KNOWLEDGE_POINT', knowledgePointId: '9' })).toBe('')
    expect(mobileQaScopeLabel({ type: 'MATERIALS', materialIds: ['1'] }, '旧资料名')).toBe('指定资料（1 份）')
    expect(mobileQaScopeLabel({ type: 'KNOWLEDGE_POINT', knowledgePointId: '2' }, '索引')).toBe('指定知识点：索引')
    expect(mobileQaScopeLabel({ type: 'ALL_COURSE' })).toBe('全课资料')
    expect(mobileQaPollDelayMs(1)).toBe(1500)
    expect(mobileQaPollDelayMs(9)).toBe(5000)
  })

  it('describes errors and refuses copying protected turns', () => {
    expect(describeMobileQaError(createHttpError({ type: HttpErrorType.Business, code: 300408, message: 'x' }))).toContain('受保护')
    expect(describeMobileQaError(createHttpError({ type: HttpErrorType.RateLimited, code: 429, message: '' }))).toContain('429')
    expect(buildMobileQaCopyText({
      id: '1',
      conversationId: '2',
      courseId: '3',
      question: 'q',
      executionStatus: 'COMPLETED',
      businessResult: 'ANSWERED',
      answerText: '答案[1]',
      protectedContent: false,
      protectionReason: null,
      protectionMessage: null,
      failureCode: null,
      acceptedAt: null,
      startedAt: null,
      completedAt: null,
      citations: [{ id: 'c', number: 1, masked: false, materialName: '课件', versionNo: 2, displayLocation: '第1页' }],
    }, true)).toContain('[1] 课件 v2 第1页')
    expect(buildMobileQaCopyText({
      id: '1',
      conversationId: '2',
      courseId: '3',
      question: 'q',
      executionStatus: 'COMPLETED',
      businessResult: 'ANSWERED',
      answerText: 'secret',
      protectedContent: true,
      protectionReason: 'RESTRICTED',
      protectionMessage: null,
      failureCode: null,
      acceptedAt: null,
      startedAt: null,
      completedAt: null,
      citations: [],
    }, true)).toBe('')
  })
})

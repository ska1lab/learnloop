import { expect, it } from 'vitest'
import { errorMessage } from '@/utils/errorMessage'

it('uses Error messages, object messages and a safe fallback', () => {
  expect(errorMessage(new Error('网络异常'))).toBe('网络异常')
  expect(errorMessage({ message: '草案已失效，请重新生成' })).toBe('草案已失效，请重新生成')
  expect(errorMessage({ message: '' })).toBe('操作失败，请刷新重试')
  expect(errorMessage(null)).toBe('操作失败，请刷新重试')
  expect(errorMessage({ code: 400402 }, '保存失败')).toBe('保存失败')
})

import { describe, expect, it } from 'vitest'
import { measurePassword, validateNewPasswordInput } from '@/utils/passwordPolicy'

describe('passwordPolicy', () => {
  it('measures Unicode code points and UTF-8 byte lengths accurately', () => {
    expect(measurePassword('这是一段十五个汉字的新密码哦')).toEqual({
      codePoints: 14,
      utf8Bytes: 42,
    })
    expect(measurePassword('这是一段十五个汉字的新密码哦！')).toEqual({
      codePoints: 15,
      utf8Bytes: 45,
    })
    expect(measurePassword('汉'.repeat(25))).toEqual({
      codePoints: 25,
      utf8Bytes: 75,
    })
  })

  it('rejects short, overlong UTF-8, same-as-old, and mismatched passwords', () => {
    expect(validateNewPasswordInput('short-14-chars', 'short-14-chars')).toContain('15 个字符')
    expect(validateNewPasswordInput('汉'.repeat(25), '汉'.repeat(25))).toContain('72 字节')
    expect(
      validateNewPasswordInput(
        'SameStrongPass-2026!',
        'SameStrongPass-2026!',
        'SameStrongPass-2026!',
      ),
    ).toContain('不能与当前密码相同')
    expect(validateNewPasswordInput('ValidNewPass-2026!', 'DifferentPass-2026!')).toContain(
      '不一致',
    )
    expect(
      validateNewPasswordInput('这是一段十五个汉字的新密码哦！', '这是一段十五个汉字的新密码哦！'),
    ).toBeNull()
  })
})

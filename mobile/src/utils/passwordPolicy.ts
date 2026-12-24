/**
 * 移动端密码策略校验（与后端 PasswordPolicyValidator 保持一致）。
 */
export const PASSWORD_MIN_CODE_POINTS = 15
export const PASSWORD_MAX_UTF8_BYTES = 72

const utf8Encoder = new TextEncoder()

export function measurePassword(value: string): { codePoints: number, utf8Bytes: number } {
  return {
    codePoints: Array.from(value).length,
    utf8Bytes: utf8Encoder.encode(value).length,
  }
}

export function validateNewPasswordInput(
  newPassword: string,
  confirmPassword: string,
  oldPassword?: string,
): string | null {
  if (!newPassword) {
    return '请输入新密码'
  }
  const { codePoints, utf8Bytes } = measurePassword(newPassword)
  if (codePoints < PASSWORD_MIN_CODE_POINTS) {
    return '新密码至少需要 15 个字符'
  }
  if (utf8Bytes > PASSWORD_MAX_UTF8_BYTES) {
    return '新密码 UTF-8 编码不能超过 72 字节'
  }
  if (oldPassword !== undefined && newPassword === oldPassword) {
    return '新密码不能与当前密码相同'
  }
  if (newPassword !== confirmPassword) {
    return '两次输入的新密码不一致'
  }
  return null
}

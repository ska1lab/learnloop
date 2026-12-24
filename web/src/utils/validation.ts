/**
 * 前端表单通用校验正则与函数（与后端 ContactFieldValidator / UsernameNormalizer / SystemUserServiceImpl 对齐）。
 */
export const USERNAME_REGEX = /^[A-Za-z0-9._-]+$/
export const MOBILE_REGEX = /^1[3-9]\d{9}$/
export const EMAIL_REGEX =
  /^(?!.*\.\.)[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z]{2,}$/

export const MAX_REAL_NAME_LENGTH = 64
export const MAX_COLLEGE_LENGTH = 128
export const MAX_REMARK_LENGTH = 500
export const MAX_MAJOR_LENGTH = 128
export const MAX_GRADE_LENGTH = 32
export const MAX_CLASS_NAME_LENGTH = 128
export const MAX_PROFESSIONAL_TITLE_LENGTH = 64

export function validateUsername(raw: string): string | null {
  const username = raw.trim()
  if (!username) return '请输入登录名'
  if (username.length < 3 || username.length > 64) return '登录名长度须在 3 到 64 个字符之间'
  if (!USERNAME_REGEX.test(username) || /^\.+$/.test(username)) {
    return '登录名仅支持字母、数字、点、下划线和短横线，且不能全为点'
  }
  return null
}

export function validateRealName(raw: string): string | null {
  const realName = raw.trim()
  if (!realName) return '请输入真实姓名'
  if (realName.length > MAX_REAL_NAME_LENGTH) return '真实姓名长度不能超过 64 个字符'
  return null
}

export function validateCollege(raw: string): string | null {
  if (raw.trim().length > MAX_COLLEGE_LENGTH) return '学院长度不能超过 128 个字符'
  return null
}

export function validateMobile(raw: string): string | null {
  const mobile = raw.trim()
  if (mobile && (mobile.length > 11 || !MOBILE_REGEX.test(mobile))) {
    return '手机号格式不正确，请输入 11 位有效手机号'
  }
  return null
}

export function validateEmail(raw: string): string | null {
  const email = raw.trim()
  if (email && (email.length > 254 || !EMAIL_REGEX.test(email))) {
    return '邮箱格式不正确'
  }
  return null
}

export function validateRemark(raw: string): string | null {
  if (raw.trim().length > MAX_REMARK_LENGTH) return '管理员备注长度不能超过 500 个字符'
  return null
}

export function validateStudentProfileFields(
  major: string,
  grade: string,
  className: string,
): string | null {
  if (
    major.trim().length > MAX_MAJOR_LENGTH ||
    grade.trim().length > MAX_GRADE_LENGTH ||
    className.trim().length > MAX_CLASS_NAME_LENGTH
  ) {
    return '专业、年级或行政班级长度超出限制'
  }
  return null
}

export function validateTeacherTitle(professionalTitle: string): string | null {
  if (professionalTitle.trim().length > MAX_PROFESSIONAL_TITLE_LENGTH) {
    return '职称长度不能超过 64 个字符'
  }
  return null
}

/**
 * 前端表单通用校验正则（与后端 ContactFieldValidator / UsernameNormalizer 对齐）。
 */
export const USERNAME_REGEX = /^[A-Za-z0-9._-]+$/
export const MOBILE_REGEX = /^1[3-9]\d{9}$/
export const EMAIL_REGEX =
  /^(?!.*\.\.)[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z]{2,}$/

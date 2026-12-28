const LEGACY_LAST_COURSE_KEY = 'learnloop-mobile-qa-course'
const LAST_COURSE_PREFIX = `${LEGACY_LAST_COURSE_KEY}:`

export function mobileQaIdentity(user: { id?: string | null, username?: string | null } | null | undefined): string {
  const id = user?.id?.trim()
  if (id)
    return id
  return user?.username?.trim() ?? ''
}

export function mobileQaAuthKey(
  user: { id?: string | null, username?: string | null } | null | undefined,
  loginEpoch: number,
  hasToken: boolean,
): string {
  return `${loginEpoch}:${mobileQaIdentity(user)}:${hasToken ? 'in' : 'out'}`
}

export function mobileQaPermissionsKey(
  user: { permissions?: string[] | null } | null | undefined,
): string {
  return [...(user?.permissions ?? [])].sort().join(',')
}

export function mobileQaPermissionsLost(previousKey: string, nextKey: string): boolean {
  const next = new Set(nextKey.split(',').filter(Boolean))
  return previousKey.split(',').filter(Boolean).some(permission => !next.has(permission))
}

export function mobileQaLastCourseKey(identity: string): string {
  const normalized = identity.trim()
  return normalized ? `${LAST_COURSE_PREFIX}${normalized}` : ''
}

export function readMobileQaLastCourse(identity: string): string {
  const key = mobileQaLastCourseKey(identity)
  if (!key)
    return ''
  try {
    const value = uni.getStorageSync(key)
    return typeof value === 'string' ? value : ''
  }
  catch {
    return ''
  }
}

export function writeMobileQaLastCourse(identity: string, courseId: string): void {
  const key = mobileQaLastCourseKey(identity)
  if (!key || !courseId)
    return
  try {
    uni.setStorageSync(key, courseId)
  }
  catch {
    // 本地偏好写入失败不影响问答
  }
}

export function clearMobileQaLastCourse(identity: string): void {
  const key = mobileQaLastCourseKey(identity)
  if (key) {
    try {
      uni.removeStorageSync(key)
    }
    catch {
      // 忽略本地清理失败
    }
  }
  try {
    // 清理旧版未按身份隔离的固定键，避免被任意账号继承。
    uni.removeStorageSync(LEGACY_LAST_COURSE_KEY)
  }
  catch {
    // 忽略本地清理失败
  }
}

export function clearLegacyMobileQaLastCourse(): void {
  try {
    uni.removeStorageSync(LEGACY_LAST_COURSE_KEY)
  }
  catch {
    // 忽略本地清理失败
  }
}

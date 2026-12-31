export function errorMessage(e: unknown, fallback = '操作失败，请刷新重试'): string {
  if (e instanceof Error)
    return e.message
  const message = (e as { message?: unknown } | null | undefined)?.message
  return typeof message === 'string' && message ? message : fallback
}

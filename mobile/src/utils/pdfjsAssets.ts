/**
 * PDF.js 本地资源（cmaps / standard_fonts / wasm / iccs）在开发与静态服务中的 MIME 类型。
 * 浏览器对 JavaScript 模块有严格 MIME 校验，.js/.mjs 不能回退为 application/octet-stream。
 */
export function pdfjsAssetContentType(filePath: string): string {
  const lower = filePath.toLowerCase()
  if (lower.endsWith('.wasm'))
    return 'application/wasm'
  if (lower.endsWith('.js') || lower.endsWith('.mjs'))
    return 'text/javascript; charset=utf-8'
  if (lower.endsWith('.json'))
    return 'application/json; charset=utf-8'
  if (lower.endsWith('.ttf'))
    return 'font/ttf'
  if (lower.endsWith('.otf'))
    return 'font/otf'
  if (lower.endsWith('.woff'))
    return 'font/woff'
  if (lower.endsWith('.woff2'))
    return 'font/woff2'
  if (lower.endsWith('.icc'))
    return 'application/vnd.iccprofile'
  return 'application/octet-stream'
}

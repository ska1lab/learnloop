// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { pdfjsAssetContentType } from '@/utils/pdfjsAssets'

describe('pdfjs local asset MIME types', () => {
  it('serves js/mjs modules with a JavaScript MIME type recognized by browsers', () => {
    expect(pdfjsAssetContentType('/node_modules/pdfjs-dist/cmaps/index.js')).toBe(
      'text/javascript; charset=utf-8',
    )
    expect(pdfjsAssetContentType('/node_modules/pdfjs-dist/wasm/openjpeg.mjs')).toBe(
      'text/javascript; charset=utf-8',
    )
    expect(pdfjsAssetContentType('C:\\assets\\PDF.JS')).toBe('text/javascript; charset=utf-8')
  })

  it('keeps wasm/font/icc MIME types and falls back to octet-stream for unknown binary assets', () => {
    expect(pdfjsAssetContentType('openjpeg.wasm')).toBe('application/wasm')
    expect(pdfjsAssetContentType('UniGB-UCS2-H.bcmap')).toBe('application/octet-stream')
    expect(pdfjsAssetContentType('LiberationSans-Regular.ttf')).toBe('font/ttf')
    expect(pdfjsAssetContentType('fallback.icc')).toBe('application/vnd.iccprofile')
  })
})

import type { PageMetaDatum, SubPackages } from '@uni-helper/vite-plugin-uni-pages'
import { pages, subPackages } from '@/pages.json'

export type PageInstance = Page.PageInstance<AnyObject, object> & {
  $page: Page.PageInstance<AnyObject, object> & { fullPath: string }
}

export function getLastPage(): PageInstance | undefined {
  const currentPages = getCurrentPages()
  return currentPages[currentPages.length - 1] as PageInstance | undefined
}

export function ensureDecodeURIComponent(url: string): string {
  if (url.startsWith('%')) {
    return ensureDecodeURIComponent(decodeURIComponent(url))
  }
  return url
}

export function parseUrlToObj(url: string) {
  const [path = '', queryStr] = url.split('?')
  if (!queryStr) {
    return { path, query: {} as Record<string, string> }
  }
  const query: Record<string, string> = {}
  queryStr.split('&').forEach((item) => {
    if (!item) {
      return
    }
    const [key, value = ''] = item.split('=')
    query[key] = ensureDecodeURIComponent(value)
  })
  return { path, query }
}

export function currRoute() {
  const lastPage = getLastPage()
  if (!lastPage?.$page?.fullPath) {
    return {
      path: lastPage?.route ? `/${lastPage.route}` : '',
      query: {} as Record<string, string>,
    }
  }
  return parseUrlToObj(lastPage.$page.fullPath)
}

export function getAllPages(key?: string) {
  const mainPages = (pages as PageMetaDatum[])
    .filter(page => !key || page[key])
    .map(page => ({
      ...page,
      path: `/${page.path}`,
    }))

  const subPages: PageMetaDatum[] = []
  ;((subPackages || []) as SubPackages).forEach((subPageObj) => {
    const { root } = subPageObj
    subPageObj.pages
      .filter(page => !key || page[key])
      .forEach((page) => {
        subPages.push({
          ...page,
          path: `/${root}/${page.path}`,
        })
      })
  })
  return [...mainPages, ...subPages]
}

export const HOME_PAGE = `/${(pages as PageMetaDatum[]).find(page => page.type === 'home')?.path || (pages as PageMetaDatum[])[0].path}`

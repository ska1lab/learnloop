import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, expectTypeOf, it } from 'vitest'
import type { RouteMeta } from 'vue-router'
import { NAV_GROUPS, WORKBENCH_SHORTCUTS } from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES, type AppPageDefinition } from '@/config/pages'
import { router } from '@/router'
import { ACCESS_TOKEN_STORAGE_KEY, USER_STORAGE_KEY, sanitizeRedirectPath } from '@/utils/session'

function seedAuthenticatedSession() {
  localStorage.setItem(ACCESS_TOKEN_STORAGE_KEY, 'test-token')
  localStorage.setItem(
    USER_STORAGE_KEY,
    JSON.stringify({
      username: 'teacher1',
      displayName: '测试教师',
      role: 'teacher',
    }),
  )
}

describe('RouteMeta module augmentation', () => {
  it('exposes typed metadata fields without local assertions', () => {
    expectTypeOf<RouteMeta['title']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['group']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['public']>().toEqualTypeOf<boolean | undefined>()
    expectTypeOf<RouteMeta['apiPrefix']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['constraint']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['summary']>().toEqualTypeOf<string | undefined>()

    const invalidMeta: RouteMeta = {
      // @ts-expect-error title must be a string
      title: 123,
      // @ts-expect-error public must be a boolean
      public: 'true',
    }
    expect(invalidMeta).toBeDefined()
  })
})

describe('navigation and shortcut route resolution', () => {
  it('resolves every sidebar navigation item to a valid non-fallback route', () => {
    const items = NAV_GROUPS.flatMap((group) => group.items)
    expect(items.length).toBeGreaterThan(0)

    for (const item of items) {
      const resolved = router.resolve({ name: item.routeName })
      expect(resolved.name).toBe(item.routeName)
      expect(resolved.name).not.toBe(ROUTE_NAMES.notFound)
      expect(resolved.name).not.toBe(ROUTE_NAMES.login)
      const expectedPage: AppPageDefinition = APP_PAGES[item.routeName]
      expect(resolved.meta.title).toBe(expectedPage.title)
      expect(resolved.meta.group).toBe(expectedPage.group)
      expect(resolved.matched.length).toBeGreaterThan(0)
    }
  })

  it('resolves every workbench shortcut to a valid non-fallback route', () => {
    expect(WORKBENCH_SHORTCUTS.length).toBeGreaterThan(0)

    for (const shortcut of WORKBENCH_SHORTCUTS) {
      const resolved = router.resolve({ name: shortcut.routeName })
      expect(resolved.name).toBe(shortcut.routeName)
      expect(resolved.name).not.toBe(ROUTE_NAMES.notFound)
      expect(resolved.name).not.toBe(ROUTE_NAMES.login)
      expect(resolved.meta.title).toBe(APP_PAGES[shortcut.routeName].title)
      expect(resolved.matched.length).toBeGreaterThan(0)
    }
  })
})

describe('router navigation guard and 404 fallback', () => {
  beforeEach(async () => {
    localStorage.clear()
    setActivePinia(createPinia())
    await router.replace({ name: ROUTE_NAMES.login })
  })

  it('allows unauthenticated access to public login route', async () => {
    // Use a distinct fullPath so Vue Router runs beforeEach instead of short-circuiting as a duplicate navigation.
    const failure = await router.push('/login?from=public-test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    expect(router.currentRoute.value.fullPath).toBe('/login?from=public-test')
    expect(router.currentRoute.value.query.from).toBe('public-test')
    expect(document.title).toBe('登录 · LearnLoop')
  })

  it('redirects unauthenticated access to protected route with redirect query', async () => {
    const failure = await router.push('/courses?tab=members')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses?tab=members')
    expect(router.currentRoute.value.redirectedFrom?.fullPath).toBe('/courses?tab=members')
  })

  it('redirects unauthenticated access to unknown path to login by default', async () => {
    const failure = await router.push('/does-not-exist?ref=test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.login)
    expect(router.currentRoute.value.query.redirect).toBe('/does-not-exist?ref=test')
  })

  it('restores original in-app target after authentication', async () => {
    await router.push('/courses?tab=members')
    const redirectTarget = sanitizeRedirectPath(router.currentRoute.value.query.redirect)
    expect(redirectTarget).toBe('/courses?tab=members')

    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const failure = await router.replace(redirectTarget)
    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courses)
    expect(router.currentRoute.value.fullPath).toBe('/courses?tab=members')
    expect(document.title).toBe('课程列表 · LearnLoop')
  })

  it('allows authenticated access to protected route', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const failure = await router.push('/dashboard')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.dashboard)
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
    expect(document.title).toBe('工作台 · LearnLoop')
  })

  it('redirects authenticated user away from login to dashboard', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const failure = await router.push('/login?from=guard-test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.dashboard)
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
    expect(router.currentRoute.value.redirectedFrom?.fullPath).toBe('/login?from=guard-test')
  })

  it('renders 404 route for authenticated user visiting unknown path and returns to dashboard', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const notFoundFailure = await router.push('/unknown/section?foo=bar')
    expect(notFoundFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.notFound)
    expect(router.currentRoute.value.fullPath).toBe('/unknown/section?foo=bar')
    expect(router.currentRoute.value.meta.title).toBe('页面未找到')
    expect(document.title).toBe('页面未找到 · LearnLoop')

    const backFailure = await router.push({ name: ROUTE_NAMES.dashboard })
    expect(backFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.dashboard)
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
  })
})

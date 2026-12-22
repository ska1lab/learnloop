import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'
import { router } from '@/router'
import { ACCESS_TOKEN_STORAGE_KEY, USER_STORAGE_KEY } from '@/utils/request'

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

describe('router navigation guard', () => {
  beforeEach(async () => {
    localStorage.clear()
    setActivePinia(createPinia())
    await router.replace('/login')
  })

  it('allows unauthenticated access to public login route', async () => {
    // Use a distinct fullPath so Vue Router runs beforeEach instead of short-circuiting as a duplicate navigation.
    const failure = await router.push('/login?from=public-test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.fullPath).toBe('/login?from=public-test')
    expect(router.currentRoute.value.query.from).toBe('public-test')
  })

  it('redirects unauthenticated access to protected route with redirect query', async () => {
    const failure = await router.push('/courses?tab=members')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses?tab=members')
    expect(router.currentRoute.value.redirectedFrom?.fullPath).toBe('/courses?tab=members')
  })

  it('allows authenticated access to protected route', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const failure = await router.push('/dashboard')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
  })

  it('redirects authenticated user away from login to dashboard', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    const failure = await router.push('/login?from=guard-test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
    expect(router.currentRoute.value.redirectedFrom?.fullPath).toBe('/login?from=guard-test')
  })
})

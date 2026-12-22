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
    await router.push('/login')

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.fullPath).toBe('/login')
  })

  it('redirects unauthenticated access to protected route with redirect query', async () => {
    await router.push('/courses?tab=members')

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses?tab=members')
  })

  it('allows authenticated access to protected route', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    await router.push('/dashboard')

    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(router.currentRoute.value.path).toBe('/dashboard')
  })

  it('redirects authenticated user away from login to dashboard', async () => {
    seedAuthenticatedSession()
    setActivePinia(createPinia())

    await router.push('/login?from=guard-test')

    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(router.currentRoute.value.path).toBe('/dashboard')
  })
})

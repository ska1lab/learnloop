import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, expectTypeOf, it } from 'vitest'
import type { RouteMeta } from 'vue-router'
import { getVisibleNavGroups, NAV_GROUPS, WORKBENCH_SHORTCUTS } from '@/config/navigation'
import { APP_PAGES, ROUTE_NAMES, type AppPageDefinition } from '@/config/pages'
import { router } from '@/router'
import { useAuthStore } from '@/stores/auth'
import { sanitizeRedirectPath, type UserInfo } from '@/utils/session'

function seedAuthenticatedSession(overrides?: Partial<UserInfo>, token = 'test-token') {
  const auth = useAuthStore()
  auth.setSession(token, {
    id: '10',
    username: 'teacher1',
    displayName: '测试教师',
    realName: '测试教师',
    role: 'teacher',
    userType: 'teacher',
    roles: ['teacher'],
    permissions: ['course:course:list', 'course:course:query'],
    ...overrides,
  })
  return auth
}

describe('RouteMeta module augmentation', () => {
  it('exposes typed metadata fields without local assertions', () => {
    expectTypeOf<RouteMeta['title']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['group']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['public']>().toEqualTypeOf<boolean | undefined>()
    expectTypeOf<RouteMeta['allowedUserTypes']>().toEqualTypeOf<
      Array<'teacher' | 'admin'> | undefined
    >()
    expectTypeOf<RouteMeta['requiredPermission']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['apiPrefix']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['constraint']>().toEqualTypeOf<string | undefined>()
    expectTypeOf<RouteMeta['summary']>().toEqualTypeOf<string | undefined>()

    const invalidMeta: RouteMeta = {
      // @ts-expect-error title must be a string
      title: 123,
      // @ts-expect-error public must be a boolean
      public: 'true',
      // @ts-expect-error allowedUserTypes only allows teacher/admin
      allowedUserTypes: ['student'],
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

    expect(APP_PAGES[ROUTE_NAMES.tasks].title).toBe('教学任务')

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

describe('router navigation guard, permissions, and 404 fallback', () => {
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

    setActivePinia(createPinia())
    seedAuthenticatedSession()

    const failure = await router.replace(redirectTarget)
    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courses)
    expect(router.currentRoute.value.fullPath).toBe('/courses?tab=members')
    expect(document.title).toBe('课程列表 · LearnLoop')
  })

  it('allows authenticated access to protected route', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession()

    const failure = await router.push('/dashboard')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.dashboard)
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
    expect(document.title).toBe('工作台 · LearnLoop')
  })

  it('redirects normal teacher visiting admin routes to 403 while preserving session', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: [],
      },
      'teacher-token',
    )

    const usersFailure = await router.push('/system/users?page=1')
    expect(usersFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/system/users?page=1')
    expect(document.title).toBe('无权访问 · LearnLoop')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('teacher-token')

    const auditFailure = await router.push('/system/audit?from=manual')
    expect(auditFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/system/audit?from=manual')
    expect(auth.isAuthenticated).toBe(true)

    const sessionsFailure = await router.push('/system/sessions?page=1')
    expect(sessionsFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/system/sessions?page=1')
    expect(auth.isAuthenticated).toBe(true)
  })

  it('allows dual-role teacher to access both teaching and user management routes', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession({
      username: 'T10002',
      role: 'admin',
      userType: 'teacher',
      roles: ['teacher', 'admin'],
      permissions: [
        'course:course:list',
        'course:course:query',
        'system:user:list',
        'system:user:query',
        'system:course-handover:list',
      ],
    })

    expect(await router.push('/courses?view=dual')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courses)

    expect(await router.push('/courses/42/overview')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseOverview)

    expect(await router.push('/system/users?view=dual')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.systemUsers)

    expect(await router.push('/system/course-handovers?view=dual')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
  })

  it('allows independent admin into user management and redirects teaching routes to 403', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'demo_admin',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list', 'system:user:query', 'system:course-handover:list'],
      },
      'admin-token',
    )

    expect(await router.push('/system/users?view=admin')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.systemUsers)

    expect(await router.push('/system/course-handovers?view=admin')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.systemCourseHandovers)

    expect(await router.push('/courses?view=admin')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/courses?view=admin')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('admin-token')

    expect(await router.push('/courses/42/overview')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('admin-token')
  })

  it('allows normal teacher, dual-role teacher, and independent admin to access /profile', async () => {
    const cases: Array<Partial<UserInfo>> = [
      {
        username: 'T10001',
        role: 'teacher',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: [],
      },
      {
        username: 'T10002',
        role: 'admin',
        userType: 'teacher',
        roles: ['teacher', 'admin'],
        permissions: ['system:user:list'],
      },
      {
        username: 'demo_admin',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list'],
      },
    ]

    for (const [idx, overrides] of cases.entries()) {
      setActivePinia(createPinia())
      seedAuthenticatedSession(overrides, `tok-${idx}`)
      expect(await router.push(`/profile?case=${idx}`)).toBeUndefined()
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.profile)
      expect(document.title).toBe('个人中心 · LearnLoop')
    }
  })

  it('redirects authenticated user away from login to dashboard', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession()

    const failure = await router.push('/login?from=guard-test')

    expect(failure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.dashboard)
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
    expect(router.currentRoute.value.redirectedFrom?.fullPath).toBe('/login?from=guard-test')
  })

  it('renders 404 route for authenticated user visiting unknown path and returns to dashboard', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession()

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

  it('requires course:analytics:query for teacher course and global analytics routes', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query'],
      },
      'teacher-token',
    )

    const globalFailure = await router.push('/analytics?from=no-analytics-perm')
    expect(globalFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/analytics?from=no-analytics-perm')
    expect(auth.isAuthenticated).toBe(true)

    const courseFailure = await router.push('/courses/42/analytics?from=no-analytics-perm')
    expect(courseFailure).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe(
      '/courses/42/analytics?from=no-analytics-perm',
    )
    expect(auth.isAuthenticated).toBe(true)

    setActivePinia(createPinia())
    seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query', 'course:analytics:query'],
      },
      'teacher-token-2',
    )

    expect(await router.push('/analytics?allowed=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.analytics)
    expect(await router.push('/courses/42/analytics?allowed=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseAnalytics)
  })

  it('denies admin without teaching permissions access to analytics routes', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'demo_admin',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list', 'system:user:query'],
      },
      'admin-token',
    )

    expect(await router.push('/analytics?admin=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('admin-token')

    expect(await router.push('/courses/42/analytics?admin=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
  })

  it('blocks dual-role teacher from independent admin model config route and preserves session', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'T10002',
        role: 'admin',
        userType: 'teacher',
        roles: ['admin', 'teacher'],
        permissions: ['course:course:list', 'system:ai-model:list', 'system:ai-model:query'],
      },
      'dual-token',
    )

    expect(await router.push('/system/ai-models?from=dual')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(router.currentRoute.value.query.from).toBe('/system/ai-models?from=dual')
    expect(auth.isAuthenticated).toBe(true)
    expect(auth.accessToken).toBe('dual-token')
  })

  it('allows independent admin with ai-model permission into model config and denies teaching material route', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession(
      {
        username: 'demo_admin',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:ai-model:list', 'system:ai-model:query'],
      },
      'admin-token',
    )

    expect(await router.push('/system/ai-models?allowed=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.systemAiModels)
    expect(await router.push('/courses/42/materials?admin=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
  })

  it.each(['course:qa:ask', 'course:rag:test'] as const)(
    'allows %s without QA history through real navigation',
    async (permission) => {
      setActivePinia(createPinia())
      const auth = seedAuthenticatedSession({
        permissions: ['course:course:list', 'course:course:query', permission],
      })
      expect(await router.push('/qa?from=sidebar')).toBeUndefined()
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.qa)
      expect(await router.push('/courses/42/qa')).toBeUndefined()
      expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseQa)
      expect(
        getVisibleNavGroups(auth.user).flatMap((group) =>
          group.items.map((item) => item.routeName),
        ),
      ).toContain(ROUTE_NAMES.qa)
    },
  )

  it('hides the global QA picker when the course workspace cannot be opened', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession({ permissions: ['course:course:list', 'course:qa:ask'] })
    expect(await router.push('/qa?from=no-workspace')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(
      getVisibleNavGroups(auth.user).flatMap((group) => group.items.map((item) => item.routeName)),
    ).not.toContain(ROUTE_NAMES.qa)
  })

  it('allows only a linked conversation when query is the sole QA permission', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession({
      permissions: ['course:course:list', 'course:course:query', 'course:qa:query'],
    })
    expect(await router.push('/courses/42/qa?conversationId=123')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseQa)
    expect(await router.push('/courses/42/qa')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(
      await router.push('/courses/42/qa?conversationId=123&conversationId=456'),
    ).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(
      getVisibleNavGroups(auth.user).flatMap((group) => group.items.map((item) => item.routeName)),
    ).not.toContain(ROUTE_NAMES.qa)
  })

  it('requires course:material:list permission for teacher course materials route', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query'],
      },
      'teacher-token',
    )

    expect(await router.push('/courses/42/materials?from=no-perm')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(auth.isAuthenticated).toBe(true)

    setActivePinia(createPinia())
    seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query', 'course:material:list'],
      },
      'teacher-token-2',
    )

    expect(await router.push('/courses/42/materials?allowed=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.courseMaterials)
  })

  it('redirects legacy /agent-approvals to /agent-teacher?from=approvals for authorized teacher', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession(
      {
        username: 'T10001',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query', 'course:task:list'],
      },
      'teacher-token',
    )

    expect(await router.push('/agent-approvals')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.agentTeacher)
    expect(router.currentRoute.value.query.from).toBe('approvals')
  })

  it('blocks independent admin from /agent-teacher and /agent-approvals while preserving session', async () => {
    setActivePinia(createPinia())
    const auth = seedAuthenticatedSession(
      {
        username: 'demo_admin',
        role: 'admin',
        userType: 'admin',
        roles: ['admin'],
        permissions: ['system:user:list', 'system:ai-monitoring:query'],
      },
      'admin-token',
    )

    expect(await router.push('/agent-teacher?probe=1')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(auth.isAuthenticated).toBe(true)

    expect(await router.push('/agent-approvals?probe=2')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
    expect(auth.isAuthenticated).toBe(true)
  })

  it('blocks teacher without task/grading/analytics/agent permissions from /agent-teacher and /agent-approvals', async () => {
    setActivePinia(createPinia())
    seedAuthenticatedSession(
      {
        username: 'T10009',
        userType: 'teacher',
        roles: ['teacher'],
        permissions: ['course:course:list', 'course:course:query'],
      },
      'teacher-token',
    )

    expect(await router.push('/agent-teacher?probe=no-perm')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)

    expect(await router.push('/agent-approvals?probe=no-perm')).toBeUndefined()
    expect(router.currentRoute.value.name).toBe(ROUTE_NAMES.forbidden)
  })
})

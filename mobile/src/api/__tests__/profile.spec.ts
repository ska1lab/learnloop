import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { logoutAllMobileApi } from '@/api/auth'
import {
  changeMobilePasswordApi,
  fetchMobileMySessionsApi,
  fetchMobileProfileApi,
  revokeMobileMySessionApi,
  updateMobileProfileApi,
} from '@/api/profile'
import { useAuthStore } from '@/store/auth'

describe('mobile profile api', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    const auth = useAuthStore()
    auth.setSession('stu-token', {
      id: '101',
      username: '2023001001',
      realName: '王同学',
      displayName: '王同学',
      role: 'student',
    })
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('fetches profile and sends PATCH with explicit null clear', async () => {
    const captured: any[] = []
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      captured.push({ url: options.url, method: options.method, data: options.data })
      if (options.method === 'GET') {
        options.success({
          statusCode: 200,
          data: {
            code: 0,
            msg: '',
            success: true,
            data: {
              id: '101',
              username: '2023001001',
              realName: '王同学',
              userType: 'student',
              avatarUrl: null,
              mobile: '13800138000',
              email: 'stu@learnloop.test',
              college: '计算机学院',
              roles: ['student'],
              studentProfile: { major: '软件工程', grade: '2023', className: '一班' },
              teacherProfile: null,
              lastLoginAt: '2026-12-24T08:00:00Z',
              passwordChangedAt: null,
              createTime: '2026-12-20T08:00:00Z',
            },
          },
        })
      }
      else {
        options.success({
          statusCode: 200,
          data: { code: 0, data: null, msg: '', success: true },
        })
      }
    })

    const profile = await fetchMobileProfileApi()
    expect(profile.realName).toBe('王同学')
    expect(profile.studentProfile?.major).toBe('软件工程')
    expect((profile as any).remark).toBeUndefined()

    await updateMobileProfileApi({ mobile: null })
    expect(captured[1]).toEqual({
      url: '/api/mobile/profile',
      method: 'PATCH',
      data: { mobile: null },
    })
  })

  it('posts change-password request with oldPassword and newPassword', async () => {
    const captured: any[] = []
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      captured.push({ url: options.url, method: options.method, data: options.data })
      options.success({
        statusCode: 200,
        data: { code: 0, data: null, msg: '', success: true },
      })
    })

    await changeMobilePasswordApi({
      oldPassword: 'OldStrongPass-2026!',
      newPassword: 'NewStrongPass-2026!',
    })
    expect(captured[0]).toEqual({
      url: '/api/mobile/profile/change-password',
      method: 'POST',
      data: {
        oldPassword: 'OldStrongPass-2026!',
        newPassword: 'NewStrongPass-2026!',
      },
    })
  })

  it('fetches my sessions, revokes specified session, and calls logout-all with credentials', async () => {
    const captured: any[] = []
    vi.spyOn(uni, 'request').mockImplementation((options: any) => {
      captured.push({
        url: options.url,
        method: options.method,
        withCredentials: options.withCredentials,
      })
      if (options.method === 'GET') {
        options.success({
          statusCode: 200,
          data: {
            code: 0,
            msg: '',
            success: true,
            data: [
              {
                id: '501',
                clientType: 'Mobile',
                deviceInfo: 'Safari · iOS',
                maskedIp: '127.0.*.*',
                loginAt: '2026-12-25T02:00:00Z',
                lastActiveAt: '2026-12-25T02:10:00Z',
                expiresAt: '2027-01-08T02:00:00Z',
                current: true,
              },
            ],
          },
        })
      }
      else {
        options.success({
          statusCode: 200,
          data: { code: 0, data: null, msg: '', success: true },
        })
      }
    })

    const sessions = await fetchMobileMySessionsApi()
    expect(sessions).toHaveLength(1)
    expect(sessions[0]!.current).toBe(true)
    expect(sessions[0]!.maskedIp).toBe('127.0.*.*')

    await revokeMobileMySessionApi('502')
    await logoutAllMobileApi()

    expect(captured[0]).toEqual({
      url: '/api/mobile/profile/sessions',
      method: 'GET',
      withCredentials: undefined,
    })
    expect(captured[1]).toEqual({
      url: '/api/mobile/profile/sessions/502',
      method: 'DELETE',
      withCredentials: true,
    })
    expect(captured[2]).toEqual({
      url: '/api/mobile/auth/logout-all',
      method: 'POST',
      withCredentials: true,
    })
  })
})

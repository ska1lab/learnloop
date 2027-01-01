import { http } from '@/http/http'

export interface MobileRecentFeedback {
  evaluationId: string
  courseId: string
  courseName: string
  className: string
  courseStatus: 'ONGOING' | 'ARCHIVED' | string
  taskId: string
  taskTitle: string
  score: number
  feedback: string
  version: number
  publishedAt: string
  updatedAt: string
}

export interface MobileRecentFeedbackList {
  items: MobileRecentFeedback[]
}

export function fetchRecentFeedbackApi() {
  return http<MobileRecentFeedbackList>({
    url: '/api/mobile/feedback/recent',
    method: 'GET',
    hideErrorToast: true,
  })
}

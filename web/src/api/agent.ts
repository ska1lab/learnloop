import type {
  AgentDraft,
  AgentDraftDecision,
  AgentFeedbackDecision,
  ClassSummaryDecision,
  ClassSummaryDraft,
  ClassSummaryState,
  CourseAgentSetting,
} from '@/types/agent'
import { request } from '@/utils/request'

function basePath(courseId: string): string {
  return `/api/web/courses/${encodeURIComponent(courseId)}/agent`
}

export function generateAgentTaskDraftApi(
  courseId: string,
  payload: { pointId: string; requirement: string },
): Promise<AgentDraft> {
  return request<AgentDraft>({
    url: `${basePath(courseId)}/task-generations`,
    method: 'POST',
    data: payload,
  })
}

export function confirmAgentDraftApi(
  courseId: string,
  draftId: string,
  payload: { title: string; instructions: string },
): Promise<AgentDraftDecision> {
  return request<AgentDraftDecision>({
    url: `${basePath(courseId)}/drafts/${encodeURIComponent(draftId)}/confirm`,
    method: 'POST',
    data: payload,
  })
}

export function rejectAgentDraftApi(
  courseId: string,
  draftId: string,
): Promise<AgentDraftDecision> {
  return request<AgentDraftDecision>({
    url: `${basePath(courseId)}/drafts/${encodeURIComponent(draftId)}/reject`,
    method: 'POST',
  })
}

export function regenerateAgentTaskDraftApi(
  courseId: string,
  draftId: string,
): Promise<AgentDraft> {
  return request<AgentDraft>({
    url: `${basePath(courseId)}/drafts/${encodeURIComponent(draftId)}/regenerate`,
    method: 'POST',
  })
}

export function generateAgentFeedbackDraftApi(
  courseId: string,
  payload: { taskId: string; submissionId: string },
): Promise<AgentDraft> {
  return request<AgentDraft>({
    url: `${basePath(courseId)}/feedback-generations`,
    method: 'POST',
    data: payload,
  })
}

export function confirmAgentFeedbackDraftApi(
  courseId: string,
  draftId: string,
  payload: { score: number; feedback: string },
): Promise<AgentFeedbackDecision> {
  return request<AgentFeedbackDecision>({
    url: `${basePath(courseId)}/feedback-drafts/${encodeURIComponent(draftId)}/confirm`,
    method: 'POST',
    data: payload,
  })
}

export function rejectAgentFeedbackDraftApi(
  courseId: string,
  draftId: string,
): Promise<AgentFeedbackDecision> {
  return request<AgentFeedbackDecision>({
    url: `${basePath(courseId)}/feedback-drafts/${encodeURIComponent(draftId)}/reject`,
    method: 'POST',
  })
}

export function regenerateAgentFeedbackDraftApi(
  courseId: string,
  draftId: string,
): Promise<AgentDraft> {
  return request<AgentDraft>({
    url: `${basePath(courseId)}/feedback-drafts/${encodeURIComponent(draftId)}/regenerate`,
    method: 'POST',
  })
}

export function fetchCourseAgentSettingApi(courseId: string): Promise<CourseAgentSetting> {
  return request<CourseAgentSetting>({
    url: `${basePath(courseId)}/settings`,
    method: 'GET',
  })
}

export function updateCourseAgentSettingApi(
  courseId: string,
  payload: { enabled: boolean; version: number },
): Promise<CourseAgentSetting> {
  return request<CourseAgentSetting>({
    url: `${basePath(courseId)}/settings`,
    method: 'PUT',
    data: payload,
  })
}

export function fetchClassSummaryStateApi(courseId: string): Promise<ClassSummaryState> {
  return request<ClassSummaryState>({
    url: `${basePath(courseId)}/class-summary`,
    method: 'GET',
  })
}

export function generateClassSummaryDraftApi(courseId: string): Promise<ClassSummaryDraft> {
  return request<ClassSummaryDraft>({
    url: `${basePath(courseId)}/class-summary-generations`,
    method: 'POST',
  })
}

export function confirmClassSummaryDraftApi(
  courseId: string,
  draftId: string,
  payload: { summary: string },
): Promise<ClassSummaryDecision> {
  return request<ClassSummaryDecision>({
    url: `${basePath(courseId)}/class-summary-drafts/${encodeURIComponent(draftId)}/confirm`,
    method: 'POST',
    data: payload,
  })
}

export function rejectClassSummaryDraftApi(
  courseId: string,
  draftId: string,
): Promise<ClassSummaryDecision> {
  return request<ClassSummaryDecision>({
    url: `${basePath(courseId)}/class-summary-drafts/${encodeURIComponent(draftId)}/reject`,
    method: 'POST',
  })
}

export function regenerateClassSummaryDraftApi(
  courseId: string,
  draftId: string,
): Promise<ClassSummaryDraft> {
  return request<ClassSummaryDraft>({
    url: `${basePath(courseId)}/class-summary-drafts/${encodeURIComponent(draftId)}/regenerate`,
    method: 'POST',
  })
}

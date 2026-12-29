import type { AgentDraft, AgentDraftDecision } from '@/types/agent'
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

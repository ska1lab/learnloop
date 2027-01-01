import { http } from '@/http/http'

export interface RecordForm {
  type: 'NOTE' | 'MISTAKE'
  title: string
  body: string
  pointId: string | null
  wrongAnswer?: string
  analysis?: string
}

interface Citation {
  materialId: string
  materialName: string
  location: string
  snippet: string
}

export interface LearningRecord extends RecordForm {
  id: string
  version: number
  generated?: string
  citations: Citation[]
}

export interface RecordDraft {
  id: string
  text: string
  citations: Citation[]
}

export type RecordSummary = Pick<LearningRecord, 'id' | 'type' | 'title' | 'body'>

export function learningRecords(courseId: string) {
  const base = `/api/mobile/courses/${encodeURIComponent(courseId)}/learning-records`
  return {
    list: (pointId?: string) => http<{ items: RecordSummary[], readOnly: boolean }>({
      url: base,
      method: 'GET',
      ...(pointId !== undefined ? { query: { pointId } } : {}),
    }),
    get: (id: string) => http<LearningRecord>({ url: `${base}/${id}`, method: 'GET' }),
    save(form: RecordForm, current?: LearningRecord) {
      const { type, title, body, pointId, wrongAnswer, analysis } = form
      return http<LearningRecord>({
        url: current ? `${base}/${current.id}` : base,
        method: current ? 'PUT' : 'POST',
        data: {
          type,
          title,
          body,
          pointId,
          ...(current && { version: current.version }),
          ...(type === 'MISTAKE' && { wrongAnswer, analysis }),
        },
      })
    },
    remove: (id: string, version: number) => http<boolean>({ url: `${base}/${id}`, method: 'DELETE', query: { version } }),
    generate: (id: string, version: number) => http<RecordDraft>({
      url: `${base}/${id}/generate`,
      method: 'POST',
      timeout: 120000,
      data: { authorized: true, version },
    }),
    confirm: (id: string, version: number, text: string) => http<string>({
      url: `${base}/drafts/${id}/confirm`,
      method: 'POST',
      data: { version, text },
      idempotentRetry: true,
    }),
    reject: (id: string) => http<string>({ url: `${base}/drafts/${id}/reject`, method: 'POST', data: {} }),
  }
}

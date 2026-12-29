export interface AiActiveModel {
  configId: string
  name: string
  modelType: 'CHAT' | 'EMBEDDING'
  provider: string
  modelName: string
  versionNo: number
  credentialPresent: boolean
  credentialMask: string | null
  spaceId: string | null
  dimensions: number | null
}

export interface AiPurposeStats {
  purpose: string
  totalCalls: number
  successCalls: number
  failureCalls: number
  totalRetries: number
  avgDurationMs: number | null
  p95DurationMs: number | null
  reportedTokenCalls: number
  inputTokens: number | null
  outputTokens: number | null
  totalTokens: number | null
}

export interface AiFailureCount {
  failureCategory: string
  count: number
}

export interface AiTokenUsage {
  usageProvided: boolean
  totalCalls: number
  reportedCalls: number
  missingCalls: number
  inputTokens: number | null
  outputTokens: number | null
  totalTokens: number | null
}

export interface AiIndexQueueStats {
  pendingCount: number
  blockedCount: number
  runningCount: number
  retryWaitCount: number
  failedCount: number
  todaySucceededCount: number
}

export interface AiCourseRebuildOverview {
  courseId: string
  courseNo: string
  courseStatus: string
  indexState: string
  requiredSpaceId: string | null
  totalTargets: number
  pendingTargets: number
  readyTargets: number
  failedTargets: number
  excludedTargets: number
  activeJobCount: number
}

export interface AiRecentFailure {
  purpose: string
  modelType: string
  configId: string | null
  failureCategory: string
  httpStatus: number | null
  retryCount: number
  durationMs: number
  traceId: string
  startedAt: string
}

export interface AiConfigChange {
  eventId: string
  eventType: string
  result: string
  modelType: string | null
  configId: string | null
  versionNo: string | null
  occurredAt: string
}

export interface AiRuntimeAlert {
  severity: 'CRITICAL' | 'WARNING' | 'INFO'
  code: string
  message: string
  recommendation: string
}

export interface AiRuntimeOverview {
  date: string
  timezone: string
  globalDisabled: boolean
  globalDisabledAt: string | null
  globalVersion: number | null
  activeChatModel: AiActiveModel | null
  activeEmbeddingModel: AiActiveModel | null
  todayTotalCalls: number
  todaySuccessCalls: number
  todayFailureCalls: number
  todayTotalRetries: number
  todayAvgDurationMs: number | null
  todayP95DurationMs: number | null
  tokenUsage: AiTokenUsage
  purposeStats: AiPurposeStats[]
  failureCounts: AiFailureCount[]
  indexQueue: AiIndexQueueStats
  rebuildCourseTotalCount: number
  rebuildCoursesTruncated: boolean
  rebuildCourses: AiCourseRebuildOverview[]
  recentFailures: AiRecentFailure[]
  recentConfigChanges: AiConfigChange[]
  alerts: AiRuntimeAlert[]
}

export interface AiAdminRebuildResult {
  courseId: string
  indexState: string
  enqueuedCount: number
}

package cn.learnloop.system.ai.indexing.domain.vo;

/**
 * 单个资料版本的最新索引进度。
 */
public record RagIndexVersionProgressVO(
        String materialId,
        String materialName,
        String visibility,
        String versionId,
        Integer versionNo,
        String versionState,
        String indexStatus,
        String hiddenContentStatus,
        boolean hiddenConfirmed,
        String jobId,
        String jobKind,
        String jobStatus,
        String stage,
        int totalChunks,
        int completedChunks,
        int retryCount,
        int maxRetries,
        String failureCode,
        String failureReason,
        boolean activeJob,
        String nextAttemptAt,
        String jobCreatedAt,
        String jobStartedAt,
        String jobUpdatedAt,
        String jobFinishedAt
) {
}

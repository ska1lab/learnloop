package cn.learnloop.system.ai.indexing.domain.vo;

/**
 * 重建目标（脱敏失败原因）。
 */
public record RagRebuildTargetVO(
        String id,
        String materialId,
        String versionId,
        String state,
        String failureCode,
        String failureReason,
        String excludedAt,
        String createTime,
        String updateTime
) {
}

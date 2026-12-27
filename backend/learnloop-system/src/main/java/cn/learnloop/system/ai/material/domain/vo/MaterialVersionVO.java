package cn.learnloop.system.ai.material.domain.vo;

/**
 * 资料版本详情（脱敏失败原因，不暴露存储键/路径）。
 */
public record MaterialVersionVO(
        String id,
        Integer versionNo,
        String originalFileName,
        String fileFormat,
        Long sizeBytes,
        String state,
        String indexStatus,
        String hiddenContentStatus,
        boolean hiddenConfirmed,
        String hiddenConfirmedAt,
        String failureCode,
        String failureReason,
        String createTime
) {
}

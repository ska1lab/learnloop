package cn.learnloop.system.ai.material.domain.vo;

/**
 * 资料列表中的当前版本摘要（不含存储键、路径或隐藏内容文本）。
 */
public record MaterialVersionSummaryVO(
        String id,
        Integer versionNo,
        String originalFileName,
        String fileFormat,
        Long sizeBytes,
        String indexStatus,
        String hiddenContentStatus,
        boolean hiddenConfirmed,
        String hiddenConfirmedAt,
        String failureCode
) {
}

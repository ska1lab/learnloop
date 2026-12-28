package cn.learnloop.system.ai.indexing.domain.vo;

/**
 * 排除重建目标结果。
 */
public record RagIndexExcludeResultVO(
        String targetId,
        String targetState,
        String courseState
) {
}

package cn.learnloop.system.ai.indexing.domain.vo;

/**
 * 重试/取消任务的返回结果。
 */
public record RagIndexJobActionVO(
        String jobId,
        String status,
        String versionId
) {
}

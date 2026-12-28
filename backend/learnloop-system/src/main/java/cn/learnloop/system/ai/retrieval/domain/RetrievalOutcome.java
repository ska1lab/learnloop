package cn.learnloop.system.ai.retrieval.domain;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;

import java.util.List;

/**
 * 一次受控检索的结果：明确区分可用资料/索引/空间/模型状态、正常检索命中或技术失败。
 */
public record RetrievalOutcome(Status status,
                               List<RetrievedChunk> candidates,
                               double threshold,
                               Double topSimilarity,
                               long durationMs,
                               AiFailureCategory failureCategory,
                               Long spaceId,
                               Integer dimensions,
                               Long embeddingConfigId,
                               Long embeddingVersionId,
                               String retrievalText) {

    public enum Status {
        READY,
        NO_AVAILABLE_MATERIAL,
        INDEX_NOT_READY,
        INDEX_REBUILD_REQUIRED,
        MODEL_UNAVAILABLE,
        ACCESS_DENIED,
        FAILED
    }

    public RetrievalOutcome {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    public static RetrievalOutcome of(Status status, double threshold, long durationMs, String retrievalText) {
        return new RetrievalOutcome(status, List.of(), threshold, null, durationMs, null,
                null, null, null, null, retrievalText);
    }
}

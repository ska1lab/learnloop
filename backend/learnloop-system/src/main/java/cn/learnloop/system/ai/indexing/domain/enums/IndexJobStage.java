package cn.learnloop.system.ai.indexing.domain.enums;

/**
 * 索引任务阶段（与 V027 chk_rag_index_job_stage 一致）。
 */
public enum IndexJobStage {
    SAFETY_CHECK,
    PARSING,
    EMBEDDING,
    PUBLISH;

    public boolean isAtLeast(IndexJobStage other) {
        return ordinal() >= other.ordinal();
    }
}

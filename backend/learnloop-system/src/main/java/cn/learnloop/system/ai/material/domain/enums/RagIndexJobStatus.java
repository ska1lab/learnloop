package cn.learnloop.system.ai.material.domain.enums;

/**
 * 索引任务状态（与 V025 chk_rag_index_job_status 一致）。
 */
public enum RagIndexJobStatus {
    PENDING,
    BLOCKED,
    RUNNING,
    RETRY_WAIT,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    public boolean isActive() {
        return this == PENDING || this == BLOCKED || this == RUNNING || this == RETRY_WAIT;
    }
}

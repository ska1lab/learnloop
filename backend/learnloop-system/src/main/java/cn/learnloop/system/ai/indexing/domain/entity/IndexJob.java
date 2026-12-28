package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 索引执行完整视图（{@code rag_index_job}，含 E06 新增向量空间/租约/进度列）。
 */
@Data
public class IndexJob {

    private Long id;
    private Long courseId;
    private Long materialId;
    private Long versionId;
    private String jobKind;
    private String status;
    private Integer retryCount;
    private Integer maxRetries;
    private LocalDateTime nextAttemptAt;
    private String leaseOwner;
    private LocalDateTime leaseExpiresAt;
    private String lastFailureCode;
    private String lastFailureReason;
    private Integer version;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
    private Long vectorSpaceId;
    private String leaseToken;
    private String stage;
    private Integer totalChunks;
    private Integer completedChunks;
    private Long chunkSetId;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

    public boolean isActive() {
        return "PENDING".equals(status) || "BLOCKED".equals(status)
                || "RUNNING".equals(status) || "RETRY_WAIT".equals(status);
    }
}

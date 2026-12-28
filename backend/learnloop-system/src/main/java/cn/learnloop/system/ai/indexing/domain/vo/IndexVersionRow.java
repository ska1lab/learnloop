package cn.learnloop.system.ai.indexing.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师索引进度查询行（资料当前/候选版本 + 最新任务）。
 */
@Data
public class IndexVersionRow {

    private Long materialId;
    private String materialName;
    private String visibility;
    private Long versionId;
    private Integer versionNo;
    private String versionState;
    private String indexStatus;
    private String hiddenContentStatus;
    private Long hiddenConfirmedBy;
    private LocalDateTime hiddenConfirmedAt;
    private String versionFailureCode;
    private String versionFailureReason;
    private Long jobId;
    private String jobKind;
    private String jobStatus;
    private String stage;
    private Integer totalChunks;
    private Integer completedChunks;
    private Integer retryCount;
    private Integer maxRetries;
    private String jobFailureCode;
    private String jobFailureReason;
    private Long vectorSpaceId;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime jobCreateTime;
    private LocalDateTime jobStartedAt;
    private LocalDateTime jobUpdateTime;
    private LocalDateTime jobFinishedAt;
}

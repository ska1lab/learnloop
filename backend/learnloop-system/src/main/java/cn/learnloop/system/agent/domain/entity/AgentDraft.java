package cn.learnloop.system.agent.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 统一助手草案（{@code agent_draft}）。
 */
@Data
public class AgentDraft {

    private Long id;

    private Long courseId;

    private Long createdBy;

    private String memberRole;

    private LocalDateTime memberJoinedAt;

    private String scene;

    private Long runId;

    private Long pointId;

    private Integer pointVersion;

    private String inputRequirement;

    private String originalTitle;

    private String originalInstructions;

    private String finalTitle;

    private String finalInstructions;

    private Boolean modified;

    private String status;

    private LocalDateTime expiresAt;

    private Long decidedBy;

    private LocalDateTime decidedAt;

    private String invalidatedReason;

    private Long taskId;

    private Long targetTaskId;

    private Integer targetTaskVersion;

    private Long studentId;

    private Long submissionId;

    private String originalFeedback;

    private String finalFeedback;

    private Long evaluationId;

    private Integer version;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}

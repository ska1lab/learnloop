package cn.learnloop.system.agent.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 单次助手运行记录（脱敏，不保存提示词、输入正文或证据内容）。
 */
@Data
public class AgentRun {

    private Long id;

    private Long courseId;

    private Long userId;

    private String memberRole;

    private Long authSessionId;

    private String scene;

    private String status;

    private Long pointId;

    private String failureCode;

    private String failureCategory;

    private Long modelConfigId;

    private Long modelVersionId;

    private Integer modelCalls;

    private Integer toolCalls;

    private Integer toolRounds;

    private Integer durationMs;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;
}

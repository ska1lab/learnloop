package cn.learnloop.system.agent.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手只读工具调用记录（仅保存名称、状态计数与耗时，不保存查询原文）。
 */
@Data
public class AgentToolCall {

    private Long id;

    private Long runId;

    private Long courseId;

    private String toolName;

    private Integer roundNo;

    private Integer callNo;

    private String status;

    private String failureCode;

    private Integer queryLength;

    private Integer resultCount;

    private Integer durationMs;

    private LocalDateTime occurredAt;
}

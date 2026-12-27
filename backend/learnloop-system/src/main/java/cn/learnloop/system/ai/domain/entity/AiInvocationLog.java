package cn.learnloop.system.ai.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 脱敏后的模型调用明细 {@code ai_invocation_log}。
 */
@Data
@TableName("ai_invocation_log")
public class AiInvocationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String purpose;

    private String modelType;

    private Long configId;

    private Long configVersionId;

    private String traceId;

    private String taskRef;

    private String turnRef;

    private LocalDateTime startedAt;

    private Integer durationMs;

    private Boolean success;

    private String failureCategory;

    private Integer retryCount;

    private Integer httpStatus;

    private Integer inputTokens;

    private Integer outputTokens;

    private Integer totalTokens;

    private LocalDateTime createdAt;
}

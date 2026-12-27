package cn.learnloop.system.ai.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通用 AI 操作幂等记录 {@code ai_idempotency_record}。
 */
@Data
@TableName("ai_idempotency_record")
public class AiIdempotencyRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long actorUserId;

    private String operation;

    private String scopeKey;

    private String idemKey;

    private String requestHash;

    /** IN_PROGRESS / COMPLETED */
    private String state;

    private Integer responseCode;

    private String responseJson;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime expiresAt;
}

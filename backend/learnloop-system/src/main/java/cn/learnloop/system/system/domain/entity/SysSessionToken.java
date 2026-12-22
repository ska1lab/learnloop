package cn.learnloop.system.system.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话令牌摘要表 {@code sys_session_token}（每代双令牌一行，仅存 SHA-256 摘要，UTC 时间）。
 */
@Data
@TableName("sys_session_token")
public class SysSessionToken {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private Integer generation;

    private byte[] accessTokenHash;

    private byte[] refreshTokenHash;

    private LocalDateTime issuedAt;

    private LocalDateTime accessExpiresAt;

    private LocalDateTime refreshExpiresAt;

    private LocalDateTime rotatedAt;
}

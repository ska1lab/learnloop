package cn.learnloop.system.system.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 服务端登录会话表 {@code sys_session}（所有时间戳为 UTC）。
 */
@Data
@TableName("sys_session")
public class SysSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** Web / Mobile */
    private String clientType;

    private String deviceInfo;

    /** PostgreSQL INET，通过专用 SQL 写入 */
    private String loginIp;

    private String userAgent;

    private LocalDateTime loginAt;

    private LocalDateTime lastActiveAt;

    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;

    private String revokeReason;
}

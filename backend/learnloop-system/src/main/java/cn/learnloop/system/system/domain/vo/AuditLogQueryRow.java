package cn.learnloop.system.system.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 安全审计日志联表查询中间行对象（仅供 Service 层组装脱敏 VO，禁止直接暴露）。
 */
@Data
public class AuditLogQueryRow {

    private Long id;
    private String eventId;
    private String eventType;
    private Long actorUserId;
    private String actorUsername;
    private String actorRealName;
    private String actorUserType;
    private Long targetUserId;
    private String targetUsername;
    private String targetRealName;
    private String targetUserType;
    private Long sessionId;
    private String clientType;
    private String ipAddress;
    private String result;
    private String reasonCode;
    private String detailJson;
    private LocalDateTime occurredAt;
}

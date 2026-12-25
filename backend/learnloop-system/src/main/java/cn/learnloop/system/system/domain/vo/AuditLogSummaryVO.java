package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 安全审计日志列表摘要脱敏视图对象（不含 detail 详情对象、原始 IP、密码、令牌或摘要）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogSummaryVO {

    private String id;
    private String eventId;
    private String eventType;
    private String actorUserId;
    private String actorUsername;
    private String actorRealName;
    private String actorUserType;
    private String targetUserId;
    private String targetUsername;
    private String targetRealName;
    private String targetUserType;
    private String sessionId;
    private String clientType;
    private String maskedIp;
    private String result;
    private String reasonCode;
    private String occurredAt;
}

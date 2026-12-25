package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 安全审计日志详情脱敏视图对象（detail 读取端再次经白名单脱敏过滤，绝不泄露凭据或其摘要）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogDetailVO {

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
    private Map<String, Object> detail;
}

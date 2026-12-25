package cn.learnloop.system.system.domain.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 安全审计日志分页查询规范化条件（供 MyBatis XML 使用）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogPageFilter {

    private Long actorUserId;
    private String actorKeywordPattern;
    private Long targetUserId;
    private String targetKeywordPattern;
    private String eventType;
    private String result;
    private LocalDateTime occurredFromUtc;
    private LocalDateTime occurredToUtc;
}

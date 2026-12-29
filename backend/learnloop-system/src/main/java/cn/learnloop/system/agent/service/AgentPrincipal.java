package cn.learnloop.system.agent.service;

import java.time.LocalDateTime;

/**
 * 经服务层数据库复核的助手操作主体。
 */
public record AgentPrincipal(Long userId,
                             Long courseId,
                             String memberRole,
                             Long sessionId,
                             String clientType,
                             boolean owner,
                             LocalDateTime memberJoinedAt) {
}

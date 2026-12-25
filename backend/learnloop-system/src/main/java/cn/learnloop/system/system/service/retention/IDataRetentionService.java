package cn.learnloop.system.system.service.retention;

/**
 * 历史令牌、会话与安全审计日志分批留存清理服务。
 */
public interface IDataRetentionService {

    /**
     * 按严格外键与检测窗口顺序依次清理：令牌摘要 → 历史会话 → 正式审计日志（永不触碰 {@code sys_audit_outbox}）。
     */
    RetentionCleanupResult cleanupAll();

    /**
     * 分批清理所属会话已过绝对到期时间的令牌摘要。
     */
    long cleanupExpiredTokens();

    /**
     * 分批清理已过绝对到期时间、已超过失效留存期且无子令牌记录的历史会话。
     */
    long cleanupExpiredSessions();

    /**
     * 分批清理已超过留存期限的正式安全审计日志（不影响 {@code sys_audit_outbox}）。
     */
    long cleanupExpiredAuditLogs();
}

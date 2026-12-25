package cn.learnloop.system.system.service.retention;

/**
 * 单次数据留存清理统计结果（绝不包含业务明细或凭据）。
 */
public record RetentionCleanupResult(long tokensDeleted, long sessionsDeleted, long auditLogsDeleted) {

    public long totalDeleted() {
        return tokensDeleted + sessionsDeleted + auditLogsDeleted;
    }
}

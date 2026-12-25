package cn.learnloop.system.system.service.retention;

import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.function.IntSupplier;

/**
 * 历史令牌、会话及安全审计日志分批留存清理实现。
 * <p>严格按 {@code sys_session_token -> sys_session -> sys_audit_log} 顺序执行；
 * 每批使用独立的 {@code REQUIRES_NEW} 短事务配合 {@code FOR UPDATE SKIP LOCKED}，避免大事务锁表；
 * 绝不触碰 {@code sys_audit_outbox}（守护 D05 待补偿事件）；异常原样抛出（失败不等于“空”）。</p>
 */
@Service
@RequiredArgsConstructor
public class DataRetentionServiceImpl implements IDataRetentionService {

    private final SysSessionTokenMapper sysSessionTokenMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysAuditMapper sysAuditMapper;
    private final DataRetentionProperties properties;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;

    @Override
    public RetentionCleanupResult cleanupAll() {
        LocalDateTime nowUtc = currentUtcNow();
        long tokensDeleted = cleanupExpiredTokens(nowUtc);
        long sessionsDeleted = cleanupExpiredSessions(nowUtc);
        long auditLogsDeleted = cleanupExpiredAuditLogs(nowUtc);
        return new RetentionCleanupResult(tokensDeleted, sessionsDeleted, auditLogsDeleted);
    }

    @Override
    public long cleanupExpiredTokens() {
        return cleanupExpiredTokens(currentUtcNow());
    }

    @Override
    public long cleanupExpiredSessions() {
        return cleanupExpiredSessions(currentUtcNow());
    }

    @Override
    public long cleanupExpiredAuditLogs() {
        return cleanupExpiredAuditLogs(currentUtcNow());
    }

    private long cleanupExpiredTokens(LocalDateTime nowUtc) {
        int batchSize = properties.getBatchSize();
        return runBatched(() -> sysSessionTokenMapper.deleteExpiredSessionTokensBatch(nowUtc, batchSize));
    }

    private long cleanupExpiredSessions(LocalDateTime nowUtc) {
        int batchSize = properties.getBatchSize();
        LocalDateTime sessionCutoffUtc = nowUtc.minus(properties.getSessionRetention());
        return runBatched(() -> sysSessionMapper.deleteExpiredHistoricalSessionsBatch(nowUtc, sessionCutoffUtc, batchSize));
    }

    private long cleanupExpiredAuditLogs(LocalDateTime nowUtc) {
        int batchSize = properties.getBatchSize();
        LocalDateTime auditCutoffUtc = nowUtc.minus(properties.getAuditLogRetention());
        return runBatched(() -> sysAuditMapper.deleteExpiredAuditLogsBatch(auditCutoffUtc, batchSize));
    }

    private long runBatched(IntSupplier batchDelete) {
        int batchSize = properties.getBatchSize();
        int maxBatches = properties.getMaxBatchesPerRun();
        TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        long totalDeleted = 0L;
        for (int batch = 0; batch < maxBatches; batch++) {
            Integer deleted = requiresNew.execute(status -> batchDelete.getAsInt());
            int count = deleted == null ? 0 : deleted;
            if (count <= 0) {
                break;
            }
            totalDeleted += count;
            if (count < batchSize) {
                break;
            }
        }
        return totalDeleted;
    }

    private LocalDateTime currentUtcNow() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }
}

package cn.learnloop.system.ai.monitoring.maintenance;

import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.monitoring.mapper.AiMonitoringMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.function.IntUnaryOperator;

/**
 * AI 运行留存治理：分批、可重入清理到期调用明细（90 天）、到期终态索引任务（90 天）及过期幂等记录。
 * 绝不触碰未完成任务、待补偿审计 outbox 或有效历史引用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiGovernanceMaintenanceService {

    private final AiMonitoringMapper monitoringMapper;
    private final AiProperties aiProperties;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public AiGovernanceMaintenanceResult runOnce() {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        AiProperties.Retention retention = aiProperties.getRetention();
        if (retention.getInvocationLogRetention() == null
                || retention.getInvocationLogRetention().isZero()
                || retention.getInvocationLogRetention().isNegative()
                || retention.getIndexJobRetention() == null
                || retention.getIndexJobRetention().isZero()
                || retention.getIndexJobRetention().isNegative()) {
            throw new IllegalArgumentException("AI retention durations must be positive");
        }
        LocalDateTime invocationCutoff = now.minus(retention.getInvocationLogRetention());
        LocalDateTime indexJobCutoff = now.minus(retention.getIndexJobRetention());
        int batchSize = Math.max(1, retention.getBatchSize());
        int maxBatches = Math.max(1, retention.getMaxBatchesPerRun());

        int invocationLogsDeleted = runBatched(batchSize, maxBatches,
                limit -> monitoringMapper.deleteExpiredInvocationLogs(invocationCutoff, limit));
        int terminalIndexJobsDeleted = runBatched(batchSize, maxBatches,
                limit -> monitoringMapper.deleteExpiredTerminalIndexJobs(indexJobCutoff, limit));
        int expiredIdempotencyDeleted = runBatched(batchSize, maxBatches,
                limit -> monitoringMapper.deleteExpiredIdempotencyRecords(now, limit));

        return new AiGovernanceMaintenanceResult(
                invocationLogsDeleted,
                terminalIndexJobsDeleted,
                expiredIdempotencyDeleted);
    }

    private int runBatched(int batchSize, int maxBatches, IntUnaryOperator deleteBatch) {
        TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        int total = 0;
        for (int batch = 0; batch < maxBatches; batch++) {
            Integer deleted = requiresNew.execute(status -> deleteBatch.applyAsInt(batchSize));
            int count = deleted == null ? 0 : deleted;
            if (count <= 0) {
                break;
            }
            total += count;
            if (count < batchSize) {
                break;
            }
        }
        return total;
    }
}

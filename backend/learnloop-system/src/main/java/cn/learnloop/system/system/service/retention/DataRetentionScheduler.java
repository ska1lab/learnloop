package cn.learnloop.system.system.service.retention;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 历史令牌、会话及安全审计数据留存清理定时调度器（独立启用 {@code @EnableScheduling}）。
 */
@Slf4j
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "learnloop.retention", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class DataRetentionScheduler {

    private final IDataRetentionService dataRetentionService;

    @Scheduled(cron = "${learnloop.retention.cron:0 30 3 * * *}", zone = "${learnloop.retention.zone:UTC}")
    public void runRetentionCleanup() {
        long startNanos = System.nanoTime();
        try {
            RetentionCleanupResult result = dataRetentionService.cleanupAll();
            if (result.totalDeleted() > 0) {
                long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                log.info("[retention][cleanup finished tokens={} sessions={} auditLogs={} elapsedMs={}]",
                        result.tokensDeleted(), result.sessionsDeleted(), result.auditLogsDeleted(), elapsedMs);
            }
        } catch (Exception ex) {
            log.warn("[retention][cleanup failed err={}]", ex.getClass().getSimpleName());
        }
    }
}

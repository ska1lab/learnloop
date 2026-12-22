package cn.learnloop.system.system.service.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 安全审计待补偿表定时调度处理器（默认启用，批量并发安全且幂等）。
 */
@Slf4j
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "learnloop.audit", name = "outbox-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class AuditOutboxScheduler {

    private static final int DEFAULT_BATCH_SIZE = 50;

    private final AuditLogService auditLogService;

    @Scheduled(fixedDelayString = "${learnloop.audit.outbox-flush-interval-ms:30000}")
    public void flushPendingOutbox() {
        try {
            int flushed = auditLogService.flushOutboxBatch(DEFAULT_BATCH_SIZE);
            if (flushed > 0) {
                log.debug("[audit][outbox scheduler flushed={}]", flushed);
            }
        } catch (Exception ex) {
            log.warn("[audit][outbox scheduler failed err={}]", ex.getClass().getSimpleName());
        }
    }
}

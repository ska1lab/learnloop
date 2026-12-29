package cn.learnloop.system.ai.monitoring.maintenance;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@EnableScheduling
@ConditionalOnProperty(prefix = "learnloop.ai.retention", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AiGovernanceMaintenanceScheduler {

    private final AiGovernanceMaintenanceService maintenanceService;

    @Scheduled(
            cron = "${learnloop.ai.retention.cron:0 30 3 * * *}",
            zone = "${learnloop.ai.retention.zone:UTC}")
    public void runScheduled() {
        try {
            AiGovernanceMaintenanceResult result = maintenanceService.runOnce();
            if (result.invocationLogsDeleted() > 0
                    || result.terminalIndexJobsDeleted() > 0
                    || result.expiredIdempotencyDeleted() > 0) {
                log.info("ai retention cleanup finished: invocations={}, indexJobs={}, idempotency={}",
                        result.invocationLogsDeleted(),
                        result.terminalIndexJobsDeleted(),
                        result.expiredIdempotencyDeleted());
            }
        } catch (RuntimeException ex) {
            log.warn("ai retention cleanup failed: error={}", ex.getClass().getSimpleName());
        }
    }
}

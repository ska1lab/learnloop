package cn.learnloop.system.ai.qa.maintenance;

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
@ConditionalOnProperty(prefix = "learnloop.qa.maintenance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class QaMaintenanceScheduler {

    private final QaMaintenanceService maintenanceService;

    @Scheduled(
            cron = "${learnloop.qa.maintenance.cron:0 45 3 * * *}",
            zone = "${learnloop.qa.maintenance.zone:UTC}")
    public void runScheduled() {
        try {
            int purged = maintenanceService.runOnce();
            if (purged > 0) {
                log.info("qa maintenance finished: conversationsPurged={}", purged);
            }
        } catch (RuntimeException ex) {
            log.warn("qa maintenance run failed: error={}", ex.getClass().getSimpleName());
        }
    }
}

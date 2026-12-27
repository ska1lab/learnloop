package cn.learnloop.system.ai.material.maintenance;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 课程资料维护定时任务。异常只记录类型与计数，避免日志泄露文件名、路径或隐藏内容。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableScheduling
@ConditionalOnProperty(prefix = "learnloop.material.maintenance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MaterialMaintenanceScheduler {

    private final MaterialMaintenanceService maintenanceService;

    @Scheduled(
            cron = "${learnloop.material.maintenance.cron:0 15 3 * * *}",
            zone = "${learnloop.material.maintenance.zone:UTC}")
    public void runScheduled() {
        try {
            MaterialMaintenanceResult result = maintenanceService.runOnce();
            if (result.materialsPurged() > 0 || result.orphanFilesDeleted() > 0 || result.purgeFailures() > 0) {
                log.info("material maintenance finished: purgeRequestsMarked={}, filesPurged={}, materialsPurged={}, purgeFailures={}, orphanFilesDeleted={}, stagingFilesDeleted={}",
                        result.purgeRequestsMarked(), result.filesPurged(), result.materialsPurged(),
                        result.purgeFailures(), result.orphanFilesDeleted(), result.stagingFilesDeleted());
            }
        } catch (RuntimeException ex) {
            log.warn("material maintenance run failed: error={}", ex.getClass().getSimpleName());
        }
    }
}

package cn.learnloop.system.ai.material.storage;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;

/**
 * 课程资料私有存储、配额与清理配置（prefix: {@code learnloop.material}）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "learnloop.material")
public class MaterialProperties {

    private String storageDir = System.getProperty("user.home") + "/.learnloop/materials";

    private long defaultQuotaBytes = 2L * 1024 * 1024 * 1024;

    private Duration trashRetention = Duration.ofDays(30);

    private Duration orphanRetention = Duration.ofHours(24);

    private Duration accessLogRetention = Duration.ofDays(90);

    private Duration idempotencyRetention = Duration.ofHours(24);

    private Maintenance maintenance = new Maintenance();

    @Data
    public static class Maintenance {
        private boolean enabled = true;
        private String cron = "0 15 3 * * *";
        private String zone = "UTC";
        private int batchSize = 100;
        private int maxBatchesPerRun = 20;
    }

    @PostConstruct
    public void validate() {
        if (storageDir == null || storageDir.isBlank()) {
            throw new IllegalArgumentException("learnloop.material.storage-dir must not be blank");
        }
        if (defaultQuotaBytes <= 0) {
            throw new IllegalArgumentException("learnloop.material.default-quota-bytes must be positive");
        }
        requirePositive(trashRetention, "trash-retention");
        requirePositive(orphanRetention, "orphan-retention");
        requirePositive(accessLogRetention, "access-log-retention");
        requirePositive(idempotencyRetention, "idempotency-retention");
        if (maintenance == null) {
            throw new IllegalArgumentException("learnloop.material.maintenance must not be null");
        }
        if (maintenance.batchSize < 1 || maintenance.batchSize > 5000) {
            throw new IllegalArgumentException("learnloop.material.maintenance.batch-size must be between 1 and 5000");
        }
        if (maintenance.maxBatchesPerRun < 1) {
            throw new IllegalArgumentException("learnloop.material.maintenance.max-batches-per-run must be >= 1");
        }
        if (maintenance.zone == null || maintenance.zone.isBlank() || !maintenance.zone.equals(maintenance.zone.strip())) {
            throw new IllegalArgumentException("learnloop.material.maintenance.zone must be a valid ZoneId without surrounding whitespace");
        }
        try {
            ZoneId.of(maintenance.zone);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("learnloop.material.maintenance.zone must be a valid ZoneId", ex);
        }
        if (maintenance.cron == null || maintenance.cron.isBlank()
                || !maintenance.cron.equals(maintenance.cron.strip())
                || !CronExpression.isValidExpression(maintenance.cron)) {
            throw new IllegalArgumentException("learnloop.material.maintenance.cron must be a valid Spring cron expression without surrounding whitespace");
        }
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("learnloop.material." + name + " must be a positive duration");
        }
    }
}

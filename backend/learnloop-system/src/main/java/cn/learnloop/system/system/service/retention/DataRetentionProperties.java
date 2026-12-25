package cn.learnloop.system.system.service.retention;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.scheduling.support.CronExpression;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;

/**
 * 历史令牌、会话及安全审计数据留存清理配置（prefix: {@code learnloop.retention}）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.retention")
public class DataRetentionProperties {

    private static final int MIN_BATCH_SIZE = 1;
    private static final int MAX_BATCH_SIZE = 5000;

    private boolean enabled = true;
    private String cron = "0 30 3 * * *";
    private String zone = "UTC";
    private Duration sessionRetention = Duration.ofDays(30);
    private Duration auditLogRetention = Duration.ofDays(180);
    private int batchSize = 500;
    private int maxBatchesPerRun = 20;

    @PostConstruct
    public void validate() {
        if (sessionRetention == null || sessionRetention.isNegative()) {
            throw new IllegalArgumentException("learnloop.retention.session-retention must be non-null and non-negative");
        }
        if (auditLogRetention == null || auditLogRetention.isNegative()) {
            throw new IllegalArgumentException("learnloop.retention.audit-log-retention must be non-null and non-negative");
        }
        if (batchSize < MIN_BATCH_SIZE || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    "learnloop.retention.batch-size must be between " + MIN_BATCH_SIZE + " and " + MAX_BATCH_SIZE);
        }
        if (maxBatchesPerRun < 1) {
            throw new IllegalArgumentException("learnloop.retention.max-batches-per-run must be >= 1");
        }
        if (zone == null || zone.isBlank() || !zone.equals(zone.strip())) {
            throw new IllegalArgumentException("learnloop.retention.zone must be a non-blank ZoneId without surrounding whitespace");
        }
        try {
            ZoneId.of(zone);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("learnloop.retention.zone must be a valid ZoneId", ex);
        }
        if (cron == null || cron.isBlank() || !cron.equals(cron.strip()) || !CronExpression.isValidExpression(cron)) {
            throw new IllegalArgumentException("learnloop.retention.cron must be a valid Spring cron expression without surrounding whitespace");
        }
    }
}

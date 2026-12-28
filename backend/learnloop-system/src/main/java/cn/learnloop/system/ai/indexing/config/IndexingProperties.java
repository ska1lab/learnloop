package cn.learnloop.system.ai.indexing.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 索引执行与调度配置（prefix: {@code learnloop.indexing}，M3-E06）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "learnloop.indexing")
public class IndexingProperties {

    /** 是否启用定时调度轮询；关闭后仍可通过测试/运维手动驱动认领与执行。 */
    private boolean enabled = true;

    /** 调度轮询间隔。 */
    private Duration pollInterval = Duration.ofSeconds(2);

    /** 执行租约时长。 */
    private Duration lease = Duration.ofSeconds(120);

    /** 租约续租间隔。 */
    private Duration renew = Duration.ofSeconds(30);

    /** 单次任务执行预算。 */
    private Duration budget = Duration.ofMinutes(30);

    /** 全局并发运行任务上限。 */
    private int globalConcurrency = 2;

    /** 同一课程并发运行任务上限。 */
    private int perCourseConcurrency = 1;

    /** 模型失败固定退避序列。 */
    private List<Duration> retryDelays = new ArrayList<>(List.of(Duration.ofSeconds(30), Duration.ofSeconds(120)));

    /** 任务级额外重试上限（对 E03 登记的 max_retries 再收敛）。 */
    private int maxTaskRetries = 2;

    /** 单批向量化切片数量上限。 */
    private int batchSize = 16;

    /** 工作线程数量上限。 */
    private int workerPool = 4;

    /** BLOCKED 任务重新检查间隔（模型恢复、隐藏内容确认、空间切换）。 */
    private Duration blockedRecheck = Duration.ofSeconds(5);

    @PostConstruct
    public void validate() {
        requirePositive(pollInterval, "poll-interval");
        requirePositive(lease, "lease");
        requirePositive(renew, "renew");
        if (renew.compareTo(lease) >= 0) {
            throw new IllegalArgumentException(
                    "learnloop.indexing.renew must be shorter than learnloop.indexing.lease");
        }
        requirePositive(budget, "budget");
        requirePositive(blockedRecheck, "blocked-recheck");
        if (globalConcurrency < 1 || globalConcurrency > 32) {
            throw new IllegalArgumentException("learnloop.indexing.global-concurrency must be between 1 and 32");
        }
        if (perCourseConcurrency < 1 || perCourseConcurrency > globalConcurrency) {
            throw new IllegalArgumentException("learnloop.indexing.per-course-concurrency must be between 1 and global-concurrency");
        }
        if (maxTaskRetries < 0 || maxTaskRetries > 10) {
            throw new IllegalArgumentException("learnloop.indexing.max-task-retries must be between 0 and 10");
        }
        if (batchSize < 1 || batchSize > 1024) {
            throw new IllegalArgumentException("learnloop.indexing.batch-size must be between 1 and 1024");
        }
        if (workerPool < 1 || workerPool > 64) {
            throw new IllegalArgumentException("learnloop.indexing.worker-pool must be between 1 and 64");
        }
        if (retryDelays == null || retryDelays.isEmpty()) {
            throw new IllegalArgumentException("learnloop.indexing.retry-delays must not be empty");
        }
        for (Duration delay : retryDelays) {
            requirePositive(delay, "retry-delays");
        }
    }

    public int effectiveMaxRetries(Integer jobMaxRetries) {
        int configured = jobMaxRetries == null ? maxTaskRetries : Math.max(0, jobMaxRetries);
        return Math.min(configured, maxTaskRetries);
    }

    public Duration retryDelay(int retryIndex) {
        int index = Math.max(0, Math.min(retryIndex, retryDelays.size() - 1));
        return retryDelays.get(index);
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("learnloop.indexing." + name + " must be a positive duration");
        }
    }
}

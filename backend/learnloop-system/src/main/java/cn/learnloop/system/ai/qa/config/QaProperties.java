package cn.learnloop.system.ai.qa.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 课程问答配置（prefix: {@code learnloop.qa}，M3-E07）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "learnloop.qa")
public class QaProperties {

    /** 是否启用异步问答轮询调度；关闭后仍可由测试/运维手动驱动执行。 */
    private boolean enabled = true;

    /** 调度轮询间隔。 */
    private Duration pollInterval = Duration.ofSeconds(1);

    /** 单个轮次从受理起的总执行预算。 */
    private Duration turnBudget = Duration.ofSeconds(180);

    /** 每个会话最多轮次。 */
    private int maxTurnsPerConversation = 50;

    /** 每用户同时活动轮次上限。 */
    private int perUserConcurrency = 2;

    /** 每用户每分钟受理上限。 */
    private int perUserPerMinute = 10;

    /** 每用户每北京时间自然日受理上限。 */
    private int perUserPerDay = 100;

    /** 平台排队与在途轮次总容量。 */
    private int globalQueueCapacity = 200;

    /** 平台同时执行轮次上限（有界工作线程）。 */
    private int globalConcurrency = 8;

    /** 工作线程数。 */
    private int workerPool = 8;

    /** 相似度阈值初始值（可由部署方按向量空间后续校准）。 */
    private double defaultThreshold = 0.50;

    /** 检索候选数量上限。 */
    private int retrievalTopK = 12;

    /** 最终证据总条数上限。 */
    private int maxEvidence = 5;

    /** 每份资料默认证据条数上限。 */
    private int maxEvidencePerMaterial = 3;

    /** 指定单份资料时证据条数上限。 */
    private int singleMaterialMaxEvidence = 5;

    /** 证据 token 预算。 */
    private int evidenceTokenBudget = 4000;

    /** 单个回答最多携带前文轮数。 */
    private int maxHistoryTurns = 3;

    /** 前文 token 预算。 */
    private int historyTokenBudget = 1500;

    /** 已删除会话多久后永久清除正文与关联。 */
    private Duration deletedConversationRetention = Duration.ofDays(30);

    /** 教师纯检索诊断每人每分钟上限。 */
    private int retrievalDiagnosticPerMinute = 20;

    /** 维护任务配置。 */
    private Maintenance maintenance = new Maintenance();

    @Data
    public static class Maintenance {
        private boolean enabled = true;
        private String cron = "0 45 3 * * *";
        private String zone = "UTC";
        private int batchSize = 100;
        private int maxBatchesPerRun = 20;
    }

    @PostConstruct
    public void validate() {
        requirePositive(pollInterval, "poll-interval");
        requirePositive(turnBudget, "turn-budget");
        requirePositive(deletedConversationRetention, "deleted-conversation-retention");
        if (maxTurnsPerConversation < 1 || maxTurnsPerConversation > 500) {
            throw new IllegalArgumentException("learnloop.qa.max-turns-per-conversation must be between 1 and 500");
        }
        if (perUserConcurrency < 1 || perUserConcurrency > 64) {
            throw new IllegalArgumentException("learnloop.qa.per-user-concurrency must be between 1 and 64");
        }
        if (perUserPerMinute < 1 || perUserPerDay < 1) {
            throw new IllegalArgumentException("learnloop.qa rate limits must be positive");
        }
        if (globalQueueCapacity < 1 || globalQueueCapacity < globalConcurrency) {
            throw new IllegalArgumentException("learnloop.qa.global-queue-capacity must be >= global-concurrency");
        }
        if (globalConcurrency < 1 || globalConcurrency > 64) {
            throw new IllegalArgumentException("learnloop.qa.global-concurrency must be between 1 and 64");
        }
        if (workerPool < 1 || workerPool > 64) {
            throw new IllegalArgumentException("learnloop.qa.worker-pool must be between 1 and 64");
        }
        if (!(defaultThreshold >= 0.0 && defaultThreshold <= 1.0)) {
            throw new IllegalArgumentException("learnloop.qa.default-threshold must be between 0 and 1");
        }
        if (retrievalTopK < 1 || retrievalTopK > 100) {
            throw new IllegalArgumentException("learnloop.qa.retrieval-top-k must be between 1 and 100");
        }
        if (maxEvidence < 1 || maxEvidence > 20 || maxEvidencePerMaterial < 1 || singleMaterialMaxEvidence < 1) {
            throw new IllegalArgumentException("learnloop.qa evidence limits are invalid");
        }
        if (evidenceTokenBudget < 1 || historyTokenBudget < 1 || maxHistoryTurns < 0) {
            throw new IllegalArgumentException("learnloop.qa context budgets are invalid");
        }
        if (retrievalDiagnosticPerMinute < 1) {
            throw new IllegalArgumentException("learnloop.qa.retrieval-diagnostic-per-minute must be positive");
        }
        if (maintenance == null) {
            throw new IllegalArgumentException("learnloop.qa.maintenance must not be null");
        }
        if (maintenance.batchSize < 1 || maintenance.batchSize > 5000 || maintenance.maxBatchesPerRun < 1) {
            throw new IllegalArgumentException("learnloop.qa.maintenance batch limits are invalid");
        }
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("learnloop.qa." + name + " must be a positive duration");
        }
    }
}

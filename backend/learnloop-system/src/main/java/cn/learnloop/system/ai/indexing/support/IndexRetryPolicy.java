package cn.learnloop.system.ai.indexing.support;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;

import java.time.Duration;
import java.util.List;

/**
 * 索引任务失败处理策略：模型暂不可用/凭据不可用/取消 → BLOCKED 等待恢复；
 * 鉴权/请求/出站/维度/响应异常 → 终态失败；连接/超时/限流/服务端等可重试，固定退避 30s/120s 最多 2 次。
 */
public final class IndexRetryPolicy {

    public enum Outcome {
        RETRY,
        BLOCKED,
        FAILED
    }

    public record Decision(Outcome outcome,
                           String failureCode,
                           String reason,
                           Duration retryDelay) {

        public static Decision retry(String failureCode, Duration delay) {
            return new Decision(Outcome.RETRY, IndexFailureMessages.normalizeCode(failureCode),
                    IndexFailureMessages.reasonFor(failureCode), delay);
        }

        public static Decision blocked(String failureCode) {
            return new Decision(Outcome.BLOCKED, IndexFailureMessages.normalizeCode(failureCode),
                    IndexFailureMessages.reasonFor(failureCode), null);
        }

        public static Decision failed(String failureCode) {
            return new Decision(Outcome.FAILED, IndexFailureMessages.normalizeCode(failureCode),
                    IndexFailureMessages.reasonFor(failureCode), null);
        }
    }

    private IndexRetryPolicy() {
    }

    public static Decision decide(AiFailureCategory category,
                                  int retryCount,
                                  int maxRetries,
                                  List<Duration> retryDelays) {
        AiFailureCategory safeCategory = category == null ? AiFailureCategory.UNKNOWN : category;
        return switch (safeCategory) {
            case MODEL_UNAVAILABLE -> Decision.blocked("MODEL_UNAVAILABLE");
            case CREDENTIAL_UNAVAILABLE -> Decision.blocked("CREDENTIAL_UNAVAILABLE");
            case CANCELLED -> Decision.blocked("MODEL_UNAVAILABLE");
            case DIMENSION_MISMATCH -> Decision.failed("DIMENSION_MISMATCH");
            case AUTHENTICATION -> Decision.failed("AUTHENTICATION");
            case INVALID_REQUEST -> Decision.failed("INVALID_REQUEST");
            case OUTBOUND_BLOCKED -> Decision.failed("OUTBOUND_BLOCKED");
            case REDIRECT_BLOCKED -> Decision.failed("REDIRECT_BLOCKED");
            case CONNECTION, TIMEOUT, RATE_LIMITED, SERVER_ERROR, MALFORMED_RESPONSE, UNKNOWN -> {
                if (retryCount >= Math.max(0, maxRetries)) {
                    yield Decision.failed("RETRY_EXHAUSTED");
                }
                Duration delay = retryDelay(retryDelays, retryCount);
                yield Decision.retry(safeCategory.name(), delay);
            }
        };
    }

    public static Decision decideNonRetryable(String failureCode) {
        return Decision.failed(IndexFailureMessages.normalizeCode(failureCode));
    }

    public static Decision blocked(String failureCode) {
        return Decision.blocked(failureCode);
    }

    public static Duration retryDelay(List<Duration> retryDelays, int retryIndex) {
        if (retryDelays == null || retryDelays.isEmpty()) {
            return Duration.ofSeconds(30);
        }
        int index = Math.max(0, Math.min(retryIndex, retryDelays.size() - 1));
        Duration delay = retryDelays.get(index);
        return delay == null || delay.isNegative() || delay.isZero() ? Duration.ofSeconds(30) : delay;
    }
}

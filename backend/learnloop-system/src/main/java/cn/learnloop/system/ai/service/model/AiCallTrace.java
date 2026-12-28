package cn.learnloop.system.ai.service.model;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单次逻辑模型调用（含 SDK 内部重试）的追踪与尝试计数。
 * <p>每次实际发出的 HTTP 尝试都会递增 {@code attempts}，并记录最近一次收到的 HTTP 状态码。</p>
 */
public final class AiCallTrace {

    private final String traceId;
    private final AtomicInteger attempts = new AtomicInteger();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile Integer lastHttpStatus;

    public AiCallTrace(String traceId) {
        this.traceId = traceId;
    }

    public String traceId() {
        return traceId;
    }

    public int attempts() {
        return attempts.get();
    }

    public int retryCount() {
        return Math.max(0, attempts.get() - 1);
    }

    public Integer lastHttpStatus() {
        return lastHttpStatus;
    }

    void beginAttempt() {
        attempts.incrementAndGet();
        lastHttpStatus = null;
    }

    void recordStatus(int statusCode) {
        lastHttpStatus = statusCode;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    void markCancelled() {
        cancelled.set(true);
    }
}

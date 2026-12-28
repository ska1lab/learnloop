package cn.learnloop.system.ai.service.model;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 单次模型调用取消控制：支持回答轮次主动停止、总预算超时与测试替身中断在途请求。
 * 取消只影响本次调用，不撤销同一客户端上的其他调用。
 */
public final class AiCallControl {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Object lock = new Object();
    private Runnable action;
    private volatile long deadlineNanos = Long.MAX_VALUE;
    private volatile String traceId;

    public boolean isCancelled() {
        return cancelled.get();
    }

    /**
     * 设置当前轮次剩余总预算；每次模型调用以该剩余时间与配置超时的较小者作为调用超时。
     */
    public void setRemainingBudget(Duration budget) {
        if (budget == null || budget.isZero() || budget.isNegative()) {
            deadlineNanos = System.nanoTime();
            return;
        }
        long nanos = budget.toNanos();
        long now = System.nanoTime();
        deadlineNanos = Long.MAX_VALUE - now < nanos ? Long.MAX_VALUE : now + nanos;
    }

    /**
     * 距离总预算耗尽的剩余毫秒（向上取整，已耗尽返回 0）。
     */
    public long remainingMillis() {
        long remaining = deadlineNanos - System.nanoTime();
        if (remaining <= 0L) {
            return 0L;
        }
        return Math.max(1L, (remaining + 999_999L) / 1_000_000L);
    }

    public String traceId() {
        return traceId;
    }

    void bindTraceId(String traceId) {
        this.traceId = traceId;
    }

    void clearTraceId(String traceId) {
        if (traceId != null && traceId.equals(this.traceId)) {
            this.traceId = null;
        }
    }

    public void cancel() {
        Runnable toRun;
        synchronized (lock) {
            if (!cancelled.compareAndSet(false, true)) {
                return;
            }
            toRun = action;
            action = null;
        }
        runSafely(toRun);
    }

    public void attach(Runnable cancelAction) {
        if (cancelAction == null) {
            return;
        }
        boolean runNow = false;
        synchronized (lock) {
            if (cancelled.get()) {
                runNow = true;
            } else {
                action = cancelAction;
            }
        }
        if (runNow) {
            runSafely(cancelAction);
        }
    }

    private static void runSafely(Runnable runnable) {
        if (runnable == null) {
            return;
        }
        try {
            runnable.run();
        } catch (RuntimeException ignored) {
            // 取消回调失败不改变取消状态
        }
    }
}

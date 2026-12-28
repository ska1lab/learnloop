package cn.learnloop.system.ai.service.model;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 单次模型调用取消控制：支持回答轮次主动停止、总预算超时与测试替身中断在途请求。
 * 取消只影响本次调用，不撤销同一客户端上的其他调用。
 */
public final class AiCallControl {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Object lock = new Object();
    private Runnable action;

    public boolean isCancelled() {
        return cancelled.get();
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

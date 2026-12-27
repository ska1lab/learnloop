package cn.learnloop.system.ai.indexing.parser;

import java.util.function.LongSupplier;

/**
 * 单次解析的预算上下文：120 秒总预算与 200 万提取字符上限。所有格式解析器共享同一实例。
 */
final class ParseContext {

    private static final long MAX_DERIVED_CHARS_FACTOR = 2L;
    private static final long MIN_DERIVED_CHARS = 100_000L;

    private final ParseLimits limits;
    private final LongSupplier nanoClock;
    private final long deadlineNanos;
    private final long maxDerivedChars;
    private int extractedChars;
    private long derivedChars;

    ParseContext(ParseLimits limits, LongSupplier nanoClock) {
        this.limits = limits;
        this.nanoClock = nanoClock;
        long now = nanoClock.getAsLong();
        long budget = limits.maxParseMillis() * 1_000_000L;
        this.deadlineNanos = now > Long.MAX_VALUE - budget ? Long.MAX_VALUE : now + budget;
        this.maxDerivedChars = Math.max(MIN_DERIVED_CHARS,
                (long) limits.maxExtractedChars() * MAX_DERIVED_CHARS_FACTOR);
    }

    ParseLimits limits() {
        return limits;
    }

    void checkDeadline() {
        if (Thread.currentThread().isInterrupted() || nanoClock.getAsLong() > deadlineNanos) {
            throw new MaterialParseException(ParseFailureCode.PARSE_TIMEOUT, "文档解析超过时间预算");
        }
    }

    void addExtractedChars(int count) {
        if (count < 0) {
            return;
        }
        extractedChars += count;
        if (extractedChars > limits.maxExtractedChars()) {
            throw new MaterialParseException(ParseFailureCode.LIMIT_EXCEEDED, "文档提取字符数超过上限");
        }
    }

    int extractedChars() {
        return extractedChars;
    }

    void addDerivedChars(int count) {
        if (count <= 0) {
            return;
        }
        derivedChars += count;
        if (derivedChars > maxDerivedChars) {
            throw new MaterialParseException(ParseFailureCode.LIMIT_EXCEEDED, "派生位置信息超过上限");
        }
    }
}

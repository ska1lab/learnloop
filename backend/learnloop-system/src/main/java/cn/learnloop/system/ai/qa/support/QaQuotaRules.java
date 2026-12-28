package cn.learnloop.system.ai.qa.support;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 问答受理额度纯规则：北京时间自然日、每用户并发/每分钟/每日上限。
 */
public final class QaQuotaRules {

    public static final ZoneOffset BEIJING_OFFSET = ZoneOffset.ofHours(8);

    private QaQuotaRules() {
    }

    public enum QuotaCheck {
        OK,
        TOO_MANY_ACTIVE,
        MINUTE_LIMIT,
        DAY_LIMIT
    }

    public record Limits(int maxActive, int maxPerMinute, int maxPerDay) {
    }

    public static QuotaCheck check(int activeCount, int lastMinuteCount, int todayCount, Limits limits) {
        if (activeCount >= limits.maxActive()) {
            return QuotaCheck.TOO_MANY_ACTIVE;
        }
        if (lastMinuteCount >= limits.maxPerMinute()) {
            return QuotaCheck.MINUTE_LIMIT;
        }
        if (todayCount >= limits.maxPerDay()) {
            return QuotaCheck.DAY_LIMIT;
        }
        return QuotaCheck.OK;
    }

    /**
     * 以 UTC 语义 LocalDateTime 计算当前北京时间所在自然日的 UTC 起点（北京时间 00:00 = 前一日 16:00 UTC）。
     */
    public static LocalDateTime beijingDayStartUtc(LocalDateTime nowUtc) {
        LocalDateTime beijing = nowUtc.plusHours(8);
        LocalDateTime beijingMidnight = beijing.toLocalDate().atStartOfDay();
        return beijingMidnight.minusHours(8);
    }
}

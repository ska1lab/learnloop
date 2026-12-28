package cn.learnloop.system.ai.qa.support;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QaQuotaRulesTest {

    @Test
    void beijingNaturalDayStartsAtUtcPreviousDaySixteenHundred() {
        // 2026-12-28 00:30 北京时间 = 2026-12-27 16:30 UTC
        LocalDateTime nowUtc = LocalDateTime.of(2026, 12, 27, 16, 30);
        assertEquals(LocalDateTime.of(2026, 12, 27, 16, 0),
                QaQuotaRules.beijingDayStartUtc(nowUtc));
        // 2026-12-28 18:00 北京时间 = 2026-12-28 10:00 UTC
        assertEquals(LocalDateTime.of(2026, 12, 27, 16, 0),
                QaQuotaRules.beijingDayStartUtc(LocalDateTime.of(2026, 12, 28, 10, 0)));
    }

    @Test
    void checksActiveMinuteAndDayLimitsInOrder() {
        QaQuotaRules.Limits limits = new QaQuotaRules.Limits(2, 10, 100);
        assertEquals(QaQuotaRules.QuotaCheck.OK, QaQuotaRules.check(1, 9, 99, limits));
        assertEquals(QaQuotaRules.QuotaCheck.TOO_MANY_ACTIVE, QaQuotaRules.check(2, 0, 0, limits));
        assertEquals(QaQuotaRules.QuotaCheck.MINUTE_LIMIT, QaQuotaRules.check(0, 10, 0, limits));
        assertEquals(QaQuotaRules.QuotaCheck.DAY_LIMIT, QaQuotaRules.check(0, 0, 100, limits));
    }
}

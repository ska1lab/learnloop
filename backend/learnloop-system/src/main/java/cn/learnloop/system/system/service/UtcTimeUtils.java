package cn.learnloop.system.system.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * UTC 时间格式化工具：将数据库 UTC 语义的 {@link LocalDateTime} 显式转为 ISO-8601 字符串。
 * <p>规避全局 Jackson {@code time-zone: Asia/Shanghai} 与 {@code date-format} 对 API UTC 契约的干扰。</p>
 */
public final class UtcTimeUtils {

    private UtcTimeUtils() {
    }

    public static String formatUtc(LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }
        return dateTime.toInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString();
    }
}

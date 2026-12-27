package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 北京时间自然日完成趋势纯规则（M2.4 T11 / Issue #81 P1）。
 * <p>每天按 {@code [北京零点, 次日北京零点)} 对应 UTC 左闭右开窗口计数；
 * 只读取统一数据集中当前有效学生对的当前有效完成记录（{@code completed=true} 且存在
 * {@code completedAt}），含必做与选做，不含历史补学、撤回任务、历史学生或未完成记录。
 * 计数只取当前 {@code completedAt} 所在日期，不读事件表累计，撤销重做只计新日期。</p>
 */
public final class AnalyticsTrendRules {

    public static final ZoneId BEIJING_ZONE = ZoneId.of("Asia/Shanghai");
    public static final int DEFAULT_RANGE_DAYS = 14;
    public static final int MAX_CUSTOM_SPAN_DAYS = 366;
    public static final Set<Integer> ALLOWED_RANGE_DAYS = Set.of(7, 14, 30);

    private AnalyticsTrendRules() {
    }

    public record ResolvedRange(String mode, Integer presetDays, LocalDate from, LocalDate to) {

        public List<LocalDate> dates() {
            List<LocalDate> dates = new ArrayList<>();
            long count = ChronoUnit.DAYS.between(from, to) + 1;
            for (long i = 0; i < count; i++) {
                dates.add(from.plusDays(i));
            }
            return dates;
        }
    }

    /**
     * 解析趋势区间参数：
     * <ul>
     *   <li>未传参数 -> 默认最近 14 天，结束日为 {@code asOfUtc} 的北京日期；</li>
     *   <li>{@code range=7|14|30} -> 结束日为 {@code asOfUtc} 的北京日期，不能与 from/to 混用；</li>
     *   <li>{@code from}/{@code to} 成对出现 -> 北京时间日期闭区间，跨度最多 366 天。</li>
     * </ul>
     */
    public static ResolvedRange resolveRange(String range,
                                             String from,
                                             String to,
                                             LocalDateTime asOfUtc) {
        if (asOfUtc == null) {
            throw badRequest("统计时点不能为空");
        }
        String rangeText = trimToNull(range);
        String fromText = trimToNull(from);
        String toText = trimToNull(to);
        LocalDate anchorDate = beijingDate(asOfUtc);

        if (rangeText != null) {
            if (fromText != null || toText != null) {
                throw badRequest("range 与 from/to 不能同时使用");
            }
            int days;
            try {
                days = Integer.parseInt(rangeText);
            } catch (NumberFormatException ex) {
                throw badRequest("range 仅支持 7、14 或 30");
            }
            if (!ALLOWED_RANGE_DAYS.contains(days)) {
                throw badRequest("range 仅支持 7、14 或 30");
            }
            return new ResolvedRange("RANGE", days, anchorDate.minusDays(days - 1L), anchorDate);
        }

        if (fromText == null && toText == null) {
            return new ResolvedRange("RANGE", DEFAULT_RANGE_DAYS,
                    anchorDate.minusDays(DEFAULT_RANGE_DAYS - 1L), anchorDate);
        }
        if (fromText == null || toText == null) {
            throw badRequest("自定义日期范围必须同时提供 from 与 to");
        }
        LocalDate fromDate;
        LocalDate toDate;
        try {
            fromDate = LocalDate.parse(fromText);
            toDate = LocalDate.parse(toText);
        } catch (DateTimeParseException ex) {
            throw badRequest("日期格式不正确，须为 YYYY-MM-DD");
        }
        if (fromDate.isAfter(toDate)) {
            throw badRequest("from 不能晚于 to");
        }
        long span = ChronoUnit.DAYS.between(fromDate, toDate) + 1;
        if (span > MAX_CUSTOM_SPAN_DAYS) {
            throw badRequest("自定义日期范围最多 366 天");
        }
        return new ResolvedRange("CUSTOM", null, fromDate, toDate);
    }

    public static List<AnalyticsTrendVO.DayItem> buildDays(Collection<AnalyticsPairRow> pairs,
                                                            ResolvedRange range) {
        List<LocalDate> dates = range.dates();
        long[] counts = new long[dates.size()];
        if (pairs != null) {
            for (AnalyticsPairRow pair : pairs) {
                if (pair == null
                        || !Boolean.TRUE.equals(pair.getCompleted())
                        || pair.getCompletedAt() == null
                        || AnalyticsCalculator.scopeOf(pair) == TaskAssignmentScope.HISTORICAL) {
                    continue;
                }
                LocalDate day = beijingDate(pair.getCompletedAt());
                if (day.isBefore(range.from()) || day.isAfter(range.to())) {
                    continue;
                }
                int index = (int) ChronoUnit.DAYS.between(range.from(), day);
                counts[index]++;
            }
        }
        List<AnalyticsTrendVO.DayItem> items = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++) {
            AnalyticsTrendVO.DayItem item = new AnalyticsTrendVO.DayItem();
            item.setDate(dates.get(i).toString());
            item.setCompletedCount(counts[i]);
            items.add(item);
        }
        return items;
    }

    public static long totalCompleted(Collection<AnalyticsTrendVO.DayItem> days) {
        long total = 0L;
        if (days != null) {
            for (AnalyticsTrendVO.DayItem day : days) {
                if (day != null) {
                    total += day.getCompletedCount();
                }
            }
        }
        return total;
    }

    /**
     * UTC {@code LocalDateTime} 转北京时间自然日。
     */
    public static LocalDate beijingDate(LocalDateTime utcDateTime) {
        return utcDateTime.toInstant(ZoneOffset.UTC)
                .atZone(BEIJING_ZONE)
                .toLocalDate();
    }

    /**
     * 北京自然日 {@code [00:00, 次日 00:00)} 对应的 UTC 左闭右开区间。
     */
    public static UtcDayWindow utcWindow(LocalDate beijingDate) {
        LocalDateTime start = LocalDateTime.of(beijingDate, LocalTime.MIDNIGHT)
                .atZone(BEIJING_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        return new UtcDayWindow(start, start.plusDays(1));
    }

    public record UtcDayWindow(LocalDateTime startInclusiveUtc, LocalDateTime endExclusiveUtc) {
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ServiceException badRequest(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }
}

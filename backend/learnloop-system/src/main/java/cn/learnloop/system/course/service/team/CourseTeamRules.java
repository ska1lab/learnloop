package cn.learnloop.system.course.service.team;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 教师团队管理与异常交接纯规则工具（无 IO / 无副作用）。
 */
public final class CourseTeamRules {

    public static final int MIN_HANDOVER_REASON_LENGTH = 5;
    public static final int MAX_HANDOVER_REASON_LENGTH = 500;
    public static final int MAX_USERNAME_LENGTH = 64;

    private static final Pattern POSITIVE_DECIMAL_ID = Pattern.compile("^[1-9][0-9]*$");

    private CourseTeamRules() {
    }

    /**
     * 去重并升序排列需要锁定的用户 ID，确保全局锁顺序一致（防止死锁）。
     */
    public static List<Long> sortedUniqueLockIds(Long... ids) {
        if (ids == null || ids.length == 0) {
            return List.of();
        }
        return Arrays.stream(ids)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * 去除工号首尾空白并保留前导零。
     */
    public static String trimUsername(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 按 M1 登录名规范比较两个工号（忽略大小写与首尾空白，严格保留前导零）。
     */
    public static boolean sameNormalizedUsername(String a, String b) {
        String na = trimUsername(a);
        String nb = trimUsername(b);
        if (na == null || nb == null) {
            return false;
        }
        return na.toLowerCase(Locale.ROOT).equals(nb.toLowerCase(Locale.ROOT));
    }

    /**
     * 解析严格正整数十进制 ID 字符串（拒绝前导零、负号、空白与溢出）。
     */
    public static Long parsePositiveUserId(String raw) {
        if (raw == null || !POSITIVE_DECIMAL_ID.matcher(raw).matches()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw);
            return value > 0 ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 规范化并校验异常交接原因（去首尾空白后 5–500 字符）。
     */
    public static String normalizeHandoverReason(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.length() < MIN_HANDOVER_REASON_LENGTH || trimmed.length() > MAX_HANDOVER_REASON_LENGTH) {
            return null;
        }
        return trimmed;
    }
}

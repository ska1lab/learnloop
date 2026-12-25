package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.system.course.domain.enums.CourseCoverKey;
import cn.learnloop.system.course.domain.enums.CourseDateReminder;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.vo.CourseAllowedActionsVO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 课程领域纯规则工具（无 IO / 无副作用）。
 */
public final class CourseRules {

    public static final ZoneId BEIJING_ZONE = ZoneId.of("Asia/Shanghai");
    public static final int MIN_ACADEMIC_YEAR = 2000;
    public static final int MAX_ACADEMIC_YEAR = 2100;
    public static final int MAX_NAME_LENGTH = 128;
    public static final int MAX_CLASS_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;
    public static final int MAX_OBJECTIVE_LENGTH = 2000;
    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    public static final int MAX_COURSE_NO_ATTEMPTS = 5;

    /** 排除易混淆字符 0, O, 1, I, L */
    private static final char[] COURSE_NO_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final int COURSE_NO_RANDOM_LENGTH = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private CourseRules() {
    }

    public static String generateCourseNo(int academicYear) {
        return generateCourseNo(academicYear, SECURE_RANDOM);
    }

    static String generateCourseNo(int academicYear, SecureRandom random) {
        StringBuilder sb = new StringBuilder(3 + 4 + COURSE_NO_RANDOM_LENGTH);
        sb.append("LL-").append(academicYear);
        for (int i = 0; i < COURSE_NO_RANDOM_LENGTH; i++) {
            sb.append(COURSE_NO_ALPHABET[random.nextInt(COURSE_NO_ALPHABET.length)]);
        }
        return sb.toString();
    }

    public static boolean isValidIdempotencyKey(String key) {
        if (key == null || key.isEmpty() || key.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    public static String normalizeCoverKey(String raw) {
        String trimmed = trimToNull(raw);
        return trimmed == null ? CourseCoverKey.DEFAULT : trimmed;
    }

    public static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String computeCreateRequestHash(String name,
                                                  String className,
                                                  Integer academicYear,
                                                  String term,
                                                  String description,
                                                  String objective,
                                                  String coverKey,
                                                  LocalDate startDate,
                                                  LocalDate endDate) {
        String canonical = String.join("\u001F",
                nullSafe(trimToNull(name)),
                nullSafe(trimToNull(className)),
                academicYear == null ? "" : String.valueOf(academicYear),
                nullSafe(trimToNull(term)),
                nullSafe(trimToNull(description)),
                nullSafe(trimToNull(objective)),
                normalizeCoverKey(coverKey),
                startDate == null ? "" : startDate.toString(),
                endDate == null ? "" : endDate.toString()
        );
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String computeDateReminder(String statusCode, LocalDate startDate, LocalDate endDate, Clock clock) {
        CourseStatus status = CourseStatus.fromCode(statusCode);
        if (status == null) {
            return null;
        }
        LocalDate todayBeijing = LocalDate.now(clock.withZone(BEIJING_ZONE));
        if (status == CourseStatus.PREPARING && startDate != null && !todayBeijing.isBefore(startDate)) {
            return CourseDateReminder.READY_TO_OPEN.name();
        }
        if (status == CourseStatus.ONGOING && endDate != null && todayBeijing.isAfter(endDate)) {
            return CourseDateReminder.PAST_END_DATE.name();
        }
        return null;
    }

    public static CourseAllowedActionsVO computeAllowedActions(String statusCode, boolean owner) {
        if (!owner) {
            return new CourseAllowedActionsVO(false, false, false, false, false);
        }
        CourseStatus status = CourseStatus.fromCode(statusCode);
        if (status == CourseStatus.PREPARING) {
            return new CourseAllowedActionsVO(true, true, false, false, true);
        }
        if (status == CourseStatus.ONGOING) {
            return new CourseAllowedActionsVO(true, false, true, false, false);
        }
        if (status == CourseStatus.ARCHIVED) {
            return new CourseAllowedActionsVO(false, false, false, true, false);
        }
        return new CourseAllowedActionsVO(false, false, false, false, false);
    }

    public static String escapeLikePattern(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped.toLowerCase(Locale.ROOT) + "%";
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }
}

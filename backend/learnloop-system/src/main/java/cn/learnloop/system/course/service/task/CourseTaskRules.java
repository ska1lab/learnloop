package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskPriority;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.CourseTaskType;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeSet;

/**
 * 教学任务领域纯规则：UTC 分钟级截止语义、逾期判定、分配范围派生、发布阻断核验与幂等请求哈希。
 */
public final class CourseTaskRules {

    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_INSTRUCTIONS_LENGTH = 5000;
    public static final int MAX_OBJECTIVE_LENGTH = 2000;
    public static final int MAX_ESTIMATED_MINUTES = 10_080;
    public static final int MAX_KNOWLEDGE_POINTS = 50;
    public static final int MAX_WITHDRAW_REASON_LENGTH = 500;
    public static final int UPCOMING_WINDOW_DAYS = 7;
    public static final int MAX_OVERVIEW_ARRANGEMENTS = 20;

    public static final String BLOCKER_COURSE_NOT_ONGOING = "COURSE_NOT_ONGOING";
    public static final String BLOCKER_MISSING_TITLE = "MISSING_TITLE";
    public static final String BLOCKER_MISSING_TASK_TYPE = "MISSING_TASK_TYPE";
    public static final String BLOCKER_MISSING_INSTRUCTIONS = "MISSING_INSTRUCTIONS";
    public static final String BLOCKER_DUE_AT_PAST = "DUE_AT_PAST";
    public static final String BLOCKER_NO_KNOWLEDGE_POINT = "NO_KNOWLEDGE_POINT";
    public static final String BLOCKER_INVALID_KNOWLEDGE_POINTS = "INVALID_KNOWLEDGE_POINTS";
    public static final String BLOCKER_ARCHIVED_KNOWLEDGE_POINTS = "ARCHIVED_KNOWLEDGE_POINTS";

    private CourseTaskRules() {
    }

    public static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 解析 UTC ISO-8601 分钟起点截止时间（例如 {@code 2026-12-28T15:59:00Z}）。
     * 拒绝非 UTC 偏移或非零秒/纳秒。
     */
    public static LocalDateTime parseOptionalDueAtUtc(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        if (!trimmed.endsWith("Z")) {
            throw new IllegalArgumentException("截止时间必须为 UTC ISO-8601 格式（以 Z 结尾）");
        }
        Instant instant;
        try {
            instant = Instant.parse(trimmed);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("截止时间格式不正确，须为 UTC ISO-8601");
        }
        LocalDateTime utc = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        if (utc.getSecond() != 0 || utc.getNano() != 0) {
            throw new IllegalArgumentException("截止时间必须精确到分钟起点（秒和毫秒须为 0）");
        }
        return utc;
    }

    /**
     * 判断 {@code atUtc} 是否已超过 {@code dueAtUtc}。
     * <p>包含所选分钟的全部时间：例如北京时间 23:59（UTC 15:59:00）截止，UTC 16:00:00 起才判逾期。</p>
     */
    public static boolean isPastDue(LocalDateTime dueAtUtc, LocalDateTime atUtc) {
        if (dueAtUtc == null || atUtc == null) {
            return false;
        }
        return !atUtc.isBefore(dueAtUtc.plusMinutes(1));
    }

    /**
     * 结合教师要求与分配快照标记派生个人任务范围。
     */
    public static TaskAssignmentScope deriveAssignmentScope(String requirement, boolean requiredForStudent) {
        if (CourseTaskRequirement.OPTIONAL.name().equals(requirement)) {
            return TaskAssignmentScope.OPTIONAL;
        }
        return requiredForStudent ? TaskAssignmentScope.REQUIRED : TaskAssignmentScope.HISTORICAL;
    }

    /**
     * 校验任务是否满足发布条件（返回所有阻断编码，供预览与确认发布共用）。
     */
    public static List<String> collectPublishBlockers(String courseStatus,
                                                      CourseTask task,
                                                      List<KnowledgePoint> linkedPoints,
                                                      LocalDateTime nowUtc) {
        List<String> blockers = new ArrayList<>();
        if (!CourseStatus.ONGOING.name().equals(courseStatus)) {
            blockers.add(BLOCKER_COURSE_NOT_ONGOING);
        }
        if (task == null || trimToNull(task.getTitle()) == null) {
            blockers.add(BLOCKER_MISSING_TITLE);
        }
        if (task == null || CourseTaskType.fromCode(task.getTaskType()) == null) {
            blockers.add(BLOCKER_MISSING_TASK_TYPE);
        }
        if (task == null || trimToNull(task.getInstructions()) == null) {
            blockers.add(BLOCKER_MISSING_INSTRUCTIONS);
        }
        if (task != null && task.getDueAt() != null && nowUtc != null && !task.getDueAt().isAfter(nowUtc)) {
            // Option A: strict future minute-start prevents publishing a task expiring in the current minute
            blockers.add(BLOCKER_DUE_AT_PAST);
        }
        if (linkedPoints == null || linkedPoints.isEmpty()) {
            blockers.add(BLOCKER_NO_KNOWLEDGE_POINT);
        } else {
            boolean hasInvalid = false;
            boolean hasArchived = false;
            for (KnowledgePoint kp : linkedPoints) {
                if (kp == null
                        || Boolean.TRUE.equals(kp.getDeleted())
                        || !KnowledgeNodeType.POINT.name().equals(kp.getNodeType())) {
                    hasInvalid = true;
                } else if (!KnowledgePointStatus.ACTIVE.name().equals(kp.getStatus())) {
                    hasArchived = true;
                }
            }
            if (hasInvalid) {
                blockers.add(BLOCKER_INVALID_KNOWLEDGE_POINTS);
            }
            if (hasArchived) {
                blockers.add(BLOCKER_ARCHIVED_KNOWLEDGE_POINTS);
            }
        }
        return blockers;
    }

    public static String normalizePriority(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return CourseTaskPriority.NORMAL.name();
        }
        CourseTaskPriority parsed = CourseTaskPriority.fromCode(trimmed);
        if (parsed == null) {
            throw new IllegalArgumentException("优先级参数不正确");
        }
        return parsed.name();
    }

    public static String normalizeWithdrawReason(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            throw new IllegalArgumentException("撤回原因不能为空");
        }
        if (trimmed.length() > MAX_WITHDRAW_REASON_LENGTH) {
            throw new IllegalArgumentException("撤回原因不能超过 " + MAX_WITHDRAW_REASON_LENGTH + " 个字符");
        }
        return trimmed;
    }

    /**
     * 已发布任务截止时间变更分类：只允许保持或严格延后，禁止缩短、清空或在原本无截止时新增截止。
     */
    public enum DeadlineChange {
        UNCHANGED,
        EXTENDED,
        INVALID
    }

    public static DeadlineChange classifyDeadlineChange(LocalDateTime oldDueUtc, LocalDateTime newDueUtc) {
        if (oldDueUtc == null && newDueUtc == null) {
            return DeadlineChange.UNCHANGED;
        }
        if (oldDueUtc == null || newDueUtc == null) {
            return DeadlineChange.INVALID;
        }
        if (newDueUtc.isBefore(oldDueUtc)) {
            return DeadlineChange.INVALID;
        }
        return newDueUtc.isAfter(oldDueUtc) ? DeadlineChange.EXTENDED : DeadlineChange.UNCHANGED;
    }

    public static String computeCopyRequestHash(Long sourceTaskId) {
        String canonical = "copy:\u001f" + (sourceTaskId == null ? "" : sourceTaskId);
        return sha256Hex(canonical);
    }

    public static String normalizeRequirement(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return CourseTaskRequirement.REQUIRED.name();
        }
        CourseTaskRequirement parsed = CourseTaskRequirement.fromCode(trimmed);
        if (parsed == null) {
            throw new IllegalArgumentException("完成要求参数不正确");
        }
        return parsed.name();
    }

    public static String normalizeCompletionMode(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return cn.learnloop.system.course.domain.enums.TaskCompletionMode.SELF_MARK.name();
        }
        cn.learnloop.system.course.domain.enums.TaskCompletionMode parsed =
                cn.learnloop.system.course.domain.enums.TaskCompletionMode.fromCode(trimmed);
        if (parsed == null) {
            throw new IllegalArgumentException("任务完成方式参数不正确");
        }
        return parsed.name();
    }

    public static String computeCreateRequestHash(String title,
                                                  String taskType,
                                                  String instructions,
                                                  String learningObjective,
                                                  Integer estimatedMinutes,
                                                  String priority,
                                                  String requirement,
                                                  LocalDateTime dueAtUtc,
                                                  Collection<Long> pointIds) {
        return computeCreateRequestHash(title, taskType, instructions, learningObjective,
                estimatedMinutes, priority, requirement, dueAtUtc, pointIds,
                cn.learnloop.system.course.domain.enums.TaskCompletionMode.SELF_MARK.name());
    }

    public static String computeCreateRequestHash(String title,
                                                  String taskType,
                                                  String instructions,
                                                  String learningObjective,
                                                  Integer estimatedMinutes,
                                                  String priority,
                                                  String requirement,
                                                  LocalDateTime dueAtUtc,
                                                  Collection<Long> pointIds,
                                                  String completionMode) {
        TreeSet<Long> sortedPoints = new TreeSet<>();
        if (pointIds != null) {
            for (Long id : pointIds) {
                if (id != null) {
                    sortedPoints.add(id);
                }
            }
        }
        String canonical = String.join("\u001f",
                nullToEmpty(title),
                nullToEmpty(taskType),
                nullToEmpty(instructions),
                nullToEmpty(learningObjective),
                estimatedMinutes == null ? "" : String.valueOf(estimatedMinutes),
                nullToEmpty(priority),
                nullToEmpty(requirement),
                dueAtUtc == null ? "" : dueAtUtc.toString(),
                sortedPoints.toString());
        if (completionMode != null
                && !cn.learnloop.system.course.domain.enums.TaskCompletionMode.SELF_MARK.name()
                .equals(completionMode)) {
            canonical = canonical + "\u001f" + completionMode;
        }
        return sha256Hex(canonical);
    }

    private static String sha256Hex(String canonical) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}

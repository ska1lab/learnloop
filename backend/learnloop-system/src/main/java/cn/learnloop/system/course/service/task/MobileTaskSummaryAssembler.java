package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.domain.enums.TaskCompletionMode;
import cn.learnloop.system.course.domain.task.MobileTaskProgressVO;
import cn.learnloop.system.course.domain.task.MobileTaskRow;
import cn.learnloop.system.course.domain.task.MobileTaskSummaryVO;
import cn.learnloop.system.system.service.UtcTimeUtils;

import java.time.LocalDateTime;

/**
 * 将学生端任务查询行统一装配为摘要/进度视图与排序键。
 */
public final class MobileTaskSummaryAssembler {

    private MobileTaskSummaryAssembler() {
    }

    public static TaskAssignmentScope resolveScope(MobileTaskRow row) {
        return CourseTaskRules.deriveAssignmentScope(row.getRequirement(), Boolean.TRUE.equals(row.getRequiredForStudent()));
    }

    public static boolean isCompleted(MobileTaskRow row) {
        return Boolean.TRUE.equals(row.getCompleted());
    }

    public static boolean isViewed(MobileTaskRow row) {
        return row.getFirstViewedAt() != null;
    }

    public static boolean isOverdue(MobileTaskRow row, LocalDateTime nowUtc) {
        return StudentTaskRules.isOverdue(resolveScope(row), row.getDueAt(), isCompleted(row), nowUtc);
    }

    public static StudentTaskProgressState resolveState(MobileTaskRow row, LocalDateTime nowUtc) {
        return StudentTaskRules.deriveProgressState(
                resolveScope(row),
                row.getDueAt(),
                isCompleted(row),
                row.getCompletedAt(),
                isViewed(row),
                nowUtc
        );
    }

    public static MobileTaskSummaryVO toSummary(MobileTaskRow row, LocalDateTime nowUtc) {
        MobileTaskSummaryVO vo = new MobileTaskSummaryVO();
        populateSummary(vo, row, nowUtc);
        return vo;
    }

    public static void populateSummary(MobileTaskSummaryVO target, MobileTaskRow row, LocalDateTime nowUtc) {
        TaskAssignmentScope scope = resolveScope(row);
        boolean completed = isCompleted(row);
        boolean viewed = isViewed(row);
        target.setId(String.valueOf(row.getTaskId()));
        target.setCourseId(String.valueOf(row.getCourseId()));
        target.setCourseName(row.getCourseName());
        target.setClassName(row.getClassName());
        target.setTitle(row.getTitle());
        target.setTaskType(row.getTaskType());
        target.setPriority(row.getPriority());
        target.setRequirement(row.getRequirement());
        String completionMode = row.getCompletionMode() == null
                ? TaskCompletionMode.SELF_MARK.name()
                : row.getCompletionMode();
        target.setCompletionMode(completionMode);
        target.setAssignmentScope(scope.name());
        target.setDueAt(UtcTimeUtils.formatUtc(row.getDueAt()));
        target.setCompleted(completed);
        target.setCompletedAt(UtcTimeUtils.formatUtc(row.getCompletedAt()));
        target.setFirstViewedAt(UtcTimeUtils.formatUtc(row.getFirstViewedAt()));
        target.setLastViewedAt(UtcTimeUtils.formatUtc(row.getLastViewedAt()));
        target.setProgressVersion(row.getProgressVersion() == null ? 1 : row.getProgressVersion());
        target.setTaskVersion(row.getTaskVersion() == null ? 1 : row.getTaskVersion());
        target.setUpdatedAfterPublish(Boolean.TRUE.equals(row.getUpdatedAfterPublish()));
        target.setLatestUpdateAt(UtcTimeUtils.formatUtc(row.getLatestUpdateAt()));
        target.setProgressState(resolveState(row, nowUtc).name());
        target.setViewed(viewed);
        target.setOverdue(isOverdue(row, nowUtc));
        boolean ongoing = CourseStatus.ONGOING.name().equals(row.getCourseStatus());
        boolean submissionMode = TaskCompletionMode.SUBMISSION.name()
                .equals(completionMode);
        boolean submitted = Boolean.TRUE.equals(row.getSubmitted()) || completed;
        boolean pastDue = CourseTaskRules.isPastDue(row.getDueAt(), nowUtc);
        target.setCanComplete(ongoing && !submissionMode);
        target.setCanSubmit(ongoing && submissionMode && !submitted && !pastDue);
        target.setReadOnly(CourseStatus.ARCHIVED.name().equals(row.getCourseStatus()));
    }

    public static MobileTaskProgressVO toProgressVO(MobileTaskSummaryVO summary) {
        MobileTaskProgressVO vo = new MobileTaskProgressVO();
        vo.setCompleted(summary.isCompleted());
        vo.setCompletedAt(summary.getCompletedAt());
        vo.setProgressState(summary.getProgressState());
        vo.setOverdue(summary.isOverdue());
        vo.setProgressVersion(summary.getProgressVersion());
        vo.setViewed(summary.isViewed());
        vo.setCompletionMode(summary.getCompletionMode());
        vo.setCanComplete(summary.isCanComplete());
        vo.setCanSubmit(summary.isCanSubmit());
        vo.setReadOnly(summary.isReadOnly());
        return vo;
    }

    public static StudentTaskRules.OrderItem toOrderItem(MobileTaskRow row, LocalDateTime nowUtc) {
        TaskAssignmentScope scope = resolveScope(row);
        boolean completed = isCompleted(row);
        return new StudentTaskRules.OrderItem(
                completed,
                row.getDueAt(),
                row.getPriority(),
                row.getTaskId() == null ? 0L : row.getTaskId(),
                StudentTaskRules.isOverdue(scope, row.getDueAt(), completed, nowUtc)
        );
    }
}

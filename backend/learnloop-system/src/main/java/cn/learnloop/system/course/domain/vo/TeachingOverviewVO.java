package cn.learnloop.system.course.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 教师工作台汇总视图（GET /api/web/teaching-overview）。
 */
@Data
public class TeachingOverviewVO {

    private long ongoingCourseCount;

    private long preparingCourseCount;

    private long archivedCourseCount;

    private Integer pendingDraftTaskCount;

    private Integer upcomingDueTaskCount;

    private List<CourseCardVO> recentCourses;

    private List<UpcomingArrangement> upcomingArrangements;

    private Capabilities capabilities;

    /**
     * 近期教学安排条目：窗口内任务截止或课程开课/结课日期。
     */
    @Data
    @NoArgsConstructor
    public static class UpcomingArrangement {
        /** TASK_DUE / COURSE_START / COURSE_END */
        private String type;
        private String courseId;
        private String courseName;
        private String className;
        private String courseStatus;
        private String taskId;
        private String title;
        private String taskType;
        private String priority;
        private String requirement;
        /** 任务截止时间（UTC ISO-8601），仅 TASK_DUE */
        private String dueAt;
        /** 课程开课/结课日期（yyyy-MM-dd，北京时间语义），仅 COURSE_START / COURSE_END */
        private String date;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Capabilities {
        private boolean tasksReady;
        private boolean analyticsReady;
    }
}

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

    private List<Object> upcomingArrangements;

    private Capabilities capabilities;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Capabilities {
        private boolean tasksReady;
        private boolean analyticsReady;
    }
}

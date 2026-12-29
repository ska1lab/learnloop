package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师确认发布预览视图（GET /api/web/courses/{courseId}/tasks/{taskId}/publish-preview）。
 */
@Data
public class CourseTaskPublishPreviewVO {

    private String taskId;

    private String courseId;

    private String courseName;

    private String className;

    private int academicYear;

    private String term;

    private String courseStatus;

    private String taskStatus;

    private int version;

    private String title;

    private String taskType;

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    private String priority;

    private String requirement;

    private String completionMode;

    /** UTC ISO-8601 minute-start or null */
    private String dueAt;

    private long eligibleStudentCount;

    private List<CourseTaskKnowledgeRefVO> knowledgePoints = new ArrayList<>();

    private List<CourseTaskKnowledgeRefVO> archivedKnowledgePoints = new ArrayList<>();

    private boolean canPublish;

    private List<Blocker> blockingReasons = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Blocker {
        private String code;
        private String message;
    }
}

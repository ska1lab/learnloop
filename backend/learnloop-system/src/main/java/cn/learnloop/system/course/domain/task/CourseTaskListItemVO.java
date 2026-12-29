package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class CourseTaskListItemVO {

    private String id;

    private String courseId;

    private String title;

    private String taskType;

    private String priority;

    private String requirement;

    /** SELF_MARK / SUBMISSION */
    private String completionMode;

    /** UTC ISO-8601 minute-start or null */
    private String dueAt;

    private String status;

    private String source;

    private int version;

    private int knowledgePointCount;

    private int assignedCount;

    private boolean hasArchivedKnowledgePoint;

    private CourseTaskActorVO createdBy;

    private CourseTaskActorVO updatedBy;

    private CourseTaskActorVO publishedBy;

    private String publishedAt;

    private String createTime;

    private String updateTime;

    private List<CourseTaskKnowledgeRefVO> knowledgePoints = new ArrayList<>();

    private CourseTaskAllowedActionsVO allowedActions;
}

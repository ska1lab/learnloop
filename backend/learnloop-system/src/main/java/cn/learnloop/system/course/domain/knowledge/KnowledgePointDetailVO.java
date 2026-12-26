package cn.learnloop.system.course.domain.knowledge;

import cn.learnloop.system.course.domain.task.CourseTaskLinkedSummaryVO;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 章节或知识点详情视图。
 */
@Data
public class KnowledgePointDetailVO {

    private String id;

    private String courseId;

    private String parentId;

    /** CHAPTER / POINT */
    private String nodeType;

    private String name;

    private String fullPath;

    private int depth;

    private String description;

    private String learningObjective;

    /** BASIC / INTERMEDIATE / CHALLENGE / null */
    private String difficulty;

    private Integer estimatedMinutes;

    @JsonProperty("isKeyPoint")
    private boolean isKeyPoint;

    private int sortOrder;

    /** ACTIVE / ARCHIVED */
    private String status;

    private int version;

    /** UTC ISO-8601 */
    private String createTime;

    /** UTC ISO-8601 */
    private String updateTime;

    private List<KnowledgePointRefVO> prerequisites = new ArrayList<>();

    private List<KnowledgePointRefVO> dependents = new ArrayList<>();

    /** 关联教学任务摘要（仅供教师端只读展示，不含学生隐私数据） */
    private List<CourseTaskLinkedSummaryVO> linkedTasks = new ArrayList<>();

    private Capabilities capabilities = new Capabilities(false);

    private AllowedActions allowedActions = new AllowedActions(false, false, false, false, false, false);

    /** 禁止删除的安全原因提示（不含私人学习记录身份或数量） */
    private String deleteBlockedReason;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Capabilities {
        private boolean tasksReady;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AllowedActions {
        private boolean edit;
        private boolean move;
        private boolean editPrerequisites;
        private boolean archive;
        private boolean restore;
        private boolean delete;
    }
}

package cn.learnloop.system.course.domain.knowledge;

import cn.learnloop.system.course.domain.task.MobileTaskSummaryVO;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile H5 学生端知识点详情视图（含本人关联任务完成摘要；不含资料/问答假数据与教师管理字段）。
 */
@Data
public class MobileKnowledgePointDetailVO {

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

    private String courseStatus;

    private boolean readOnly;

    private List<MobileKnowledgePointRefVO> prerequisites = new ArrayList<>();

    private List<MobileKnowledgePointRefVO> dependents = new ArrayList<>();

    /** 本知识点关联、已向当前学生开放的已发布任务摘要（含本人完成状态），排序与任务列表一致。 */
    private List<MobileTaskSummaryVO> linkedTasks = new ArrayList<>();
}

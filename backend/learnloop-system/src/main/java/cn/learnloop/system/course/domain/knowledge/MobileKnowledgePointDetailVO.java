package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile H5 学生端知识点详情视图（不含未接入的任务/资料/问答假数据与教师管理字段）。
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
}

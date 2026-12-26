package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile H5 学生端知识点目录树节点视图（仅包含 ACTIVE 节点，不含版本与教师管理字段）。
 */
@Data
public class MobileKnowledgeTreeNodeVO {

    private String id;

    private String parentId;

    /** CHAPTER / POINT */
    private String nodeType;

    private String name;

    private String fullPath;

    private int depth;

    private int sortOrder;

    /** BASIC / INTERMEDIATE / CHALLENGE / null */
    private String difficulty;

    private Integer estimatedMinutes;

    @JsonProperty("isKeyPoint")
    private boolean isKeyPoint;

    private int prerequisiteCount;

    private boolean matched;

    private List<MobileKnowledgeTreeNodeVO> children = new ArrayList<>();
}

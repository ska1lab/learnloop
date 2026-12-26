package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 目录树节点视图（嵌套结构，含完整路径、深度与搜索命中标记）。
 */
@Data
public class KnowledgeTreeNodeVO {

    private String id;

    private String parentId;

    /** CHAPTER / POINT */
    private String nodeType;

    private String name;

    private String fullPath;

    private int depth;

    private int sortOrder;

    /** ACTIVE / ARCHIVED */
    private String status;

    /** BASIC / INTERMEDIATE / CHALLENGE / null */
    private String difficulty;

    private Integer estimatedMinutes;

    @JsonProperty("isKeyPoint")
    private boolean isKeyPoint;

    private int prerequisiteCount;

    private int version;

    private boolean matched;

    private List<KnowledgeTreeNodeVO> children = new ArrayList<>();
}

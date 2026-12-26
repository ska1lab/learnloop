package cn.learnloop.system.course.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程知识点/章节目录表 {@code knowledge_point}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("knowledge_point")
public class KnowledgePoint extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long parentId;

    /** CHAPTER / POINT */
    private String nodeType;

    private String name;

    private String description;

    private String learningObjective;

    /** BASIC / INTERMEDIATE / CHALLENGE / null */
    private String difficulty;

    private Integer estimatedMinutes;

    private Boolean isKeyPoint;

    private Integer sortOrder;

    /** ACTIVE / ARCHIVED */
    private String status;

    private Integer version;

    private String createIdempotencyKey;

    private String createRequestHash;
}

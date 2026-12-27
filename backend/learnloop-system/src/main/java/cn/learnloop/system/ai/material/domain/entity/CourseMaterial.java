package cn.learnloop.system.ai.material.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 课程资料主表 {@code course_material}（逻辑删除表示回收站，{@code purged_at} 表示原件已永久清理）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("course_material")
public class CourseMaterial extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private String name;

    private String description;

    private String category;

    private String visibility;

    private Long currentVersionId;

    private LocalDateTime deletedAt;

    private Long deletedBy;

    private LocalDateTime purgedAt;

    private Integer version;
}

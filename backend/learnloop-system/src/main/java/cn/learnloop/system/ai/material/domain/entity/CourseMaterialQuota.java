package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程资料配额表 {@code course_material_quota}。
 */
@Data
@TableName("course_material_quota")
public class CourseMaterialQuota {

    @TableId(type = IdType.INPUT)
    private Long courseId;

    private Long quotaBytes;

    private Long usedBytes;

    private Integer version;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}

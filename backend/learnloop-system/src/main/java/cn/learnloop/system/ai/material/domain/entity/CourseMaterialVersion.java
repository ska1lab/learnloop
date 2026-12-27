package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 资料版本表 {@code course_material_version}。
 */
@Data
@TableName("course_material_version")
public class CourseMaterialVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long materialId;

    private Long fileId;

    private Integer versionNo;

    private String originalFileName;

    private String state;

    private String indexStatus;

    private String hiddenContentStatus;

    private Long hiddenConfirmedBy;

    private LocalDateTime hiddenConfirmedAt;

    private String failureCode;

    private String failureReason;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}

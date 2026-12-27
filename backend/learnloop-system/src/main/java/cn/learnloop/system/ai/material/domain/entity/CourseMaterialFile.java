package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程内去重物理原件登记表 {@code course_material_file}。存储键与用户文件名完全分离。
 */
@Data
@TableName("course_material_file")
public class CourseMaterialFile {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private String storageKey;

    private String fileFormat;

    private Long sizeBytes;

    private String sha256;

    private LocalDateTime purgeRequestedAt;

    private LocalDateTime purgedAt;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}

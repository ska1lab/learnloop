package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 资料下载/预览访问元数据表 {@code course_material_access_log}（不含正文）。
 */
@Data
@TableName("course_material_access_log")
public class CourseMaterialAccessLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long materialId;

    private Long versionId;

    private Long actorUserId;

    private String actorRole;

    private String accessType;

    private Long rangeStart;

    private Long rangeEnd;

    private String clientType;

    private String ipAddress;

    private LocalDateTime accessedAt;
}

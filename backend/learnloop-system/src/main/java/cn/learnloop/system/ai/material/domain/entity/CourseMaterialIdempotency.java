package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 上传/替换强制幂等记录表 {@code course_material_idempotency}（只保存标识与摘要）。
 */
@Data
@TableName("course_material_idempotency")
public class CourseMaterialIdempotency {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long actorUserId;

    private Long courseId;

    private String operation;

    private String targetScope;

    private String idempotencyKey;

    private String requestHash;

    private Long materialId;

    private Long versionId;

    private LocalDateTime expiresAt;

    private LocalDateTime createdAt;
}

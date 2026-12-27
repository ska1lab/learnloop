package cn.learnloop.system.ai.material.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * RAG 索引任务登记表 {@code rag_index_job}（E03 仅登记/取消，执行由 E06 负责）。
 */
@Data
@TableName("rag_index_job")
public class RagIndexJob {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long materialId;

    private Long versionId;

    private String jobKind;

    private String status;

    private Integer retryCount;

    private Integer maxRetries;

    private LocalDateTime nextAttemptAt;

    private String leaseOwner;

    private LocalDateTime leaseExpiresAt;

    private String lastFailureCode;

    private String lastFailureReason;

    private Integer version;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}

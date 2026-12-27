package cn.learnloop.system.ai.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 不可变向量空间身份 {@code ai_embedding_space}。
 */
@Data
@TableName("ai_embedding_space")
public class AiEmbeddingSpace {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String spaceKey;

    private String provider;

    private String modelName;

    private String observedModelRevision;

    private Integer dimensions;

    private String inputProcessingVersion;

    private Long createdFromVersionId;

    private LocalDateTime createdAt;

    private LocalDateTime retiredAt;
}

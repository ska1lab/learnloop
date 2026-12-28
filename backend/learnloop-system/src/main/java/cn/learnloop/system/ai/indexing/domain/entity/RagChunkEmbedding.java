package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 切片向量 {@code rag_chunk_embedding}；写入时通过 {@code CAST(#{embeddingLiteral} AS vector)} 转为 pgvector。
 */
@Data
public class RagChunkEmbedding {

    private Long id;
    private Long courseId;
    private Long materialId;
    private Long versionId;
    private Long chunkSetId;
    private Long chunkId;
    private Long spaceId;
    private Integer dimensions;
    /** pgvector 字面量形如 {@code [0.1,0.2]}，不落日志。 */
    private String embeddingLiteral;
    private LocalDateTime createTime;
}

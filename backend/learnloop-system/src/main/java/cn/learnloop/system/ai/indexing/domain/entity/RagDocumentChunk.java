package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 原文切片 {@code rag_document_chunk}；内容始终为原件的精确片段并保留结构化位置。
 */
@Data
public class RagDocumentChunk {

    private Long id;
    private Long courseId;
    private Long materialId;
    private Long versionId;
    private Long chunkSetId;
    private Integer chunkIndex;
    private Integer unitIndex;
    private String content;
    private Integer startOffset;
    private Integer endOffset;
    private String displayLocation;
    /** JSONB 文本：SourceLocation 脱敏位置结构 */
    private String location;
    private String contextPrefix;
    private LocalDateTime createTime;
}

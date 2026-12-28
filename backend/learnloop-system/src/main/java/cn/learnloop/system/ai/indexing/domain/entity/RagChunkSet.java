package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 切分产物集合 {@code rag_chunk_set}：同一原件 SHA-256 + 解析器版本 + 分块档位 + 嵌入输入版本可复用。
 */
@Data
public class RagChunkSet {

    private Long id;
    private Long courseId;
    private Long materialId;
    private Long versionId;
    private String sourceFileSha256;
    private String parserVersion;
    private String chunkingProfile;
    private String embeddingInputVersion;
    private Integer totalChunks;
    /** JSONB 文本：覆盖范围 */
    private String coverage;
    /** JSONB 文本：解析告警 */
    private String warnings;
    /** JSONB 文本：Office 隐藏内容信号（仅计数/状态） */
    private String officeSignals;
    /** JSONB 文本：脱敏结构化预览（仅白名单字段） */
    private String preview;
    private Boolean active;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
}

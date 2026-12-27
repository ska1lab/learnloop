package cn.learnloop.system.ai.indexing.parser;

import java.util.Objects;

/**
 * 原文切片。{@code content} 必须是所属单元原文的精确子串；
 * {@code contextPrefix} 只放标题路径、幻灯片标题或超长表格重复表头等稳定上下文，不替代原文片段。
 */
public record DocumentChunk(
        int chunkIndex,
        int unitIndex,
        String content,
        int startOffset,
        int endOffset,
        String displayLocation,
        SourceLocation location,
        String contextPrefix
) {

    public DocumentChunk {
        if (chunkIndex < 0 || unitIndex < 0 || startOffset < 0 || endOffset < startOffset) {
            throw new IllegalArgumentException("切片索引或偏移不合法");
        }
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(displayLocation, "displayLocation");
        Objects.requireNonNull(location, "location");
        contextPrefix = contextPrefix == null ? "" : contextPrefix;
    }
}

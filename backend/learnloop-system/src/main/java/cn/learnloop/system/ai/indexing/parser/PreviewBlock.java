package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 安全的结构化预览块。只含纯文本、表格行列与代码语言标识，不含 HTML 字段或外部资源 URL 字段。
 */
public record PreviewBlock(
        BlockType type,
        String text,
        List<List<String>> rows,
        String language,
        Integer lineStart,
        Integer lineEnd
) {

    public PreviewBlock {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }
}

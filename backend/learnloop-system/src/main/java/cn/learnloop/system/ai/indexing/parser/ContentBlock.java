package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 单元内的结构化内容块。{@code text} 位于所属单元 {@code text} 的 [startOffset, endOffset) 区间。
 * TABLE 块同时保留结构化行文；CODE 块保留语言标识；纯文本字段不解释为 HTML。
 */
public record ContentBlock(
        BlockType type,
        String text,
        int startOffset,
        int endOffset,
        List<List<String>> rows,
        String language,
        Integer lineStart,
        Integer lineEnd
) {

    public ContentBlock {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        if (startOffset < 0 || endOffset < startOffset) {
            throw new IllegalArgumentException("内容块偏移不合法");
        }
        rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }

    public static ContentBlock text(BlockType type, String text, int startOffset, int endOffset,
                                    Integer lineStart, Integer lineEnd) {
        return new ContentBlock(type, text, startOffset, endOffset, List.of(), null, lineStart, lineEnd);
    }

    public static ContentBlock code(String text, int startOffset, int endOffset, String language,
                                    Integer lineStart, Integer lineEnd) {
        return new ContentBlock(BlockType.CODE, text, startOffset, endOffset, List.of(), language,
                lineStart, lineEnd);
    }

    public static ContentBlock table(String text, int startOffset, int endOffset, List<List<String>> rows,
                                     Integer lineStart, Integer lineEnd) {
        return new ContentBlock(BlockType.TABLE, text, startOffset, endOffset, rows, null,
                lineStart, lineEnd);
    }
}

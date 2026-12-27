package cn.learnloop.system.ai.indexing.parser;

import java.util.List;

/**
 * 原文位置的结构化表示。只填写当前格式可确认的字段，不推算不存在的页码或位置。
 */
public record SourceLocation(
        Integer pageNumber,
        Integer slideNumber,
        String slideTitle,
        List<String> headingPath,
        Integer paragraphStart,
        Integer paragraphEnd,
        Integer tableNumber,
        Integer rowStart,
        Integer rowEnd,
        Integer lineStart,
        Integer lineEnd
) {

    public SourceLocation {
        headingPath = headingPath == null ? List.of() : List.copyOf(headingPath);
    }

    public static SourceLocation page(int pageNumber) {
        return new SourceLocation(pageNumber, null, null, List.of(), null, null, null, null, null, null, null);
    }

    public static SourceLocation slide(int slideNumber, String title) {
        return new SourceLocation(null, slideNumber, title, List.of(), null, null, null, null, null, null, null);
    }

    public static SourceLocation paragraph(List<String> headingPath, int paragraphNumber) {
        return new SourceLocation(null, null, null, headingPath, paragraphNumber, paragraphNumber,
                null, null, null, null, null);
    }

    public static SourceLocation table(List<String> headingPath, int tableNumber, int rowStart, int rowEnd) {
        return new SourceLocation(null, null, null, headingPath, null, null,
                tableNumber, rowStart, rowEnd, null, null);
    }

    public static SourceLocation lines(List<String> headingPath, int lineStart, int lineEnd) {
        return new SourceLocation(null, null, null, headingPath, null, null, null, null, null,
                lineStart, lineEnd);
    }

    public SourceLocation withLines(int start, int end) {
        return new SourceLocation(pageNumber, slideNumber, slideTitle, headingPath, paragraphStart, paragraphEnd,
                tableNumber, rowStart, rowEnd, start, end);
    }

    public SourceLocation withRows(int start, int end) {
        return new SourceLocation(pageNumber, slideNumber, slideTitle, headingPath, paragraphStart, paragraphEnd,
                tableNumber, start, end, lineStart, lineEnd);
    }
}

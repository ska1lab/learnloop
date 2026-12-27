package cn.learnloop.system.ai.indexing.parser;

import java.util.List;

/**
 * 提取覆盖范围。PDF 保留物理总页数、有文字页数与空白/无文字页的原始页号；其他格式不适用字段为空。
 */
public record CoverageReport(
        Integer totalPages,
        Integer pagesWithText,
        List<Integer> emptyPages
) {

    public CoverageReport {
        emptyPages = emptyPages == null ? List.of() : List.copyOf(emptyPages);
    }

    public static CoverageReport notApplicable() {
        return new CoverageReport(null, null, List.of());
    }

    public boolean partialPdf() {
        return totalPages != null && pagesWithText != null
                && pagesWithText > 0 && pagesWithText < totalPages;
    }
}

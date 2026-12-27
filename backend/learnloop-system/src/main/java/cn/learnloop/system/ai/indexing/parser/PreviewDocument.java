package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 结构化预览数据：原始顺序的预览单元、覆盖范围与告警。渲染端须按纯文本渲染，不得把文本当作 HTML 执行。
 */
public record PreviewDocument(
        MaterialFormat format,
        List<PreviewUnit> units,
        CoverageReport coverage,
        List<ParseWarning> warnings
) {

    public PreviewDocument {
        Objects.requireNonNull(format, "format");
        units = units == null ? List.of() : List.copyOf(units);
        Objects.requireNonNull(coverage, "coverage");
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}

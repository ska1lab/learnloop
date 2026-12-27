package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 解析结果：原文单元、切片、结构化预览、覆盖范围、告警与 Office 隐藏内容信号。
 */
public record ParsedMaterial(
        MaterialFormat format,
        List<SourceUnit> units,
        List<DocumentChunk> chunks,
        PreviewDocument preview,
        CoverageReport coverage,
        List<ParseWarning> warnings,
        OfficeSignals officeSignals
) {

    public ParsedMaterial {
        Objects.requireNonNull(format, "format");
        units = units == null ? List.of() : List.copyOf(units);
        chunks = chunks == null ? List.of() : List.copyOf(chunks);
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(coverage, "coverage");
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        Objects.requireNonNull(officeSignals, "officeSignals");
    }
}

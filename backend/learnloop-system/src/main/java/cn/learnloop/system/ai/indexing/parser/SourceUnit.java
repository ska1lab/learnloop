package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 可独立定位的原文单元。切片只在单元内部产生，不跨单元合并。
 */
public record SourceUnit(
        int unitIndex,
        UnitKind kind,
        String displayLocation,
        SourceLocation location,
        String text,
        List<ContentBlock> blocks
) {

    public SourceUnit {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(displayLocation, "displayLocation");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(text, "text");
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }
}

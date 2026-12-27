package cn.learnloop.system.ai.indexing.parser;

import java.util.List;
import java.util.Objects;

/**
 * 预览中的页/幻灯片/段落/章节单元。
 */
public record PreviewUnit(
        int unitIndex,
        UnitKind kind,
        String displayLocation,
        SourceLocation location,
        List<PreviewBlock> blocks
) {

    public PreviewUnit {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(displayLocation, "displayLocation");
        Objects.requireNonNull(location, "location");
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }
}

package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 各格式解析器的内部产物，由入口统一校验并组装预览与切片。
 */
final class ParseDraft {

    final List<SourceUnit> units = new ArrayList<>();
    final Map<Integer, LineMap> lineMaps = new HashMap<>();
    final List<ParseWarning> warnings = new ArrayList<>();
    CoverageReport coverage = CoverageReport.notApplicable();
    OfficeSignals officeSignals = OfficeSignals.notApplicable();

    SourceUnit addUnit(ParseContext context, UnitKind kind, String displayLocation, SourceLocation location,
                       List<ContentBlock> blocks, String text) {
        context.checkDeadline();
        context.addExtractedChars(text.length());
        if (displayLocation != null) {
            context.addDerivedChars(displayLocation.length());
        }
        SourceUnit unit = new SourceUnit(units.size(), kind, displayLocation, location, text,
                blocks == null ? List.of() : blocks);
        units.add(unit);
        return unit;
    }

    void setLineMap(int unitIndex, LineMap lineMap) {
        if (lineMap != null) {
            lineMaps.put(unitIndex, lineMap);
        }
    }

    SourceUnit addUnit(ParseContext context, UnitKind kind, String displayLocation, SourceLocation location,
                       UnitBuilder builder) {
        return addUnit(context, kind, displayLocation, location, builder.blocks(), builder.text());
    }

    void addWarning(ParseWarningCode code, String message) {
        warnings.add(new ParseWarning(code, message));
    }
}

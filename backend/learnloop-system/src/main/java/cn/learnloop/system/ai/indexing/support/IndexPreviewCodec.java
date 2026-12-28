package cn.learnloop.system.ai.indexing.support;

import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.parser.ParsedMaterial;
import cn.learnloop.system.ai.indexing.parser.PreviewBlock;
import cn.learnloop.system.ai.indexing.parser.PreviewDocument;
import cn.learnloop.system.ai.indexing.parser.PreviewUnit;
import cn.learnloop.system.ai.indexing.parser.SourceLocation;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 结构化预览/覆盖/告警/Office 信号 JSONB 编解码与白名单映射；对外 VO 不复用任何未限制字段。
 */
@Component
public class IndexPreviewCodec {

    private final ObjectMapper objectMapper;

    public IndexPreviewCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String writePreview(ParsedMaterial parsed) {
        return objectMapper.writeValueAsString(parsed.preview());
    }

    public String writeCoverage(ParsedMaterial parsed) {
        return objectMapper.writeValueAsString(parsed.coverage());
    }

    public String writeWarnings(ParsedMaterial parsed) {
        return objectMapper.writeValueAsString(parsed.warnings());
    }

    public String writeOfficeSignals(ParsedMaterial parsed) {
        return objectMapper.writeValueAsString(parsed.officeSignals());
    }

    public String writeLocation(SourceLocation location) {
        return objectMapper.writeValueAsString(location);
    }

    public RagIndexPreviewVO toVO(String previewJson, String versionId) {
        try {
            PreviewDocument document = objectMapper.readValue(previewJson, PreviewDocument.class);
            if (document == null || document.format() == null) {
                throw new IllegalArgumentException("preview unavailable");
            }
            List<RagIndexPreviewVO.PreviewUnitVO> units = new ArrayList<>(document.units().size());
            for (PreviewUnit unit : document.units()) {
                if (unit == null || unit.kind() == null || unit.displayLocation() == null || unit.location() == null) {
                    throw new IllegalArgumentException("preview unit unavailable");
                }
                List<RagIndexPreviewVO.PreviewBlockVO> blocks = new ArrayList<>();
                for (PreviewBlock block : unit.blocks()) {
                    if (block == null || block.type() == null || block.text() == null) {
                        throw new IllegalArgumentException("preview block unavailable");
                    }
                    blocks.add(new RagIndexPreviewVO.PreviewBlockVO(
                            block.type(),
                            block.text(),
                            block.rows(),
                            block.language(),
                            block.lineStart(),
                            block.lineEnd()));
                }
                units.add(new RagIndexPreviewVO.PreviewUnitVO(
                        unit.unitIndex(),
                        unit.kind(),
                        unit.displayLocation(),
                        toLocation(unit.location()),
                        List.copyOf(blocks)));
            }
            RagIndexPreviewVO.PreviewCoverageVO coverage = new RagIndexPreviewVO.PreviewCoverageVO(
                    document.coverage().totalPages(),
                    document.coverage().pagesWithText(),
                    document.coverage().emptyPages());
            List<RagIndexPreviewVO.PreviewWarningVO> warnings = document.warnings().stream()
                    .map(warning -> new RagIndexPreviewVO.PreviewWarningVO(
                            warning.code().name(), warning.message()))
                    .toList();
            return new RagIndexPreviewVO(versionId, document.format().name(), List.copyOf(units), coverage, warnings);
        } catch (RuntimeException ex) {
            throw new IllegalStateException("preview decode failed");
        }
    }

    private static RagIndexPreviewVO.PreviewLocationVO toLocation(SourceLocation location) {
        return new RagIndexPreviewVO.PreviewLocationVO(
                location.pageNumber(),
                location.slideNumber(),
                location.slideTitle(),
                location.headingPath(),
                location.paragraphStart(),
                location.paragraphEnd(),
                location.tableNumber(),
                location.rowStart(),
                location.rowEnd(),
                location.lineStart(),
                location.lineEnd());
    }
}

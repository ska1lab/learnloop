package cn.learnloop.system.ai.indexing.domain.vo;

import cn.learnloop.system.ai.indexing.parser.BlockType;
import cn.learnloop.system.ai.indexing.parser.UnitKind;

import java.util.List;

/**
 * 脱敏结构化预览（GET /api/web/courses/{courseId}/rag-index/materials/{materialId}/versions/{versionId}/preview）。
 * <p>仅包含白名单纯文本块、表格行列、代码语言标识与位置字段，不包含 HTML 或外部资源 URL。</p>
 */
public record RagIndexPreviewVO(
        String versionId,
        String format,
        List<PreviewUnitVO> units,
        PreviewCoverageVO coverage,
        List<PreviewWarningVO> warnings
) {

    public record PreviewUnitVO(
            int unitIndex,
            UnitKind kind,
            String displayLocation,
            PreviewLocationVO location,
            List<PreviewBlockVO> blocks
    ) {
    }

    public record PreviewBlockVO(
            BlockType type,
            String text,
            List<List<String>> rows,
            String language,
            Integer lineStart,
            Integer lineEnd
    ) {
    }

    public record PreviewLocationVO(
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
    }

    public record PreviewCoverageVO(
            Integer totalPages,
            Integer pagesWithText,
            List<Integer> emptyPages
    ) {
    }

    public record PreviewWarningVO(
            String code,
            String message
    ) {
    }
}

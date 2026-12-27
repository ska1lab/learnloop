package cn.learnloop.system.ai.indexing.parser;

import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFNotes;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextShape;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * PPTX 解析器（POI XSLF）：保留幻灯片原始页序与编号，默认排除隐藏幻灯片与演讲者备注，
 * 输出计数信号与告警，不把隐藏内容作为预览或证据。
 */
final class PptxMaterialParser implements FormatParser {

    private static final List<String> REQUIRED_ENTRIES = List.of("[content_types].xml", "ppt/presentation.xml");

    @Override
    public ParseDraft parse(byte[] content, ParseContext context) {
        ZipPackageGuard.validate(content, REQUIRED_ENTRIES, context);
        ParseDraft draft = new ParseDraft();
        try (XMLSlideShow slideShow = new XMLSlideShow(new ByteArrayInputStream(content))) {
            List<XSLFSlide> slides = slideShow.getSlides();
            if (slides.size() > context.limits().maxPptxSlides()) {
                throw ParserSupport.failure(ParseFailureCode.LIMIT_EXCEEDED, "幻灯片数量超过上限");
            }
            int hiddenSlideCount = 0;
            int slidesWithNotesCount = 0;
            int visibleSlidesWithText = 0;
            for (int index = 0; index < slides.size(); index++) {
                context.checkDeadline();
                XSLFSlide slide = slides.get(index);
                int slideNumber = index + 1;
                boolean hidden;
                try {
                    hidden = slide.isHidden();
                } catch (RuntimeException ex) {
                    throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "无法可靠检测幻灯片隐藏状态");
                }
                if (hidden) {
                    hiddenSlideCount++;
                    continue;
                }
                if (hasSpeakerNotes(slide)) {
                    slidesWithNotesCount++;
                }
                String title = ParserSupport.normalizeSingleLine(slide.getTitle());
                UnitBuilder builder = new UnitBuilder();
                for (XSLFShape shape : slide.getShapes()) {
                    extractShape(shape, builder, context);
                }
                String text = builder.text();
                boolean hasText = !text.isBlank();
                if (hasText) {
                    visibleSlidesWithText++;
                }
                String display = "第 " + slideNumber + " 张"
                        + (title.isEmpty() ? "" : ParserSupport.TITLE_SEPARATOR + title);
                SourceLocation location = SourceLocation.slide(slideNumber, title.isEmpty() ? null : title);
                if (hasText) {
                    draft.addUnit(context, UnitKind.SLIDE, display, location, builder);
                } else {
                    draft.addUnit(context, UnitKind.SLIDE, display, location, List.of(), "");
                }
            }
            if (visibleSlidesWithText == 0) {
                throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT, "演示文稿没有可提取的文字");
            }
            if (hiddenSlideCount > 0) {
                draft.addWarning(ParseWarningCode.PPTX_HIDDEN_SLIDES_EXCLUDED,
                        "已排除隐藏幻灯片，不作为预览或证据");
            }
            if (slidesWithNotesCount > 0) {
                draft.addWarning(ParseWarningCode.PPTX_NOTES_EXCLUDED,
                        "已排除演讲者备注，不作为预览或证据");
            }
            DetectionStatus status = hiddenSlideCount > 0 || slidesWithNotesCount > 0
                    ? DetectionStatus.HIDDEN_CONTENT_EXCLUDED
                    : DetectionStatus.CLEAN;
            draft.officeSignals = new OfficeSignals(hiddenSlideCount, slidesWithNotesCount, status);
            return draft;
        } catch (MaterialParseException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "演示文稿损坏或无法读取");
        }
    }

    private static boolean hasSpeakerNotes(XSLFSlide slide) {
        try {
            for (POIXMLDocumentPart.RelationPart relation : slide.getRelationParts()) {
                POIXMLDocumentPart part = relation.getDocumentPart();
                if (part instanceof XSLFNotes notes) {
                    for (List<XSLFTextParagraph> group : notes.getTextParagraphs()) {
                        if (group == null) {
                            continue;
                        }
                        for (XSLFTextParagraph paragraph : group) {
                            if (paragraph != null && paragraph.getText() != null
                                    && !paragraph.getText().isBlank()) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        } catch (RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "无法可靠检测幻灯片备注");
        }
    }

    private static void extractShape(XSLFShape shape, UnitBuilder builder, ParseContext context) {
        context.checkDeadline();
        if (shape instanceof XSLFGroupShape group) {
            for (XSLFShape child : group.getShapes()) {
                extractShape(child, builder, context);
            }
        } else if (shape instanceof XSLFTable table) {
            List<List<String>> rows = new ArrayList<>();
            boolean hasContent = false;
            for (XSLFTableRow row : table.getRows()) {
                List<String> cells = new ArrayList<>();
                for (XSLFTableCell cell : row.getCells()) {
                    String value = ParserSupport.normalizeCell(cell.getText());
                    if (!value.isBlank()) {
                        hasContent = true;
                    }
                    cells.add(value);
                }
                rows.add(cells);
            }
            if (hasContent) {
                builder.addTable(ParserSupport.renderTable(rows), rows, null, null);
            }
        } else if (shape instanceof XSLFTextShape textShape) {
            List<String> paragraphs = new ArrayList<>();
            for (XSLFTextParagraph paragraph : textShape.getTextParagraphs()) {
                if (paragraph == null) {
                    continue;
                }
                String value = ParserSupport.normalizeExtracted(paragraph.getText()).strip();
                if (!value.isEmpty()) {
                    paragraphs.add(value);
                }
            }
            if (!paragraphs.isEmpty()) {
                builder.addText(BlockType.PARAGRAPH, String.join("\n", paragraphs), null, null);
            }
        }
    }
}

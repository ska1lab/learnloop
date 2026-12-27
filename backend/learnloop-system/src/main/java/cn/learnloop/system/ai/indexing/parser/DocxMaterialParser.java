package cn.learnloop.system.ai.indexing.parser;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.xmlbeans.XmlCursor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPrBase;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle;

import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DOCX 解析器（POI XWPF）：按文档正文顺序输出段落/表格单元与多级标题路径，不推算或虚构页码。
 */
final class DocxMaterialParser implements FormatParser {

    private static final List<String> REQUIRED_ENTRIES = List.of("[content_types].xml", "word/document.xml");
    private static final Pattern HEADING_NAME = Pattern.compile("^\\s*(?:heading|标题)\\s*([1-9])\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final String WORD_NAMESPACE = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String MATH_NAMESPACE = "http://schemas.openxmlformats.org/officeDocument/2006/math";

    @Override
    public ParseDraft parse(byte[] content, ParseContext context) {
        ZipPackageGuard.validate(content, REQUIRED_ENTRIES, context);
        ParseDraft draft = new ParseDraft();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
            XWPFStyles styles = document.getStyles();
            List<HeadingEntry> headings = new ArrayList<>();
            List<String> activePath = List.of();
            String activePathText = "";
            int paragraphCounter = 0;
            int tableCounter = 0;
            for (IBodyElement element : document.getBodyElements()) {
                context.checkDeadline();
                if (element instanceof XWPFParagraph paragraph) {
                    String text = ParserSupport.normalizeExtracted(paragraphText(paragraph)).strip();
                    if (text.isEmpty()) {
                        continue;
                    }
                    paragraphCounter++;
                    int level = headingLevel(paragraph, styles);
                    UnitBuilder builder = new UnitBuilder();
                    SourceLocation location;
                    String display;
                    if (level > 0) {
                        ParserSupport.validateHeadingTitle(text);
                        while (!headings.isEmpty() && headings.get(headings.size() - 1).level() >= level) {
                            headings.remove(headings.size() - 1);
                        }
                        headings.add(new HeadingEntry(level, text));
                        activePath = currentPath(headings);
                        activePathText = ParserSupport.validateHeadingPath(ParserSupport.joinPath(activePath));
                        builder.addText(BlockType.HEADING, text, null, null);
                        location = SourceLocation.paragraph(activePath, paragraphCounter);
                        display = activePathText;
                    } else {
                        builder.addText(BlockType.PARAGRAPH, text, null, null);
                        location = SourceLocation.paragraph(activePath, paragraphCounter);
                        display = paragraphDisplay(activePathText, paragraphCounter);
                    }
                    draft.addUnit(context, UnitKind.PARAGRAPH, display, location, builder);
                } else if (element instanceof XWPFTable table) {
                    List<List<String>> rows = extractRows(table);
                    if (rows.isEmpty()) {
                        continue;
                    }
                    tableCounter++;
                    String rendered = ParserSupport.renderTable(rows);
                    UnitBuilder builder = new UnitBuilder();
                    builder.addTable(rendered, rows, null, null);
                    SourceLocation location = SourceLocation.table(activePath, tableCounter, 1, rows.size());
                    String display = (activePathText.isEmpty()
                            ? "" : activePathText + ParserSupport.TITLE_SEPARATOR)
                            + "表 " + tableCounter;
                    draft.addUnit(context, UnitKind.TABLE, display, location, builder);
                }
            }
            if (draft.units.stream().noneMatch(unit -> !unit.text().isBlank())) {
                throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT, "Word 文档没有可提取的文字");
            }
            return draft;
        } catch (MaterialParseException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "Word 文档损坏或无法读取");
        }
    }

    /**
     * 提取段落文字；含 OMML 公式时按文档顺序保留正文与公式文本，避免静默丢弃公式。
     */
    private static String paragraphText(XWPFParagraph paragraph) {
        CTP ctp = paragraph.getCTP();
        if (ctp == null || !containsMath(ctp)) {
            return paragraph.getText();
        }
        StringBuilder text = new StringBuilder();
        try (XmlCursor cursor = ctp.newCursor()) {
            int depth = 1;
            XmlCursor.TokenType token;
            while ((token = cursor.toNextToken()) != XmlCursor.TokenType.NONE) {
                if (token == XmlCursor.TokenType.START) {
                    depth++;
                } else if (token == XmlCursor.TokenType.END) {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                    continue;
                } else {
                    continue;
                }
                QName name = cursor.getName();
                if (name == null) {
                    continue;
                }
                if (WORD_NAMESPACE.equals(name.getNamespaceURI())) {
                    if ("t".equals(name.getLocalPart())) {
                        String value = cursor.getTextValue();
                        if (value != null) {
                            text.append(value);
                        }
                    } else if ("tab".equals(name.getLocalPart())) {
                        text.append('\t');
                    } else if ("br".equals(name.getLocalPart()) || "cr".equals(name.getLocalPart())) {
                        text.append('\n');
                    }
                } else if (MATH_NAMESPACE.equals(name.getNamespaceURI()) && "t".equals(name.getLocalPart())) {
                    String value = cursor.getTextValue();
                    if (value != null) {
                        text.append(value);
                    }
                }
            }
        }
        return text.toString();
    }

    private static boolean containsMath(CTP ctp) {
        try (XmlCursor cursor = ctp.newCursor()) {
            cursor.selectPath("declare namespace m='" + MATH_NAMESPACE + "' .//m:oMath");
            return cursor.toNextSelection();
        }
    }

    private static String cellText(XWPFTableCell cell) {
        List<XWPFParagraph> paragraphs = cell.getParagraphs();
        if (paragraphs == null || paragraphs.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            if (i > 0) {
                text.append('\n');
            }
            XWPFParagraph paragraph = paragraphs.get(i);
            if (paragraph != null) {
                text.append(paragraphText(paragraph));
            }
        }
        return text.toString();
    }

    private static List<List<String>> extractRows(XWPFTable table) {
        List<List<String>> rows = new ArrayList<>();
        boolean hasContent = false;
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                String value = ParserSupport.normalizeCell(cellText(cell));
                if (!value.isBlank()) {
                    hasContent = true;
                }
                cells.add(value);
            }
            rows.add(cells);
        }
        return hasContent ? rows : List.of();
    }

    private static int headingLevel(XWPFParagraph paragraph, XWPFStyles styles) {
        if (paragraph.getCTP() != null && paragraph.getCTP().getPPr() != null) {
            Integer direct = outlineLevel(paragraph.getCTP().getPPr());
            if (direct != null) {
                return direct;
            }
        }
        String styleId = paragraph.getStyleID();
        Integer fromId = parseHeadingName(styleId);
        if (styles != null && styleId != null && !styleId.isBlank()) {
            Set<String> visited = new HashSet<>();
            XWPFStyle style = styles.getStyle(styleId);
            while (style != null) {
                String id = style.getStyleId();
                if (id != null && !visited.add(id)) {
                    break;
                }
                Integer fromName = parseHeadingName(style.getName());
                if (fromName != null) {
                    return fromName;
                }
                CTStyle ctStyle = style.getCTStyle();
                if (ctStyle == null) {
                    break;
                }
                Integer fromOutline = outlineLevel(ctStyle.getPPr());
                if (fromOutline != null) {
                    return fromOutline;
                }
                if (ctStyle.getBasedOn() == null || ctStyle.getBasedOn().getVal() == null) {
                    break;
                }
                style = styles.getStyle(ctStyle.getBasedOn().getVal());
            }
        }
        return fromId == null ? 0 : fromId;
    }

    private static Integer outlineLevel(CTPPrBase ppr) {
        if (ppr == null || !ppr.isSetOutlineLvl()) {
            return null;
        }
        CTDecimalNumber outline = ppr.getOutlineLvl();
        if (outline == null || outline.getVal() == null) {
            return null;
        }
        int value = outline.getVal().intValue();
        if (value >= 0 && value <= 8) {
            return value + 1;
        }
        return null;
    }

    private static Integer parseHeadingName(String name) {
        if (name == null) {
            return null;
        }
        Matcher matcher = HEADING_NAME.matcher(name);
        if (matcher.matches()) {
            return Integer.parseInt(matcher.group(1));
        }
        return null;
    }

    private static List<String> currentPath(List<HeadingEntry> headings) {
        List<String> path = new ArrayList<>(headings.size());
        for (HeadingEntry entry : headings) {
            path.add(entry.title());
        }
        return List.copyOf(path);
    }

    private static String paragraphDisplay(String pathText, int paragraphNumber) {
        String paragraphPart = "段 " + paragraphNumber;
        return pathText.isEmpty() ? paragraphPart : pathText + ParserSupport.TITLE_SEPARATOR + paragraphPart;
    }

    private record HeadingEntry(int level, String title) {
    }
}

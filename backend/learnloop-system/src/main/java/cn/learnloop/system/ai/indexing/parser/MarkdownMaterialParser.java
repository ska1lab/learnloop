package cn.learnloop.system.ai.indexing.parser;

import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.LinkReferenceDefinition;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Markdown 解析器（CommonMark AST + GFM 表格 + SourceSpan）。
 * 链接与图片仅保留可读文字，不传递 URL；原始 HTML 仅作为字面纯文本，不生成任何 HTML 结构。
 */
final class MarkdownMaterialParser implements FormatParser {

    @Override
    public ParseDraft parse(byte[] content, ParseContext context) {
        String markdown = StrictTextDecoder.decode(content).text();
        Parser parser = Parser.builder()
                .extensions(List.of(TablesExtension.create()))
                .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
                .build();
        Node document;
        try {
            document = parser.parse(markdown);
        } catch (RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "Markdown 文档无法解析");
        }
        State state = new State(context);
        for (Node child = document.getFirstChild(); child != null; child = child.getNext()) {
            processBlock(child, state);
        }
        if (state.draft.units.stream().noneMatch(unit -> !unit.text().isBlank())) {
            throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT, "Markdown 文档没有可提取的内容");
        }
        return state.draft;
    }

    private void processBlock(Node node, State state) {
        state.context.checkDeadline();
        if (node instanceof Heading heading) {
            handleHeading(heading, state);
        } else if (node instanceof Paragraph paragraph) {
            handleParagraph(paragraph, state);
        } else if (node instanceof FencedCodeBlock fenced) {
            String language = extractLanguage(fenced.getInfo());
            handleCode(fenced.getLiteral(), language, node, state);
        } else if (node instanceof IndentedCodeBlock indented) {
            handleCode(indented.getLiteral(), null, node, state);
        } else if (node instanceof TableBlock table) {
            handleTable(table, state);
        } else if (node instanceof BlockQuote quote) {
            for (Node child = quote.getFirstChild(); child != null; child = child.getNext()) {
                processBlock(child, state);
            }
        } else if (node instanceof BulletList || node instanceof OrderedList) {
            handleList(node, state);
        } else if (node instanceof HtmlBlock html) {
            handleHtmlBlock(html, state);
        } else if (node instanceof ThematicBreak || node instanceof LinkReferenceDefinition) {
            // 分隔线与链接引用定义不产生原文单元
        } else {
            handleFallback(node, state);
        }
    }

    private void handleHeading(Heading heading, State state) {
        InlineResult inline = inlineContent(heading, false);
        String title = ParserSupport.normalizeSingleLine(inline.text());
        int level = Math.max(1, Math.min(6, heading.getLevel()));
        state.popHeadings(level);
        if (title.isEmpty()) {
            return;
        }
        ParserSupport.validateHeadingTitle(title);
        state.pushHeading(new HeadingEntry(level, title));
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int[] range = lineRange(heading);
        SourceLocation location = SourceLocation.lines(path, range[0], range[1]);
        UnitBuilder builder = new UnitBuilder();
        builder.addText(BlockType.HEADING, title, range[0], range[1]);
        state.draft.addUnit(state.context, UnitKind.SECTION,
                ParserSupport.formatLineLocation(pathText, range[0], range[1]), location, builder);
    }

    private void handleParagraph(Paragraph paragraph, State state) {
        StrippedInline stripped = stripInline(inlineContent(paragraph, true));
        if (stripped.text().isEmpty()) {
            return;
        }
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int[] range = lineRange(paragraph);
        UnitBuilder builder = new UnitBuilder();
        builder.addText(BlockType.PARAGRAPH, stripped.text(), range[0], range[1]);
        SourceLocation location = SourceLocation.lines(path, range[0], range[1]);
        SourceUnit unit = state.draft.addUnit(state.context, UnitKind.PARAGRAPH,
                ParserSupport.formatLineLocation(pathText, range[0], range[1]), location, builder);
        state.draft.setLineMap(unit.unitIndex(), stripped.lineMap());
    }

    private void handleCode(String literal, String language, Node node, State state) {
        String code = ParserSupport.normalizeExtracted(literal);
        int end = code.length();
        while (end > 0 && code.charAt(end - 1) == '\n') {
            end--;
        }
        code = code.substring(0, end);
        if (code.isBlank()) {
            return;
        }
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int[] range = lineRange(node);
        int contentStartLine = node instanceof FencedCodeBlock ? range[0] + 1 : range[0];
        UnitBuilder builder = new UnitBuilder();
        builder.addCode(code, language, range[0], range[1]);
        SourceLocation location = SourceLocation.lines(path, range[0], range[1]);
        SourceUnit unit = state.draft.addUnit(state.context, UnitKind.CODE,
                ParserSupport.formatLineLocation(pathText, range[0], range[1]), location, builder);
        state.draft.setLineMap(unit.unitIndex(), LineMap.sequentialLines(code, contentStartLine));
    }

    private void handleTable(TableBlock table, State state) {
        List<List<String>> rows = new ArrayList<>();
        collectTableRows(table, rows);
        if (rows.isEmpty()) {
            return;
        }
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int tableNumber = ++state.tableCounter;
        int[] range = lineRange(table);
        String rendered = ParserSupport.renderTable(rows);
        UnitBuilder builder = new UnitBuilder();
        builder.addTable(rendered, rows, range[0], range[1]);
        SourceLocation location = new SourceLocation(null, null, null, path, null, null, tableNumber,
                null, null, range[0], range[1]);
        String display = (pathText.isEmpty() ? "" : pathText + ParserSupport.TITLE_SEPARATOR)
                + "表 " + tableNumber + ParserSupport.TITLE_SEPARATOR + ParserSupport.lineRangeText(range[0], range[1]);
        state.draft.addUnit(state.context, UnitKind.TABLE, display, location, builder);
    }

    private void collectTableRows(Node node, List<List<String>> rows) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof TableRow tableRow) {
                List<String> cells = new ArrayList<>();
                for (Node cellNode = tableRow.getFirstChild(); cellNode != null; cellNode = cellNode.getNext()) {
                    if (cellNode instanceof TableCell cell) {
                        cells.add(ParserSupport.normalizeCell(inlineText(cell, true)));
                    }
                }
                rows.add(cells);
            } else {
                collectTableRows(child, rows);
            }
        }
    }

    private void handleList(Node listNode, State state) {
        PendingList pending = new PendingList(state);
        processListItems(listNode, state, pending);
        pending.flush();
    }

    private void processListItems(Node listNode, State state, PendingList pending) {
        for (Node child = listNode.getFirstChild(); child != null; child = child.getNext()) {
            state.context.checkDeadline();
            if (!(child instanceof ListItem item)) {
                continue;
            }
            for (Node itemChild = item.getFirstChild(); itemChild != null; itemChild = itemChild.getNext()) {
                if (itemChild instanceof Paragraph || itemChild instanceof Heading) {
                    pending.add(itemChild);
                } else if (itemChild instanceof BulletList || itemChild instanceof OrderedList) {
                    processListItems(itemChild, state, pending);
                } else {
                    pending.flush();
                    processBlock(itemChild, state);
                }
            }
        }
    }

    private void handleHtmlBlock(HtmlBlock html, State state) {
        String literal = ParserSupport.normalizeExtracted(html.getLiteral()).stripTrailing();
        if (literal.isBlank()) {
            return;
        }
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int[] range = lineRange(html);
        UnitBuilder builder = new UnitBuilder();
        builder.addText(BlockType.PLAIN_TEXT, literal, range[0], range[1]);
        SourceLocation location = SourceLocation.lines(path, range[0], range[1]);
        state.draft.addUnit(state.context, UnitKind.BLOCK,
                ParserSupport.formatLineLocation(pathText, range[0], range[1]), location, builder);
    }

    private void handleFallback(Node node, State state) {
        String text = inlineText(node, true).strip();
        if (text.isBlank()) {
            return;
        }
        List<String> path = state.currentPath();
        String pathText = state.currentPathText();
        int[] range = lineRange(node);
        UnitBuilder builder = new UnitBuilder();
        builder.addText(BlockType.PLAIN_TEXT, text, range[0], range[1]);
        SourceLocation location = SourceLocation.lines(path, range[0], range[1]);
        state.draft.addUnit(state.context, UnitKind.BLOCK,
                ParserSupport.formatLineLocation(pathText, range[0], range[1]), location, builder);
    }

    private static String extractLanguage(String info) {
        if (info == null) {
            return null;
        }
        String stripped = info.strip();
        if (stripped.isEmpty()) {
            return null;
        }
        for (int i = 0; i < stripped.length(); i++) {
            if (Character.isWhitespace(stripped.charAt(i))) {
                stripped = stripped.substring(0, i);
                break;
            }
        }
        return stripped.isEmpty() ? null : stripped;
    }

    private static String inlineText(Node parent, boolean block) {
        return inlineContent(parent, block).text();
    }

    private static InlineResult inlineContent(Node parent, boolean block) {
        InlineAccumulator accumulator = new InlineAccumulator(spanLine(parent, 1));
        appendInline(parent, accumulator, block);
        return accumulator.result();
    }

    private static void appendInline(Node parent, InlineAccumulator accumulator, boolean block) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Text text) {
                accumulator.append(text.getLiteral(), spanLine(child, accumulator.currentLine()));
            } else if (child instanceof Code code) {
                accumulator.append(code.getLiteral(), spanLine(child, accumulator.currentLine()));
            } else if (child instanceof HtmlInline html) {
                accumulator.append(html.getLiteral(), spanLine(child, accumulator.currentLine()));
            } else if (child instanceof SoftLineBreak) {
                accumulator.append(" ", accumulator.currentLine());
                accumulator.advanceLine();
            } else if (child instanceof HardLineBreak) {
                int line = accumulator.currentLine();
                if (block) {
                    accumulator.append("\n", line);
                } else {
                    accumulator.append(" ", line);
                    accumulator.advanceLine();
                }
            } else if (child instanceof Link || child instanceof Image) {
                // 仅保留链接/图片的可读标签文字，不传递目标 URL
                appendInline(child, accumulator, block);
            } else {
                appendInline(child, accumulator, block);
            }
        }
    }

    private static int spanLine(Node node, int fallback) {
        List<SourceSpan> spans = node.getSourceSpans();
        if (spans.isEmpty()) {
            return fallback;
        }
        return spans.get(0).getLineIndex() + 1;
    }

    private static StrippedInline stripInline(InlineResult inline) {
        String raw = inline.text();
        int start = 0;
        while (start < raw.length() && Character.isWhitespace(raw.charAt(start))) {
            start++;
        }
        int end = raw.length();
        while (end > start && Character.isWhitespace(raw.charAt(end - 1))) {
            end--;
        }
        if (start >= end) {
            return new StrippedInline("", null);
        }
        String text = raw.substring(start, end);
        LineMap map = inline.lineMap() == null ? null : inline.lineMap().shifted(start, text.length());
        return new StrippedInline(text, map);
    }

    private static int[] lineRange(Node node) {
        List<SourceSpan> spans = node.getSourceSpans();
        if (spans.isEmpty()) {
            return new int[]{1, 1};
        }
        int start = Integer.MAX_VALUE;
        int end = 1;
        for (SourceSpan span : spans) {
            // CommonMark SourceSpan.length 表示该行字符数，行范围仅由 lineIndex（零基）确定
            int line = span.getLineIndex() + 1;
            if (line < start) {
                start = line;
            }
            if (line > end) {
                end = line;
            }
        }
        if (start == Integer.MAX_VALUE) {
            start = 1;
        }
        return new int[]{start, Math.max(start, end)};
    }

    private static final class InlineAccumulator {
        final StringBuilder text = new StringBuilder();
        final List<int[]> transitions = new ArrayList<>();
        int currentLine;

        InlineAccumulator(int initialLine) {
            this.currentLine = initialLine;
        }

        int currentLine() {
            return currentLine;
        }

        void advanceLine() {
            currentLine++;
        }

        void append(String literal, int line) {
            if (literal == null || literal.isEmpty()) {
                return;
            }
            int lineCursor = line;
            int index = 0;
            while (index < literal.length()) {
                mark(text.length(), lineCursor);
                int newline = literal.indexOf('\n', index);
                int end = newline < 0 ? literal.length() : newline + 1;
                text.append(literal, index, end);
                if (newline >= 0) {
                    lineCursor++;
                }
                index = end;
            }
            currentLine = lineCursor;
        }

        void mark(int offset, int line) {
            if (transitions.isEmpty()) {
                transitions.add(new int[]{offset, line});
                return;
            }
            int[] last = transitions.get(transitions.size() - 1);
            if (last[0] == offset) {
                last[1] = line;
                return;
            }
            if (last[1] != line) {
                transitions.add(new int[]{offset, line});
            }
        }

        InlineResult result() {
            String raw = text.toString();
            return new InlineResult(raw, LineMap.fromTransitions(transitions, raw.length()));
        }
    }

    private static final class PendingList {
        private final State state;
        private final List<ListEntry> entries = new ArrayList<>();

        PendingList(State state) {
            this.state = state;
        }

        void add(Node node) {
            StrippedInline stripped = stripInline(inlineContent(node, true));
            if (stripped.text().isEmpty()) {
                return;
            }
            int[] range = lineRange(node);
            entries.add(new ListEntry(stripped.text(), stripped.lineMap(), range[0], range[1]));
        }

        void flush() {
            if (entries.isEmpty()) {
                return;
            }
            List<String> path = state.currentPath();
            String pathText = state.currentPathText();
            UnitBuilder builder = new UnitBuilder();
            List<int[]> transitions = new ArrayList<>();
            int offset = 0;
            int lineStart = Integer.MAX_VALUE;
            int lineEnd = 1;
            for (int i = 0; i < entries.size(); i++) {
                ListEntry entry = entries.get(i);
                if (i > 0) {
                    offset++;
                }
                if (entry.lineMap() != null) {
                    entry.lineMap().appendTransitions(offset, transitions);
                } else {
                    transitions.add(new int[]{offset, entry.lineStart()});
                }
                builder.addText(BlockType.LIST_ITEM, entry.text(), entry.lineStart(), entry.lineEnd());
                offset += entry.text().length();
                lineStart = Math.min(lineStart, entry.lineStart());
                lineEnd = Math.max(lineEnd, entry.lineEnd());
            }
            String unitText = builder.text();
            SourceLocation location = SourceLocation.lines(path, lineStart, lineEnd);
            SourceUnit unit = state.draft.addUnit(state.context, UnitKind.BLOCK,
                    ParserSupport.formatLineLocation(pathText, lineStart, lineEnd), location, builder);
            state.draft.setLineMap(unit.unitIndex(), LineMap.fromTransitions(transitions, unitText.length()));
            entries.clear();
        }
    }

    private static final class State {
        final ParseDraft draft = new ParseDraft();
        final ParseContext context;
        final List<HeadingEntry> headings = new ArrayList<>();
        private List<String> cachedPath;
        private String cachedPathText;
        int tableCounter;

        State(ParseContext context) {
            this.context = context;
        }

        void popHeadings(int level) {
            boolean changed = false;
            while (!headings.isEmpty() && headings.get(headings.size() - 1).level() >= level) {
                headings.remove(headings.size() - 1);
                changed = true;
            }
            if (changed) {
                invalidatePath();
            }
        }

        void pushHeading(HeadingEntry entry) {
            headings.add(entry);
            invalidatePath();
        }

        private void invalidatePath() {
            cachedPath = null;
            cachedPathText = null;
        }

        List<String> currentPath() {
            if (cachedPath == null) {
                List<String> path = new ArrayList<>(headings.size());
                for (HeadingEntry entry : headings) {
                    path.add(entry.title());
                }
                cachedPath = List.copyOf(path);
            }
            return cachedPath;
        }

        String currentPathText() {
            if (cachedPathText == null) {
                cachedPathText = ParserSupport.validateHeadingPath(ParserSupport.joinPath(currentPath()));
            }
            return cachedPathText;
        }
    }

    private record HeadingEntry(int level, String title) {
    }

    private record InlineResult(String text, LineMap lineMap) {
    }

    private record StrippedInline(String text, LineMap lineMap) {
    }

    private record ListEntry(String text, LineMap lineMap, int lineStart, int lineEnd) {
    }
}

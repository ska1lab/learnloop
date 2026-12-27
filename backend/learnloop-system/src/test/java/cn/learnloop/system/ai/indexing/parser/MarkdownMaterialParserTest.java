package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownMaterialParserTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void headingPathDuplicateTitlesAndLineRangesRemainDistinct() {
        String md = "# 课程导论\n\n导论段落。\n\n## 小节\n\n小节内容。\n\n"
                + "# 课程导论\n\n另一段。";
        ParsedMaterial parsed = parser.parse(ParseInput.of("notes.md", md.getBytes(StandardCharsets.UTF_8)));

        assertEquals(MaterialFormat.MARKDOWN, parsed.format());
        assertEquals(6, parsed.units().size());

        SourceUnit heading1 = parsed.units().get(0);
        assertEquals(UnitKind.SECTION, heading1.kind());
        assertEquals("课程导论", heading1.text());
        assertEquals(List.of("课程导论"), heading1.location().headingPath());
        assertEquals(Integer.valueOf(1), heading1.location().lineStart());
        assertEquals("课程导论 · 第 1 行", heading1.displayLocation());
        assertEquals(BlockType.HEADING, heading1.blocks().get(0).type());

        SourceUnit paragraph1 = parsed.units().get(1);
        assertEquals(UnitKind.PARAGRAPH, paragraph1.kind());
        assertEquals("导论段落。", paragraph1.text());
        assertEquals(List.of("课程导论"), paragraph1.location().headingPath());
        assertEquals(Integer.valueOf(3), paragraph1.location().lineStart());
        assertEquals(Integer.valueOf(3), paragraph1.location().lineEnd());
        assertEquals("课程导论 · 第 3 行", paragraph1.displayLocation());

        SourceUnit heading2 = parsed.units().get(2);
        assertEquals(List.of("课程导论", "小节"), heading2.location().headingPath());
        assertEquals("课程导论 › 小节 · 第 5 行", heading2.displayLocation());

        SourceUnit paragraph2 = parsed.units().get(3);
        assertEquals(List.of("课程导论", "小节"), paragraph2.location().headingPath());
        assertEquals(Integer.valueOf(7), paragraph2.location().lineStart());

        SourceUnit heading3 = parsed.units().get(4);
        assertEquals("课程导论", heading3.text());
        assertEquals(List.of("课程导论"), heading3.location().headingPath());
        assertEquals(Integer.valueOf(9), heading3.location().lineStart());
        assertEquals("课程导论 · 第 9 行", heading3.displayLocation());

        SourceUnit paragraph3 = parsed.units().get(5);
        assertEquals(List.of("课程导论"), paragraph3.location().headingPath());
        assertEquals(Integer.valueOf(11), paragraph3.location().lineStart());
        assertEquals("课程导论 · 第 11 行", paragraph3.displayLocation());

        DocumentChunk paragraphChunk = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == 5).findFirst().orElseThrow();
        assertEquals("课程导论", paragraphChunk.contextPrefix());
        assertEquals(Integer.valueOf(11), paragraphChunk.location().lineStart());
        assertEquals("课程导论 · 第 11 行", paragraphChunk.displayLocation());
        assertEquals("另一段。", paragraphChunk.content());
    }

    @Test
    void gfmTableProducesRowsLocationAndChunkRowRange() {
        String md = "# 数据\n\n| 指标 | 数值 |\n| --- | --- |\n| 准确率 | 90% |\n| 召回率 | 80% |";
        ParsedMaterial parsed = parser.parse(ParseInput.of("table.md", md.getBytes(StandardCharsets.UTF_8)));

        assertEquals(2, parsed.units().size());
        SourceUnit table = parsed.units().get(1);
        assertEquals(UnitKind.TABLE, table.kind());
        assertEquals(List.of(List.of("指标", "数值"), List.of("准确率", "90%"), List.of("召回率", "80%")),
                table.blocks().get(0).rows());
        assertEquals("指标 | 数值\n准确率 | 90%\n召回率 | 80%", table.text());
        assertEquals(BlockType.TABLE, table.blocks().get(0).type());
        assertEquals(List.of("数据"), table.location().headingPath());
        assertEquals(Integer.valueOf(1), table.location().tableNumber());
        assertEquals(Integer.valueOf(3), table.location().lineStart());
        assertEquals(Integer.valueOf(6), table.location().lineEnd());
        assertEquals("数据 · 表 1 · 第 3–6 行", table.displayLocation());

        DocumentChunk chunk = parsed.chunks().stream()
                .filter(item -> item.unitIndex() == 1).findFirst().orElseThrow();
        assertEquals("数据 · 表 1 · 第 3–6 行 · 第 1–3 行", chunk.displayLocation());
        assertEquals(Integer.valueOf(1), chunk.location().rowStart());
        assertEquals(Integer.valueOf(3), chunk.location().rowEnd());
        assertEquals("数据", chunk.contextPrefix());
        assertEquals(table.text(), chunk.content());
        assertEquals(3, parsed.preview().units().get(1).blocks().get(0).rows().size());
    }

    @Test
    void fencedCodePreservesLanguageIndentationAndLineRange() {
        String md = "# 代码\n\n```java\n  int a = 1;\n  int b = 2;\n```";
        ParsedMaterial parsed = parser.parse(ParseInput.of("code.md", md.getBytes(StandardCharsets.UTF_8)));

        SourceUnit code = parsed.units().get(1);
        assertEquals(UnitKind.CODE, code.kind());
        assertEquals("  int a = 1;\n  int b = 2;", code.text());
        assertEquals(BlockType.CODE, code.blocks().get(0).type());
        assertEquals("java", code.blocks().get(0).language());
        assertEquals("代码 · 第 3–6 行", code.displayLocation());
        assertEquals(Integer.valueOf(3), code.location().lineStart());
        assertEquals(Integer.valueOf(6), code.location().lineEnd());

        DocumentChunk chunk = parsed.chunks().stream()
                .filter(item -> item.unitIndex() == 1).findFirst().orElseThrow();
        assertEquals(code.text(), chunk.content());
        assertEquals("代码", chunk.contextPrefix());
        assertEquals(Integer.valueOf(4), chunk.location().lineStart());
        assertEquals(Integer.valueOf(5), chunk.location().lineEnd());
        assertEquals("代码 · 第 4–5 行", chunk.displayLocation());
        assertEquals("java", parsed.preview().units().get(1).blocks().get(0).language());
    }

    @Test
    void fencedCodeChunkLineNumbersStartAtContentLineNotFence() {
        String md = "# 代码\n\n```java\nint a = 1;\nint b = 2;\nint c = 3;\n```";
        ParsedMaterial parsed = parser.parse(ParseInput.of("fence.md", md.getBytes(StandardCharsets.UTF_8)));

        DocumentChunk chunk = parsed.chunks().stream()
                .filter(item -> item.unitIndex() == 1).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(4), chunk.location().lineStart());
        assertEquals(Integer.valueOf(6), chunk.location().lineEnd());
        assertEquals("代码 · 第 4–6 行", chunk.displayLocation());
    }

    @Test
    void nestedBlocksInsideListItemsArePreserved() {
        String md = "# 列表\n\n- 项一\n\n  ```java\n  int x = 1;\n  ```\n\n"
                + "  | 列A | 列B |\n  | --- | --- |\n  | 值A | 值B |\n\n"
                + "  > 引用内容\n\n  <div>原始块</div>\n\n- 项二";
        ParsedMaterial parsed = parser.parse(ParseInput.of("nested-list.md", md.getBytes(StandardCharsets.UTF_8)));

        String allText = collectAllText(parsed);
        assertTrue(allText.contains("项一"));
        assertTrue(allText.contains("项二"));
        assertTrue(allText.contains("int x = 1;"));
        assertTrue(allText.contains("列A | 列B"));
        assertTrue(allText.contains("值A | 值B"));
        assertTrue(allText.contains("引用内容"));
        assertTrue(allText.contains("<div>原始块</div>"));

        SourceUnit code = parsed.units().stream()
                .filter(unit -> unit.kind() == UnitKind.CODE).findFirst().orElseThrow();
        assertEquals("int x = 1;", code.text());
        assertEquals(Integer.valueOf(5), code.location().lineStart());
        assertEquals(Integer.valueOf(7), code.location().lineEnd());
        DocumentChunk codeChunk = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == code.unitIndex()).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(6), codeChunk.location().lineStart());
        assertEquals("列表 · 第 6 行", codeChunk.displayLocation());
        assertTrue(parsed.units().stream().anyMatch(unit -> unit.kind() == UnitKind.TABLE
                && unit.text().contains("值A | 值B")));
        assertTrue(parsed.units().stream().anyMatch(unit -> unit.text().contains("引用内容")));
        assertTrue(parsed.units().stream().anyMatch(unit -> unit.text().contains("<div>原始块</div>")));
    }

    @Test
    void softWrappedParagraphChunksMapToSourceLineRanges() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i > 0) {
                body.append('\n');
            }
            body.append("中".repeat(150));
        }
        String md = "# 长段落\n\n" + body;
        ParsedMaterial parsed = parser.parse(ParseInput.of("soft-wrap.md", md.getBytes(StandardCharsets.UTF_8)));

        SourceUnit paragraph = parsed.units().get(1);
        assertEquals(Integer.valueOf(3), paragraph.location().lineStart());
        assertEquals(Integer.valueOf(10), paragraph.location().lineEnd());
        List<DocumentChunk> chunks = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == 1).toList();
        assertTrue(chunks.size() >= 2);
        assertEquals(Integer.valueOf(3), chunks.get(0).location().lineStart());
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(paragraph.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertTrue(chunk.location().lineStart() >= 3 && chunk.location().lineStart() <= 10);
            assertTrue(chunk.location().lineEnd() >= chunk.location().lineStart()
                    && chunk.location().lineEnd() <= 10);
            assertEquals(ParserSupport.formatLineLocation(chunk.location().headingPath(),
                    chunk.location().lineStart(), chunk.location().lineEnd()), chunk.displayLocation());
        }
        assertEquals(Integer.valueOf(10), chunks.get(chunks.size() - 1).location().lineEnd());
        assertTrue(chunks.stream().anyMatch(chunk -> chunk.location().lineStart() > 3));
    }

    @Test
    void singleRowLongMarkdownTableChunksRespectMaxChars() {
        String md = "# 表\n\n| " + "长".repeat(700) + " |\n| --- |";
        ParsedMaterial parsed = parser.parse(ParseInput.of("wide-table.md", md.getBytes(StandardCharsets.UTF_8)));

        SourceUnit table = parsed.units().get(1);
        assertEquals(UnitKind.TABLE, table.kind());
        assertEquals(700, table.text().length());
        List<DocumentChunk> chunks = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == 1).toList();
        assertTrue(chunks.size() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(table.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(1), chunk.location().rowStart());
            assertEquals(Integer.valueOf(1), chunk.location().rowEnd());
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
        }
        assertEquals(table.text().length(), covered);
    }

    @Test
    void formulaTextInMarkdownIsPreserved() {
        String md = "# 公式\n\n公式 E = mc^2 与 x^2 + y^2 = z^2。";
        ParsedMaterial parsed = parser.parse(ParseInput.of("formula.md", md.getBytes(StandardCharsets.UTF_8)));

        SourceUnit paragraph = parsed.units().get(1);
        assertTrue(paragraph.text().contains("E = mc^2"));
        assertTrue(paragraph.text().contains("x^2 + y^2 = z^2"));
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("E = mc^2")));
    }

    @Test
    void indentedCodeIsSupportedWithoutLanguage() {
        String md = "# 缩进\n\n    int x = 1;\n    int y = 2;";
        ParsedMaterial parsed = parser.parse(ParseInput.of("indented.md", md.getBytes(StandardCharsets.UTF_8)));

        SourceUnit code = parsed.units().get(1);
        assertEquals(UnitKind.CODE, code.kind());
        assertEquals(BlockType.CODE, code.blocks().get(0).type());
        assertEquals(null, code.blocks().get(0).language());
        assertTrue(code.text().contains("int x = 1;"));
        assertTrue(code.text().contains("int y = 2;"));
    }

    @Test
    void rawHtmlStaysLiteralAndLinkImageDestinationsAreNotExposed() {
        String md = "# 安全\n\n<script>alert(\"xss\")</script>\n\n"
                + "段落含 <b>粗体</b> 与 [链接](https://evil.example/path) 和 ![图](https://evil.example/img.png)。\n\n"
                + "[外部](javascript:alert(1))";
        ParsedMaterial parsed = parser.parse(ParseInput.of("xss.md", md.getBytes(StandardCharsets.UTF_8)));

        assertEquals(4, parsed.units().size());
        SourceUnit htmlBlock = parsed.units().get(1);
        assertEquals(UnitKind.BLOCK, htmlBlock.kind());
        assertEquals(BlockType.PLAIN_TEXT, htmlBlock.blocks().get(0).type());
        assertEquals("<script>alert(\"xss\")</script>", htmlBlock.text());
        assertEquals("安全 · 第 3 行", htmlBlock.displayLocation());

        SourceUnit paragraph = parsed.units().get(2);
        assertEquals("段落含 <b>粗体</b> 与 链接 和 图。", paragraph.text());
        assertEquals("外部", parsed.units().get(3).text());

        String allText = collectAllText(parsed);
        assertFalse(allText.contains("https://"));
        assertFalse(allText.contains("evil.example"));
        assertFalse(allText.contains("javascript:"));
        assertFalse(allText.contains("alert(1)"));
        assertTrue(allText.contains("<script>alert(\"xss\")</script>"));
        assertTrue(allText.contains("<b>粗体</b>"));

        Set<String> allowedTypes = Arrays.stream(BlockType.values()).map(Enum::name).collect(Collectors.toSet());
        assertEquals(Set.of("HEADING", "PARAGRAPH", "TABLE", "CODE", "LIST_ITEM", "PLAIN_TEXT"), allowedTypes);
        for (SourceUnit unit : parsed.units()) {
            for (ContentBlock block : unit.blocks()) {
                assertTrue(allowedTypes.contains(block.type().name()));
            }
        }
        for (DocumentChunk chunk : parsed.chunks()) {
            SourceUnit unit = parsed.units().get(chunk.unitIndex());
            assertEquals(unit.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertFalse(chunk.content().contains("evil.example"));
        }
        assertPreviewHasNoHtmlFields();
        assertEquals("安全", parsed.chunks().stream().filter(item -> item.unitIndex() == 1)
                .findFirst().orElseThrow().contextPrefix());
    }

    @Test
    void listItemsAndBlockquoteBecomeSafeBlocks() {
        String md = "# 列表\n\n- 第一项\n- 第二项\n\n> 引用第一行\n> 引用第二行";
        ParsedMaterial parsed = parser.parse(ParseInput.of("blocks.md", md.getBytes(StandardCharsets.UTF_8)));

        assertEquals(3, parsed.units().size());
        SourceUnit list = parsed.units().get(1);
        assertEquals(UnitKind.BLOCK, list.kind());
        assertEquals("第一项\n第二项", list.text());
        assertEquals(2, list.blocks().size());
        assertEquals(BlockType.LIST_ITEM, list.blocks().get(0).type());
        assertEquals(BlockType.LIST_ITEM, list.blocks().get(1).type());
        assertEquals("列表 · 第 3–4 行", list.displayLocation());
        assertEquals(Integer.valueOf(3), list.location().lineStart());
        assertEquals(Integer.valueOf(4), list.location().lineEnd());

        SourceUnit quote = parsed.units().get(2);
        assertEquals(UnitKind.PARAGRAPH, quote.kind());
        assertEquals("引用第一行 引用第二行", quote.text());
        assertEquals("列表 · 第 6–7 行", quote.displayLocation());
    }

    @Test
    void longMarkdownParagraphChunksStayInsideUnitWithHeadingContext() {
        String md = "# 长文\n\n" + ("中".repeat(249) + "。").repeat(4);
        ParsedMaterial parsed = parser.parse(ParseInput.of("long.md", md.getBytes(StandardCharsets.UTF_8)));

        assertEquals(2, parsed.units().size());
        long paragraphChunks = parsed.chunks().stream().filter(item -> item.unitIndex() == 1).count();
        assertTrue(paragraphChunks >= 2);
        for (DocumentChunk chunk : parsed.chunks()) {
            if (chunk.unitIndex() == 1) {
                assertEquals("长文", chunk.contextPrefix());
                assertEquals(Integer.valueOf(3), chunk.location().lineStart());
                assertEquals(Integer.valueOf(3), chunk.location().lineEnd());
                assertEquals("长文 · 第 3 行", chunk.displayLocation());
                assertTrue(chunk.content().length() <= 600);
                assertEquals(parsed.units().get(1).text().substring(chunk.startOffset(), chunk.endOffset()),
                        chunk.content());
            }
        }
    }

    @Test
    void invalidEncodingAndBlankMarkdownFailExplicitly() {
        MaterialParseException invalid = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("bad.md", new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF})));
        assertEquals(ParseFailureCode.DECODE_FAILED, invalid.failureCode());

        MaterialParseException blank = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("blank.md", " \n\n".getBytes(StandardCharsets.UTF_8))));
        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, blank.failureCode());

        MaterialParseException empty = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("empty.md", new byte[0])));
        assertEquals(ParseFailureCode.EMPTY_INPUT, empty.failureCode());
    }

    @Test
    void markdownExtensionAliasIsAccepted() {
        ParsedMaterial parsed = parser.parse(ParseInput.of("readme.markdown",
                "# 标题".getBytes(StandardCharsets.UTF_8)));

        assertEquals(MaterialFormat.MARKDOWN, parsed.format());
        assertEquals("标题", parsed.units().get(0).text());
    }

    private static String collectAllText(ParsedMaterial parsed) {
        StringBuilder all = new StringBuilder();
        for (SourceUnit unit : parsed.units()) {
            all.append(unit.displayLocation()).append('\n').append(unit.text()).append('\n');
            for (ContentBlock block : unit.blocks()) {
                all.append(block.text()).append('\n');
                for (List<String> row : block.rows()) {
                    all.append(String.join("|", row)).append('\n');
                }
            }
        }
        for (DocumentChunk chunk : parsed.chunks()) {
            all.append(chunk.content()).append('\n').append(chunk.contextPrefix()).append('\n')
                    .append(chunk.displayLocation()).append('\n');
        }
        for (PreviewUnit unit : parsed.preview().units()) {
            all.append(unit.displayLocation()).append('\n');
            for (PreviewBlock block : unit.blocks()) {
                all.append(block.text()).append('\n');
                for (List<String> row : block.rows()) {
                    all.append(String.join("|", row)).append('\n');
                }
            }
        }
        return all.toString();
    }

    private static void assertPreviewHasNoHtmlFields() {
        List<Class<?>> types = new ArrayList<>(List.of(PreviewBlock.class, PreviewUnit.class,
                PreviewDocument.class, ParsedMaterial.class));
        for (Class<?> type : types) {
            for (RecordComponent component : type.getRecordComponents()) {
                String name = component.getName().toLowerCase();
                assertFalse(name.contains("html"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("url"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("script"), type.getSimpleName() + "." + name);
            }
        }
    }
}

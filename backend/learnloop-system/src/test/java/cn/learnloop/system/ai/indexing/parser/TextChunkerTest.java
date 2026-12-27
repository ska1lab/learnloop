package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest {

    @Test
    void singleShortMultilineUnitProducesExactChunkWithLineLocation() {
        String text = "第一行\n第二行\n第三行";
        SourceLocation location = SourceLocation.lines(List.of("标题"), 10, 12);
        SourceUnit unit = new SourceUnit(0, UnitKind.PARAGRAPH,
                ParserSupport.formatLineLocation(location.headingPath(), 10, 12),
                location, text, List.of(ContentBlock.text(BlockType.PARAGRAPH, text, 0, text.length(), 10, 12)));

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(1, chunks.size());
        DocumentChunk chunk = chunks.get(0);
        assertEquals(0, chunk.chunkIndex());
        assertEquals(0, chunk.unitIndex());
        assertEquals(text, chunk.content());
        assertEquals(0, chunk.startOffset());
        assertEquals(text.length(), chunk.endOffset());
        assertEquals("标题", chunk.contextPrefix());
        assertEquals(location, chunk.location());
        assertEquals("标题 · 第 10–12 行", chunk.displayLocation());
    }

    @Test
    void longChineseParagraphSplitsWithinBoundsWithOverlapAndFullCoverage() {
        String text = ("中".repeat(249) + "。").repeat(4);
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(2, chunks.size());
        DocumentChunk first = chunks.get(0);
        DocumentChunk second = chunks.get(1);
        assertEquals(0, first.startOffset());
        assertEquals(500, first.endOffset());
        assertEquals(420, second.startOffset());
        assertEquals(1000, second.endOffset());
        assertEquals(80, first.endOffset() - second.startOffset());
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertFalse(chunk.content().isBlank());
            assertEquals("标题", chunk.contextPrefix());
        }
    }

    @Test
    void surrogatePairsAreNeverSplit() {
        String text = "😀".repeat(400);
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertTrue(chunks.size() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(0, chunk.startOffset() % 2);
            assertEquals(0, chunk.endOffset() % 2);
            assertTrue(isWellFormedUtf16(chunk.content()));
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
        }
        assertEquals(text.length(), covered);
        assertEquals(0, chunks.get(0).startOffset());
        assertEquals(520, chunks.get(1).startOffset());
    }

    @Test
    void shortTrailingRangeMergesIntoPreviousChunkWhenItFits() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            builder.append("中".repeat(99)).append('。');
        }
        builder.append("尾".repeat(19)).append('。');
        String text = builder.toString();
        assertEquals(1020, text.length());
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(2, chunks.size());
        assertEquals(0, chunks.get(0).startOffset());
        assertEquals(500, chunks.get(0).endOffset());
        assertEquals(420, chunks.get(1).startOffset());
        assertEquals(1020, chunks.get(1).endOffset());
        assertEquals(600, chunks.get(1).content().length());
        assertTrue(chunks.get(1).content().endsWith("尾".repeat(19) + "。"));
        assertEquals(text.substring(420, 1020), chunks.get(1).content());
    }

    @Test
    void chunksNeverMergeAcrossUnits() {
        SourceUnit first = paragraphUnit(0, "甲 · 段 1", List.of("甲"), "甲单位内容。");
        SourceUnit second = paragraphUnit(1, "乙 · 段 1", List.of("乙"), "乙单位内容。");

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(first, second), context(ParseLimits.defaults()));

        assertEquals(2, chunks.size());
        assertEquals(0, chunks.get(0).unitIndex());
        assertEquals("甲单位内容。", chunks.get(0).content());
        assertEquals("甲", chunks.get(0).contextPrefix());
        assertEquals(1, chunks.get(1).unitIndex());
        assertEquals("乙单位内容。", chunks.get(1).content());
        assertEquals(0, chunks.get(1).startOffset());
        assertEquals("乙", chunks.get(1).contextPrefix());
        assertEquals(1, chunks.get(1).chunkIndex());
    }

    @Test
    void longTableSplitsByRowGroupsWithHeaderContextAndContiguousRowRanges() {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("指标", "数值"));
        for (int i = 1; i <= 30; i++) {
            rows.add(List.of("第" + i + "项说明内容较长用于分块测试", "数值" + i + "说明"));
        }
        SourceUnit unit = tableUnit(0, "第一章 · 表 1", List.of("第一章"), 1, rows);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertTrue(chunks.size() >= 2);
        String header = "指标 | 数值";
        String text = unit.text();
        int expectedNextRow = 1;
        int lastRowEnd = 0;
        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunk chunk = chunks.get(i);
            assertEquals(0, chunk.unitIndex());
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(1), chunk.location().tableNumber());
            assertEquals(expectedNextRow, chunk.location().rowStart());
            assertTrue(chunk.location().rowEnd() >= chunk.location().rowStart());
            assertTrue(chunk.location().rowEnd() <= rows.size());
            assertTrue(chunk.displayLocation().startsWith("第一章 · 表 1 · 第 "));
            assertTrue(chunk.displayLocation().endsWith(" 行"));
            if (i == 0) {
                assertEquals("第一章", chunk.contextPrefix());
                assertTrue(chunk.content().startsWith(header));
                assertEquals(1, chunk.location().rowStart());
            } else {
                assertEquals("第一章\n" + header, chunk.contextPrefix());
            }
            expectedNextRow = chunk.location().rowEnd() + 1;
            lastRowEnd = chunk.location().rowEnd();
        }
        assertEquals(rows.size() + 1, expectedNextRow);
        assertEquals(rows.size(), lastRowEnd);
        assertTrue(text.endsWith("第30项说明内容较长用于分块测试 | 数值30说明"));
        for (List<String> row : rows) {
            assertTrue(text.contains(String.join(" | ", row)));
        }
    }

    @Test
    void oversizedTableRowFallsBackToSegmentationWithHeaderContext() {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("指标", "数值"));
        rows.add(List.of("超" + "长".repeat(1500) + "行", "值"));
        SourceUnit unit = tableUnit(3, "第一章 · 表 1", List.of("第一章"), 1, rows);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(4, chunks.size());
        DocumentChunk headerChunk = chunks.get(0);
        assertEquals("指标 | 数值", headerChunk.content());
        assertEquals("第一章", headerChunk.contextPrefix());
        assertEquals(Integer.valueOf(1), headerChunk.location().rowStart());
        assertEquals(Integer.valueOf(1), headerChunk.location().rowEnd());

        String text = unit.text();
        int rowStart = text.indexOf("超");
        int rowEnd = text.length();
        int coveredUntil = rowStart;
        for (int i = 1; i < chunks.size(); i++) {
            DocumentChunk chunk = chunks.get(i);
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(2), chunk.location().rowStart());
            assertEquals(Integer.valueOf(2), chunk.location().rowEnd());
            assertEquals("第一章\n指标 | 数值", chunk.contextPrefix());
            assertTrue(chunk.startOffset() >= rowStart);
            assertTrue(chunk.endOffset() <= rowEnd);
            assertTrue(chunk.startOffset() <= coveredUntil);
            coveredUntil = Math.max(coveredUntil, chunk.endOffset());
        }
        assertEquals(rowEnd, coveredUntil);
    }

    @Test
    void singleChunkTableKeepsRowsAndAppendsRowRangeDisplay() {
        List<List<String>> rows = List.of(List.of("A", "B"), List.of("1", "2"));
        SourceUnit unit = tableUnit(0, "路径 · 表 1", List.of("路径"), 1, rows);

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(1, chunks.size());
        DocumentChunk chunk = chunks.get(0);
        assertEquals("A | B\n1 | 2", chunk.content());
        assertEquals("路径 · 表 1 · 第 1–2 行", chunk.displayLocation());
        assertEquals(Integer.valueOf(1), chunk.location().rowStart());
        assertEquals(Integer.valueOf(2), chunk.location().rowEnd());
        assertEquals("路径", chunk.contextPrefix());
    }

    @Test
    void codeUnitPrefersLineBoundariesAndPreservesOffsets() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append("int value").append(i).append(" = 1234567890;");
        }
        String text = builder.toString();
        assertTrue(text.length() > 600);
        UnitBuilder unitBuilder = new UnitBuilder();
        unitBuilder.addCode(text, "java", 1, 30);
        SourceLocation location = SourceLocation.lines(List.of("代码"), 1, 30);
        SourceUnit unit = new SourceUnit(0, UnitKind.CODE,
                ParserSupport.formatLineLocation(location.headingPath(), 1, 30), location,
                unitBuilder.text(), unitBuilder.blocks());

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertTrue(chunks.size() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
        }
        assertEquals(text.length(), covered);
        assertTrue(chunks.get(0).content().endsWith("\n"));
        assertEquals("代码", chunks.get(0).contextPrefix());
    }

    @Test
    void singleRowLongTableIsSplitWithinMaxCharsAndKeepsRowLocation() {
        List<List<String>> rows = List.of(List.of("长".repeat(700)));
        SourceUnit unit = tableUnit(0, "路径 · 表 1", List.of("路径"), 1, rows);
        String text = unit.text();
        assertEquals(700, text.length());

        List<DocumentChunk> chunks = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertTrue(chunks.size() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(1), chunk.location().rowStart());
            assertEquals(Integer.valueOf(1), chunk.location().rowEnd());
            assertEquals("路径 · 表 1 · 第 1 行", chunk.displayLocation());
            assertEquals("路径", chunk.contextPrefix());
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
        }
        assertEquals(text.length(), covered);
    }

    @Test
    void combiningMarksAndZwjSequencesStayBoundedAndCodePointSafe() {
        String combining = "a" + "\u0301".repeat(5000);
        SourceUnit combiningUnit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), combining);
        List<DocumentChunk> combiningChunks = TextChunker.chunk(List.of(combiningUnit),
                context(ParseLimits.defaults()));
        assertCoveredWithinBounds(combining, combiningChunks, true);

        String zwjCluster = "\uD83D\uDC69\u200D\uD83D\uDD2C";
        String zwj = zwjCluster.repeat(1000);
        SourceUnit zwjUnit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), zwj);
        List<DocumentChunk> zwjChunks = TextChunker.chunk(List.of(zwjUnit),
                context(ParseLimits.defaults()));
        assertCoveredWithinBounds(zwj, zwjChunks, true);
    }

    @Test
    void veryLongCombiningSequenceCompletesWithinBudget() {
        String text = "a" + "\u0301".repeat(1_999_999);
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);

        List<DocumentChunk> chunks = assertTimeout(Duration.ofSeconds(5),
                () -> TextChunker.chunk(List.of(unit), context(ParseLimits.defaults())));

        assertCoveredWithinBounds(text, chunks, false);
        assertTrue(chunks.size() <= 5000);
    }

    @Test
    void combiningSequenceTimeoutIsEnforcedDuringHardSplit() {
        String text = "a" + "\u0301".repeat(100_000);
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);
        AtomicInteger calls = new AtomicInteger();
        ParseContext context = new ParseContext(ParseLimits.builder().maxParseMillis(1).build(),
                () -> calls.getAndIncrement() <= 2 ? 0L : 2_000_000L);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> TextChunker.chunk(List.of(unit), context));

        assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
        assertTrue(calls.get() > 2);
    }

    @Test
    void maxChunksLimitFailsInsteadOfTruncating() {
        String text = "中".repeat(1000);
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);
        ParseLimits limits = ParseLimits.builder().maxChunks(1).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> TextChunker.chunk(List.of(unit), context(limits)));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
    }

    @Test
    void timeoutDuringChunkingFails() {
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), "中".repeat(1000));
        AtomicInteger calls = new AtomicInteger();
        ParseContext context = new ParseContext(ParseLimits.builder().maxParseMillis(1).build(),
                () -> calls.getAndIncrement() == 0 ? 0L : 2_000_000L);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> TextChunker.chunk(List.of(unit), context));

        assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
    }

    @Test
    void chunkingIsDeterministic() {
        String text = ("中".repeat(249) + "。").repeat(4) + "文末短句。";
        SourceUnit unit = paragraphUnit(0, "标题 · 段 1", List.of("标题"), text);

        List<DocumentChunk> first = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));
        List<DocumentChunk> second = TextChunker.chunk(List.of(unit), context(ParseLimits.defaults()));

        assertEquals(first, second);
    }

    private static void assertCoveredWithinBounds(String text, List<DocumentChunk> chunks,
                                                  boolean requireWellFormedUtf16) {
        assertTrue(chunks.size() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : chunks) {
            assertTrue(chunk.content().length() <= 600);
            assertEquals(text.substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            if (requireWellFormedUtf16) {
                assertTrue(isWellFormedUtf16(chunk.content()));
            }
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
        }
        assertEquals(text.length(), covered);
        assertEquals(0, chunks.get(0).startOffset());
        assertEquals(text.length(), chunks.get(chunks.size() - 1).endOffset());
    }

    private static ParseContext context(ParseLimits limits) {
        return new ParseContext(limits, System::nanoTime);
    }

    private static SourceUnit paragraphUnit(int index, String display, List<String> path, String text) {
        SourceLocation location = SourceLocation.paragraph(path, index + 1);
        UnitBuilder builder = new UnitBuilder();
        builder.addText(BlockType.PARAGRAPH, text, null, null);
        return new SourceUnit(index, UnitKind.PARAGRAPH, display, location, builder.text(), builder.blocks());
    }

    private static SourceUnit tableUnit(int index, String display, List<String> path, int tableNumber,
                                        List<List<String>> rows) {
        SourceLocation location = SourceLocation.table(path, tableNumber, 1, rows.size());
        UnitBuilder builder = new UnitBuilder();
        builder.addTable(ParserSupport.renderTable(rows), rows, null, null);
        return new SourceUnit(index, UnitKind.TABLE, display, location, builder.text(), builder.blocks());
    }

    private static boolean isWellFormedUtf16(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(i + 1))) {
                    return false;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
        }
        return true;
    }
}

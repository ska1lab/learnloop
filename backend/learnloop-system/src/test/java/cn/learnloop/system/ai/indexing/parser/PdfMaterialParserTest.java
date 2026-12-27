package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfMaterialParserTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void mixedPagesKeepOriginalPageNumbersCoverageAndWarning() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("Page one alpha", "", "Page three gamma");

        ParsedMaterial parsed = parser.parse(ParseInput.of("lecture.pdf", pdf));

        assertEquals(MaterialFormat.PDF, parsed.format());
        assertEquals(3, parsed.units().size());
        for (int i = 0; i < 3; i++) {
            SourceUnit unit = parsed.units().get(i);
            assertEquals(i, unit.unitIndex());
            assertEquals(UnitKind.PAGE, unit.kind());
            assertEquals(Integer.valueOf(i + 1), unit.location().pageNumber());
            assertEquals("第 " + (i + 1) + " 页", unit.displayLocation());
        }
        SourceUnit first = parsed.units().get(0);
        assertTrue(first.text().contains("Page one alpha"));
        assertEquals(1, first.blocks().size());
        assertEquals(BlockType.PLAIN_TEXT, first.blocks().get(0).type());
        assertEquals(0, first.blocks().get(0).startOffset());
        assertEquals(first.text().length(), first.blocks().get(0).endOffset());

        SourceUnit blank = parsed.units().get(1);
        assertEquals("", blank.text());
        assertTrue(blank.blocks().isEmpty());

        assertTrue(parsed.units().get(2).text().contains("Page three gamma"));

        CoverageReport coverage = parsed.coverage();
        assertEquals(Integer.valueOf(3), coverage.totalPages());
        assertEquals(Integer.valueOf(2), coverage.pagesWithText());
        assertEquals(List.of(2), coverage.emptyPages());
        assertTrue(coverage.partialPdf());
        assertEquals(1, parsed.warnings().size());
        assertEquals(ParseWarningCode.PDF_PARTIAL_TEXT_COVERAGE, parsed.warnings().get(0).code());

        assertEquals(DetectionStatus.NOT_APPLICABLE, parsed.officeSignals().detectionStatus());
        assertEquals(0, parsed.officeSignals().hiddenSlideCount());

        PreviewDocument preview = parsed.preview();
        assertEquals(MaterialFormat.PDF, preview.format());
        assertEquals(3, preview.units().size());
        assertEquals(1, preview.units().get(1).unitIndex());
        assertTrue(preview.units().get(1).blocks().isEmpty());
        assertEquals(coverage, preview.coverage());
        assertEquals(parsed.warnings(), preview.warnings());

        assertTrue(parsed.chunks().stream().noneMatch(chunk -> chunk.unitIndex() == 1));
        for (DocumentChunk chunk : parsed.chunks()) {
            SourceUnit unit = parsed.units().get(chunk.unitIndex());
            assertEquals(unit.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(chunk.unitIndex() + 1), chunk.location().pageNumber());
            assertEquals("第 " + (chunk.unitIndex() + 1) + " 页", chunk.displayLocation());
            assertFalse(chunk.content().isBlank());
        }
    }

    @Test
    void allBlankPdfFailsWithNoExtractableText() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("", "");

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("scan.pdf", pdf)));

        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, ex.failureCode());
    }

    @Test
    void singleBlankPageFails() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("");

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("blank.pdf", pdf)));

        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, ex.failureCode());
    }

    @Test
    void encryptedPdfFails() throws Exception {
        byte[] pdf = MaterialFixtures.encryptedPdf("hidden content");

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("protected.pdf", pdf)));

        assertEquals(ParseFailureCode.ENCRYPTED, ex.failureCode());
        assertFalse(ex.getMessage().contains("hidden"));
    }

    @Test
    void corruptPdfFails() {
        byte[] garbage = "%PDF-1.7\nthis is not a real pdf body".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("broken.pdf", garbage)));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void pdfTimeoutWithInjectedClockFails() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("Page one");
        AtomicInteger calls = new AtomicInteger();
        MaterialDocumentParser timedParser = new MaterialDocumentParser(
                () -> calls.getAndIncrement() == 0 ? 0L : 2_000_000L);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> timedParser.parse(ParseInput.of("slow.pdf", pdf),
                        ParseLimits.builder().maxParseMillis(1).build()));

        assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
    }

    @Test
    void formulaTextInPdfIsPreserved() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("Formula E = mc^2 and a^2 + b^2 = c^2.");

        ParsedMaterial parsed = parser.parse(ParseInput.of("formula.pdf", pdf));

        assertTrue(parsed.units().get(0).text().contains("E = mc^2"));
        assertTrue(parsed.units().get(0).text().contains("a^2 + b^2 = c^2"));
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("E = mc^2")));
    }

    @Test
    void formatMismatchFailsBeforeParsing() {
        byte[] bytes = "plain text pretending to be pdf".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("fake.pdf", bytes)));

        assertEquals(ParseFailureCode.FORMAT_MISMATCH, ex.failureCode());
    }

    @Test
    void pageLimitCountsPhysicalPages() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("one", "two");
        ParseLimits limits = ParseLimits.builder().maxPdfPages(1).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("long.pdf", pdf), limits));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
    }

    @Test
    void pdfSizeLimitAppliesBeforeParsing() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("one");
        ParseLimits limits = ParseLimits.builder().maxPdfBytes(10).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("big.pdf", pdf), limits));

        assertEquals(ParseFailureCode.FILE_TOO_LARGE, ex.failureCode());
    }

    @Test
    void extractedCharLimitFailsInsteadOfTruncating() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("This page has more than ten characters.");
        ParseLimits limits = ParseLimits.builder().maxExtractedChars(10).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chars.pdf", pdf), limits));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
    }

    @Test
    void longPageTextChunksStayInsidePageUnitAndKeepExactOffsets() throws Exception {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            if (i > 0) {
                text.append(' ');
            }
            text.append("Sentence number ").append(i).append(" fills the page with enough words.");
        }
        byte[] pdf = MaterialFixtures.pdfWithPages(text.toString());

        ParsedMaterial parsed = parser.parse(ParseInput.of("long.pdf", pdf));

        assertEquals(1, parsed.units().size());
        SourceUnit unit = parsed.units().get(0);
        assertTrue(unit.text().length() > ParseLimits.ChunkLimits.defaults().maxChars());
        assertEquals(ParseLimits.ChunkLimits.defaults().overlapChars() > 0, true);
        assertTrue(parsed.chunks().size() >= 2);
        int coveredUntil = 0;
        for (int i = 0; i < parsed.chunks().size(); i++) {
            DocumentChunk chunk = parsed.chunks().get(i);
            assertEquals(i, chunk.chunkIndex());
            assertEquals(0, chunk.unitIndex());
            assertTrue(chunk.content().length() <= ParseLimits.ChunkLimits.defaults().maxChars());
            assertEquals(unit.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(1), chunk.location().pageNumber());
            assertEquals("第 1 页", chunk.displayLocation());
            assertTrue(chunk.startOffset() <= coveredUntil);
            coveredUntil = Math.max(coveredUntil, chunk.endOffset());
        }
        assertEquals(unit.text().length(), coveredUntil);
        assertEquals(0, parsed.chunks().get(0).startOffset());
    }

    @Test
    void previewKeepsOriginalPageOrderAndEmptyPageUnit() throws Exception {
        byte[] pdf = MaterialFixtures.pdfWithPages("", "Second page text");

        ParsedMaterial parsed = parser.parse(ParseInput.of("preview.pdf", pdf));

        assertEquals(2, parsed.preview().units().size());
        assertEquals(0, parsed.preview().units().get(0).unitIndex());
        assertEquals(1, parsed.preview().units().get(1).unitIndex());
        assertEquals("第 2 页", parsed.preview().units().get(1).displayLocation());
        assertTrue(parsed.preview().units().get(1).blocks().stream()
                .anyMatch(block -> block.text().contains("Second page text")));
        assertEquals(List.of(1), parsed.coverage().emptyPages());
        assertNotNull(parsed.preview().coverage());
    }
}

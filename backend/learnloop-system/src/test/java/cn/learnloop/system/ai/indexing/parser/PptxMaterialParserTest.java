package cn.learnloop.system.ai.indexing.parser;

import org.apache.poi.xslf.usermodel.SlideLayout;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFNotes;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFSlideLayout;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PptxMaterialParserTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void slidesKeepOriginalOrderNumberingTitleAndBlankSlideStructure() throws Exception {
        byte[] pptx = pptx(ppt -> {
            XSLFSlideLayout layout = ppt.getSlideMasters().get(0).getLayout(SlideLayout.TITLE_ONLY);
            XSLFSlide titled = ppt.createSlide(layout);
            titled.getPlaceholder(0).setText("课程介绍");
            XSLFTextBox body = titled.createTextBox();
            body.setText("正文内容");
            ppt.createSlide();
            XSLFSlide third = ppt.createSlide();
            third.createTextBox().setText("第三页正文");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("deck.pptx", pptx));

        assertEquals(MaterialFormat.PPTX, parsed.format());
        assertEquals(3, parsed.units().size());

        SourceUnit first = parsed.units().get(0);
        assertEquals(UnitKind.SLIDE, first.kind());
        assertEquals(Integer.valueOf(1), first.location().slideNumber());
        assertEquals("课程介绍", first.location().slideTitle());
        assertEquals("第 1 张 · 课程介绍", first.displayLocation());
        assertTrue(first.text().contains("课程介绍"));
        assertTrue(first.text().contains("正文内容"));
        assertTrue(first.blocks().stream().allMatch(block -> block.type() == BlockType.PARAGRAPH));

        SourceUnit second = parsed.units().get(1);
        assertEquals(Integer.valueOf(2), second.location().slideNumber());
        assertNull(second.location().slideTitle());
        assertEquals("第 2 张", second.displayLocation());
        assertEquals("", second.text());
        assertTrue(second.blocks().isEmpty());

        SourceUnit third = parsed.units().get(2);
        assertEquals(Integer.valueOf(3), third.location().slideNumber());
        assertEquals("第 3 张", third.displayLocation());
        assertEquals("第三页正文", third.text());

        assertEquals(DetectionStatus.CLEAN, parsed.officeSignals().detectionStatus());
        assertEquals(0, parsed.officeSignals().hiddenSlideCount());
        assertEquals(0, parsed.officeSignals().slidesWithNotesCount());
        assertTrue(parsed.warnings().isEmpty());

        assertTrue(parsed.chunks().stream().noneMatch(chunk -> chunk.unitIndex() == 1));
        DocumentChunk firstChunk = parsed.chunks().stream().filter(chunk -> chunk.unitIndex() == 0)
                .findFirst().orElseThrow();
        assertEquals("课程介绍", firstChunk.contextPrefix());
        assertEquals(Integer.valueOf(1), firstChunk.location().slideNumber());
        assertEquals("第 1 张 · 课程介绍", firstChunk.displayLocation());
        DocumentChunk thirdChunk = parsed.chunks().stream().filter(chunk -> chunk.unitIndex() == 2)
                .findFirst().orElseThrow();
        assertEquals("", thirdChunk.contextPrefix());
        assertEquals(Integer.valueOf(3), thirdChunk.location().slideNumber());
        assertEquals("第 3 张", thirdChunk.displayLocation());
        assertEquals("第三页正文", thirdChunk.content());

        assertEquals(3, parsed.preview().units().size());
        assertTrue(parsed.preview().units().get(1).blocks().isEmpty());
    }

    @Test
    void hiddenSlidesAreExcludedWithSignalsWhileVisibleNumberingIsPreserved() throws Exception {
        byte[] pptx = pptx(ppt -> {
            ppt.createSlide().createTextBox().setText("第一张可见");
            XSLFSlide hidden = ppt.createSlide();
            hidden.createTextBox().setText("隐藏页机密");
            hidden.setHidden(true);
            ppt.createSlide().createTextBox().setText("第三张可见");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("hidden.pptx", pptx));

        assertEquals(2, parsed.units().size());
        assertEquals(Integer.valueOf(1), parsed.units().get(0).location().slideNumber());
        assertEquals(Integer.valueOf(3), parsed.units().get(1).location().slideNumber());
        assertEquals("第 3 张", parsed.units().get(1).displayLocation());
        assertEquals("第三张可见", parsed.units().get(1).text());

        String allText = unitsAndChunksText(parsed);
        assertFalse(allText.contains("隐藏页机密"));

        OfficeSignals signals = parsed.officeSignals();
        assertEquals(1, signals.hiddenSlideCount());
        assertEquals(0, signals.slidesWithNotesCount());
        assertEquals(DetectionStatus.HIDDEN_CONTENT_EXCLUDED, signals.detectionStatus());
        assertEquals(List.of(ParseWarningCode.PPTX_HIDDEN_SLIDES_EXCLUDED),
                parsed.warnings().stream().map(ParseWarning::code).toList());
        assertEquals(2, parsed.preview().units().size());
    }

    @Test
    void speakerNotesAreExcludedAndReported() throws Exception {
        byte[] pptx = pptx(ppt -> {
            XSLFSlide slide = ppt.createSlide();
            slide.createTextBox().setText("幻灯片正文");
            XSLFNotes notes = ppt.getNotesSlide(slide);
            XSLFTextBox noteBox = notes.createTextBox();
            noteBox.setText("演讲者备注秘密");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("notes.pptx", pptx));

        assertEquals(1, parsed.units().size());
        assertEquals("幻灯片正文", parsed.units().get(0).text());
        String allText = unitsAndChunksText(parsed);
        assertFalse(allText.contains("演讲者备注秘密"));
        assertEquals(0, parsed.officeSignals().hiddenSlideCount());
        assertEquals(1, parsed.officeSignals().slidesWithNotesCount());
        assertEquals(DetectionStatus.HIDDEN_CONTENT_EXCLUDED, parsed.officeSignals().detectionStatus());
        assertEquals(List.of(ParseWarningCode.PPTX_NOTES_EXCLUDED),
                parsed.warnings().stream().map(ParseWarning::code).toList());
    }

    @Test
    void groupedShapesAndTablesAreExtractedWithStructuredBlocks() throws Exception {
        byte[] pptx = pptx(ppt -> {
            XSLFSlide slide = ppt.createSlide();
            XSLFGroupShape group = slide.createGroup();
            XSLFTextBox groupBox = group.createTextBox();
            groupBox.setText("组内文字");
            XSLFTable table = slide.createTable(2, 2);
            table.getCell(0, 0).setText("列一");
            table.getCell(0, 1).setText("列二");
            table.getCell(1, 0).setText("值一");
            table.getCell(1, 1).setText("值二");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("shapes.pptx", pptx));

        assertEquals(1, parsed.units().size());
        SourceUnit slide = parsed.units().get(0);
        assertTrue(slide.text().contains("组内文字"));
        assertTrue(slide.text().contains("列一 | 列二\n值一 | 值二"));
        assertTrue(slide.blocks().stream().anyMatch(block -> block.type() == BlockType.PARAGRAPH));
        ContentBlock tableBlock = slide.blocks().stream()
                .filter(block -> block.type() == BlockType.TABLE).findFirst().orElseThrow();
        assertEquals(List.of(List.of("列一", "列二"), List.of("值一", "值二")), tableBlock.rows());
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("列一 | 列二")));
        assertTrue(parsed.preview().units().get(0).blocks().stream()
                .anyMatch(block -> block.type() == BlockType.TABLE && block.rows().size() == 2));
    }

    @Test
    void mixedSlideWithLongTableSplitsByRowGroupsWithHeaderContextAndRowLocations() throws Exception {
        byte[] pptx = pptx(ppt -> {
            XSLFSlide slide = ppt.createSlide(ppt.getSlideMasters().get(0).getLayout(SlideLayout.TITLE_ONLY));
            slide.getPlaceholder(0).setText("混合内容");
            slide.createTextBox().setText("正文说明");
            XSLFTable table = slide.createTable(31, 2);
            table.getCell(0, 0).setText("指标");
            table.getCell(0, 1).setText("数值");
            for (int i = 1; i <= 30; i++) {
                table.getCell(i, 0).setText("第" + i + "项说明内容较长用于分块测试");
                table.getCell(i, 1).setText("数值" + i + "说明");
            }
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("mixed-table.pptx", pptx));

        assertEquals(1, parsed.units().size());
        SourceUnit slide = parsed.units().get(0);
        assertEquals("混合内容", slide.location().slideTitle());
        ContentBlock table = slide.blocks().stream()
                .filter(block -> block.type() == BlockType.TABLE).findFirst().orElseThrow();
        assertEquals(31, table.rows().size());
        String header = "指标 | 数值";
        List<DocumentChunk> tableChunks = parsed.chunks().stream()
                .filter(chunk -> chunk.startOffset() >= table.startOffset()
                        && chunk.endOffset() <= table.endOffset()).toList();
        assertTrue(tableChunks.size() >= 2);
        int expectedNextRow = 1;
        for (int i = 0; i < tableChunks.size(); i++) {
            DocumentChunk chunk = tableChunks.get(i);
            assertTrue(chunk.content().length() <= 600);
            assertEquals(slide.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals(Integer.valueOf(expectedNextRow), chunk.location().rowStart());
            assertTrue(chunk.location().rowEnd() >= chunk.location().rowStart());
            assertTrue(chunk.location().rowEnd() <= 31);
            assertTrue(chunk.displayLocation().startsWith("第 1 张 · 混合内容 · 第 "));
            if (i == 0) {
                assertEquals("混合内容", chunk.contextPrefix());
                assertTrue(chunk.content().startsWith(header));
            } else {
                assertEquals("混合内容\n" + header, chunk.contextPrefix());
            }
            expectedNextRow = chunk.location().rowEnd() + 1;
        }
        assertEquals(32, expectedNextRow);
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("正文说明")));
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("混合内容")));
    }

    @Test
    void blankTableRowsKeepPhysicalRowNumbersInSlideTableChunks() throws Exception {
        byte[] pptx = pptx(ppt -> {
            XSLFSlide slide = ppt.createSlide();
            XSLFTable table = slide.createTable(3, 2);
            table.getCell(0, 0).setText("列一");
            table.getCell(0, 1).setText("列二");
            // 第 2 行保持为空，用于验证物理行号不压缩
            table.getCell(2, 0).setText("值一");
            table.getCell(2, 1).setText("值二");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("blank-ppt-row.pptx", pptx));

        SourceUnit slide = parsed.units().get(0);
        ContentBlock table = slide.blocks().stream()
                .filter(block -> block.type() == BlockType.TABLE).findFirst().orElseThrow();
        assertEquals(3, table.rows().size());
        assertEquals(List.of("", ""), table.rows().get(1));
        assertEquals(3, table.text().split("\n", -1).length);
        List<DocumentChunk> tableChunks = parsed.chunks().stream()
                .filter(chunk -> chunk.startOffset() >= table.startOffset()
                        && chunk.endOffset() <= table.endOffset()).toList();
        assertEquals(1, tableChunks.size());
        DocumentChunk chunk = tableChunks.get(0);
        assertEquals(Integer.valueOf(1), chunk.location().rowStart());
        assertEquals(Integer.valueOf(3), chunk.location().rowEnd());
        assertTrue(chunk.displayLocation().endsWith("第 1–3 行"));
    }

    @Test
    void printerSettingsPartInValidPptxIsAccepted() throws Exception {
        byte[] base = pptx(ppt -> ppt.createSlide().createTextBox().setText("含打印设置的课件"));
        byte[] withPrinterSettings = MaterialFixtures.addPptxPrinterSettings(base,
                "ppt/printerSettings/printerSettings1.bin");

        ParsedMaterial parsed = parser.parse(ParseInput.of("printer.pptx", withPrinterSettings));

        assertEquals(1, parsed.units().size());
        assertEquals("含打印设置的课件", parsed.units().get(0).text());
    }

    @Test
    void unreliableNotesDetectionFailsClosedInsteadOfIgnoringNotes() throws Exception {
        byte[] base = pptx(ppt -> {
            XSLFSlide slide = ppt.createSlide();
            slide.createTextBox().setText("正文");
            ppt.getNotesSlide(slide).createTextBox().setText("备注");
        });
        byte[] corruptedNotes = MaterialFixtures.replaceZipEntry(base, "ppt/notesSlides/notesSlide1.xml",
                "<broken".getBytes(StandardCharsets.UTF_8));

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("bad-notes.pptx", corruptedNotes)));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void corruptPptxPackageFailsClosed() {
        byte[] corrupt = MaterialFixtures.zipOf(
                "[Content_Types].xml", "<?xml version=\"1.0\"?><Types/>",
                "ppt/presentation.xml", "<broken");

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("corrupt.pptx", corrupt)));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void presentationsWithoutVisibleTextFail() throws Exception {
        byte[] blank = pptx(ppt -> ppt.createSlide());
        MaterialParseException blankEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("blank.pptx", blank)));
        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, blankEx.failureCode());

        byte[] onlyHidden = pptx(ppt -> {
            XSLFSlide hidden = ppt.createSlide();
            hidden.createTextBox().setText("只有隐藏页");
            hidden.setHidden(true);
        });
        MaterialParseException hiddenEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("only-hidden.pptx", onlyHidden)));
        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, hiddenEx.failureCode());
    }

    @Test
    void limitsSecurityAndFailureCodesAreEnforced() throws Exception {
        byte[] twoSlides = pptx(ppt -> {
            ppt.createSlide().createTextBox().setText("第一张");
            ppt.createSlide().createTextBox().setText("第二张");
        });

        MaterialParseException slides = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("slides.pptx", twoSlides),
                        ParseLimits.builder().maxPptxSlides(1).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, slides.failureCode());

        MaterialParseException size = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("size.pptx", twoSlides),
                        ParseLimits.builder().maxPptxBytes(10).build()));
        assertEquals(ParseFailureCode.FILE_TOO_LARGE, size.failureCode());

        MaterialParseException chars = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chars.pptx", twoSlides),
                        ParseLimits.builder().maxExtractedChars(2).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, chars.failureCode());

        MaterialParseException mismatch = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("fake.pptx", "not a zip".getBytes(StandardCharsets.UTF_8))));
        assertEquals(ParseFailureCode.FORMAT_MISMATCH, mismatch.failureCode());

        byte[] ole = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};
        MaterialParseException encrypted = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("encrypted.pptx", ole)));
        assertEquals(ParseFailureCode.ENCRYPTED, encrypted.failureCode());

        byte[] macro = MaterialFixtures.zipOf(
                "[Content_Types].xml", "<Types><Override ContentType=\"application/vnd.ms-powerpoint.presentation.macroEnabled.main+xml\"/></Types>",
                "ppt/presentation.xml", "<p:presentation/>");
        MaterialParseException malicious = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("macro.pptx", macro)));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, malicious.failureCode());
    }

    private static String unitsAndChunksText(ParsedMaterial parsed) {
        StringBuilder text = new StringBuilder();
        for (SourceUnit unit : parsed.units()) {
            text.append(unit.displayLocation()).append('\n').append(unit.text()).append('\n');
            for (ContentBlock block : unit.blocks()) {
                text.append(block.text()).append('\n');
            }
        }
        for (DocumentChunk chunk : parsed.chunks()) {
            text.append(chunk.content()).append('\n').append(chunk.contextPrefix()).append('\n');
        }
        for (PreviewUnit unit : parsed.preview().units()) {
            for (PreviewBlock block : unit.blocks()) {
                text.append(block.text()).append('\n');
            }
        }
        return text.toString();
    }

    private static byte[] pptx(Consumer<XMLSlideShow> builder) throws IOException {
        try (XMLSlideShow ppt = new XMLSlideShow();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            builder.accept(ppt);
            ppt.write(out);
            return out.toByteArray();
        }
    }
}

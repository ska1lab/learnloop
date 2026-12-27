package cn.learnloop.system.ai.indexing.parser;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocxMaterialParserTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void buildsHeadingStackParagraphNumbersAndTableLocationsWithoutFabricatedPages() throws Exception {
        byte[] docx = docx(document -> {
            addParagraph(document, "第1章 课程导论", "Heading1");
            addParagraph(document, "1.1 基本概念", "Heading2");
            addParagraph(document, "概念正文内容。", null);
            addParagraph(document, "第1章 课程导论", "Heading1");
            addParagraph(document, "重名标题后的正文。", null);
            XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("指标");
            table.getRow(0).getCell(1).setText("数值");
            table.getRow(1).getCell(0).setText("准确率");
            table.getRow(1).getCell(1).setText("90%");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("chapter.docx", docx));

        assertEquals(MaterialFormat.DOCX, parsed.format());
        assertEquals(6, parsed.units().size());

        SourceUnit heading1 = parsed.units().get(0);
        assertEquals(UnitKind.PARAGRAPH, heading1.kind());
        assertEquals("第1章 课程导论", heading1.text());
        assertEquals(BlockType.HEADING, heading1.blocks().get(0).type());
        assertEquals(List.of("第1章 课程导论"), heading1.location().headingPath());
        assertEquals(Integer.valueOf(1), heading1.location().paragraphStart());
        assertEquals("第1章 课程导论", heading1.displayLocation());

        SourceUnit heading2 = parsed.units().get(1);
        assertEquals(List.of("第1章 课程导论", "1.1 基本概念"), heading2.location().headingPath());
        assertEquals(Integer.valueOf(2), heading2.location().paragraphStart());
        assertEquals("第1章 课程导论 › 1.1 基本概念", heading2.displayLocation());

        SourceUnit paragraph1 = parsed.units().get(2);
        assertEquals(UnitKind.PARAGRAPH, paragraph1.kind());
        assertEquals("概念正文内容。", paragraph1.text());
        assertEquals(BlockType.PARAGRAPH, paragraph1.blocks().get(0).type());
        assertEquals(List.of("第1章 课程导论", "1.1 基本概念"), paragraph1.location().headingPath());
        assertEquals(Integer.valueOf(3), paragraph1.location().paragraphStart());
        assertEquals(Integer.valueOf(3), paragraph1.location().paragraphEnd());
        assertEquals("第1章 课程导论 › 1.1 基本概念 · 段 3", paragraph1.displayLocation());

        SourceUnit duplicateHeading = parsed.units().get(3);
        assertEquals("第1章 课程导论", duplicateHeading.text());
        assertEquals(List.of("第1章 课程导论"), duplicateHeading.location().headingPath());
        assertEquals(Integer.valueOf(4), duplicateHeading.location().paragraphStart());
        assertEquals("第1章 课程导论", duplicateHeading.displayLocation());

        SourceUnit paragraph2 = parsed.units().get(4);
        assertEquals(List.of("第1章 课程导论"), paragraph2.location().headingPath());
        assertEquals(Integer.valueOf(5), paragraph2.location().paragraphStart());
        assertEquals("第1章 课程导论 · 段 5", paragraph2.displayLocation());

        SourceUnit table = parsed.units().get(5);
        assertEquals(UnitKind.TABLE, table.kind());
        assertEquals("指标 | 数值\n准确率 | 90%", table.text());
        assertEquals(List.of(List.of("指标", "数值"), List.of("准确率", "90%")),
                table.blocks().get(0).rows());
        assertEquals(BlockType.TABLE, table.blocks().get(0).type());
        assertEquals(List.of("第1章 课程导论"), table.location().headingPath());
        assertEquals(Integer.valueOf(1), table.location().tableNumber());
        assertEquals(Integer.valueOf(1), table.location().rowStart());
        assertEquals(Integer.valueOf(2), table.location().rowEnd());
        assertEquals("第1章 课程导论 · 表 1", table.displayLocation());

        for (SourceUnit unit : parsed.units()) {
            assertNull(unit.location().pageNumber());
            assertFalse(unit.displayLocation().contains("页"));
        }
        for (DocumentChunk chunk : parsed.chunks()) {
            assertEquals(chunk.unitIndex() >= 0, true);
            SourceUnit unit = parsed.units().get(chunk.unitIndex());
            assertEquals(unit.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertNull(chunk.location().pageNumber());
            assertFalse(chunk.displayLocation().contains("页"));
        }
        DocumentChunk tableChunk = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == 5).findFirst().orElseThrow();
        assertEquals("第1章 课程导论 · 表 1 · 第 1–2 行", tableChunk.displayLocation());
        assertEquals("第1章 课程导论", tableChunk.contextPrefix());
    }

    @Test
    void directOutlineLevelIsDetectedAsHeading() throws Exception {
        byte[] docx = docx(document -> {
            XWPFParagraph first = addParagraph(document, "大纲一级", null);
            outlineLevel(first, 0);
            XWPFParagraph second = addParagraph(document, "大纲二级", null);
            outlineLevel(second, 1);
            addParagraph(document, "正文内容。", null);
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("outline.docx", docx));

        assertEquals(3, parsed.units().size());
        assertEquals(List.of("大纲一级"), parsed.units().get(0).location().headingPath());
        assertEquals(List.of("大纲一级", "大纲二级"), parsed.units().get(1).location().headingPath());
        SourceUnit body = parsed.units().get(2);
        assertEquals(List.of("大纲一级", "大纲二级"), body.location().headingPath());
        assertEquals("大纲一级 › 大纲二级 · 段 3", body.displayLocation());
        assertEquals(BlockType.PARAGRAPH, body.blocks().get(0).type());
    }

    @Test
    void documentWithoutHeadingsFallsBackToParagraphNumbers() throws Exception {
        byte[] docx = docx(document -> {
            addParagraph(document, "第一段。", null);
            addParagraph(document, "第二段。", null);
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("plain.docx", docx));

        assertEquals(2, parsed.units().size());
        SourceUnit first = parsed.units().get(0);
        assertTrue(first.location().headingPath().isEmpty());
        assertEquals("段 1", first.displayLocation());
        assertEquals(Integer.valueOf(1), first.location().paragraphStart());
        assertEquals("", parsed.chunks().stream().filter(c -> c.unitIndex() == 0)
                .findFirst().orElseThrow().contextPrefix());
        assertEquals("段 2", parsed.units().get(1).displayLocation());
    }

    @Test
    void blankDocumentFailsWithNoExtractableText() throws Exception {
        byte[] docx = docx(document -> document.createParagraph());

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("blank.docx", docx)));

        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, ex.failureCode());
    }

    @Test
    void limitsAndFailuresAreEnforcedForDocx() throws Exception {
        byte[] docx = docx(document -> addParagraph(document, "这是一段足够长的正文内容。", null));

        MaterialParseException size = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("big.docx", docx),
                        ParseLimits.builder().maxDocxBytes(10).build()));
        assertEquals(ParseFailureCode.FILE_TOO_LARGE, size.failureCode());

        MaterialParseException chars = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chars.docx", docx),
                        ParseLimits.builder().maxExtractedChars(2).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, chars.failureCode());

        MaterialParseException entries = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("entries.docx", docx),
                        ParseLimits.builder().maxOfficeEntries(2).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, entries.failureCode());

        MaterialParseException uncompressed = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("uncompressed.docx", docx),
                        ParseLimits.builder().maxOfficeUncompressedBytes(20).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, uncompressed.failureCode());

        MaterialParseException mismatch = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("fake.docx", "not a zip package".getBytes(StandardCharsets.UTF_8))));
        assertEquals(ParseFailureCode.FORMAT_MISMATCH, mismatch.failureCode());

        byte[] ole = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};
        MaterialParseException encrypted = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("encrypted.docx", ole)));
        assertEquals(ParseFailureCode.ENCRYPTED, encrypted.failureCode());

        byte[] missingPart = MaterialFixtures.zipOf("[Content_Types].xml", "<Types/>");
        MaterialParseException corrupted = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("missing.docx", missingPart)));
        assertEquals(ParseFailureCode.CORRUPTED, corrupted.failureCode());
    }

    @Test
    void maliciousDocxPackagesAreRejectedBeforePoiParsing() {
        String rels = "<Relationships><Relationship Id=\"rId1\" Target=\"https://evil.example/a\" "
                + "TargetMode=\"External\"/></Relationships>";
        byte[] external = MaterialFixtures.zipOf(
                "[Content_Types].xml", "<Types/>",
                "word/document.xml", "<document/>",
                "_rels/.rels", rels);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("external.docx", external)));

        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
    }

    @Test
    void formulaTextInOmmlIsExtractedInDocumentOrder() {
        String contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "</Types>";
        String rels = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
                + "Target=\"word/document.xml\"/></Relationships>";
        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
                + "xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\">"
                + "<w:body><w:p><w:r><w:t>公式：</w:t></w:r>"
                + "<m:oMath><m:r><m:t>E=mc^2</m:t></m:r></m:oMath>"
                + "<w:r><w:t>，结束。</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>第二段正文。</w:t></w:r></w:p>"
                + "</w:body></w:document>";
        byte[] raw = MaterialFixtures.zipOf(
                "[Content_Types].xml", contentTypes,
                "_rels/.rels", rels,
                "word/document.xml", documentXml);

        ParsedMaterial parsed = parser.parse(ParseInput.of("formula.docx", raw));

        assertEquals(2, parsed.units().size());
        SourceUnit formulaParagraph = parsed.units().get(0);
        assertEquals("公式：E=mc^2，结束。", formulaParagraph.text());
        assertTrue(formulaParagraph.blocks().get(0).text().contains("E=mc^2"));
        DocumentChunk formulaChunk = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == 0).findFirst().orElseThrow();
        assertTrue(formulaChunk.content().contains("E=mc^2"));
        assertEquals("第二段正文。", parsed.units().get(1).text());
    }

    @Test
    void formulaTextInTableCellIsExtractedInDocumentOrder() {
        String contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "</Types>";
        String rels = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
                + "Target=\"word/document.xml\"/></Relationships>";
        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
                + "xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\">"
                + "<w:body><w:tbl><w:tr>"
                + "<w:tc><w:p><w:r><w:t>公式：</w:t></w:r>"
                + "<m:oMath><m:r><m:t>a^2+b^2=c^2</m:t></m:r></m:oMath></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>值</w:t></w:r></w:p></w:tc>"
                + "</w:tr></w:tbl></w:body></w:document>";
        byte[] raw = MaterialFixtures.zipOf(
                "[Content_Types].xml", contentTypes,
                "_rels/.rels", rels,
                "word/document.xml", documentXml);

        ParsedMaterial parsed = parser.parse(ParseInput.of("formula-table.docx", raw));

        SourceUnit table = parsed.units().get(0);
        assertEquals(UnitKind.TABLE, table.kind());
        assertTrue(table.text().contains("公式：a^2+b^2=c^2"));
        assertTrue(table.blocks().get(0).rows().get(0).get(0).contains("a^2+b^2=c^2"));
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("a^2+b^2=c^2")));
    }

    @Test
    void blankTableRowsKeepPhysicalRowNumbersInLocationsAndChunks() throws Exception {
        byte[] docx = docx(document -> {
            XWPFTable table = document.createTable(5, 2);
            table.getRow(0).getCell(0).setText("指标");
            table.getRow(0).getCell(1).setText("数值");
            // 第 2 行保持为空，用于验证物理行号不压缩
            table.getRow(2).getCell(0).setText("长".repeat(320));
            table.getRow(2).getCell(1).setText("值一");
            table.getRow(3).getCell(0).setText("长".repeat(320));
            table.getRow(3).getCell(1).setText("值二");
            table.getRow(4).getCell(0).setText("尾");
            table.getRow(4).getCell(1).setText("值三");
        });

        ParsedMaterial parsed = parser.parse(ParseInput.of("blank-row.docx", docx));

        SourceUnit table = parsed.units().stream()
                .filter(unit -> unit.kind() == UnitKind.TABLE).findFirst().orElseThrow();
        ContentBlock block = table.blocks().get(0);
        assertEquals(5, block.rows().size());
        assertEquals(List.of("", ""), block.rows().get(1));
        assertEquals(5, table.text().split("\n", -1).length);
        assertTrue(table.text().contains("\n | \n"));
        assertEquals(Integer.valueOf(1), table.location().rowStart());
        assertEquals(Integer.valueOf(5), table.location().rowEnd());
        List<DocumentChunk> chunks = parsed.chunks().stream()
                .filter(chunk -> chunk.unitIndex() == table.unitIndex()).toList();
        assertTrue(chunks.size() >= 2);
        assertEquals(Integer.valueOf(5), chunks.get(chunks.size() - 1).location().rowEnd());
        assertTrue(chunks.stream().anyMatch(chunk -> chunk.location().rowStart() >= 3));
    }

    @Test
    void oversizedHeadingTextFailsWithLimitExceeded() throws Exception {
        byte[] docx = docx(document -> addParagraph(document, "标".repeat(5000), "Heading1"));

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("long-heading.docx", docx)));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
        assertFalse(ex.getMessage().contains("标标"));
    }

    @Test
    void doctypeAndExternalEntitiesAreNotResolved() {
        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///c:/windows/win.ini\">]>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>";
        byte[] raw = MaterialFixtures.zipOf(
                "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/word/document.xml\" "
                        + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                        + "</Types>",
                "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
                        + "Target=\"word/document.xml\"/></Relationships>",
                "word/document.xml", documentXml);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("xxe.docx", raw)));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
        assertFalse(ex.getMessage().contains("[fonts]"));
        assertFalse(ex.getMessage().contains("win.ini"));
    }

    private static XWPFParagraph addParagraph(XWPFDocument document, String text, String styleId) {
        XWPFParagraph paragraph = document.createParagraph();
        if (styleId != null) {
            paragraph.setStyle(styleId);
        }
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        return paragraph;
    }

    private static void outlineLevel(XWPFParagraph paragraph, int zeroBasedLevel) {
        CTPPr ppr = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        ppr.addNewOutlineLvl().setVal(BigInteger.valueOf(zeroBasedLevel));
    }

    private static byte[] docx(Consumer<XWPFDocument> builder) throws IOException {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            builder.accept(document);
            document.write(out);
            return out.toByteArray();
        }
    }
}

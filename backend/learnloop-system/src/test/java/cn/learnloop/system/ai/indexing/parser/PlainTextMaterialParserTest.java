package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlainTextMaterialParserTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void chapterAndSectionHeadingsBuildPathWithLineLocations() {
        String content = "第一章 课程介绍\r\n\r\n第一段第一行\r\n第一段第二行\r\n\r\n"
                + "第一节 背景\r\n背景段落。\r\n\r\n第二章 总结\r\n最后一段。";
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        ParsedMaterial parsed = parser.parse(ParseInput.of("notes.txt", bytes));

        assertEquals(MaterialFormat.TXT, parsed.format());
        assertEquals(6, parsed.units().size());

        SourceUnit heading1 = parsed.units().get(0);
        assertEquals(UnitKind.SECTION, heading1.kind());
        assertEquals("第一章 课程介绍", heading1.text());
        assertEquals(List.of("第一章 课程介绍"), heading1.location().headingPath());
        assertEquals(Integer.valueOf(1), heading1.location().lineStart());
        assertEquals(Integer.valueOf(1), heading1.location().lineEnd());
        assertEquals("第一章 课程介绍 · 第 1 行", heading1.displayLocation());
        assertEquals(BlockType.HEADING, heading1.blocks().get(0).type());

        SourceUnit paragraph1 = parsed.units().get(1);
        assertEquals(UnitKind.PARAGRAPH, paragraph1.kind());
        assertEquals("第一段第一行\n第一段第二行", paragraph1.text());
        assertEquals(List.of("第一章 课程介绍"), paragraph1.location().headingPath());
        assertEquals(Integer.valueOf(3), paragraph1.location().lineStart());
        assertEquals(Integer.valueOf(4), paragraph1.location().lineEnd());
        assertEquals("第一章 课程介绍 · 第 3–4 行", paragraph1.displayLocation());

        SourceUnit heading2 = parsed.units().get(2);
        assertEquals(List.of("第一章 课程介绍", "第一节 背景"), heading2.location().headingPath());
        assertEquals("第一章 课程介绍 › 第一节 背景 · 第 6 行", heading2.displayLocation());

        SourceUnit paragraph2 = parsed.units().get(3);
        assertEquals(List.of("第一章 课程介绍", "第一节 背景"), paragraph2.location().headingPath());
        assertEquals(Integer.valueOf(7), paragraph2.location().lineStart());
        assertEquals("背景段落。", paragraph2.text());

        SourceUnit heading3 = parsed.units().get(4);
        assertEquals(List.of("第二章 总结"), heading3.location().headingPath());
        assertEquals(Integer.valueOf(9), heading3.location().lineStart());

        SourceUnit paragraph3 = parsed.units().get(5);
        assertEquals(List.of("第二章 总结"), paragraph3.location().headingPath());
        assertEquals(Integer.valueOf(10), paragraph3.location().lineStart());
        assertEquals("最后一段。", paragraph3.text());

        assertEquals(6, parsed.chunks().size());
        DocumentChunk chunk = parsed.chunks().get(1);
        assertEquals(1, chunk.unitIndex());
        assertEquals("第一段第一行\n第一段第二行", chunk.content());
        assertEquals(0, chunk.startOffset());
        assertEquals(paragraph1.text().length(), chunk.endOffset());
        assertEquals("第一章 课程介绍", chunk.contextPrefix());
        assertEquals(Integer.valueOf(3), chunk.location().lineStart());
        assertEquals(Integer.valueOf(4), chunk.location().lineEnd());
        assertEquals("第一章 课程介绍 · 第 3–4 行", chunk.displayLocation());
        for (DocumentChunk item : parsed.chunks()) {
            SourceUnit unit = parsed.units().get(item.unitIndex());
            assertEquals(unit.text().substring(item.startOffset(), item.endOffset()), item.content());
        }
    }

    @Test
    void utf8BomUtf16BomAndGb18030DecodeWithLineMapping() {
        String text = "第一段：中文内容。\n\n第二段：继续。";
        byte[] utf8Bom = concat(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                text.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] utf16Le = concat(new byte[]{(byte) 0xFF, (byte) 0xFE},
                text.replace("\n", "\r").getBytes(StandardCharsets.UTF_16LE));
        byte[] utf16Be = concat(new byte[]{(byte) 0xFE, (byte) 0xFF},
                text.getBytes(StandardCharsets.UTF_16BE));
        byte[] gb18030 = text.replace("\n", "\r\n").getBytes(Charset.forName("GB18030"));

        ParsedMaterial fromUtf8Bom = parser.parse(ParseInput.of("a.txt", utf8Bom));
        assertEquals(2, fromUtf8Bom.units().size());
        assertEquals("第一段：中文内容。", fromUtf8Bom.units().get(0).text());
        assertEquals(Integer.valueOf(3), fromUtf8Bom.units().get(1).location().lineStart());

        ParsedMaterial fromUtf16Le = parser.parse(ParseInput.of("b.txt", utf16Le));
        assertEquals("第一段：中文内容。", fromUtf16Le.units().get(0).text());

        ParsedMaterial fromUtf16Be = parser.parse(ParseInput.of("c.txt", utf16Be));
        assertEquals("第一段：中文内容。", fromUtf16Be.units().get(0).text());

        ParsedMaterial fromGb = parser.parse(ParseInput.of("d.txt", gb18030));
        assertEquals("第一段：中文内容。", fromGb.units().get(0).text());
        assertEquals("第二段：继续。", fromGb.units().get(1).text());
    }

    @Test
    void utf16WithoutBomDetectedForAsciiDominantText() {
        byte[] bytes = "Hello UTF16 world".getBytes(StandardCharsets.UTF_16LE);

        ParsedMaterial parsed = parser.parse(ParseInput.of("utf16.txt", bytes));

        assertEquals("Hello UTF16 world", parsed.units().get(0).text());
    }

    @Test
    void invalidBytesAndControlCharactersFailDecoding() {
        byte[] invalid = new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF};
        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("bad.txt", invalid)));
        assertEquals(ParseFailureCode.DECODE_FAILED, ex.failureCode());

        byte[] withNul = new byte[]{'a', 'b', 'c', 0x00, 'd', 'e', 'f'};
        MaterialParseException nulEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("nul.txt", withNul)));
        assertEquals(ParseFailureCode.DECODE_FAILED, nulEx.failureCode());
    }

    @Test
    void truncatedUtf8PrivateUseAndBinaryPseudoTextFailDecoding() {
        byte[] truncatedUtf8 = new byte[]{(byte) 0xE4, (byte) 0xB8, (byte) 0xAD, (byte) 0xE6};
        MaterialParseException truncated = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("truncated-utf8.txt", truncatedUtf8)));
        assertEquals(ParseFailureCode.DECODE_FAILED, truncated.failureCode());

        byte[] truncatedShort = new byte[]{(byte) 0xE4, (byte) 0xB8};
        MaterialParseException truncated2 = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("truncated-utf8-2.txt", truncatedShort)));
        assertEquals(ParseFailureCode.DECODE_FAILED, truncated2.failureCode());

        byte[] privateUse = new byte[]{(byte) 0xAD, (byte) 0xE6};
        MaterialParseException pua = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("pua.txt", privateUse)));
        assertEquals(ParseFailureCode.DECODE_FAILED, pua.failureCode());

        byte[] binary = new byte[3000];
        for (int i = 0; i + 1 < binary.length; i += 2) {
            binary[i] = (byte) 0x81;
            binary[i + 1] = 0x40;
        }
        MaterialParseException pseudo = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("binary.txt", binary)));
        assertEquals(ParseFailureCode.DECODE_FAILED, pseudo.failureCode());
    }

    @Test
    void validRepeatedGbkCharactersAreDecoded() {
        byte[] repeated = "哈哈哈哈".getBytes(Charset.forName("GBK"));

        ParsedMaterial parsed = parser.parse(ParseInput.of("laugh.txt", repeated));

        assertEquals(1, parsed.units().size());
        assertEquals("哈哈哈哈", parsed.units().get(0).text());
        assertEquals("哈哈哈哈", parsed.chunks().get(0).content());
    }

    @Test
    void repeatedGbkCharactersAtBoundaryLengthsAreDecoded() {
        Charset gbk = Charset.forName("GBK");
        for (int count : new int[]{4, 1_023, 1_024}) {
            String expected = "哈".repeat(count);
            ParsedMaterial parsed = parser.parse(ParseInput.of("repeat-" + count + ".txt",
                    expected.getBytes(gbk)));

            assertEquals(expected, parsed.units().get(0).text());
        }
    }

    @Test
    void shortRepeatedBinaryPseudoTextFailsDecoding() {
        for (int repeats : new int[]{4, 200}) {
            byte[] binary = new byte[repeats * 2];
            for (int i = 0; i < binary.length; i += 2) {
                binary[i] = (byte) 0x81;
                binary[i + 1] = 0x40;
            }
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> parser.parse(ParseInput.of("short-binary-" + repeats + ".txt", binary)));
            assertEquals(ParseFailureCode.DECODE_FAILED, ex.failureCode());
        }
    }

    @Test
    void nonRepeatedGb18030ExtensionCharactersAreAccepted() {
        String expected = "丂一";
        ParsedMaterial parsed = parser.parse(ParseInput.of("extension.txt",
                expected.getBytes(Charset.forName("GBK"))));

        assertEquals(expected, parsed.units().get(0).text());
    }

    @Test
    void formulaTextInPlainTextIsPreserved() {
        String content = "公式 E = mc^2 与 a^2 + b^2 = c^2。\n\n第二段。";
        ParsedMaterial parsed = parser.parse(ParseInput.of("formula.txt",
                content.getBytes(StandardCharsets.UTF_8)));

        assertEquals(2, parsed.units().size());
        assertTrue(parsed.units().get(0).text().contains("E = mc^2"));
        assertTrue(parsed.units().get(0).text().contains("a^2 + b^2 = c^2"));
        assertTrue(parsed.chunks().stream().anyMatch(chunk -> chunk.content().contains("E = mc^2")));
    }

    @Test
    void whitespaceOnlyTextFailsWithNoExtractableText() {
        byte[] bytes = " \r\n\t\r\n  ".getBytes(StandardCharsets.UTF_8);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("blank.txt", bytes)));

        assertEquals(ParseFailureCode.NO_EXTRACTABLE_TEXT, ex.failureCode());
    }

    @Test
    void zeroBytesFailsWithEmptyInput() {
        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("empty.txt", new byte[0])));

        assertEquals(ParseFailureCode.EMPTY_INPUT, ex.failureCode());
    }

    @Test
    void sentenceStartingWithChapterPrefixIsNotMistakenForHeading() {
        String text = "第一章介绍了课程目标，并说明考核方式，这是一个完整的长句子。";

        ParsedMaterial parsed = parser.parse(ParseInput.of("sentence.txt",
                text.getBytes(StandardCharsets.UTF_8)));

        assertEquals(1, parsed.units().size());
        assertEquals(UnitKind.PARAGRAPH, parsed.units().get(0).kind());
        assertEquals(text, parsed.units().get(0).text());
    }

    @Test
    void longParagraphChunksKeepHeadingContextAndLineRanges() {
        StringBuilder content = new StringBuilder("第一节 长内容\n");
        for (int i = 0; i < 4; i++) {
            content.append("字".repeat(249)).append("。");
            if (i < 3) {
                content.append('\n');
            }
        }
        ParsedMaterial parsed = parser.parse(ParseInput.of("long.txt",
                content.toString().getBytes(StandardCharsets.UTF_8)));

        assertEquals(2, parsed.units().size());
        SourceUnit paragraph = parsed.units().get(1);
        assertEquals("第一节 长内容", parsed.units().get(0).text());
        assertTrue(parsed.chunks().stream().filter(c -> c.unitIndex() == 1).count() >= 2);
        int covered = 0;
        for (DocumentChunk chunk : parsed.chunks()) {
            if (chunk.unitIndex() == 0) {
                continue;
            }
            assertEquals(paragraph.text().substring(chunk.startOffset(), chunk.endOffset()), chunk.content());
            assertEquals("第一节 长内容", chunk.contextPrefix());
            assertTrue(chunk.startOffset() <= covered);
            covered = Math.max(covered, chunk.endOffset());
            assertTrue(chunk.location().lineStart() >= 2);
            assertTrue(chunk.location().lineEnd() <= 5);
            assertEquals(ParserSupport.formatLineLocation(chunk.location().headingPath(),
                    chunk.location().lineStart(), chunk.location().lineEnd()), chunk.displayLocation());
        }
        assertEquals(paragraph.text().length(), covered);
    }

    @Test
    void textSizeAndCharLimitsAreEnforced() {
        byte[] bytes = "第一段内容足够长。".getBytes(StandardCharsets.UTF_8);
        ParseLimits sizeLimits = ParseLimits.builder().maxTextBytes(4).build();
        MaterialParseException sizeEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("big.txt", bytes), sizeLimits));
        assertEquals(ParseFailureCode.FILE_TOO_LARGE, sizeEx.failureCode());

        ParseLimits charLimits = ParseLimits.builder().maxExtractedChars(3).build();
        MaterialParseException charEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chars.txt", bytes), charLimits));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, charEx.failureCode());
        assertFalse(charEx.getMessage().contains("第一段"));
    }

    private static byte[] concat(byte[] first, byte[] second) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(first);
        out.writeBytes(second);
        return out.toByteArray();
    }
}

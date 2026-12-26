package cn.learnloop.system.course.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportWorkbook;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgePointImportWorkbookTest {

    private static MultipartFile xlsxFile(String name, byte[] bytes) {
        return new MultipartFile() {
            @Override public String getName() { return "file"; }
            @Override public String getOriginalFilename() { return name; }
            @Override public String getContentType() {
                return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            }
            @Override public boolean isEmpty() { return bytes == null || bytes.length == 0; }
            @Override public long getSize() { return bytes == null ? 0 : bytes.length; }
            @Override public byte[] getBytes() { return bytes; }
            @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
            @Override public void transferTo(File dest) { throw new UnsupportedOperationException(); }
        };
    }

    private static byte[] buildWorkbook(List<String> headers, List<Object[]> rows, boolean extraSheet) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            try (Workbook book = new Workbook(out, "Test", "1.0")) {
                var sheet = book.newWorksheet("知识点导入");
                for (int i = 0; i < headers.size(); i++) {
                    sheet.value(0, i, headers.get(i));
                }
                for (int r = 0; r < rows.size(); r++) {
                    Object[] row = rows.get(r);
                    for (int c = 0; c < row.length; c++) {
                        Object val = row[c];
                        if (val == null) {
                            continue;
                        }
                        if (val instanceof Number num) {
                            sheet.value(r + 1, c, num);
                        } else if (val instanceof Boolean bool) {
                            sheet.value(r + 1, c, bool);
                        } else {
                            sheet.value(r + 1, c, val.toString());
                        }
                    }
                }
                if (extraSheet) {
                    var second = book.newWorksheet("多余工作表");
                    second.value(0, 0, "x");
                }
            }
            return out.toByteArray();
        }
    }

    private static final List<String> STANDARD_HEADERS =
            List.of("一级章节", "二级章节", "知识点名称", "难度", "预计时长", "教学重点");

    @Test
    void generatedTemplateIsReadableWithSixHeadersAndRejectsEmptyData() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        KnowledgePointImportWorkbook.writeTemplate(out);
        byte[] templateBytes = out.toByteArray();
        assertTrue(templateBytes.length > 0);

        // Generated empty template passes ZIP64 + header checks and reaches "at least one row"
        ServiceException ex = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("template.xlsx", templateBytes)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), ex.getCode());
        assertTrue(ex.getMessage().contains("至少填写一行"));
    }

    @Test
    void parsesValidRowsIncludingNumericDurationAndOptionalLevels() throws Exception {
        List<Object[]> rows = List.of(
                new Object[]{"第一章 数据库基础", "关系模型", "主键与外键", "基础", 30, "是"},
                new Object[]{"第一章 数据库基础", "", "SQL 概览", "INTERMEDIATE", "45", "false"},
                new Object[]{"", "", "数据库导论", "挑战", 15, "Y"},
                new Object[]{"  第一章 数据库基础  ", null, "事务特性", null, null, null},
                new Object[]{null, null, null, null, null, null} // blank row skipped
        );
        byte[] bytes = buildWorkbook(STANDARD_HEADERS, rows, false);

        List<KnowledgePointImportWorkbook.ParsedRow> parsed =
                KnowledgePointImportWorkbook.read(xlsxFile("kp.xlsx", bytes));

        assertEquals(4, parsed.size());

        var r1 = parsed.get(0);
        assertEquals(2, r1.rowNumber());
        assertEquals("第一章 数据库基础", r1.level1Chapter());
        assertEquals("关系模型", r1.level2Chapter());
        assertEquals("主键与外键", r1.pointName());
        assertEquals("BASIC", r1.difficulty());
        assertEquals(30, r1.estimatedMinutes());
        assertTrue(r1.isKeyPoint());
        assertNull(r1.formatError());

        var r2 = parsed.get(1);
        assertEquals("第一章 数据库基础", r2.level1Chapter());
        assertNull(r2.level2Chapter());
        assertEquals("INTERMEDIATE", r2.difficulty());
        assertEquals(45, r2.estimatedMinutes());
        assertFalse(r2.isKeyPoint());

        var r3 = parsed.get(2);
        assertNull(r3.level1Chapter());
        assertNull(r3.level2Chapter());
        assertEquals("CHALLENGE", r3.difficulty());
        assertEquals(15, r3.estimatedMinutes());
        assertTrue(r3.isKeyPoint());

        var r4 = parsed.get(3);
        assertEquals("第一章 数据库基础", r4.level1Chapter());
        assertNull(r4.difficulty());
        assertNull(r4.estimatedMinutes());
        assertFalse(r4.isKeyPoint());
    }

    @Test
    void accepts500RowsAndRejects501RowsWithLimitExceeded() throws Exception {
        List<Object[]> rows500 = new ArrayList<>();
        for (int i = 1; i <= 500; i++) {
            rows500.add(new Object[]{"第一章", "小节", "知识点" + i, "基础", 10, "否"});
        }
        byte[] bytes500 = buildWorkbook(STANDARD_HEADERS, rows500, false);
        assertEquals(500, KnowledgePointImportWorkbook.read(xlsxFile("500.xlsx", bytes500)).size());

        List<Object[]> rows501 = new ArrayList<>(rows500);
        rows501.add(new Object[]{"第一章", "小节", "知识点501", "基础", 10, "否"});
        byte[] bytes501 = buildWorkbook(STANDARD_HEADERS, rows501, false);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("501.xlsx", bytes501)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED.code(), ex.getCode());
    }

    @Test
    void rejectsOversizedNonXlsxExtraSheetWrongHeadersAndDangerousArchiveEntries() throws Exception {
        // Non-xlsx extension
        ServiceException nonXlsx = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("kp.csv", "a,b,c".getBytes(StandardCharsets.UTF_8))));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), nonXlsx.getCode());

        // Over 5 MiB limit
        byte[] tooBig = new byte[5 * 1024 * 1024 + 1];
        ServiceException overSize = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("big.xlsx", tooBig)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED.code(), overSize.getCode());

        // Extra sheet
        byte[] multiSheet = buildWorkbook(STANDARD_HEADERS,
                List.<Object[]>of(new Object[]{"章", "", "点", "", "", ""}), true);
        ServiceException sheetEx = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("multi.xlsx", multiSheet)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), sheetEx.getCode());

        // Wrong headers
        byte[] badHeader = buildWorkbook(List.of("章节", "二级章节", "知识点名称", "难度", "预计时长", "教学重点"),
                List.<Object[]>of(new Object[]{"章", "", "点", "", "", ""}), false);
        ServiceException headerEx = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("bad.xlsx", badHeader)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), headerEx.getCode());

        // External link inside ZIP
        ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipOut)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types><Override ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/></Types>"
                    .getBytes(StandardCharsets.UTF_8));
            zos.putNextEntry(new ZipEntry("xl/workbook.xml"));
            zos.write("<workbook/>".getBytes(StandardCharsets.UTF_8));
            zos.putNextEntry(new ZipEntry("xl/_rels/workbook.xml.rels"));
            zos.write("<Relationships/>".getBytes(StandardCharsets.UTF_8));
            zos.putNextEntry(new ZipEntry("xl/externalLinks/externalLink1.xml"));
            zos.write("<externalLink/>".getBytes(StandardCharsets.UTF_8));
        }
        ServiceException extEx = assertThrows(ServiceException.class,
                () -> KnowledgePointImportWorkbook.read(xlsxFile("ext.xlsx", zipOut.toByteArray())));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), extEx.getCode());

        // Formula cell rejected at row level
        ByteArrayOutputStream fOut = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(fOut, "Test", "1.0")) {
            var sheet = book.newWorksheet("知识点导入");
            for (int i = 0; i < STANDARD_HEADERS.size(); i++) {
                sheet.value(0, i, STANDARD_HEADERS.get(i));
            }
            sheet.formula(1, 2, "1+1");
        }
        List<KnowledgePointImportWorkbook.ParsedRow> formulaRows =
                KnowledgePointImportWorkbook.read(xlsxFile("formula.xlsx", fOut.toByteArray()));
        assertEquals(1, formulaRows.size());
        assertEquals("INVALID_ROW_FORMAT", formulaRows.get(0).errorCode());
    }

    @Test
    void recordsRowFormatErrorsForInvalidDifficultyDurationFlagAndMissingLevel1() throws Exception {
        List<Object[]> rows = List.of(
                new Object[]{"", "孤立小节", "知识点A", "基础", 20, "否"},
                new Object[]{"第一章", "", "", "基础", 20, "否"},
                new Object[]{"第一章", "", "知识点B", "地狱", 20, "否"},
                new Object[]{"第一章", "", "知识点C", "基础", 12.5, "否"},
                new Object[]{"第一章", "", "知识点D", "基础", 0, "否"},
                new Object[]{"第一章", "", "知识点E", "基础", 10081, "否"},
                new Object[]{"第一章", "", "知识点F", "基础", 20, "也许"},
                new Object[]{"第一章", "", "知识点G", "基础", 20, true}
        );
        byte[] bytes = buildWorkbook(STANDARD_HEADERS, rows, false);

        List<KnowledgePointImportWorkbook.ParsedRow> parsed =
                KnowledgePointImportWorkbook.read(xlsxFile("errors.xlsx", bytes));
        assertEquals(8, parsed.size());
        assertEquals("MISSING_LEVEL1_CHAPTER", parsed.get(0).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(1).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(2).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(3).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(4).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(5).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(6).errorCode());
        assertEquals("INVALID_ROW_FORMAT", parsed.get(7).errorCode());
    }
}

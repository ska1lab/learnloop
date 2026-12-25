package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudentImportWorkbookTest {

    @Test
    void writesTemplateAndReadsValidRowsPreservingLeadingZeros() throws Exception {
        ByteArrayOutputStream templateOut = new ByteArrayOutputStream();
        StudentImportWorkbook.writeTemplate(templateOut);
        byte[] templateBytes = templateOut.toByteArray();
        assertTrue(templateBytes.length > 0);

        // Template alone has zero data rows -> 200802
        var emptyTemplate = xlsx("template.xlsx", templateBytes);
        ServiceException emptyEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(emptyTemplate));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), emptyEx.getCode());

        // Populate leading-zero student numbers + optional name
        byte[] populated = buildWorkbookBytes(List.of(
                new String[]{"001024", "张三"},
                new String[]{"000099", ""},
                new String[]{"20260001", "李四"}
        ), "学生入课");
        List<StudentImportWorkbook.ParsedRow> rows = StudentImportWorkbook.read(xlsx("students.xlsx", populated));
        assertEquals(3, rows.size());
        assertEquals(2, rows.get(0).rowNumber());
        assertEquals("001024", rows.get(0).username());
        assertEquals("张三", rows.get(0).realName());
        assertNull(rows.get(0).formatError());
        assertEquals("000099", rows.get(1).username());
        assertNull(rows.get(1).realName());
        assertNull(rows.get(1).formatError());
    }

    @Test
    void allowsExactly1000RowsAndRejects1001RowsWith200801() throws Exception {
        List<String[]> exactly1000 = new java.util.ArrayList<>(1000);
        for (int i = 1; i <= 1000; i++) {
            exactly1000.add(new String[]{String.format("%06d", i), "学生" + i});
        }
        byte[] bytes1000 = buildWorkbookBytes(exactly1000, "学生入课");
        List<StudentImportWorkbook.ParsedRow> parsed = StudentImportWorkbook.read(xlsx("1000.xlsx", bytes1000));
        assertEquals(1000, parsed.size());
        assertEquals("000001", parsed.get(0).username());
        assertEquals("001000", parsed.get(999).username());

        List<String[]> rows1001 = new java.util.ArrayList<>(exactly1000);
        rows1001.add(new String[]{"001001", "溢出学生"});
        byte[] bytes1001 = buildWorkbookBytes(rows1001, "学生入课");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(xlsx("1001.xlsx", bytes1001)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED.code(), ex.getCode());
    }

    @Test
    void enforcesFiveMiBFileLimitWith200801() {
        byte[] tooLarge = new byte[StudentImportWorkbook.DEFAULT_MAX_FILE_BYTES + 1];
        var file = xlsx("big.xlsx", tooLarge);
        ServiceException ex = assertThrows(ServiceException.class, () -> StudentImportWorkbook.read(file));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED.code(), ex.getCode());
    }

    @Test
    void marksNumericUsernameCellAsRowFormatErrorWithoutFailingValidRows() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("学生入课");
            sheet.value(0, 0, "学号");
            sheet.value(0, 1, "姓名");
            sheet.value(1, 0, "001234");
            sheet.value(1, 1, "合法");
            sheet.value(2, 0, 1234); // numeric -> row-level failure
            sheet.value(2, 1, "数值学号");
            sheet.value(3, 0, "");
            sheet.value(3, 1, "缺学号");
        }
        List<StudentImportWorkbook.ParsedRow> rows = StudentImportWorkbook.read(xlsx("mixed.xlsx", out.toByteArray()));
        assertEquals(3, rows.size());
        assertNull(rows.get(0).formatError());
        assertNotNull(rows.get(1).formatError());
        assertTrue(rows.get(1).formatError().contains("文本格式"));
        assertNotNull(rows.get(2).formatError());
        assertTrue(rows.get(2).formatError().contains("学号"));
    }

    @Test
    void rejectsMacroEnabledExternalLinksAndMultiSheetWorkbooks() throws Exception {
        // Multi-sheet
        ByteArrayOutputStream multi = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(multi, "LearnLoop", "1.0")) {
            var s1 = book.newWorksheet("S1");
            s1.value(0, 0, "学号");
            s1.value(0, 1, "姓名");
            s1.value(1, 0, "001");
            book.newWorksheet("S2").value(0, 0, "x");
        }
        ServiceException multiEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(xlsx("multi.xlsx", multi.toByteArray())));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), multiEx.getCode());

        // Macro / external link entries in ZIP
        byte[] withExternalLink = buildFakeOoxmlZip(true, false);
        ServiceException extEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(xlsx("ext.xlsx", withExternalLink)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), extEx.getCode());

        byte[] withMacro = buildFakeOoxmlZip(false, true);
        ServiceException macroEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(xlsx("macro.xlsx", withMacro)));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), macroEx.getCode());
    }

    @Test
    void rejectsBadExtensionAndWrongHeaders() throws Exception {
        ServiceException csvEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(new InMemoryMultipartFile("file", "list.csv", "text/csv", "a,b".getBytes(StandardCharsets.UTF_8))));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), csvEx.getCode());

        ByteArrayOutputStream badHeader = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(badHeader, "LearnLoop", "1.0")) {
            var s = book.newWorksheet("S1");
            s.value(0, 0, "登录名");
            s.value(0, 1, "姓名");
            s.value(1, 0, "001");
        }
        ServiceException hdrEx = assertThrows(ServiceException.class,
                () -> StudentImportWorkbook.read(xlsx("bad.xlsx", badHeader.toByteArray())));
        assertEquals(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID.code(), hdrEx.getCode());
    }

    private static InMemoryMultipartFile xlsx(String name, byte[] content) {
        return new InMemoryMultipartFile(
                "file",
                name,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                content
        );
    }

    private static byte[] buildWorkbookBytes(List<String[]> data, String sheetName) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet(sheetName);
            sheet.value(0, 0, "学号");
            sheet.value(0, 1, "姓名");
            for (int i = 0; i < data.size(); i++) {
                String[] row = data.get(i);
                sheet.value(i + 1, 0, row[0]);
                if (row.length > 1 && row[1] != null) {
                    sheet.value(i + 1, 1, row[1]);
                }
            }
        }
        return out.toByteArray();
    }

    private static byte[] buildFakeOoxmlZip(boolean externalLink, boolean macro) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out)) {
            String ct = macro
                    ? "<Types>application/vnd.ms-excel.sheet.macroEnabled.main+xml</Types>"
                    : "<Types>application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml</Types>";
            putEntry(zip, "[Content_Types].xml", ct);
            putEntry(zip, "xl/workbook.xml", "<workbook/>");
            putEntry(zip, "xl/_rels/workbook.xml.rels", "<Relationships/>");
            if (externalLink) {
                putEntry(zip, "xl/externalLinks/externalLink1.xml", "<externalLink/>");
            }
            if (macro) {
                putEntry(zip, "xl/vbaProject.bin", "bin");
            }
        }
        return out.toByteArray();
    }

    private static void putEntry(ZipArchiveOutputStream zip, String name, String content) throws IOException {
        ZipArchiveEntry entry = new ZipArchiveEntry(name);
        zip.putArchiveEntry(entry);
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeArchiveEntry();
    }
}

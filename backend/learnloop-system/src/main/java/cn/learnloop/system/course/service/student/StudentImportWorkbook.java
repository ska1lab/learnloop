package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * 课程学生批量导入 XLSX 模板生成与安全解析器（最大 5 MiB、1000 行、无宏、无外部链接、保留学号前导零）。
 * <p>参照 LESSONS.md：使用 Commons Compress {@link ZipFile} 做内存 ZIP 预检，兼容 FastExcel 0.20.4 生成的 ZIP64 数据描述符。</p>
 */
public final class StudentImportWorkbook {

    public static final int DEFAULT_MAX_FILE_BYTES = 5 * 1024 * 1024;
    public static final int DEFAULT_MAX_ROWS = 1000;
    public static final long DEFAULT_MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 256;
    private static final int MAX_FIELD_LENGTH = 64;
    private static final List<String> HEADERS = List.of("学号", "姓名");

    public record ParsedRow(int rowNumber, String username, String realName, String formatError) {
    }

    private StudentImportWorkbook() {
    }

    public static void writeTemplate(OutputStream out) throws IOException {
        writeTemplate(out, DEFAULT_MAX_ROWS);
    }

    public static void writeTemplate(OutputStream out, int maxRows) throws IOException {
        int safeMaxRows = Math.max(1, maxRows);
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("学生入课");
            for (int i = 0; i < HEADERS.size(); i++) {
                sheet.value(0, i, HEADERS.get(i));
                sheet.width(i, 24);
            }
            sheet.range(1, 0, safeMaxRows, HEADERS.size() - 1).style().format("@").set();
        }
    }

    public static List<ParsedRow> read(MultipartFile file) {
        return read(file, DEFAULT_MAX_FILE_BYTES, DEFAULT_MAX_ROWS, DEFAULT_MAX_UNCOMPRESSED_BYTES);
    }

    public static List<ParsedRow> read(MultipartFile file,
                                       long maxFileBytes,
                                       int maxRows,
                                       long maxUncompressedBytes) {
        if (file == null || file.isEmpty()) {
            throw invalidTemplate("请选择非空的 .xlsx 文件");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw invalidTemplate("仅支持 .xlsx 格式文件");
        }
        if (file.getSize() > maxFileBytes) {
            throw limitExceeded("导入文件大小超过 5 MiB 限制");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) {
                throw invalidTemplate("请选择非空的 .xlsx 文件");
            }
            if (bytes.length > maxFileBytes) {
                throw limitExceeded("导入文件大小超过 5 MiB 限制");
            }
            checkArchive(bytes, maxUncompressedBytes);
            try (var book = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
                if (book.getSheets().count() != 1) {
                    throw invalidTemplate("仅允许包含一个工作表");
                }
                try (var rows = book.getFirstSheet().openStream()) {
                    var iterator = rows.iterator();
                    if (!iterator.hasNext()) {
                        throw invalidTemplate("缺少表头，请下载并使用标准模板");
                    }
                    checkHeader(iterator.next());
                    List<ParsedRow> entries = new ArrayList<>();
                    int previous = 1;
                    while (iterator.hasNext()) {
                        Row row = iterator.next();
                        if (row.getRowNum() <= previous) {
                            throw invalidTemplate("工作表行号异常");
                        }
                        previous = row.getRowNum();
                        ParsedRow parsed = parseRow(row);
                        if (parsed != null) {
                            entries.add(parsed);
                            if (entries.size() > maxRows) {
                                throw limitExceeded("单次最多导入 " + maxRows + " 行学生数据");
                            }
                        }
                    }
                    if (entries.isEmpty()) {
                        throw invalidTemplate("请至少填写一行学生数据");
                    }
                    return entries;
                }
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalidTemplate("无法解析 XLSX 文件，请使用下载的标准模板");
        }
    }

    private static void checkArchive(byte[] bytes, long maxUncompressedBytes) throws IOException {
        if (!ReadableWorkbook.isOOXMLZipHeader(bytes)) {
            throw invalidTemplate("文件格式不是有效的 XLSX 工作簿");
        }
        var names = new HashSet<String>();
        long remaining = maxUncompressedBytes;
        try (var zip = ZipFile.builder().setByteArray(bytes).get()) {
            byte[] buffer = new byte[8192];
            var parts = zip.getEntries();
            while (parts.hasMoreElements()) {
                var part = parts.nextElement();
                String entryName = part.getName().toLowerCase(Locale.ROOT);
                if (!names.add(entryName)
                        || names.size() > MAX_ZIP_ENTRIES
                        || entryName.endsWith(".bin")
                        || entryName.contains("vbaproject")
                        || entryName.startsWith("xl/externallinks/")) {
                    throw invalidTemplate("工作簿包含宏、外部链接或不支持的内容");
                }
                if ("[content_types].xml".equals(entryName)) {
                    try (var content = zip.getInputStream(part)) {
                        byte[] manifest = content.readNBytes(256 * 1024 + 1);
                        String xml = new String(manifest, StandardCharsets.UTF_8);
                        if (manifest.length > 256 * 1024
                                || xml.toLowerCase(Locale.ROOT).contains("macroenabled")
                                || !xml.contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml")) {
                            throw invalidTemplate("仅支持不含宏的标准 XLSX 工作簿");
                        }
                    }
                }
                try (var stream = zip.getInputStream(part)) {
                    int n;
                    while ((n = stream.read(buffer)) != -1) {
                        remaining -= n;
                        if (remaining < 0) {
                            throw limitExceeded("工作簿解压体积超过安全上限");
                        }
                    }
                }
            }
        }
        if (!names.containsAll(List.of("[content_types].xml", "xl/workbook.xml", "xl/_rels/workbook.xml.rels"))) {
            throw invalidTemplate("工作簿结构不完整");
        }
    }

    private static void checkHeader(Row row) {
        if (row.getRowNum() != 1 || row.getCellCount() < HEADERS.size()) {
            throw invalidTemplate("请使用模板的两列表头（学号、姓名）");
        }
        for (var cell : row) {
            if (cell != null && cell.getType() != CellType.EMPTY && cell.getColumnIndex() >= HEADERS.size()) {
                throw invalidTemplate("表头包含模板外列，请使用标准模板");
            }
        }
        for (int i = 0; i < HEADERS.size(); i++) {
            String header = row.getCellAsString(i).map(String::strip).orElse(null);
            if (!HEADERS.get(i).equals(header)) {
                throw invalidTemplate("表头第 " + (i + 1) + " 列应为“" + HEADERS.get(i) + "”");
            }
        }
    }

    private static ParsedRow parseRow(Row row) {
        String[] values = new String[HEADERS.size()];
        boolean hasAnyContent = false;
        String formatError = null;
        for (var cell : row) {
            if (cell == null || cell.getType() == CellType.EMPTY) {
                continue;
            }
            int col = cell.getColumnIndex();
            if (col >= HEADERS.size()) {
                throw invalidTemplate("第 " + row.getRowNum() + " 行含模板外列数据");
            }
            if (cell.getType() != CellType.STRING) {
                hasAnyContent = true;
                if (formatError == null) {
                    formatError = col == 0
                            ? "学号须使用文本格式，禁止数字、公式或错误值，以防丢失前导零"
                            : "姓名须使用文本格式，禁止公式或错误值";
                }
                continue;
            }
            String text = cell.getText() == null ? "" : cell.getText().strip();
            if (!text.isEmpty()) {
                hasAnyContent = true;
                values[col] = text;
            }
        }
        if (!hasAnyContent) {
            return null;
        }
        String username = values[0];
        String realName = values[1];
        if (formatError != null) {
            return new ParsedRow(row.getRowNum(), truncateForDisplay(username), realName, formatError);
        }
        if (username == null || username.isEmpty()) {
            return new ParsedRow(row.getRowNum(), null, realName, "学号不能为空");
        }
        if (username.length() > MAX_FIELD_LENGTH) {
            return new ParsedRow(row.getRowNum(), truncateForDisplay(username), realName, "学号长度不能超过 64 个字符");
        }
        if (realName != null && realName.length() > MAX_FIELD_LENGTH) {
            return new ParsedRow(row.getRowNum(), username, null, "姓名长度不能超过 64 个字符");
        }
        return new ParsedRow(row.getRowNum(), username, realName, null);
    }

    private static String truncateForDisplay(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.length() <= MAX_FIELD_LENGTH ? raw : raw.substring(0, MAX_FIELD_LENGTH);
    }

    private static ServiceException invalidTemplate(String message) {
        return new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID, message);
    }

    private static ServiceException limitExceeded(String message) {
        return new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED, message);
    }
}
